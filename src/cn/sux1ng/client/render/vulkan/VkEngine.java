package cn.sux1ng.client.render.vulkan;

import cn.sux1ng.client.render.ui.UiContext;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.client.renderer.vertex.VertexFormatElement;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.KHRSwapchain;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkAttachmentDescription;
import org.lwjgl.vulkan.VkAttachmentReference;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkClearAttachment;
import org.lwjgl.vulkan.VkClearRect;
import org.lwjgl.vulkan.VkClearValue;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkFramebufferCreateInfo;
import org.lwjgl.vulkan.VkImageBlit;
import org.lwjgl.vulkan.VkPresentInfoKHR;
import org.lwjgl.vulkan.VkRect2D;
import org.lwjgl.vulkan.VkRenderPassBeginInfo;
import org.lwjgl.vulkan.VkRenderPassCreateInfo;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkSubmitInfo;
import org.lwjgl.vulkan.VkSubpassDependency;
import org.lwjgl.vulkan.VkSubpassDescription;
import org.lwjgl.vulkan.VkViewport;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Master native Vulkan 1.1+ rendering engine replacing Minecraft 1.8.9's OpenGL pipeline.
 * Owns the scene color/depth render targets, streaming draw submission, batched terrain chunk
 * fast-path, immediate mode fallback, display list mesh cache, readback, and native UI renderer.
 */
public final class VkEngine {
    private static final VkEngine INSTANCE = new VkEngine();

    public static VkEngine get() {
        return INSTANCE;
    }

    public final VkContext ctx = new VkContext();
    public final VkRenderState state = new VkRenderState();
    public VkStagingRing ring;
    public VkChunkArena chunkArena;
    public VkTextureManager textures;
    public VkPipelineCache pipelines;
    public VkUiRenderer uiRenderer;

    // Main offscreen scene targets (color RGBA8 + depth D32F) so world, FBOs, screenshots,
    // and Dual Kawase frosted UI blur all operate natively in Vulkan without OpenGL.
    public long sceneColorImage;
    private long sceneColorMemory;
    public long sceneColorView;
    public long sceneDepthImage;
    private long sceneDepthMemory;
    public long sceneDepthView;
    public long mainRenderPass;
    public long sceneFramebuffer;
    public int sceneWidth;
    public int sceneHeight;

    // Lazy offscreen silhouette mask targets for zero-cost-when-off native Vulkan Outline Glow
    // (Hand/Arm, CS2 Karambit + Arms, 3D Entity ESP, StorageESP chests, ItemESP, BlockOverlay).
    public long maskColorImage;
    private long maskColorMemory;
    public long maskColorView;
    private long maskDepthImage;
    private long maskDepthMemory;
    private long maskDepthView;
    private long maskFramebuffer;
    private int maskWidth;
    private int maskHeight;
    private boolean silhouetteMaskMode;
    private float maskColorR = 1f, maskColorG = 1f, maskColorB = 1f;

    // Native Vulkan 2048x2048 real-time sun shadow map (D32_SFLOAT: solid terrain + dappled cutout leaves + characters/mobs)
    public static final int SHADOW_MAP_SIZE = 2048;
    public long shadowDepthImage;
    private long shadowDepthMemory;
    public long shadowDepthView;
    private long shadowSampler;
    public long shadowRenderPass;
    private long shadowFramebuffer;
    private boolean shadowPassActive;
    private boolean shadowCutoutActive;
    private boolean entityShadowSubpassActive;
    private boolean entityShaderPass;
    private int savedShadowActiveUnit;
    private int savedShadowTex0;
    private int savedShadowTex1;
    private final float[] cameraInvMatrix = new float[]{
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
    };

    // Frame recording state
    private boolean frameRecording;
    private boolean renderPassActive;
    private VkCommandBuffer activeCmd;
    private int activeFrameIndex;

    // Bound state cache within active render pass to avoid redundant vkCmdBind calls
    private long boundPipeline = VK10.VK_NULL_HANDLE;
    private long boundDescLayout = VK10.VK_NULL_HANDLE;
    private long boundDescSet = VK10.VK_NULL_HANDLE;
    private int boundUboOffset = -1;
    private long boundVbBuf = VK10.VK_NULL_HANDLE;
    private long boundVbOff = -1L;
    private boolean quadIndexBound;
    private boolean dynStateValid;
    private int dynVpX, dynVpY, dynVpW, dynVpH;
    private boolean dynScEn;
    private int dynScX, dynScY, dynScW, dynScH;
    private float dynLineWidth;
    private boolean dynPolyEn;
    private float dynPolyF, dynPolyU;

    // Frame UBO deduplication cache (prevents redundant 320B uploads & enables desc-set bind skips)
    private final float[] lastUboFloats = new float[80];
    private int lastUboOffset = -1;
    private boolean lastUboValid;

    // VertexFormat element layout cache (avoids per-draw list iteration in drawWorldRenderer)
    private final java.util.IdentityHashMap<VertexFormat, FormatLayout> formatCache = new java.util.IdentityHashMap<>();

    // Deferred World Auto-Batcher (coalesces GL_QUADS / GL_TRIANGLES / GL_LINES across clouds, HUD, font, entities & billboards)
    private static final int BATCH_MAX_VERTS = 16384;
    private static final int BATCH_VIEWSPACE_THRESHOLD = 256;
    private static final float[] IDENTITY_MAT4 = {
            1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1
    };
    private final ByteBuffer batchBuf = MemoryUtil.memAlloc(BATCH_MAX_VERTS * 48);
    private final long batchAddr = MemoryUtil.memAddress(batchBuf);
    private int batchVerts;
    private int batchGlMode;
    private long batchPipe = VK10.VK_NULL_HANDLE;
    private long batchDescSet = VK10.VK_NULL_HANDLE;
    private long batchUboBuffer = VK10.VK_NULL_HANDLE;
    private int batchTex0, batchTex1;
    private boolean batchIdentityMv;
    private boolean batchPerspective;
    private final float[] batchUbo = new float[80];
    private int bVpX, bVpY, bVpW, bVpH;
    private boolean bScEn;
    private int bScX, bScY, bScW, bScH;
    private float bLineWidth;
    private boolean bPolyEn;
    private float bPolyF, bPolyU;

    private static final class FormatLayout {
        int posOff = -1, colOff = -1, uv0Off = -1, uv1Off = -1, normOff = -1, colCount = 4;
        VertexFormatElement.EnumType posType, colType, uv0Type, uv1Type, normType;
    }

    // Cached frosted blur validity (set true on frame clear / 3D world draws, cleared once Kawase runs)
    public boolean blurBackdropDirty = true;

    // Deferred full-screen clear so lightmap/animated-texture uploads run before mainRenderPass begins (0 splits)
    private boolean pendingClearCol;
    private boolean pendingClearDep;
    private float pendingClearR, pendingClearG, pendingClearB, pendingClearA;
    private float pendingClearDepth = 1.0f;

    // Terrain Chunk Multi-Draw Indirect accumulator (collapses ~200+ chunk draws/layer into 1 GPU call per slab!)
    private static final int MAX_INDIRECT_CHUNKS = 4096;
    private final ByteBuffer chunkIndScratch = MemoryUtil.memAlloc(MAX_INDIRECT_CHUNKS * 20);
    private final long chunkIndAddr = MemoryUtil.memAddress(chunkIndScratch);
    private final ByteBuffer chunkOffScratch = MemoryUtil.memAlloc(MAX_INDIRECT_CHUNKS * 16);
    private final long chunkOffAddr = MemoryUtil.memAddress(chunkOffScratch);
    private long chunkBatchSlabBuf = VK10.VK_NULL_HANDLE;
    private int chunkBatchCount;

    // Tiny persistent off-heap command buffers to avoid MemoryStack.stackPush() per chunk/draw
    private final LongBuffer tmpVbBuf = MemoryUtil.memAllocLong(1);
    private final LongBuffer tmpVbOff = MemoryUtil.memAllocLong(1);
    private final LongBuffer tmpDescBuf = MemoryUtil.memAllocLong(1);
    private final IntBuffer tmpDynOff = MemoryUtil.memAllocInt(1);

    // Virtual framebuffer IDs (MC Framebuffer routes to sceneColor cleanly)
    private int nextFboId = 1;
    private int boundFboId = 0;

    // Virtual buffer objects (for legacy GL15 calls if any)
    private int nextVboId = 1;

    // Static DEVICE_LOCAL 48-byte custom 3D meshes (e.g. CS2 Karambit viewmodel) for zero per-frame CPU copy
    public static final class StaticMeshHandle {
        final long buffer;
        final long memory;
        public final int vertexCount;
        boolean freed;

        StaticMeshHandle(long buffer, long memory, int vertexCount) {
            this.buffer = buffer;
            this.memory = memory;
            this.vertexCount = vertexCount;
        }
    }
    private final java.util.List<StaticMeshHandle> staticMeshes = new java.util.ArrayList<>();
    private int boundVboId = 0;
    private final Map<Integer, VkChunkArena.Allocation> vboAllocations = new HashMap<>();

    // Display list recording (for ModelRenderer or any legacy caller)
    private int nextListId = 1;
    private int recordingListId = 0;
    private final Map<Integer, RecordedList> displayLists = new HashMap<>();

    // Immediate mode builder (glBegin / glVertex / glEnd)
    private boolean inImmediate;
    private int immediateMode;
    private final float[] immVerts = new float[4096 * 12];
    private int immCount;

    // Reusable UBO scratch array (80 floats = 320 bytes)
    private final float[] uboScratch = new float[80];
    private final float[] matScratch = new float[16];
    private final float[] pushScratch = new float[4];

    // Deferred texture uploads queued while shadowPassActive=true so zero vkWaitForFences stalls occur in crowds
    private static final class DeferredTexUpload {
        final boolean isSub;
        final int texId, level, xOff, yOff, width, height, glFormat;
        final ByteBuffer pixels;
        DeferredTexUpload(boolean isSub, int texId, int level, int xOff, int yOff,
                          int width, int height, int glFormat, ByteBuffer pixels) {
            this.isSub = isSub;
            this.texId = texId;
            this.level = level;
            this.xOff = xOff;
            this.yOff = yOff;
            this.width = width;
            this.height = height;
            this.glFormat = glFormat;
            this.pixels = pixels;
        }
    }
    private final java.util.List<DeferredTexUpload> deferredShadowTexUploads = new java.util.ArrayList<>();

    // Live frame telemetry (shown in F3 / HUD)
    public int lastFrameDraws;
    public int lastFrameChunkDraws;
    public int lastFrameUiOps;
    private int curFrameDraws;
    private int curFrameChunkDraws;

    private static final class RecordedList {
        final java.util.List<RecordedMesh> meshes = new java.util.ArrayList<>();
    }

    private static final class RecordedMesh {
        final int glMode;
        final int vertexCount;
        final ByteBuffer packed48;

        RecordedMesh(int glMode, int vertexCount, ByteBuffer packed48) {
            this.glMode = glMode;
            this.vertexCount = vertexCount;
            this.packed48 = packed48;
        }
    }

    private VkEngine() {
    }

    public boolean isReady() {
        return ctx.isInitialized();
    }

    public synchronized void initWindowed(long glfwWindow, int width, int height, boolean vsync) {
        if (ctx.isInitialized()) return;
        ctx.initWindowed(glfwWindow, width, height, vsync);
        initSubsystems(ctx.swapchainWidth, ctx.swapchainHeight);
    }

    public synchronized void initHeadless(int width, int height) {
        if (ctx.isInitialized()) {
            resize(width, height);
            return;
        }
        ctx.initHeadless(width, height);
        initSubsystems(ctx.swapchainWidth, ctx.swapchainHeight);
    }

    private void initSubsystems(int width, int height) {
        this.textures = new VkTextureManager(ctx);
        this.ring = new VkStagingRing(ctx, textures::forgetUbo);
        this.chunkArena = new VkChunkArena(ctx);
        this.mainRenderPass = createMainRenderPass();
        createShadowMapResources();
        this.pipelines = new VkPipelineCache(ctx, textures.descriptorSetLayout, ring,
                shadowDepthView, shadowSampler, shadowRenderPass);
        ensureSceneTargets(Math.max(1, width), Math.max(1, height));
        this.uiRenderer = new VkUiRenderer(this);
        textures.setStorageReleaseListener(uiRenderer::releaseTextureDescriptor);
        UiContext.configure(this.uiRenderer, VkUiRenderer::currentViewport);
        state.vpX = 0;
        state.vpY = 0;
        state.vpW = sceneWidth;
        state.vpH = sceneHeight;
        state.scX = 0;
        state.scY = 0;
        state.scW = sceneWidth;
        state.scH = sceneHeight;
        System.out.println("[MeowVulkan] Initialized on " + ctx.gpuName
                + " (Vulkan " + ctx.apiVersionString + ", " + ctx.presentModeName + ")");
    }

    private long createMainRenderPass() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkAttachmentDescription.Buffer atts = VkAttachmentDescription.calloc(2, stack);
            atts.get(0)
                    .format(VK10.VK_FORMAT_R8G8B8A8_UNORM)
                    .samples(VK10.VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK10.VK_ATTACHMENT_LOAD_OP_LOAD)
                    .storeOp(VK10.VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK10.VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                    .stencilStoreOp(VK10.VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
                    .finalLayout(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            atts.get(1)
                    .format(VK10.VK_FORMAT_D32_SFLOAT)
                    .samples(VK10.VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK10.VK_ATTACHMENT_LOAD_OP_LOAD)
                    .storeOp(VK10.VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK10.VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                    .stencilStoreOp(VK10.VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL)
                    .finalLayout(VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

            VkAttachmentReference.Buffer colorRef = VkAttachmentReference.calloc(1, stack)
                    .attachment(0)
                    .layout(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack)
                    .attachment(1)
                    .layout(VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack)
                    .pipelineBindPoint(VK10.VK_PIPELINE_BIND_POINT_GRAPHICS)
                    .colorAttachmentCount(1)
                    .pColorAttachments(colorRef)
                    .pDepthStencilAttachment(depthRef);

            // The same scene attachments can be loaded again after a pass break or a frame submission.
            int stages = VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VkContext.DEPTH_STAGES;
            VkSubpassDependency.Buffer resume = VkSubpassDependency.calloc(1, stack)
                    .srcSubpass(VK10.VK_SUBPASS_EXTERNAL).dstSubpass(0)
                    .srcStageMask(stages).dstStageMask(stages)
                    .srcAccessMask(VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                    .dstAccessMask(VkContext.COLOR_ACCESS | VkContext.DEPTH_ACCESS)
                    .dependencyFlags(VK10.VK_DEPENDENCY_BY_REGION_BIT);
            VkRenderPassCreateInfo ci = VkRenderPassCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO)
                    .pAttachments(atts)
                    .pDependencies(resume)
                    .pSubpasses(subpass);
            LongBuffer pRp = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateRenderPass(ctx.device, ci, null, pRp), "createMainRenderPass");
            return pRp.get(0);
        }
    }

    public synchronized void ensureSceneTargets(int w, int h) {
        w = Math.max(1, w);
        h = Math.max(1, h);
        if (sceneColorImage != VK10.VK_NULL_HANDLE && sceneWidth == w && sceneHeight == h) {
            return;
        }
        flushIfRecording();
        VkContext.check(VK10.vkDeviceWaitIdle(ctx.device), "waitForSceneTargets");
        destroyMaskTargets();
        destroySceneTargets();

        sceneWidth = w;
        sceneHeight = h;

        long[] col = ctx.createImage(w, h, 1, VK10.VK_FORMAT_R8G8B8A8_UNORM,
                VK10.VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT
                        | VK10.VK_IMAGE_USAGE_SAMPLED_BIT
                        | VK10.VK_IMAGE_USAGE_TRANSFER_SRC_BIT
                        | VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        sceneColorImage = col[0];
        sceneColorMemory = col[1];
        sceneColorView = ctx.createImageView(sceneColorImage, VK10.VK_FORMAT_R8G8B8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);

        long[] dep = ctx.createImage(w, h, 1, VK10.VK_FORMAT_D32_SFLOAT,
                VK10.VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT
                        | VK10.VK_IMAGE_USAGE_SAMPLED_BIT
                        | VK10.VK_IMAGE_USAGE_TRANSFER_SRC_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        sceneDepthImage = dep[0];
        sceneDepthMemory = dep[1];
        sceneDepthView = ctx.createImageView(sceneDepthImage, VK10.VK_FORMAT_D32_SFLOAT, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFramebufferCreateInfo fci = VkFramebufferCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO)
                    .renderPass(mainRenderPass)
                    .pAttachments(stack.longs(sceneColorView, sceneDepthView))
                    .width(w)
                    .height(h)
                    .layers(1);
            LongBuffer pFb = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateFramebuffer(ctx.device, fci, null, pFb), "createSceneFramebuffer");
            sceneFramebuffer = pFb.get(0);
        }

        VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
        VkContext.cmdTransitionImage(cmd, sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                0, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
        VkContext.cmdTransitionImage(cmd, sceneDepthImage, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                0, VkContext.DEPTH_ACCESS,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VkContext.DEPTH_STAGES);
        ctx.endSingleTimeCommands(cmd);

        if (uiRenderer != null) {
            uiRenderer.onSceneTargetResized(w, h, sceneColorView, sceneDepthView);
        }
        destroyMaskTargets();
    }

    private void ensureMaskTargets(int w, int h) {
        w = Math.max(1, w);
        h = Math.max(1, h);
        if (maskColorImage != VK10.VK_NULL_HANDLE && maskWidth == w && maskHeight == h) {
            return;
        }
        flushIfRecording();
        VkContext.check(VK10.vkDeviceWaitIdle(ctx.device), "waitForMaskTargets");
        destroyMaskTargets();

        maskWidth = w;
        maskHeight = h;

        long[] col = ctx.createImage(w, h, 1, VK10.VK_FORMAT_R8G8B8A8_UNORM,
                VK10.VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT
                        | VK10.VK_IMAGE_USAGE_SAMPLED_BIT
                        | VK10.VK_IMAGE_USAGE_TRANSFER_SRC_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        maskColorImage = col[0];
        maskColorMemory = col[1];
        maskColorView = ctx.createImageView(maskColorImage, VK10.VK_FORMAT_R8G8B8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);

        long[] dep = ctx.createImage(w, h, 1, VK10.VK_FORMAT_D32_SFLOAT,
                VK10.VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        maskDepthImage = dep[0];
        maskDepthMemory = dep[1];
        maskDepthView = ctx.createImageView(maskDepthImage, VK10.VK_FORMAT_D32_SFLOAT, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFramebufferCreateInfo fci = VkFramebufferCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO)
                    .renderPass(mainRenderPass)
                    .pAttachments(stack.longs(maskColorView, maskDepthView))
                    .width(w)
                    .height(h)
                    .layers(1);
            LongBuffer pFb = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateFramebuffer(ctx.device, fci, null, pFb), "createMaskFramebuffer");
            maskFramebuffer = pFb.get(0);
        }

        VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
        VkContext.cmdTransitionImage(cmd, maskColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                0, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
        VkContext.cmdTransitionImage(cmd, maskDepthImage, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                0, VkContext.DEPTH_ACCESS,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VkContext.DEPTH_STAGES);
        ctx.endSingleTimeCommands(cmd);

        if (uiRenderer != null) {
            uiRenderer.onMaskTargetResized(maskColorView);
        }
    }

    private void createShadowMapResources() {
        long[] dep = ctx.createImage(SHADOW_MAP_SIZE, SHADOW_MAP_SIZE, 1, VK10.VK_FORMAT_D32_SFLOAT,
                VK10.VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        shadowDepthImage = dep[0];
        shadowDepthMemory = dep[1];
        shadowDepthView = ctx.createImageView(shadowDepthImage, VK10.VK_FORMAT_D32_SFLOAT,
                VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSamplerCreateInfo sci = VkSamplerCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO)
                    .magFilter(VK10.VK_FILTER_NEAREST)
                    .minFilter(VK10.VK_FILTER_NEAREST)
                    .mipmapMode(VK10.VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .addressModeU(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER)
                    .addressModeV(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER)
                    .addressModeW(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER)
                    .borderColor(VK10.VK_BORDER_COLOR_FLOAT_OPAQUE_WHITE)
                    .maxLod(0.0f);
            LongBuffer pSamp = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateSampler(ctx.device, sci, null, pSamp), "createShadowSampler");
            shadowSampler = pSamp.get(0);

            VkAttachmentDescription.Buffer att = VkAttachmentDescription.calloc(1, stack);
            att.get(0)
                    .format(VK10.VK_FORMAT_D32_SFLOAT)
                    .samples(VK10.VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK10.VK_ATTACHMENT_LOAD_OP_CLEAR)
                    .storeOp(VK10.VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK10.VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                    .stencilStoreOp(VK10.VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL)
                    .finalLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack)
                    .attachment(0)
                    .layout(VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack)
                    .pipelineBindPoint(VK10.VK_PIPELINE_BIND_POINT_GRAPHICS)
                    .colorAttachmentCount(0)
                    .pDepthStencilAttachment(depthRef);

            VkSubpassDependency.Buffer depOut = VkSubpassDependency.calloc(1, stack);
            depOut.get(0)
                    .srcSubpass(0)
                    .dstSubpass(VK10.VK_SUBPASS_EXTERNAL)
                    .srcStageMask(VK10.VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT)
                    .dstStageMask(VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT)
                    .srcAccessMask(VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                    .dstAccessMask(VK10.VK_ACCESS_SHADER_READ_BIT)
                    .dependencyFlags(VK10.VK_DEPENDENCY_BY_REGION_BIT);

            VkRenderPassCreateInfo rci = VkRenderPassCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO)
                    .pAttachments(att)
                    .pSubpasses(subpass)
                    .pDependencies(depOut);
            LongBuffer pRp = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateRenderPass(ctx.device, rci, null, pRp), "createShadowRenderPass");
            shadowRenderPass = pRp.get(0);

            VkFramebufferCreateInfo fci = VkFramebufferCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO)
                    .renderPass(shadowRenderPass)
                    .pAttachments(stack.longs(shadowDepthView))
                    .width(SHADOW_MAP_SIZE)
                    .height(SHADOW_MAP_SIZE)
                    .layers(1);
            LongBuffer pFb = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateFramebuffer(ctx.device, fci, null, pFb), "createShadowFramebuffer");
            shadowFramebuffer = pFb.get(0);
        }

        // Transition initial shadow depth layout to SHADER_READ_ONLY_OPTIMAL so Set 1 binding 1 is always valid
        VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
        VkContext.cmdTransitionImage(cmd, shadowDepthImage, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                0, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        ctx.endSingleTimeCommands(cmd);
    }

    private void destroyShadowMapResources() {
        if (shadowFramebuffer != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyFramebuffer(ctx.device, shadowFramebuffer, null);
            shadowFramebuffer = VK10.VK_NULL_HANDLE;
        }
        if (shadowRenderPass != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyRenderPass(ctx.device, shadowRenderPass, null);
            shadowRenderPass = VK10.VK_NULL_HANDLE;
        }
        if (shadowSampler != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroySampler(ctx.device, shadowSampler, null);
            shadowSampler = VK10.VK_NULL_HANDLE;
        }
        if (shadowDepthView != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImageView(ctx.device, shadowDepthView, null);
            shadowDepthView = VK10.VK_NULL_HANDLE;
        }
        if (shadowDepthImage != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImage(ctx.device, shadowDepthImage, null);
            VK10.vkFreeMemory(ctx.device, shadowDepthMemory, null);
            shadowDepthImage = shadowDepthMemory = VK10.VK_NULL_HANDLE;
        }
    }

    private void destroyMaskTargets() {
        if (maskFramebuffer != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyFramebuffer(ctx.device, maskFramebuffer, null);
            maskFramebuffer = VK10.VK_NULL_HANDLE;
        }
        if (maskColorView != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImageView(ctx.device, maskColorView, null);
            maskColorView = VK10.VK_NULL_HANDLE;
        }
        if (maskColorImage != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImage(ctx.device, maskColorImage, null);
            VK10.vkFreeMemory(ctx.device, maskColorMemory, null);
            maskColorImage = maskColorMemory = VK10.VK_NULL_HANDLE;
        }
        if (maskDepthView != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImageView(ctx.device, maskDepthView, null);
            maskDepthView = VK10.VK_NULL_HANDLE;
        }
        if (maskDepthImage != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImage(ctx.device, maskDepthImage, null);
            VK10.vkFreeMemory(ctx.device, maskDepthMemory, null);
            maskDepthImage = maskDepthMemory = VK10.VK_NULL_HANDLE;
        }
        maskWidth = maskHeight = 0;
    }

    private void destroySceneTargets() {
        if (sceneFramebuffer != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyFramebuffer(ctx.device, sceneFramebuffer, null);
            sceneFramebuffer = VK10.VK_NULL_HANDLE;
        }
        if (sceneColorView != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImageView(ctx.device, sceneColorView, null);
            sceneColorView = VK10.VK_NULL_HANDLE;
        }
        if (sceneColorImage != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImage(ctx.device, sceneColorImage, null);
            VK10.vkFreeMemory(ctx.device, sceneColorMemory, null);
            sceneColorImage = sceneColorMemory = VK10.VK_NULL_HANDLE;
        }
        if (sceneDepthView != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImageView(ctx.device, sceneDepthView, null);
            sceneDepthView = VK10.VK_NULL_HANDLE;
        }
        if (sceneDepthImage != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyImage(ctx.device, sceneDepthImage, null);
            VK10.vkFreeMemory(ctx.device, sceneDepthMemory, null);
            sceneDepthImage = sceneDepthMemory = VK10.VK_NULL_HANDLE;
        }
    }

    public synchronized void resize(int w, int h) {
        if (!ctx.isInitialized() || w <= 0 || h <= 0) return;
        flushIfRecording();
        ctx.createSwapchain(w, h);
        ensureSceneTargets(ctx.swapchainWidth, ctx.swapchainHeight);
    }

    public synchronized void setVsync(boolean vsync) {
        if (!ctx.isInitialized() || ctx.vsyncEnabled == vsync) return;
        flushIfRecording();
        ctx.setVsync(vsync);
    }

    // ==================== Command Buffer & Render Pass Management ====================

    public VkCommandBuffer ensureFrameRecording() {
        if (!ctx.isInitialized()) return null;
        if (frameRecording) return activeCmd;
        activeFrameIndex = ctx.currentFrame;
        long fence = ctx.inFlightFences[activeFrameIndex];
        VkContext.check(VK10.vkWaitForFences(ctx.device, fence, true, Long.MAX_VALUE), "waitFrameFence");

        ring.beginFrame(activeFrameIndex, ctx.frameCounter);
        chunkArena.processDeferredFrees(ctx.frameCounter);
        textures.processDeferredFrees(ctx.frameCounter);
        if (uiRenderer != null) uiRenderer.processDeferredFrees(ctx.frameCounter);

        activeCmd = ctx.commandBuffers[activeFrameIndex];
        VkContext.check(VK10.vkResetCommandBuffer(activeCmd, 0), "resetCmd");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBufferBeginInfo bi = VkCommandBufferBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
                    .flags(VK10.VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            VkContext.check(VK10.vkBeginCommandBuffer(activeCmd, bi), "beginCmd");
        }
        frameRecording = true;
        renderPassActive = false;
        lastUboValid = false;
        lastUboOffset = -1;
        resetBoundCache();
        return activeCmd;
    }

    public void beginMainRenderPassIfNeeded() {
        if (!ctx.isInitialized() || shadowPassActive) return;
        ensureFrameRecording();
        if (renderPassActive) return;
        textures.flushPendingTransitions(activeCmd);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long targetFb = (silhouetteMaskMode && maskFramebuffer != VK10.VK_NULL_HANDLE)
                    ? maskFramebuffer
                    : sceneFramebuffer;
            VkRenderPassBeginInfo rbi = VkRenderPassBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO)
                    .renderPass(mainRenderPass)
                    .framebuffer(targetFb);
            rbi.renderArea().offset().set(0, 0);
            rbi.renderArea().extent().set(sceneWidth, sceneHeight);
            VK10.vkCmdBeginRenderPass(activeCmd, rbi, VK10.VK_SUBPASS_CONTENTS_INLINE);
        }
        renderPassActive = true;
        resetBoundCache();
        if (!silhouetteMaskMode && (pendingClearCol || pendingClearDep)) {
            boolean cc = pendingClearCol;
            boolean cd = pendingClearDep;
            pendingClearCol = false;
            pendingClearDep = false;
            issueClearAttachments(cc, cd, pendingClearR, pendingClearG, pendingClearB, pendingClearA, pendingClearDepth, false);
        }
    }

    public void endRenderPassIfActive() {
        flushChunkIndirectBatch();
        flushWorldBatch();
        if (renderPassActive && activeCmd != null) {
            VK10.vkCmdEndRenderPass(activeCmd);
            renderPassActive = false;
            resetBoundCache();
        }
    }

    public void invalidateBoundState() {
        flushChunkIndirectBatch();
        flushWorldBatch();
        resetBoundCache();
    }

    private void resetBoundCache() {
        boundPipeline = VK10.VK_NULL_HANDLE;
        boundDescLayout = VK10.VK_NULL_HANDLE;
        boundDescSet = VK10.VK_NULL_HANDLE;
        boundUboOffset = -1;
        boundVbBuf = VK10.VK_NULL_HANDLE;
        boundVbOff = -1L;
        quadIndexBound = false;
        dynStateValid = false;
    }

    public int activeFrameIndex() {
        return activeFrameIndex;
    }

    public VkCommandBuffer activeCommandBuffer() {
        return activeCmd;
    }

    public boolean isFrameRecording() {
        return frameRecording;
    }

    public void applyWorldPostProcess(cn.sux1ng.client.mod.mods.render.PostProcessMod.Params params) {
        if (params != null && uiRenderer != null && ctx.isInitialized()) {
            uiRenderer.applyWorldPostProcess(params);
        }
    }

    public void applyShaderPackComposite(VkShaderPackManager.FrameUniforms uniforms) {
        if (uniforms != null && uniforms.active && uiRenderer != null && ctx.isInitialized()) {
            uiRenderer.applyShaderPackComposite(uniforms);
        }
    }

    public void applyMotionBlur(float blendFactor, float velX, float velY) {
        if (uiRenderer != null && ctx.isInitialized()) {
            uiRenderer.applyMotionBlur(blendFactor, velX, velY);
        }
    }

    public void resetMotionBlurHistory() {
        if (uiRenderer != null) {
            uiRenderer.resetMotionBlurHistory();
        }
    }

    // ==================== Native Vulkan Real-Time Sun Shadow Map & Dynamic Lights ====================

    public boolean isShadowPassActive() {
        return shadowPassActive;
    }

    /** Enables or disables 3D entity/character shader lighting & shadow receiving on the 48-byte world pipeline. */
    public void setEntityShaderPass(boolean active) {
        if (this.entityShaderPass != active) {
            flushWorldBatch();
            this.entityShaderPass = active;
        }
    }

    /**
     * Captures the inverse of the active 3D camera MODELVIEW matrix (right after {@code orientCamera})
     * so entity/character shaders can reconstruct exact camera-relative world coordinates & normals.
     */
    public void captureWorldCameraViewMatrix() {
        state.copyModelView(matScratch, 0);
        invertAffine4x4(matScratch, cameraInvMatrix);
        VkShaderPackManager.get().getShadowLightSnapshot().setCameraInv(cameraInvMatrix);
    }

    private static void invertAffine4x4(float[] m, float[] out) {
        // Column-major 3x3 upper-left block A and translation column t = (m[12], m[13], m[14])
        float a00 = m[0], a01 = m[4], a02 = m[8];
        float a10 = m[1], a11 = m[5], a12 = m[9];
        float a20 = m[2], a21 = m[6], a22 = m[10];
        float c00 = a11 * a22 - a12 * a21;
        float c01 = a12 * a20 - a10 * a22;
        float c02 = a10 * a21 - a11 * a20;
        float det = a00 * c00 + a01 * c01 + a02 * c02;
        if (Math.abs(det) < 1e-6f) {
            System.arraycopy(IDENTITY_MAT4, 0, out, 0, 16);
            return;
        }
        float invDet = 1.0f / det;
        float r00 = c00 * invDet;
        float r01 = (a02 * a21 - a01 * a22) * invDet;
        float r02 = (a01 * a12 - a02 * a11) * invDet;
        float r10 = c01 * invDet;
        float r11 = (a00 * a22 - a02 * a20) * invDet;
        float r12 = (a02 * a10 - a00 * a12) * invDet;
        float r20 = c02 * invDet;
        float r21 = (a01 * a20 - a00 * a21) * invDet;
        float r22 = (a00 * a11 - a01 * a10) * invDet;
        float tx = m[12], ty = m[13], tz = m[14];
        out[0] = r00; out[1] = r10; out[2] = r20; out[3] = 0f;
        out[4] = r01; out[5] = r11; out[6] = r21; out[7] = 0f;
        out[8] = r02; out[9] = r12; out[10] = r22; out[11] = 0f;
        out[12] = -(r00 * tx + r01 * ty + r02 * tz);
        out[13] = -(r10 * tx + r11 * ty + r12 * tz);
        out[14] = -(r20 * tx + r21 * ty + r22 * tz);
        out[15] = 1f;
    }

    /** Uploads the per-frame ShadowLightUBO (sun ortho matrix, camera-inverse, sky/sun info & up to 4 dynamic lights). */
    public void uploadShadowLightUbo(VkShaderPackManager.ShadowLightSnapshot snap) {
        if (!ctx.isInitialized() || ring == null || snap == null) return;
        ensureFrameRecording();
        long base = ring.shadowUboAddress(activeFrameIndex);
        for (int i = 0; i < 16; i++) {
            MemoryUtil.memPutFloat(base + (i << 2), snap.shadowVP[i]);
        }
        MemoryUtil.memPutFloat(base + 64L, snap.shadowsActive ? 1.0f : 0.0f);
        MemoryUtil.memPutFloat(base + 68L, snap.shadowStrength);
        MemoryUtil.memPutFloat(base + 72L, snap.shadowRadius);
        MemoryUtil.memPutFloat(base + 76L, (float) snap.dynLightCount);
        for (int i = 0; i < 4; i++) {
            long po = base + 80L + (long) i * 16L;
            MemoryUtil.memPutFloat(po, snap.dynLightPos[i * 4]);
            MemoryUtil.memPutFloat(po + 4L, snap.dynLightPos[i * 4 + 1]);
            MemoryUtil.memPutFloat(po + 8L, snap.dynLightPos[i * 4 + 2]);
            MemoryUtil.memPutFloat(po + 12L, snap.dynLightPos[i * 4 + 3]);
            long co = base + 144L + (long) i * 16L;
            MemoryUtil.memPutFloat(co, snap.dynLightCol[i * 4]);
            MemoryUtil.memPutFloat(co + 4L, snap.dynLightCol[i * 4 + 1]);
            MemoryUtil.memPutFloat(co + 8L, snap.dynLightCol[i * 4 + 2]);
            MemoryUtil.memPutFloat(co + 12L, snap.dynLightCol[i * 4 + 3]);
        }
        // Bytes 208..271: uCameraInv (mat4)
        for (int i = 0; i < 16; i++) {
            MemoryUtil.memPutFloat(base + 208L + (i << 2), snap.cameraInv[i]);
        }
        // Bytes 272..287: uSunWorld (sunDir.xyz, sunElevation)
        MemoryUtil.memPutFloat(base + 272L, snap.sunDirX);
        MemoryUtil.memPutFloat(base + 276L, snap.sunDirY);
        MemoryUtil.memPutFloat(base + 280L, snap.sunDirZ);
        MemoryUtil.memPutFloat(base + 284L, snap.sunElevation);
        // Bytes 288..303: uShaderExtra (shaderActive, shadowContrast, sunIntensity, pbrDetailActive)
        MemoryUtil.memPutFloat(base + 288L, snap.shaderActive ? 1.0f : 0.0f);
        MemoryUtil.memPutFloat(base + 292L, snap.shadowContrast);
        MemoryUtil.memPutFloat(base + 296L, snap.sunIntensity);
        MemoryUtil.memPutFloat(base + 300L, snap.pbrDetailActive ? 1.0f : 0.0f);
        // Bytes 304..319: uSkyAmbient (skyR, skyG, skyB, rainStrength)
        MemoryUtil.memPutFloat(base + 304L, snap.skyR);
        MemoryUtil.memPutFloat(base + 308L, snap.skyG);
        MemoryUtil.memPutFloat(base + 312L, snap.skyB);
        MemoryUtil.memPutFloat(base + 316L, snap.rainStrength);
    }

    public boolean beginShadowPass(VkShaderPackManager.ShadowLightSnapshot snap) {
        if (!ctx.isInitialized() || shadowFramebuffer == VK10.VK_NULL_HANDLE || snap == null) return false;
        ensureFrameRecording();
        endRenderPassIfActive();
        // Cutout and entity shadows may sample newly uploaded textures before the main pass.
        textures.flushPendingTransitions(activeCmd);
        savedShadowActiveUnit = state.activeTextureUnit;
        savedShadowTex0 = state.boundTexture[0];
        savedShadowTex1 = state.boundTexture[1];
        uploadShadowLightUbo(snap);

        VkContext.cmdTransitionImage(activeCmd, shadowDepthImage, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkClearValue.Buffer clearVal = VkClearValue.calloc(1, stack);
            clearVal.get(0).depthStencil().set(1.0f, 0);
            VkRenderPassBeginInfo rbi = VkRenderPassBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO)
                    .renderPass(shadowRenderPass)
                    .framebuffer(shadowFramebuffer)
                    .pClearValues(clearVal);
            rbi.renderArea().offset().set(0, 0);
            rbi.renderArea().extent().set(SHADOW_MAP_SIZE, SHADOW_MAP_SIZE);
            VK10.vkCmdBeginRenderPass(activeCmd, rbi, VK10.VK_SUBPASS_CONTENTS_INLINE);

            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(0f).width(SHADOW_MAP_SIZE).height(SHADOW_MAP_SIZE).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(activeCmd, 0, vp);
            VkRect2D.Buffer sc = VkRect2D.calloc(1, stack);
            sc.offset().set(0, 0);
            sc.extent().set(SHADOW_MAP_SIZE, SHADOW_MAP_SIZE);
            VK10.vkCmdSetScissor(activeCmd, 0, sc);
            VK10.vkCmdSetDepthBias(activeCmd, 1.35f, 0.0f, 1.85f);
        }

        VK10.vkCmdBindPipeline(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipelines.shadowPipeline);
        tmpDescBuf.put(0, pipelines.shadowPassSet(activeFrameIndex));
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.shadowPipelineLayout, 0, tmpDescBuf, null);
        VK10.vkCmdBindIndexBuffer(activeCmd, ring.quadIndexBuffer, 0, VK10.VK_INDEX_TYPE_UINT32);

        shadowPassActive = true;
        shadowCutoutActive = false;
        entityShadowSubpassActive = false;
        chunkBatchCount = 0;
        chunkBatchSlabBuf = VK10.VK_NULL_HANDLE;
        boundVbBuf = VK10.VK_NULL_HANDLE;
        boundVbOff = -1L;
        return true;
    }

    /** Switches active shadow pass to alpha-tested foliage/cutout chunks so leaves cast dappled sunlight! */
    public void beginShadowCutoutChunks() {
        if (!shadowPassActive) return;
        flushShadowChunkBatch();
        shadowCutoutActive = true;
        entityShadowSubpassActive = false;
        int tex0 = state.boundTexture[0];
        int uboOff = uploadCurrentWorldUbo(true, false, true, false);
        long descSet0 = textures.getDescriptorSet(tex0, 0, ring.uboBuffer(activeFrameIndex), VkPipelineCache.WORLD_UBO_SIZE);

        VK10.vkCmdBindPipeline(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipelines.shadowCutoutPipeline);
        tmpDescBuf.put(0, descSet0);
        tmpDynOff.put(0, uboOff);
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.shadowCutoutPipelineLayout, 0, tmpDescBuf, tmpDynOff);
        tmpDescBuf.put(0, pipelines.shadowPassSet(activeFrameIndex));
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.shadowCutoutPipelineLayout, 1, tmpDescBuf, null);
        VK10.vkCmdBindIndexBuffer(activeCmd, ring.quadIndexBuffer, 0, VK10.VK_INDEX_TYPE_UINT32);
        boundVbBuf = VK10.VK_NULL_HANDLE;
        boundVbOff = -1L;
    }

    /** Switches active shadow pass to animated 48-byte character (YSM/MMD/Vanilla) & entity shadow casters! */
    public void beginEntityShadowSubpass() {
        if (!shadowPassActive) return;
        flushShadowChunkBatch();
        shadowCutoutActive = false;
        entityShadowSubpassActive = true;
        VK10.vkCmdBindPipeline(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipelines.entityShadowTriPipeline);
        tmpDescBuf.put(0, pipelines.shadowPassSet(activeFrameIndex));
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.entityShadowPipelineLayout, 1, tmpDescBuf, null);
        VK10.vkCmdBindIndexBuffer(activeCmd, ring.quadIndexBuffer, 0, VK10.VK_INDEX_TYPE_UINT32);
        boundVbBuf = VK10.VK_NULL_HANDLE;
        boundVbOff = -1L;
    }

    private void submitEntityShadowDraw(long vb, long vbOffset, int glMode, int vertexCount, boolean useTex0) {
        if (!shadowPassActive || vertexCount < 3) return;
        if (glMode != 7 && glMode != 4) return; // Quads & Triangles only (skip debug lines/points)
        if (!entityShadowSubpassActive) {
            beginEntityShadowSubpass();
        }
        int uboOff = uploadCurrentWorldUbo(useTex0, false, true, false);
        int tex0 = useTex0 ? state.boundTexture[0] : 0;
        long descSet0 = textures.getDescriptorSet(tex0, 0, ring.uboBuffer(activeFrameIndex), VkPipelineCache.WORLD_UBO_SIZE);

        tmpDescBuf.put(0, descSet0);
        tmpDynOff.put(0, uboOff);
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.entityShadowPipelineLayout, 0, tmpDescBuf, tmpDynOff);
        tmpVbBuf.put(0, vb);
        tmpVbOff.put(0, vbOffset);
        VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
        if (glMode == 7) {
            int quads = Math.min(VkStagingRing.MAX_QUADS, vertexCount / 4);
            if (quads > 0) {
                VK10.vkCmdDrawIndexed(activeCmd, quads * 6, 1, 0, 0, 0);
            }
        } else {
            VK10.vkCmdDraw(activeCmd, vertexCount, 1, 0, 0);
        }
    }

    public void drawShadowChunkAllocation(VkChunkArena.Allocation alloc, float offsetX, float offsetY, float offsetZ) {
        if (!shadowPassActive || alloc == null || alloc.vertexCount < 4) return;
        int quads = Math.min(VkStagingRing.MAX_QUADS, alloc.vertexCount / 4);
        if (quads <= 0) return;
        int baseVertex = (int) (alloc.offset / 28L);

        if (ctx.supportsMultiDrawIndirect) {
            if (chunkBatchCount > 0 && (chunkBatchSlabBuf != alloc.buffer || chunkBatchCount >= MAX_INDIRECT_CHUNKS)) {
                flushShadowChunkBatch();
            }
            chunkBatchSlabBuf = alloc.buffer;
            long ind = chunkIndAddr + (long) chunkBatchCount * 20L;
            MemoryUtil.memPutInt(ind, quads * 6);
            MemoryUtil.memPutInt(ind + 12L, baseVertex);
            long off = chunkOffAddr + (long) chunkBatchCount * 16L;
            MemoryUtil.memPutFloat(off, offsetX);
            MemoryUtil.memPutFloat(off + 4L, offsetY);
            MemoryUtil.memPutFloat(off + 8L, offsetZ);
            MemoryUtil.memPutFloat(off + 12L, 0f);
            chunkBatchCount++;
            return;
        }

        if (boundVbBuf != alloc.buffer || boundVbOff != 0L) {
            tmpVbBuf.put(0, alloc.buffer);
            tmpVbOff.put(0, 0L);
            VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
            boundVbBuf = alloc.buffer;
            boundVbOff = 0L;
        }
        long activeShadowLayout = shadowCutoutActive ? pipelines.shadowCutoutPipelineLayout : pipelines.shadowPipelineLayout;
        pushScratch[0] = offsetX;
        pushScratch[1] = offsetY;
        pushScratch[2] = offsetZ;
        pushScratch[3] = 0f;
        VK10.vkCmdPushConstants(activeCmd, activeShadowLayout, VK10.VK_SHADER_STAGE_VERTEX_BIT, 0, pushScratch);
        VK10.vkCmdDrawIndexed(activeCmd, quads * 6, 1, 0, baseVertex, 0);
    }

    private void flushShadowChunkBatch() {
        if (!shadowPassActive || chunkBatchCount <= 0) return;
        int count = chunkBatchCount;
        long slabBuf = chunkBatchSlabBuf;
        chunkBatchCount = 0;
        chunkBatchSlabBuf = VK10.VK_NULL_HANDLE;
        long activeShadowLayout = shadowCutoutActive ? pipelines.shadowCutoutPipelineLayout : pipelines.shadowPipelineLayout;

        VkStagingRing.Slice ssboSlice = ring.allocChunkSsbo(activeFrameIndex, count * 16);
        if (boundVbBuf != slabBuf || boundVbOff != 0L) {
            tmpVbBuf.put(0, slabBuf);
            tmpVbOff.put(0, 0L);
            VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
            boundVbBuf = slabBuf;
            boundVbOff = 0L;
        }
        if (ssboSlice == null) {
            for (int i = 0; i < count; i++) {
                long ind = chunkIndAddr + (long) i * 20L;
                long off = chunkOffAddr + (long) i * 16L;
                pushScratch[0] = MemoryUtil.memGetFloat(off);
                pushScratch[1] = MemoryUtil.memGetFloat(off + 4L);
                pushScratch[2] = MemoryUtil.memGetFloat(off + 8L);
                pushScratch[3] = 0f;
                VK10.vkCmdPushConstants(activeCmd, activeShadowLayout, VK10.VK_SHADER_STAGE_VERTEX_BIT, 0, pushScratch);
                VK10.vkCmdDrawIndexed(activeCmd, MemoryUtil.memGetInt(ind), 1, 0, MemoryUtil.memGetInt(ind + 12L), 0);
            }
            return;
        }

        int baseSsboIdx = (int) (ssboSlice.offset >> 4);
        MemoryUtil.memCopy(chunkOffAddr, ssboSlice.address, (long) count * 16L);
        VkStagingRing.Slice indSlice = ring.allocIndirect(activeFrameIndex, count * 20);
        long dst = indSlice.address;
        for (int i = 0; i < count; i++) {
            long src = chunkIndAddr + (long) i * 20L;
            long d = dst + (long) i * 20L;
            MemoryUtil.memPutInt(d, MemoryUtil.memGetInt(src));
            MemoryUtil.memPutInt(d + 4L, 1);
            MemoryUtil.memPutInt(d + 8L, 0);
            MemoryUtil.memPutInt(d + 12L, MemoryUtil.memGetInt(src + 12L));
            MemoryUtil.memPutInt(d + 16L, baseSsboIdx + i);
        }
        pushScratch[0] = 0f; pushScratch[1] = 0f; pushScratch[2] = 0f; pushScratch[3] = 1f;
        VK10.vkCmdPushConstants(activeCmd, activeShadowLayout, VK10.VK_SHADER_STAGE_VERTEX_BIT, 0, pushScratch);
        VK10.vkCmdDrawIndexedIndirect(activeCmd, indSlice.buffer, indSlice.offset, count, 20);
    }

    public void endShadowPass() {
        if (!shadowPassActive) return;
        flushShadowChunkBatch();
        VK10.vkCmdEndRenderPass(activeCmd);
        shadowPassActive = false;
        shadowCutoutActive = false;
        entityShadowSubpassActive = false;
        resetBoundCache();
        flushDeferredShadowTexUploads();
        // Restore texture bindings through GlStateManager so both its Java cache and VkRenderState stay synchronized
        net.minecraft.client.renderer.GlStateManager.setActiveTexture(0x84C1);
        net.minecraft.client.renderer.GlStateManager.bindTexture(savedShadowTex1);
        net.minecraft.client.renderer.GlStateManager.setActiveTexture(0x84C0);
        net.minecraft.client.renderer.GlStateManager.bindTexture(savedShadowTex0);
        net.minecraft.client.renderer.GlStateManager.setActiveTexture(0x84C0 + savedShadowActiveUnit);
    }

    // ==================== Native Vulkan Silhouette Mask & Outline Glow ====================

    public boolean isSilhouetteMaskActive() {
        return silhouetteMaskMode;
    }

    public boolean beginSilhouetteMask(float r, float g, float b, boolean clearMask) {
        if (!ctx.isInitialized() || uiRenderer == null || sceneWidth <= 1 || sceneHeight <= 1) return false;
        ensureMaskTargets(sceneWidth, sceneHeight);
        if (maskFramebuffer == VK10.VK_NULL_HANDLE) return false;
        endRenderPassIfActive();
        silhouetteMaskMode = true;
        maskColorR = r;
        maskColorG = g;
        maskColorB = b;
        beginMainRenderPassIfNeeded();
        if (clearMask) {
            issueClearAttachments(true, true, 0f, 0f, 0f, 0f, 1.0f, false);
        }
        return true;
    }

    public void setSilhouetteMaskColor(float r, float g, float b) {
        if (silhouetteMaskMode && (r != maskColorR || g != maskColorG || b != maskColorB)) {
            flushWorldBatch();
        }
        maskColorR = r;
        maskColorG = g;
        maskColorB = b;
    }

    public void endSilhouetteMask() {
        if (!silhouetteMaskMode) return;
        endRenderPassIfActive();
        silhouetteMaskMode = false;
    }

    public void compositeSilhouetteGlow(
            float outlineWidthPx, float glowRadius, float glowIntensity, float fillAlpha,
            boolean auroraFlow, float secR, float secG, float secB, float timeSec) {
        if (!ctx.isInitialized() || uiRenderer == null || maskColorImage == VK10.VK_NULL_HANDLE) return;
        if (silhouetteMaskMode) {
            endSilhouetteMask();
        }
        uiRenderer.compositeSilhouetteGlow(
                maskColorImage, outlineWidthPx, glowRadius, glowIntensity, fillAlpha,
                auroraFlow, secR, secG, secB, timeSec);
    }

    // ==================== Clear ====================

    public void clear(int mask) {
        if (!ctx.isInitialized() || shadowPassActive) return;
        flushChunkIndirectBatch();
        flushWorldBatch();
        boolean clearCol = (mask & 0x4000) != 0; // GL_COLOR_BUFFER_BIT
        boolean clearDep = (mask & 0x0100) != 0; // GL_DEPTH_BUFFER_BIT
        if (!clearCol && !clearDep) return;

        if (clearCol) blurBackdropDirty = true;
        if (!renderPassActive && !state.scissorEnabled) {
            if (clearCol) {
                pendingClearCol = true;
                pendingClearR = state.clearR;
                pendingClearG = state.clearG;
                pendingClearB = state.clearB;
                pendingClearA = state.clearA;
            }
            if (clearDep) {
                pendingClearDep = true;
                pendingClearDepth = state.clearDepth;
            }
            return;
        }
        beginMainRenderPassIfNeeded();
        issueClearAttachments(clearCol, clearDep, state.clearR, state.clearG, state.clearB, state.clearA, state.clearDepth, state.scissorEnabled);
    }

    private void issueClearAttachments(
            boolean clearCol, boolean clearDep,
            float r, float g, float b, float a, float depth, boolean useScissor) {
        if (!renderPassActive || activeCmd == null) return;
        int count = (clearCol ? 1 : 0) + (clearDep ? 1 : 0);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkClearAttachment.Buffer atts = VkClearAttachment.calloc(count, stack);
            int idx = 0;
            if (clearCol) {
                VkClearAttachment ca = atts.get(idx++);
                ca.aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).colorAttachment(0);
                ca.clearValue().color().float32(0, r).float32(1, g).float32(2, b).float32(3, a);
            }
            if (clearDep) {
                VkClearAttachment da = atts.get(idx);
                da.aspectMask(VK10.VK_IMAGE_ASPECT_DEPTH_BIT);
                da.clearValue().depthStencil().set(depth, 0);
            }

            int rx = 0, ry = 0, rw = sceneWidth, rh = sceneHeight;
            if (useScissor) {
                rx = clamp(state.scX, 0, sceneWidth);
                int topY = sceneHeight - (state.scY + state.scH);
                ry = clamp(topY, 0, sceneHeight);
                rw = clamp(state.scX + state.scW, 0, sceneWidth) - rx;
                rh = clamp(topY + state.scH, 0, sceneHeight) - ry;
                if (rw <= 0 || rh <= 0) return;
            }
            VkClearRect.Buffer rect = VkClearRect.calloc(1, stack)
                    .baseArrayLayer(0)
                    .layerCount(1);
            rect.rect().offset().set(rx, ry);
            rect.rect().extent().set(rw, rh);
            VK10.vkCmdClearAttachments(activeCmd, atts, rect);
        }
    }

    // ==================== Dynamic Pipeline State Helpers ====================

    private void applyDynamicState(VkCommandBuffer cmd) {
        float lw = ctx.supportsWideLines ? Math.max(1f, Math.min(ctx.maxLineWidth, state.lineWidth)) : 1f;
        applyDynamicStateParams(cmd, state.vpX, state.vpY, Math.max(1, state.vpW), Math.max(1, state.vpH),
                state.scissorEnabled, state.scX, state.scY, state.scW, state.scH,
                lw, state.polygonOffsetEnabled, state.polygonOffsetFactor, state.polygonOffsetUnits);
    }

    private void applyDynamicStateParams(
            VkCommandBuffer cmd, int vx, int vy, int vw, int vh,
            boolean scEn, int scX, int scY, int scW, int scH,
            float lw, boolean polyEn, float polyF, float polyU) {
        if (dynStateValid
                && dynVpX == vx && dynVpY == vy && dynVpW == vw && dynVpH == vh
                && dynScEn == scEn
                && (!scEn || (dynScX == scX && dynScY == scY && dynScW == scW && dynScH == scH))
                && dynLineWidth == lw
                && dynPolyEn == polyEn
                && (!polyEn || (dynPolyF == polyF && dynPolyU == polyU))) {
            return;
        }
        dynStateValid = true;
        dynVpX = vx; dynVpY = vy; dynVpW = vw; dynVpH = vh;
        dynScEn = scEn;
        dynScX = scX; dynScY = scY; dynScW = scW; dynScH = scH;
        dynLineWidth = lw;
        dynPolyEn = polyEn;
        dynPolyF = polyF; dynPolyU = polyU;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            // Vulkan 1.1 negative viewport height preserves OpenGL Y-up NDC and CCW winding order 1:1!
            float vkY = sceneHeight - vy;
            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(vx)
                    .y(vkY)
                    .width(vw)
                    .height(-vh)
                    .minDepth(0.0f)
                    .maxDepth(1.0f);
            VK10.vkCmdSetViewport(cmd, 0, vp);

            int sx = 0, sy = 0, sw = sceneWidth, sh = sceneHeight;
            if (scEn) {
                sx = clamp(scX, 0, sceneWidth);
                int topY = sceneHeight - (scY + scH);
                sy = clamp(topY, 0, sceneHeight);
                sw = Math.max(0, clamp(scX + scW, 0, sceneWidth) - sx);
                sh = Math.max(0, clamp(topY + scH, 0, sceneHeight) - sy);
            }
            VkRect2D.Buffer sc = VkRect2D.calloc(1, stack);
            sc.offset().set(sx, sy);
            sc.extent().set(sw, sh);
            VK10.vkCmdSetScissor(cmd, 0, sc);

            VK10.vkCmdSetLineWidth(cmd, lw);
            if (polyEn) {
                VK10.vkCmdSetDepthBias(cmd, polyU, 0f, polyF);
            } else {
                VK10.vkCmdSetDepthBias(cmd, 0f, 0f, 0f);
            }
        }
    }

    private void fillWorldUbo(float[] dst, boolean identityMv, boolean useTex0, boolean useTex1, boolean hasVertexColor, boolean useLighting) {
        if (identityMv) {
            System.arraycopy(IDENTITY_MAT4, 0, dst, 0, 16);
        } else {
            state.copyModelView(dst, 0);
        }
        state.copyProjection(dst, 16);
        state.copyTex0Matrix(dst, 32);

        if (hasVertexColor) {
            dst[48] = 1f; dst[49] = 1f; dst[50] = 1f; dst[51] = 1f;
        } else {
            dst[48] = state.colorR; dst[49] = state.colorG;
            dst[50] = state.colorB; dst[51] = state.colorA;
        }

        dst[52] = state.fogR; dst[53] = state.fogG; dst[54] = state.fogB; dst[55] = state.fogA;

        float fogModeCode = 0f;
        if (state.fogEnabled) {
            if (state.fogMode == VkRenderState.GL_LINEAR) fogModeCode = 1f;
            else if (state.fogMode == VkRenderState.GL_EXP) fogModeCode = 2f;
            else fogModeCode = 3f;
        }
        dst[56] = state.fogStart;
        dst[57] = state.fogEnd;
        dst[58] = state.fogDensity;
        dst[59] = fogModeCode;

        float alphaCode = 0f;
        if (state.alphaTestEnabled) {
            if (state.alphaFunc == VkRenderState.GL_GREATER) alphaCode = 1f;
            else if (state.alphaFunc == VkRenderState.GL_GEQUAL) alphaCode = 2f;
            else if (state.alphaFunc == VkRenderState.GL_LESS) alphaCode = 3f;
            else if (state.alphaFunc == VkRenderState.GL_NOTEQUAL) alphaCode = 1f;
        }
        dst[60] = alphaCode;
        dst[61] = state.alphaRef;
        dst[62] = useTex0 ? 1f : 0f;
        dst[63] = useTex1 ? 1f : 0f;

        dst[64] = state.light0DirEye[0]; dst[65] = state.light0DirEye[1];
        dst[66] = state.light0DirEye[2]; dst[67] = 0f;
        dst[68] = state.light1DirEye[0]; dst[69] = state.light1DirEye[1];
        dst[70] = state.light1DirEye[2]; dst[71] = (entityShaderPass && !silhouetteMaskMode && state.isPerspectiveProjection()) ? 1f : 0f;
        dst[72] = state.lightAmbient;
        dst[73] = state.lightEnabled[0] ? state.light0Diffuse : 0f;
        dst[74] = state.lightEnabled[1] ? state.light1Diffuse : 0f;
        dst[75] = (useLighting && state.lightingEnabled) ? 1f : 0f;

        if (silhouetteMaskMode) {
            dst[76] = maskColorR;
            dst[77] = maskColorG;
            dst[78] = maskColorB;
            dst[79] = 2.0f;
        } else if (state.texEnvCombine && state.texEnvA > 0.001f) {
            dst[76] = state.texEnvR;
            dst[77] = state.texEnvG;
            dst[78] = state.texEnvB;
            dst[79] = state.texEnvA;
        } else {
            dst[76] = 0f; dst[77] = 0f; dst[78] = 0f; dst[79] = 0f;
        }
    }

    private int uploadWorldUboArray(float[] src) {
        if (lastUboValid && floatsEqual(src, lastUboFloats, 80)) {
            return lastUboOffset;
        }
        VkStagingRing.Slice slice = ring.allocUbo(activeFrameIndex, VkPipelineCache.WORLD_UBO_SIZE);
        for (int i = 0; i < 80; i++) {
            MemoryUtil.memPutFloat(slice.address + (i << 2), src[i]);
            lastUboFloats[i] = src[i];
        }
        lastUboOffset = (int) slice.offset;
        lastUboValid = true;
        return lastUboOffset;
    }

    private static boolean floatsEqual(float[] a, float[] b, int len) {
        for (int i = 0; i < len; i++) {
            if (Float.floatToRawIntBits(a[i]) != Float.floatToRawIntBits(b[i])) return false;
        }
        return true;
    }

    private int uploadCurrentWorldUbo(boolean useTex0, boolean useTex1, boolean hasVertexColor, boolean useLighting) {
        fillWorldUbo(uboScratch, false, useTex0, useTex1, hasVertexColor, useLighting);
        return uploadWorldUboArray(uboScratch);
    }

    private int uploadChunkLayerUbo(int layerOrd) {
        fillWorldUbo(uboScratch, false, true, true, true, false);
        VkShaderPackManager.FrameUniforms sh = VkShaderPackManager.get().getFrameUniforms();
        if (sh != null && sh.active && !silhouetteMaskMode) {
            VkShaderPackManager.ShaderProfile p = sh.profile;
            uboScratch[64] = sh.sunDirX;
            uboScratch[65] = sh.sunDirY;
            uboScratch[66] = sh.sunDirZ;
            uboScratch[67] = sh.sunElevation;
            uboScratch[68] = sh.timeSec;
            uboScratch[69] = sh.rainStrength;
            uboScratch[70] = (float) layerOrd;
            uboScratch[71] = p.waterReflect;
            uboScratch[72] = 1.0f;
            uboScratch[73] = p.sunIntensity;
            uboScratch[74] = p.emissiveGlow;
            uboScratch[75] = p.wavingFoliage;
            uboScratch[76] = p.ambientWarmth;
            uboScratch[77] = p.skyBounce;
            uboScratch[78] = p.rainWetness;
            uboScratch[79] = p.shadowContrast;
        } else {
            uboScratch[72] = 0.0f;
        }
        return uploadWorldUboArray(uboScratch);
    }

    // ==================== Terrain Chunk Batched Fast-Path ====================

    public void beginChunkLayerBatch() {
        beginChunkLayerBatch(0);
    }

    public void beginChunkLayerBatch(int layerOrd) {
        if (!ctx.isInitialized()) return;
        flushChunkIndirectBatch();
        flushWorldBatch();
        beginMainRenderPassIfNeeded();
        int uboOff = uploadChunkLayerUbo(layerOrd);
        long pipe = pipelines.getOrCreate(mainRenderPass, VkPipelineCache.FMT_CHUNK, VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST, state);
        int tex0 = state.boundTexture[0];
        int tex1 = state.boundTexture[1];
        long descSet = textures.getDescriptorSet(tex0, tex1, ring.uboBuffer(activeFrameIndex), VkPipelineCache.WORLD_UBO_SIZE);

        applyDynamicState(activeCmd);
        if (pipe != boundPipeline) {
            VK10.vkCmdBindPipeline(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
            boundPipeline = pipe;
        }
        tmpDescBuf.put(0, descSet);
        tmpDynOff.put(0, uboOff);
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.chunkPipelineLayout, 0, tmpDescBuf, tmpDynOff);
        tmpDescBuf.put(0, pipelines.chunkSsboSet(activeFrameIndex));
        VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                pipelines.chunkPipelineLayout, 1, tmpDescBuf, null);
        boundDescLayout = pipelines.chunkPipelineLayout;
        boundDescSet = descSet;
        boundUboOffset = uboOff;
        if (!quadIndexBound) {
            VK10.vkCmdBindIndexBuffer(activeCmd, ring.quadIndexBuffer, 0, VK10.VK_INDEX_TYPE_UINT32);
            quadIndexBound = true;
        }
    }

    public void endChunkLayerBatch() {
        flushChunkIndirectBatch();
    }

    public void flushChunkIndirectBatch() {
        if (chunkBatchCount <= 0) return;
        int count = chunkBatchCount;
        long slabBuf = chunkBatchSlabBuf;
        chunkBatchCount = 0;
        chunkBatchSlabBuf = VK10.VK_NULL_HANDLE;
        if (!ctx.isInitialized() || !renderPassActive || activeCmd == null) return;

        VkStagingRing.Slice ssboSlice = ring.allocChunkSsbo(activeFrameIndex, count * 16);
        if (ssboSlice == null) {
            // SSBO ring saturated for frame: fall back safely to per-chunk push-constant draw
            if (boundVbBuf != slabBuf || boundVbOff != 0L) {
                tmpVbBuf.put(0, slabBuf);
                tmpVbOff.put(0, 0L);
                VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
                boundVbBuf = slabBuf;
                boundVbOff = 0L;
            }
            for (int i = 0; i < count; i++) {
                long ind = chunkIndAddr + (long) i * 20L;
                long off = chunkOffAddr + (long) i * 16L;
                int indexCount = MemoryUtil.memGetInt(ind);
                int baseVertex = MemoryUtil.memGetInt(ind + 12L);
                pushScratch[0] = MemoryUtil.memGetFloat(off);
                pushScratch[1] = MemoryUtil.memGetFloat(off + 4L);
                pushScratch[2] = MemoryUtil.memGetFloat(off + 8L);
                pushScratch[3] = 0f;
                VK10.vkCmdPushConstants(activeCmd, pipelines.chunkPipelineLayout, VK10.VK_SHADER_STAGE_VERTEX_BIT, 0, pushScratch);
                VK10.vkCmdDrawIndexed(activeCmd, indexCount, 1, 0, baseVertex, 0);
                curFrameDraws++;
            }
            curFrameChunkDraws += count;
            return;
        }

        int baseSsboIdx = (int) (ssboSlice.offset >> 4);
        MemoryUtil.memCopy(chunkOffAddr, ssboSlice.address, (long) count * 16L);

        VkStagingRing.Slice indSlice = ring.allocIndirect(activeFrameIndex, count * 20);
        long dst = indSlice.address;
        for (int i = 0; i < count; i++) {
            long src = chunkIndAddr + (long) i * 20L;
            long d = dst + (long) i * 20L;
            MemoryUtil.memPutInt(d, MemoryUtil.memGetInt(src));             // indexCount
            MemoryUtil.memPutInt(d + 4L, 1);                               // instanceCount
            MemoryUtil.memPutInt(d + 8L, 0);                               // firstIndex
            MemoryUtil.memPutInt(d + 12L, MemoryUtil.memGetInt(src + 12L));// vertexOffset (baseVertex)
            MemoryUtil.memPutInt(d + 16L, baseSsboIdx + i);                // firstInstance -> gl_InstanceIndex
        }

        if (boundVbBuf != slabBuf || boundVbOff != 0L) {
            tmpVbBuf.put(0, slabBuf);
            tmpVbOff.put(0, 0L);
            VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
            boundVbBuf = slabBuf;
            boundVbOff = 0L;
        }
        pushScratch[0] = 0f;
        pushScratch[1] = 0f;
        pushScratch[2] = 0f;
        pushScratch[3] = 1f; // w > 0.5 selects SSBO[gl_InstanceIndex] in MC_CHUNK_VERT
        VK10.vkCmdPushConstants(activeCmd, pipelines.chunkPipelineLayout, VK10.VK_SHADER_STAGE_VERTEX_BIT, 0, pushScratch);
        VK10.vkCmdDrawIndexedIndirect(activeCmd, indSlice.buffer, indSlice.offset, count, 20);
        curFrameChunkDraws += count;
        curFrameDraws++;
    }

    public void drawChunkAllocation(VkChunkArena.Allocation alloc, float offsetX, float offsetY, float offsetZ) {
        if (alloc == null || alloc.vertexCount < 4) return;
        int quads = Math.min(VkStagingRing.MAX_QUADS, alloc.vertexCount / 4);
        if (quads <= 0) return;

        if (state.isPerspectiveProjection()) {
            blurBackdropDirty = true;
        }
        int baseVertex = (int) (alloc.offset / 28L);

        if (ctx.supportsMultiDrawIndirect) {
            if (chunkBatchCount > 0 && (chunkBatchSlabBuf != alloc.buffer || chunkBatchCount >= MAX_INDIRECT_CHUNKS)) {
                flushChunkIndirectBatch();
            }
            chunkBatchSlabBuf = alloc.buffer;
            long ind = chunkIndAddr + (long) chunkBatchCount * 20L;
            MemoryUtil.memPutInt(ind, quads * 6);
            MemoryUtil.memPutInt(ind + 12L, baseVertex);
            long off = chunkOffAddr + (long) chunkBatchCount * 16L;
            MemoryUtil.memPutFloat(off, offsetX);
            MemoryUtil.memPutFloat(off + 4L, offsetY);
            MemoryUtil.memPutFloat(off + 8L, offsetZ);
            MemoryUtil.memPutFloat(off + 12L, 0f);
            chunkBatchCount++;
            return;
        }

        // Direct single-chunk fallback when GPU does not expose multiDrawIndirect
        if (boundVbBuf != alloc.buffer || boundVbOff != 0L) {
            tmpVbBuf.put(0, alloc.buffer);
            tmpVbOff.put(0, 0L);
            VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
            boundVbBuf = alloc.buffer;
            boundVbOff = 0L;
        }
        pushScratch[0] = offsetX;
        pushScratch[1] = offsetY;
        pushScratch[2] = offsetZ;
        pushScratch[3] = 0f;
        VK10.vkCmdPushConstants(activeCmd, pipelines.chunkPipelineLayout, VK10.VK_SHADER_STAGE_VERTEX_BIT, 0, pushScratch);
        VK10.vkCmdDrawIndexed(activeCmd, quads * 6, 1, 0, baseVertex, 0);
        curFrameChunkDraws++;
        curFrameDraws++;
    }

    public void drawStandaloneVertexBuffer(VkChunkArena.Allocation alloc, int glMode, VertexFormat fmt) {
        if (!ctx.isInitialized() || alloc == null || alloc.vertexCount <= 0) return;
        // Handles skyVBO / sky2VBO / starVBO (DefaultVertexFormats.POSITION, 12B stride)
        // or chunk VBOs drawn outside VboRenderList.
        if (fmt != null && fmt.getNextOffset() == 28 && glMode == 7) {
            beginChunkLayerBatch();
            drawChunkAllocation(alloc, 0f, 0f, 0f);
            endChunkLayerBatch();
            return;
        }
    }

    // ==================== Universal WorldRenderer Draw Path ====================

    private FormatLayout resolveFormatLayout(VertexFormat fmt) {
        FormatLayout layout = formatCache.get(fmt);
        if (layout != null) return layout;
        layout = new FormatLayout();
        java.util.List<VertexFormatElement> elems = fmt.getElements();
        for (int i = 0; i < elems.size(); i++) {
            VertexFormatElement e = elems.get(i);
            int off = fmt.func_181720_d(i);
            switch (e.getUsage()) {
                case POSITION: layout.posOff = off; layout.posType = e.getType(); break;
                case COLOR: layout.colOff = off; layout.colType = e.getType(); layout.colCount = e.getElementCount(); break;
                case UV:
                    if (e.getIndex() == 0) { layout.uv0Off = off; layout.uv0Type = e.getType(); }
                    else if (e.getIndex() == 1) { layout.uv1Off = off; layout.uv1Type = e.getType(); }
                    break;
                case NORMAL: layout.normOff = off; layout.normType = e.getType(); break;
                default: break;
            }
        }
        formatCache.put(fmt, layout);
        return layout;
    }

    public void drawWorldRenderer(WorldRenderer wr) {
        if (!ctx.isInitialized() || wr == null || wr.getVertexCount() <= 0) return;
        int count = wr.getVertexCount();
        int glMode = wr.getDrawMode();
        VertexFormat fmt = wr.getVertexFormat();
        int stride = fmt.getNextOffset();
        ByteBuffer src = wr.getByteBuffer();
        long srcBase = MemoryUtil.memAddress(src);

        FormatLayout fl = resolveFormatLayout(fmt);
        if (fl.posOff < 0) return;

        int packedColorDefault = packColor(state.colorR, state.colorG, state.colorB, state.colorA);
        float defLmU = (state.lightmapU + 8f) / 256f;
        float defLmV = (state.lightmapV + 8f) / 256f;

        boolean lineLoop = (glMode == 2); // GL_LINE_LOOP
        int outVerts = lineLoop ? count + 1 : count;

        if (recordingListId > 0) {
            ByteBuffer direct = ByteBuffer.allocateDirect(outVerts * 48).order(java.nio.ByteOrder.nativeOrder());
            packVertices(srcBase, stride, count, fl.posOff, fl.posType, fl.colOff, fl.colType, fl.colCount,
                    fl.uv0Off, fl.uv0Type, fl.uv1Off, fl.uv1Type, fl.normOff, fl.normType,
                    packedColorDefault, defLmU, defLmV, lineLoop, MemoryUtil.memAddress(direct));
            RecordedList list = displayLists.get(recordingListId);
            if (list != null) {
                list.meshes.add(new RecordedMesh(lineLoop ? 3 : glMode, outVerts, direct));
            }
            return;
        }

        int finalMode = lineLoop ? 3 : glMode;
        boolean useTex0 = state.tex2dEnabled[0] && fl.uv0Off >= 0;
        boolean useTex1 = state.tex2dEnabled[1];
        // Route 3D character/entity/mob draws straight into the 2048x2048 Vulkan shadow map when shadow pass is active!
        if (shadowPassActive) {
            if (finalMode == 7 || finalMode == 4) {
                VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, outVerts * 48);
                packVertices(srcBase, stride, count, fl.posOff, fl.posType, fl.colOff, fl.colType, fl.colCount,
                        fl.uv0Off, fl.uv0Type, fl.uv1Off, fl.uv1Type, fl.normOff, fl.normType,
                        packedColorDefault, defLmU, defLmV, lineLoop, vSlice.address);
                submitEntityShadowDraw(vSlice.buffer, vSlice.offset, finalMode, outVerts, useTex0);
            }
            return;
        }
        // packVertices already bakes state.color when colOff < 0, so hasVertCol is always true (fixes color^2 bug!).
        boolean useLight = (fl.normOff >= 0) || state.lightingEnabled;

        if (isBatchableMode(finalMode) && outVerts <= BATCH_MAX_VERTS) {
            beginMainRenderPassIfNeeded();
            long dst = beginBatchAppend(finalMode, outVerts, useTex0, useTex1, true, useLight);
            if (dst != 0L) {
                packVertices(srcBase, stride, count, fl.posOff, fl.posType, fl.colOff, fl.colType, fl.colCount,
                        fl.uv0Off, fl.uv0Type, fl.uv1Off, fl.uv1Type, fl.normOff, fl.normType,
                        packedColorDefault, defLmU, defLmV, lineLoop, dst);
                if (batchIdentityMv) {
                    transformBatchVerticesInPlace(dst, outVerts, false);
                }
                batchVerts += outVerts;
                return;
            }
        }

        flushWorldBatch();
        beginMainRenderPassIfNeeded();
        VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, outVerts * 48);
        packVertices(srcBase, stride, count, fl.posOff, fl.posType, fl.colOff, fl.colType, fl.colCount,
                fl.uv0Off, fl.uv0Type, fl.uv1Off, fl.uv1Type, fl.normOff, fl.normType,
                packedColorDefault, defLmU, defLmV, lineLoop, vSlice.address);
        submitPacked48Draw(vSlice.buffer, vSlice.offset, finalMode, outVerts,
                useTex0, useTex1, true, useLight);
    }

    private void packVertices(
            long srcBase, int stride, int count,
            int posOff, VertexFormatElement.EnumType posType,
            int colOff, VertexFormatElement.EnumType colType, int colCount,
            int uv0Off, VertexFormatElement.EnumType uv0Type,
            int uv1Off, VertexFormatElement.EnumType uv1Type,
            int normOff, VertexFormatElement.EnumType normType,
            int defColor, float defLmU, float defLmV,
            boolean appendFirst, long dstBase) {
        for (int i = 0; i < count; i++) {
            long s = srcBase + (long) i * stride;
            long d = dstBase + (long) i * 48L;
            // Position (3 floats)
            float px = MemoryUtil.memGetFloat(s + posOff);
            float py = MemoryUtil.memGetFloat(s + posOff + 4);
            float pz = MemoryUtil.memGetFloat(s + posOff + 8);
            MemoryUtil.memPutFloat(d, px);
            MemoryUtil.memPutFloat(d + 4, py);
            MemoryUtil.memPutFloat(d + 8, pz);

            // Color (packed RGBA ubyte4)
            int col = defColor;
            if (colOff >= 0) {
                if (colType == VertexFormatElement.EnumType.UBYTE) {
                    col = MemoryUtil.memGetInt(s + colOff);
                } else if (colType == VertexFormatElement.EnumType.FLOAT) {
                    float r = MemoryUtil.memGetFloat(s + colOff);
                    float g = MemoryUtil.memGetFloat(s + colOff + 4);
                    float b = MemoryUtil.memGetFloat(s + colOff + 8);
                    float a = colCount >= 4 ? MemoryUtil.memGetFloat(s + colOff + 12) : 1f;
                    col = packColor(r, g, b, a);
                }
            }
            MemoryUtil.memPutInt(d + 12, col);

            // UV0
            float u0 = 0f, v0 = 0f;
            if (uv0Off >= 0) {
                if (uv0Type == VertexFormatElement.EnumType.FLOAT) {
                    u0 = MemoryUtil.memGetFloat(s + uv0Off);
                    v0 = MemoryUtil.memGetFloat(s + uv0Off + 4);
                } else if (uv0Type == VertexFormatElement.EnumType.SHORT || uv0Type == VertexFormatElement.EnumType.USHORT) {
                    u0 = (MemoryUtil.memGetShort(s + uv0Off) + 8f) / 256f;
                    v0 = (MemoryUtil.memGetShort(s + uv0Off + 2) + 8f) / 256f;
                }
            }
            MemoryUtil.memPutFloat(d + 16, u0);
            MemoryUtil.memPutFloat(d + 20, v0);

            // UV1 (lightmap)
            float u1 = defLmU, v1 = defLmV;
            if (uv1Off >= 0) {
                if (uv1Type == VertexFormatElement.EnumType.SHORT || uv1Type == VertexFormatElement.EnumType.USHORT) {
                    u1 = (MemoryUtil.memGetShort(s + uv1Off) + 8f) / 256f;
                    v1 = (MemoryUtil.memGetShort(s + uv1Off + 2) + 8f) / 256f;
                } else if (uv1Type == VertexFormatElement.EnumType.FLOAT) {
                    u1 = MemoryUtil.memGetFloat(s + uv1Off);
                    v1 = MemoryUtil.memGetFloat(s + uv1Off + 4);
                }
            }
            MemoryUtil.memPutFloat(d + 24, u1);
            MemoryUtil.memPutFloat(d + 28, v1);

            // Normal
            float nx = state.normalX, ny = state.normalY, nz = state.normalZ;
            if (normOff >= 0) {
                if (normType == VertexFormatElement.EnumType.BYTE) {
                    nx = MemoryUtil.memGetByte(s + normOff) / 127f;
                    ny = MemoryUtil.memGetByte(s + normOff + 1) / 127f;
                    nz = MemoryUtil.memGetByte(s + normOff + 2) / 127f;
                } else if (normType == VertexFormatElement.EnumType.FLOAT) {
                    nx = MemoryUtil.memGetFloat(s + normOff);
                    ny = MemoryUtil.memGetFloat(s + normOff + 4);
                    nz = MemoryUtil.memGetFloat(s + normOff + 8);
                }
            }
            MemoryUtil.memPutFloat(d + 32, nx);
            MemoryUtil.memPutFloat(d + 36, ny);
            MemoryUtil.memPutFloat(d + 40, nz);
            MemoryUtil.memPutFloat(d + 44, 0f);
        }
        if (appendFirst && count > 0) {
            MemoryUtil.memCopy(dstBase, dstBase + (long) count * 48L, 48L);
        }
    }

    public void drawPacked48Buffer(ByteBuffer packed48, int glMode, int vertexCount, boolean hasVertCol, boolean hasUv0) {
        if (!ctx.isInitialized() || packed48 == null || vertexCount <= 0) return;
        boolean useTex0 = state.tex2dEnabled[0] && hasUv0;
        if (shadowPassActive) {
            if (glMode == 7 || glMode == 4) {
                VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, vertexCount * 48);
                MemoryUtil.memCopy(MemoryUtil.memAddress(packed48), vSlice.address, (long) vertexCount * 48L);
                submitEntityShadowDraw(vSlice.buffer, vSlice.offset, glMode, vertexCount, useTex0);
            }
            return;
        }
        boolean useTex1 = state.tex2dEnabled[1];
        boolean useLight = state.lightingEnabled;
        if (isBatchableMode(glMode) && vertexCount <= BATCH_MAX_VERTS) {
            beginMainRenderPassIfNeeded();
            boolean useViewSpace = vertexCount <= BATCH_VIEWSPACE_THRESHOLD && isAffineModelView();
            boolean effectiveHasVertCol = useViewSpace || hasVertCol;
            long dst = beginBatchAppend(glMode, vertexCount, useTex0, useTex1, effectiveHasVertCol, useLight);
            if (dst != 0L) {
                MemoryUtil.memCopy(MemoryUtil.memAddress(packed48), dst, (long) vertexCount * 48L);
                if (batchIdentityMv) {
                    transformBatchVerticesInPlace(dst, vertexCount, !hasVertCol);
                }
                batchVerts += vertexCount;
                return;
            }
        }
        flushWorldBatch();
        beginMainRenderPassIfNeeded();
        int byteLen = vertexCount * 48;
        VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, byteLen);
        MemoryUtil.memCopy(MemoryUtil.memAddress(packed48), vSlice.address, byteLen);
        submitPacked48Draw(vSlice.buffer, vSlice.offset, glMode, vertexCount,
                useTex0, useTex1, hasVertCol, useLight);
    }

    /** Uploads an immutable 48-byte packed vertex mesh directly into DEVICE_LOCAL GPU VRAM once. */
    public StaticMeshHandle uploadStaticPacked48Mesh(ByteBuffer packed48, int vertexCount) {
        if (!ctx.isInitialized() || packed48 == null || vertexCount <= 0) return null;
        long bytes = (long) vertexCount * 48L;
        long[] stg = ctx.createBuffer(bytes, VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT,
                VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        long[] dev = ctx.createBuffer(bytes,
                VK10.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pp = stack.mallocPointer(1);
            VkContext.check(VK10.vkMapMemory(ctx.device, stg[1], 0, bytes, 0, pp), "mapStaticMesh");
            MemoryUtil.memCopy(MemoryUtil.memAddress(packed48), pp.get(0), bytes);
            VK10.vkUnmapMemory(ctx.device, stg[1]);

            VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
            org.lwjgl.vulkan.VkBufferCopy.Buffer region = org.lwjgl.vulkan.VkBufferCopy.calloc(1, stack)
                    .srcOffset(0).dstOffset(0).size(bytes);
            VK10.vkCmdCopyBuffer(cmd, stg[0], dev[0], region);
            VkContext.orderTransferBufferForVertexRead(cmd, dev[0], 0L, bytes);
            ctx.endSingleTimeCommands(cmd);
        } finally {
            VK10.vkDestroyBuffer(ctx.device, stg[0], null);
            VK10.vkFreeMemory(ctx.device, stg[1], null);
        }
        StaticMeshHandle handle = new StaticMeshHandle(dev[0], dev[1], vertexCount);
        staticMeshes.add(handle);
        return handle;
    }

    /** Draws a pre-uploaded DEVICE_LOCAL 48-byte vertex mesh in a single Vulkan draw call (zero per-frame copy). */
    public void drawStaticPacked48Mesh(StaticMeshHandle mesh, int glMode, boolean hasVertCol, boolean hasUv0) {
        if (!ctx.isInitialized() || mesh == null || mesh.freed || mesh.vertexCount <= 0) return;
        boolean useTex0 = state.tex2dEnabled[0] && hasUv0;
        if (shadowPassActive) {
            if (glMode == 7 || glMode == 4) {
                submitEntityShadowDraw(mesh.buffer, 0L, glMode, mesh.vertexCount, useTex0);
            }
            return;
        }
        boolean useTex1 = state.tex2dEnabled[1];
        boolean useLight = state.lightingEnabled;
        flushWorldBatch();
        beginMainRenderPassIfNeeded();
        submitPacked48Draw(mesh.buffer, 0L, glMode, mesh.vertexCount,
                useTex0, useTex1, hasVertCol, useLight);
    }

    public void freeStaticPacked48Mesh(StaticMeshHandle mesh) {
        if (mesh == null || mesh.freed || !ctx.isInitialized()) return;
        mesh.freed = true;
        staticMeshes.remove(mesh);
        VK10.vkDeviceWaitIdle(ctx.device);
        VK10.vkDestroyBuffer(ctx.device, mesh.buffer, null);
        VK10.vkFreeMemory(ctx.device, mesh.memory, null);
    }

    private static boolean isBatchableMode(int glMode) {
        return glMode == 7 || glMode == 4 || glMode == 1;
    }

    private boolean isAffineModelView() {
        state.copyModelView(matScratch, 0);
        return matScratch[3] == 0f && matScratch[7] == 0f && matScratch[11] == 0f && matScratch[15] == 1f;
    }

    private long getWorldPipeline(int vkTopology) {
        if (!silhouetteMaskMode) {
            return pipelines.getOrCreate(mainRenderPass, VkPipelineCache.FMT_WORLD, vkTopology, state);
        }
        boolean prevBlend = state.blendEnabled;
        boolean prevMr = state.maskR, prevMg = state.maskG, prevMb = state.maskB, prevMa = state.maskA;
        state.blendEnabled = false;
        state.maskR = state.maskG = state.maskB = state.maskA = true;
        try {
            return pipelines.getOrCreate(mainRenderPass, VkPipelineCache.FMT_WORLD, vkTopology, state);
        } finally {
            state.blendEnabled = prevBlend;
            state.maskR = prevMr; state.maskG = prevMg; state.maskB = prevMb; state.maskA = prevMa;
        }
    }

    /**
     * Checks if the incoming draw matches the currently open batch (flushing if needed)
     * and returns the off-heap destination address for {@code vertexCount} 48B vertices.
     */
    private long beginBatchAppend(int glMode, int vertexCount,
                                  boolean useTex0, boolean useTex1, boolean hasVertCol, boolean useLight) {
        boolean wantIdentityMv = (vertexCount <= BATCH_VIEWSPACE_THRESHOLD) && isAffineModelView();
        boolean effectiveHasVertCol = wantIdentityMv || hasVertCol;
        int vkTopo = mapTopology(glMode);
        long pipe = getWorldPipeline(vkTopo);
        int tex0 = useTex0 ? state.boundTexture[0] : 0;
        int tex1 = useTex1 ? state.boundTexture[1] : 0;
        long uboBuf = ring.uboBuffer(activeFrameIndex);
        long descSet = textures.getDescriptorSet(tex0, tex1, uboBuf, VkPipelineCache.WORLD_UBO_SIZE);
        fillWorldUbo(uboScratch, wantIdentityMv, useTex0, useTex1, effectiveHasVertCol, useLight);

        int vx = state.vpX, vy = state.vpY, vw = Math.max(1, state.vpW), vh = Math.max(1, state.vpH);
        float lw = ctx.supportsWideLines ? Math.max(1f, Math.min(ctx.maxLineWidth, state.lineWidth)) : 1f;
        boolean scEn = state.scissorEnabled;
        int scX = state.scX, scY = state.scY, scW = state.scW, scH = state.scH;
        boolean polyEn = state.polygonOffsetEnabled;
        float polyF = state.polygonOffsetFactor, polyU = state.polygonOffsetUnits;

        int maxVerts = (glMode == 7) ? Math.min(BATCH_MAX_VERTS, VkStagingRing.MAX_QUADS * 4) : BATCH_MAX_VERTS;
        boolean canAppend = batchVerts > 0
                && batchVerts + vertexCount <= maxVerts
                && batchGlMode == glMode
                && batchPipe == pipe
                && batchDescSet == descSet
                && batchIdentityMv == wantIdentityMv
                && bVpX == vx && bVpY == vy && bVpW == vw && bVpH == vh
                && bScEn == scEn && (!scEn || (bScX == scX && bScY == scY && bScW == scW && bScH == scH))
                && bLineWidth == lw
                && bPolyEn == polyEn && (!polyEn || (bPolyF == polyF && bPolyU == polyU))
                && floatsEqual(batchUbo, uboScratch, 80);

        if (!canAppend) {
            flushWorldBatch();
            batchGlMode = glMode;
            batchPipe = pipe;
            batchDescSet = descSet;
            batchUboBuffer = uboBuf;
            batchTex0 = tex0;
            batchTex1 = tex1;
            batchIdentityMv = wantIdentityMv;
            batchPerspective = state.isPerspectiveProjection();
            System.arraycopy(uboScratch, 0, batchUbo, 0, 80);
            bVpX = vx; bVpY = vy; bVpW = vw; bVpH = vh;
            bScEn = scEn; bScX = scX; bScY = scY; bScW = scW; bScH = scH;
            bLineWidth = lw;
            bPolyEn = polyEn; bPolyF = polyF; bPolyU = polyU;
        }
        return batchAddr + (long) batchVerts * 48L;
    }

    private void transformBatchVerticesInPlace(long baseAddr, int vertexCount, boolean modulateStateColor) {
        state.copyModelView(matScratch, 0);
        float m0 = matScratch[0], m1 = matScratch[1], m2 = matScratch[2];
        float m4 = matScratch[4], m5 = matScratch[5], m6 = matScratch[6];
        float m8 = matScratch[8], m9 = matScratch[9], m10 = matScratch[10];
        float m12 = matScratch[12], m13 = matScratch[13], m14 = matScratch[14];
        float cr = state.colorR, cg = state.colorG, cb = state.colorB, ca = state.colorA;
        boolean doColor = modulateStateColor && (cr != 1f || cg != 1f || cb != 1f || ca != 1f);
        for (int i = 0; i < vertexCount; i++) {
            long d = baseAddr + (long) i * 48L;
            float px = MemoryUtil.memGetFloat(d);
            float py = MemoryUtil.memGetFloat(d + 4);
            float pz = MemoryUtil.memGetFloat(d + 8);
            MemoryUtil.memPutFloat(d, m0 * px + m4 * py + m8 * pz + m12);
            MemoryUtil.memPutFloat(d + 4, m1 * px + m5 * py + m9 * pz + m13);
            MemoryUtil.memPutFloat(d + 8, m2 * px + m6 * py + m10 * pz + m14);
            if (doColor) {
                int c = MemoryUtil.memGetInt(d + 12);
                int r = clamp(Math.round((c & 255) * cr), 0, 255);
                int g = clamp(Math.round(((c >>> 8) & 255) * cg), 0, 255);
                int b = clamp(Math.round(((c >>> 16) & 255) * cb), 0, 255);
                int a = clamp(Math.round(((c >>> 24) & 255) * ca), 0, 255);
                MemoryUtil.memPutInt(d + 12, (a << 24) | (b << 16) | (g << 8) | r);
            }
            float nx = MemoryUtil.memGetFloat(d + 32);
            float ny = MemoryUtil.memGetFloat(d + 36);
            float nz = MemoryUtil.memGetFloat(d + 40);
            MemoryUtil.memPutFloat(d + 32, m0 * nx + m4 * ny + m8 * nz);
            MemoryUtil.memPutFloat(d + 36, m1 * nx + m5 * ny + m9 * nz);
            MemoryUtil.memPutFloat(d + 40, m2 * nx + m6 * ny + m10 * nz);
        }
    }

    /** Flushes any queued auto-batched world/entity/font/HUD geometry in a single Vulkan draw call. */
    public void flushWorldBatch() {
        if (batchVerts <= 0) return;
        int verts = batchVerts;
        int glMode = batchGlMode;
        long pipe = batchPipe;
        long descSet = batchDescSet;
        boolean persp = batchPerspective;
        batchVerts = 0;

        if (!ctx.isInitialized() || !renderPassActive || activeCmd == null) return;
        int byteLen = verts * 48;
        VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, byteLen);
        long vb = vSlice.buffer;
        long vbOff = vSlice.offset;
        MemoryUtil.memCopy(batchAddr, vSlice.address, byteLen);
        int uboOff = uploadWorldUboArray(batchUbo);
        long curUboBuf = ring.uboBuffer(activeFrameIndex);
        if (curUboBuf != batchUboBuffer) {
            descSet = textures.getDescriptorSet(batchTex0, batchTex1, curUboBuf, VkPipelineCache.WORLD_UBO_SIZE);
        }

        if (persp) {
            blurBackdropDirty = true;
        }
        applyDynamicStateParams(activeCmd, bVpX, bVpY, bVpW, bVpH,
                bScEn, bScX, bScY, bScW, bScH, bLineWidth, bPolyEn, bPolyF, bPolyU);
        if (pipe != boundPipeline) {
            VK10.vkCmdBindPipeline(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
            boundPipeline = pipe;
        }
        if (boundDescLayout != pipelines.worldPipelineLayout || descSet != boundDescSet || uboOff != boundUboOffset) {
            boolean bindSet1 = (boundDescLayout != pipelines.worldPipelineLayout);
            tmpDescBuf.put(0, descSet);
            tmpDynOff.put(0, uboOff);
            VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    pipelines.worldPipelineLayout, 0, tmpDescBuf, tmpDynOff);
            if (bindSet1) {
                tmpDescBuf.put(0, pipelines.chunkSsboSet(activeFrameIndex));
                VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                        pipelines.worldPipelineLayout, 1, tmpDescBuf, null);
            }
            boundDescLayout = pipelines.worldPipelineLayout;
            boundDescSet = descSet;
            boundUboOffset = uboOff;
        }
        tmpVbBuf.put(0, vb);
        tmpVbOff.put(0, vbOff);
        VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
        boundVbBuf = vb;
        boundVbOff = vbOff;
        if (glMode == 7) {
            int quads = Math.min(VkStagingRing.MAX_QUADS, verts / 4);
            if (quads > 0) {
                if (!quadIndexBound) {
                    VK10.vkCmdBindIndexBuffer(activeCmd, ring.quadIndexBuffer, 0, VK10.VK_INDEX_TYPE_UINT32);
                    quadIndexBound = true;
                }
                VK10.vkCmdDrawIndexed(activeCmd, quads * 6, 1, 0, 0, 0);
            }
        } else {
            VK10.vkCmdDraw(activeCmd, verts, 1, 0, 0);
        }
        curFrameDraws++;
    }

    private void submitPacked48Draw(
            long vb, long vbOffset, int glMode, int vertexCount,
            boolean useTex0, boolean useTex1, boolean hasVertCol, boolean useLight) {
        boolean isQuads = (glMode == 7);
        int vkTopo = mapTopology(glMode);
        int uboOff = uploadCurrentWorldUbo(useTex0, useTex1, hasVertCol, useLight);
        long pipe = getWorldPipeline(vkTopo);
        int tex0 = useTex0 ? state.boundTexture[0] : 0;
        int tex1 = useTex1 ? state.boundTexture[1] : 0;
        long descSet = textures.getDescriptorSet(tex0, tex1, ring.uboBuffer(activeFrameIndex), VkPipelineCache.WORLD_UBO_SIZE);

        if (state.isPerspectiveProjection()) {
            blurBackdropDirty = true;
        }
        applyDynamicState(activeCmd);
        if (pipe != boundPipeline) {
            VK10.vkCmdBindPipeline(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
            boundPipeline = pipe;
        }
        if (boundDescLayout != pipelines.worldPipelineLayout || descSet != boundDescSet || uboOff != boundUboOffset) {
            boolean bindSet1 = (boundDescLayout != pipelines.worldPipelineLayout);
            tmpDescBuf.put(0, descSet);
            tmpDynOff.put(0, uboOff);
            VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    pipelines.worldPipelineLayout, 0, tmpDescBuf, tmpDynOff);
            if (bindSet1) {
                tmpDescBuf.put(0, pipelines.chunkSsboSet(activeFrameIndex));
                VK10.vkCmdBindDescriptorSets(activeCmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                        pipelines.worldPipelineLayout, 1, tmpDescBuf, null);
            }
            boundDescLayout = pipelines.worldPipelineLayout;
            boundDescSet = descSet;
            boundUboOffset = uboOff;
        }
        tmpVbBuf.put(0, vb);
        tmpVbOff.put(0, vbOffset);
        VK10.vkCmdBindVertexBuffers(activeCmd, 0, tmpVbBuf, tmpVbOff);
        boundVbBuf = vb;
        boundVbOff = vbOffset;
        if (isQuads) {
            int quads = Math.min(VkStagingRing.MAX_QUADS, vertexCount / 4);
            if (quads > 0) {
                if (!quadIndexBound) {
                    VK10.vkCmdBindIndexBuffer(activeCmd, ring.quadIndexBuffer, 0, VK10.VK_INDEX_TYPE_UINT32);
                    quadIndexBound = true;
                }
                VK10.vkCmdDrawIndexed(activeCmd, quads * 6, 1, 0, 0, 0);
            }
        } else {
            VK10.vkCmdDraw(activeCmd, vertexCount, 1, 0, 0);
        }
        curFrameDraws++;
    }

    // ==================== Immediate Mode Support (glBegin / glVertex / glEnd) ====================

    private float immU0, immV0;

    public void beginImmediate(int mode) {
        inImmediate = true;
        immediateMode = mode;
        immCount = 0;
        immU0 = 0f;
        immV0 = 0f;
    }

    public void immediateTexCoord(float u, float v) {
        immU0 = u;
        immV0 = v;
    }

    public void immediateVertex(float x, float y, float z) {
        if (!inImmediate || immCount >= 4094) return;
        int o = immCount * 12;
        immVerts[o] = x;
        immVerts[o + 1] = y;
        immVerts[o + 2] = z;
        immVerts[o + 3] = Float.intBitsToFloat(packColor(state.colorR, state.colorG, state.colorB, state.colorA));
        immVerts[o + 4] = immU0;
        immVerts[o + 5] = immV0;
        immVerts[o + 6] = (state.lightmapU + 8f) / 256f;
        immVerts[o + 7] = (state.lightmapV + 8f) / 256f;
        immVerts[o + 8] = state.normalX;
        immVerts[o + 9] = state.normalY;
        immVerts[o + 10] = state.normalZ;
        immVerts[o + 11] = 0f;
        immCount++;
    }

    public void endImmediate() {
        if (!inImmediate) return;
        inImmediate = false;
        if (immCount <= 0 || !ctx.isInitialized()) return;

        // Convert 4-vertex GL_TRIANGLE_STRIP (vanilla FontRenderer glyphs!) to 1 quad (v0, v1, v3, v2) so glyphs batch cleanly!
        int finalMode = immediateMode;
        if (finalMode == 5 && immCount == 4) {
            for (int f = 0; f < 12; f++) {
                float tmp = immVerts[2 * 12 + f];
                immVerts[2 * 12 + f] = immVerts[3 * 12 + f];
                immVerts[3 * 12 + f] = tmp;
            }
            finalMode = 7;
        }

        boolean lineLoop = (finalMode == 2);
        int outCount = lineLoop ? immCount + 1 : immCount;
        if (lineLoop) finalMode = 3;

        if (shadowPassActive) {
            if (finalMode == 7 || finalMode == 4) {
                VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, outCount * 48);
                for (int i = 0; i < immCount * 12; i++) {
                    MemoryUtil.memPutFloat(vSlice.address + (i << 2), immVerts[i]);
                }
                submitEntityShadowDraw(vSlice.buffer, vSlice.offset, finalMode, outCount, state.tex2dEnabled[0]);
            }
            return;
        }

        if (isBatchableMode(finalMode) && outCount <= BATCH_MAX_VERTS) {
            beginMainRenderPassIfNeeded();
            long dst = beginBatchAppend(finalMode, outCount, state.tex2dEnabled[0], state.tex2dEnabled[1], true, state.lightingEnabled);
            if (dst != 0L) {
                for (int i = 0; i < immCount * 12; i++) {
                    MemoryUtil.memPutFloat(dst + (i << 2), immVerts[i]);
                }
                if (batchIdentityMv) {
                    transformBatchVerticesInPlace(dst, outCount, false);
                }
                batchVerts += outCount;
                return;
            }
        }

        flushWorldBatch();
        beginMainRenderPassIfNeeded();
        VkStagingRing.Slice vSlice = ring.allocVertices(activeFrameIndex, outCount * 48);
        for (int i = 0; i < immCount * 12; i++) {
            MemoryUtil.memPutFloat(vSlice.address + (i << 2), immVerts[i]);
        }
        if (lineLoop) {
            MemoryUtil.memCopy(vSlice.address, vSlice.address + (long) immCount * 48L, 48L);
        }
        submitPacked48Draw(vSlice.buffer, vSlice.offset, finalMode, outCount,
                state.tex2dEnabled[0], state.tex2dEnabled[1], true, state.lightingEnabled);
    }

    // ==================== Display Lists (for ModelRenderer / legacy sky) ====================

    public synchronized int genLists(int range) {
        int base = nextListId;
        nextListId += Math.max(1, range);
        return base;
    }

    public synchronized void newList(int id) {
        recordingListId = id;
        displayLists.put(id, new RecordedList());
    }

    public synchronized void endList() {
        int id = recordingListId;
        recordingListId = 0;
        RecordedList list = displayLists.get(id);
        if (list == null || list.meshes.size() <= 1) return;

        // Coalesce contiguous list-topology meshes (e.g., all 6 faces of a ModelBox / all cubes of a ModelRenderer!)
        java.util.List<RecordedMesh> merged = new java.util.ArrayList<>();
        int i = 0;
        while (i < list.meshes.size()) {
            RecordedMesh first = list.meshes.get(i);
            if (!isBatchableMode(first.glMode)) {
                merged.add(first);
                i++;
                continue;
            }
            int j = i + 1;
            int totalVerts = first.vertexCount;
            while (j < list.meshes.size() && list.meshes.get(j).glMode == first.glMode) {
                totalVerts += list.meshes.get(j).vertexCount;
                j++;
            }
            if (j == i + 1) {
                merged.add(first);
            } else {
                ByteBuffer combined = ByteBuffer.allocateDirect(totalVerts * 48).order(java.nio.ByteOrder.nativeOrder());
                long dstAddr = MemoryUtil.memAddress(combined);
                long off = 0L;
                for (int k = i; k < j; k++) {
                    RecordedMesh m = list.meshes.get(k);
                    long bytes = (long) m.vertexCount * 48L;
                    MemoryUtil.memCopy(MemoryUtil.memAddress(m.packed48), dstAddr + off, bytes);
                    off += bytes;
                }
                merged.add(new RecordedMesh(first.glMode, totalVerts, combined));
            }
            i = j;
        }
        list.meshes.clear();
        list.meshes.addAll(merged);
    }

    public synchronized void callList(int id) {
        RecordedList list = displayLists.get(id);
        if (list == null || list.meshes.isEmpty()) return;
        for (RecordedMesh mesh : list.meshes) {
            drawPacked48Buffer(mesh.packed48, mesh.glMode, mesh.vertexCount, false, true);
        }
    }

    public synchronized void deleteLists(int base, int range) {
        for (int i = 0; i < range; i++) {
            displayLists.remove(base + i);
        }
    }

    // ==================== Texture & Chunk Upload Entry Points ====================

    private VkCommandBuffer ensureAsyncUploadCmd(int estimatedBytes) {
        ensureFrameRecording();
        if (ring.stagingUsed(activeFrameIndex) + estimatedBytes > 40L * 1024L * 1024L) {
            flushIfRecording();
            ensureFrameRecording();
        }
        endRenderPassIfActive();
        return activeCmd;
    }

    private void queueDeferredShadowTexUpload(boolean isSub, int texId, int level,
                                              int xOff, int yOff, int width, int height,
                                              int glFormat, ByteBuffer pixels) {
        ByteBuffer copy = null;
        if (pixels != null) {
            int byteLen = Math.min(pixels.remaining(), Math.max(0, width * height * 4));
            if (byteLen > 0) {
                copy = MemoryUtil.memAlloc(byteLen);
                MemoryUtil.memCopy(MemoryUtil.memAddress(pixels), MemoryUtil.memAddress(copy), byteLen);
            }
        }
        deferredShadowTexUploads.add(new DeferredTexUpload(isSub, texId, level, xOff, yOff, width, height, glFormat, copy));
    }

    private void flushDeferredShadowTexUploads() {
        if (deferredShadowTexUploads.isEmpty()) return;
        java.util.List<DeferredTexUpload> list = new java.util.ArrayList<>(deferredShadowTexUploads);
        deferredShadowTexUploads.clear();
        for (int i = 0; i < list.size(); i++) {
            DeferredTexUpload u = list.get(i);
            try {
                if (ctx.isInitialized() && activeCmd != null) {
                    int est = Math.max(64, u.width * u.height * 4);
                    VkCommandBuffer cmd = ensureAsyncUploadCmd(est);
                    if (u.isSub) {
                        textures.texSubImage2D(u.texId, u.level, u.xOff, u.yOff, u.width, u.height, u.glFormat,
                                u.pixels, ring, cmd, activeFrameIndex);
                    } else {
                        textures.texImage2D(u.texId, u.level, u.width, u.height, u.glFormat,
                                u.pixels, ring, cmd, activeFrameIndex);
                    }
                }
            } finally {
                if (u.pixels != null) {
                    MemoryUtil.memFree(u.pixels);
                }
            }
        }
    }

    public void uploadTexImage2D(int level, int width, int height, int glFormat, ByteBuffer pixels) {
        if (!ctx.isInitialized()) return;
        int texId = state.boundTexture[state.activeTextureUnit];
        if (texId <= 0) return;
        if (shadowPassActive) {
            // Defer to async command buffer right after endShadowPass() -> ZERO vkWaitForFences stalls in crowds!
            queueDeferredShadowTexUpload(false, texId, level, 0, 0, width, height, glFormat, pixels);
            return;
        }
        VkCommandBuffer cmd = ensureAsyncUploadCmd(Math.max(64, width * height * 4));
        textures.texImage2D(texId, level, width, height, glFormat, pixels, ring, cmd, activeFrameIndex);
    }

    public void uploadTexSubImage2D(int level, int xOff, int yOff, int width, int height, int glFormat, ByteBuffer pixels) {
        if (!ctx.isInitialized()) return;
        int texId = state.boundTexture[state.activeTextureUnit];
        if (texId <= 0) return;
        if (shadowPassActive) {
            queueDeferredShadowTexUpload(true, texId, level, xOff, yOff, width, height, glFormat, pixels);
            return;
        }
        VkCommandBuffer cmd = ensureAsyncUploadCmd(Math.max(64, width * height * 4));
        textures.texSubImage2D(texId, level, xOff, yOff, width, height, glFormat, pixels, ring, cmd, activeFrameIndex);
    }

    public void uploadTexSubImage2DInts(int level, int xOff, int yOff, int width, int height, int glFormat, IntBuffer pixels) {
        if (!ctx.isInitialized()) return;
        int texId = state.boundTexture[state.activeTextureUnit];
        if (texId <= 0) return;
        if (shadowPassActive) {
            ByteBuffer view = pixels == null ? null : MemoryUtil.memByteBuffer(MemoryUtil.memAddress(pixels), pixels.remaining() * 4);
            queueDeferredShadowTexUpload(true, texId, level, xOff, yOff, width, height, glFormat, view);
            return;
        }
        VkCommandBuffer cmd = ensureAsyncUploadCmd(Math.max(64, width * height * 4));
        textures.texSubImage2DInts(texId, level, xOff, yOff, width, height, glFormat, pixels, ring, cmd, activeFrameIndex);
    }

    public VkChunkArena.Allocation uploadChunkBuffer(VkChunkArena.Allocation prev, ByteBuffer data, int stride) {
        if (!ctx.isInitialized()) return null;
        VkCommandBuffer cmd = ensureAsyncUploadCmd(data != null ? data.remaining() : 0);
        return chunkArena.upload(ring, cmd, activeFrameIndex, prev, data, stride);
    }

    public void freeChunkBuffer(VkChunkArena.Allocation alloc) {
        if (alloc != null && chunkArena != null) {
            chunkArena.freeDeferred(alloc, ctx.frameCounter);
        }
    }

    // Virtual VBO / FBO helpers
    public synchronized int genVboId() { return nextVboId++; }
    public synchronized void bindVboId(int id) { boundVboId = id; }
    public synchronized void deleteVboId(int id) {
        VkChunkArena.Allocation a = vboAllocations.remove(id);
        if (a != null) freeChunkBuffer(a);
    }
    public synchronized int genFramebufferId() { return nextFboId++; }
    public synchronized void bindFramebufferId(int id) { boundFboId = id; }
    public synchronized int boundFramebufferId() { return boundFboId; }

    public int maxTextureSize() {
        return ctx.isInitialized() ? ctx.maxImageDimension2D : 16384;
    }

    // ==================== Present & Readback ====================

    public synchronized void present() {
        if (!ctx.isInitialized()) return;
        if (ctx.headless) {
            flushIfRecording();
            finishTelemetry();
            return;
        }
        if (pendingClearCol || pendingClearDep) {
            beginMainRenderPassIfNeeded();
        }
        ensureFrameRecording();
        endRenderPassIfActive();
        textures.flushPendingTransitions(activeCmd);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer pImgIdx = stack.mallocInt(1);
            int acq = KHRSwapchain.vkAcquireNextImageKHR(
                    ctx.device, ctx.swapchain, Long.MAX_VALUE,
                    ctx.imageAvailableSemaphores[activeFrameIndex], VK10.VK_NULL_HANDLE, pImgIdx);
            if (acq == KHRSwapchain.VK_ERROR_OUT_OF_DATE_KHR) {
                // Keep uploads and scene work recorded before acquire. Discarding this buffer
                // would also discard layout barriers already reflected in the CPU texture state.
                flushIfRecording();
                ctx.createSwapchain(ctx.swapchainWidth, ctx.swapchainHeight);
                ensureSceneTargets(ctx.swapchainWidth, ctx.swapchainHeight);
                finishTelemetry();
                return;
            }
            if (acq != VK10.VK_SUCCESS && acq != KHRSwapchain.VK_SUBOPTIMAL_KHR) {
                VkContext.check(acq, "acquireNextImage");
            }
            int imageIndex = pImgIdx.get(0);
            long swapImg = ctx.swapchainImages[imageIndex];
            long renderFinished = ctx.renderFinishedSemaphores[imageIndex];

            // Blit sceneColor -> swapchain image
            VkContext.cmdTransitionImage(activeCmd, sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                    VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_TRANSFER_READ_BIT,
                    VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
            // Chain the layout transition to the acquire semaphore's TRANSFER wait stage.
            VkContext.cmdTransitionImage(activeCmd, swapImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                    VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    0, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);

            VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
            blit.srcSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            blit.srcOffsets(0).set(0, 0, 0);
            blit.srcOffsets(1).set(sceneWidth, sceneHeight, 1);
            blit.dstSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            blit.dstOffsets(0).set(0, 0, 0);
            blit.dstOffsets(1).set(ctx.swapchainWidth, ctx.swapchainHeight, 1);
            int blitFilter = (sceneWidth == ctx.swapchainWidth && sceneHeight == ctx.swapchainHeight)
                    ? VK10.VK_FILTER_NEAREST
                    : VK10.VK_FILTER_LINEAR;
            VK10.vkCmdBlitImage(activeCmd,
                    sceneColorImage, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    swapImg, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    blit, blitFilter);

            VkContext.cmdTransitionImage(activeCmd, sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                    VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK10.VK_ACCESS_TRANSFER_READ_BIT, VkContext.COLOR_ACCESS,
                    VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
            VkContext.cmdTransitionImage(activeCmd, swapImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                    VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                    VK10.VK_ACCESS_TRANSFER_WRITE_BIT, 0,
                    VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);

            VkContext.check(VK10.vkEndCommandBuffer(activeCmd), "endFrameCmd");
            frameRecording = false;

            VkSubmitInfo si = VkSubmitInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SUBMIT_INFO)
                    .waitSemaphoreCount(1)
                    .pWaitSemaphores(stack.longs(ctx.imageAvailableSemaphores[activeFrameIndex]))
                    .pWaitDstStageMask(stack.ints(VK10.VK_PIPELINE_STAGE_TRANSFER_BIT))
                    .pCommandBuffers(stack.pointers(activeCmd))
                    .pSignalSemaphores(stack.longs(renderFinished));
            submitRecordedFrame(si, "queueSubmit");

            VkPresentInfoKHR pi = VkPresentInfoKHR.calloc(stack)
                    .sType(KHRSwapchain.VK_STRUCTURE_TYPE_PRESENT_INFO_KHR)
                    .pWaitSemaphores(stack.longs(renderFinished))
                    .swapchainCount(1)
                    .pSwapchains(stack.longs(ctx.swapchain))
                    .pImageIndices(pImgIdx);
            int pres = KHRSwapchain.vkQueuePresentKHR(ctx.graphicsQueue, pi);
            if (pres != KHRSwapchain.VK_ERROR_OUT_OF_DATE_KHR && pres != KHRSwapchain.VK_SUBOPTIMAL_KHR) {
                VkContext.check(pres, "present");
            }
            if (pres != VK10.VK_SUCCESS || acq == KHRSwapchain.VK_SUBOPTIMAL_KHR) {
                ctx.createSwapchain(ctx.swapchainWidth, ctx.swapchainHeight);
                ensureSceneTargets(ctx.swapchainWidth, ctx.swapchainHeight);
            }
        }

        advanceSubmittedFrame();
        finishTelemetry();
    }

    private void submitRecordedFrame(VkSubmitInfo submitInfo, String operation) {
        long fence = ctx.inFlightFences[activeFrameIndex];
        VkContext.check(VK10.vkResetFences(ctx.device, fence), "resetFrameFence");
        VkContext.check(VK10.vkQueueSubmit(ctx.graphicsQueue, submitInfo, fence), operation);
    }

    private void advanceSubmittedFrame() {
        ctx.currentFrame = (ctx.currentFrame + 1) % VkContext.MAX_FRAMES_IN_FLIGHT;
        ctx.frameCounter++;
    }

    private void finishTelemetry() {
        lastFrameDraws = curFrameDraws;
        lastFrameChunkDraws = curFrameChunkDraws;
        curFrameDraws = 0;
        curFrameChunkDraws = 0;
        if (uiRenderer != null) {
            lastFrameUiOps = uiRenderer.consumeLastOps();
        }
    }

    public synchronized void flushIfRecording() {
        if (shadowPassActive) {
            endShadowPass();
        }
        if (pendingClearCol || pendingClearDep) {
            beginMainRenderPassIfNeeded();
        }
        if (!frameRecording || activeCmd == null) return;
        endRenderPassIfActive();
        textures.flushPendingTransitions(activeCmd);
        VkContext.check(VK10.vkEndCommandBuffer(activeCmd), "endFlushCmd");
        frameRecording = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSubmitInfo si = VkSubmitInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SUBMIT_INFO)
                    .pCommandBuffers(stack.pointers(activeCmd));
            long fence = ctx.inFlightFences[activeFrameIndex];
            submitRecordedFrame(si, "flushSubmit");
            VkContext.check(VK10.vkWaitForFences(ctx.device, fence, true, Long.MAX_VALUE), "flushWait");
        }
        advanceSubmittedFrame();
    }

    /**
     * Reads back scene color (RGBA/BGRA) or depth (D32_SFLOAT) in OpenGL bottom-up row order.
     * Powers ScreenShotHelper and offscreen headless Vulkan render tests.
     */
    public synchronized void readPixels(int x, int y, int w, int h, int glFormat, ByteBuffer outBytes, IntBuffer outInts, FloatBuffer outFloats) {
        if (!ctx.isInitialized() || w <= 0 || h <= 0) return;
        flushIfRecording();
        // Wait for any previously submitted MAILBOX frames still referencing sceneColorImage/sceneDepthImage
        VkContext.check(VK10.vkQueueWaitIdle(ctx.graphicsQueue), "waitForReadback");

        boolean isDepth = (glFormat == 0x1902); // GL_DEPTH_COMPONENT
        int topY = sceneHeight - (y + h);
        int cx = clamp(x, 0, sceneWidth - 1);
        int cy = clamp(topY, 0, sceneHeight - 1);
        int cw = Math.min(w, sceneWidth - cx);
        int ch = Math.min(h, sceneHeight - cy);
        if (cw <= 0 || ch <= 0) return;

        long byteSize = (long) cw * ch * 4L;
        long[] rb = ctx.createBuffer(byteSize, VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
            long srcImg = isDepth ? sceneDepthImage : sceneColorImage;
            int aspect = isDepth ? VK10.VK_IMAGE_ASPECT_DEPTH_BIT : VK10.VK_IMAGE_ASPECT_COLOR_BIT;
            int origLayout = isDepth ? VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL : VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
            int origAccess = isDepth ? VkContext.DEPTH_ACCESS : VkContext.COLOR_ACCESS;
            int origStage = isDepth ? VkContext.DEPTH_STAGES : VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;

            VkContext.cmdTransitionImage(cmd, srcImg, aspect, 1, origLayout, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    origAccess, VK10.VK_ACCESS_TRANSFER_READ_BIT, origStage, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);

            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack)
                    .bufferOffset(0).bufferRowLength(0).bufferImageHeight(0);
            region.imageSubresource().aspectMask(aspect).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.imageOffset().set(cx, cy, 0);
            region.imageExtent().set(cw, ch, 1);
            VK10.vkCmdCopyImageToBuffer(cmd, srcImg, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, rb[0], region);

            VkContext.cmdTransitionImage(cmd, srcImg, aspect, 1, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, origLayout,
                    VK10.VK_ACCESS_TRANSFER_READ_BIT, origAccess, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, origStage);
            ctx.endSingleTimeCommands(cmd);

            PointerBuffer pp = stack.mallocPointer(1);
            VkContext.check(VK10.vkMapMemory(ctx.device, rb[1], 0, byteSize, 0, pp), "mapReadback");
            long srcAddr = pp.get(0);

            if (isDepth && outFloats != null) {
                int pos = outFloats.position();
                for (int row = 0; row < ch; row++) {
                    int srcRow = ch - 1 - row;
                    for (int col = 0; col < cw; col++) {
                        float d = MemoryUtil.memGetFloat(srcAddr + ((long) (srcRow * cw + col) << 2));
                        outFloats.put(pos + row * w + col, d);
                    }
                }
            } else if (outInts != null) {
                boolean bgra = (glFormat == 0x80E1); // GL_BGRA -> ARGB int
                int pos = outInts.position();
                for (int row = 0; row < ch; row++) {
                    int srcRow = ch - 1 - row;
                    for (int col = 0; col < cw; col++) {
                        int rgba = MemoryUtil.memGetInt(srcAddr + ((long) (srcRow * cw + col) << 2));
                        int out = bgra
                                ? ((rgba & 0xFF00FF00) | ((rgba & 0x000000FF) << 16) | ((rgba & 0x00FF0000) >>> 16))
                                : rgba;
                        outInts.put(pos + row * w + col, out);
                    }
                }
            } else if (outBytes != null) {
                int pos = outBytes.position();
                for (int row = 0; row < ch; row++) {
                    int srcRow = ch - 1 - row;
                    long rowSrc = srcAddr + (long) srcRow * cw * 4L;
                    long rowDst = MemoryUtil.memAddress(outBytes) + pos + (long) row * w * 4L;
                    MemoryUtil.memCopy(rowSrc, rowDst, (long) cw * 4L);
                }
            }
            VK10.vkUnmapMemory(ctx.device, rb[1]);
        } finally {
            VK10.vkDestroyBuffer(ctx.device, rb[0], null);
            VK10.vkFreeMemory(ctx.device, rb[1], null);
        }
    }

    public synchronized void shutdown() {
        if (!ctx.isInitialized()) return;
        flushIfRecording();
        VK10.vkDeviceWaitIdle(ctx.device);
        if (uiRenderer != null) {
            uiRenderer.destroy();
            uiRenderer = null;
        }
        if (pipelines != null) {
            pipelines.destroy();
            pipelines = null;
        }
        destroyMaskTargets();
        destroySceneTargets();
        destroyShadowMapResources();
        if (mainRenderPass != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyRenderPass(ctx.device, mainRenderPass, null);
            mainRenderPass = VK10.VK_NULL_HANDLE;
        }
        if (textures != null) {
            textures.destroy();
            textures = null;
        }
        if (chunkArena != null) {
            chunkArena.destroy();
            chunkArena = null;
        }
        if (ring != null) {
            ring.destroy();
            ring = null;
        }
        for (StaticMeshHandle mesh : staticMeshes) {
            if (!mesh.freed) {
                mesh.freed = true;
                VK10.vkDestroyBuffer(ctx.device, mesh.buffer, null);
                VK10.vkFreeMemory(ctx.device, mesh.memory, null);
            }
        }
        if (!deferredShadowTexUploads.isEmpty()) {
            for (DeferredTexUpload u : deferredShadowTexUploads) {
                if (u.pixels != null) MemoryUtil.memFree(u.pixels);
            }
            deferredShadowTexUploads.clear();
        }
        staticMeshes.clear();
        displayLists.clear();
        vboAllocations.clear();
        ctx.destroy();
    }

    private static int mapTopology(int glMode) {
        switch (glMode) {
            case 0: return VK10.VK_PRIMITIVE_TOPOLOGY_POINT_LIST;
            case 1: return VK10.VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
            case 2:
            case 3: return VK10.VK_PRIMITIVE_TOPOLOGY_LINE_STRIP;
            case 4:
            case 7: return VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            case 5: return VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
            case 6:
            case 9: return VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_FAN;
            default: return VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
        }
    }

    private static int packColor(float r, float g, float b, float a) {
        int ri = clamp(Math.round(r * 255f), 0, 255);
        int gi = clamp(Math.round(g * 255f), 0, 255);
        int bi = clamp(Math.round(b * 255f), 0, 255);
        int ai = clamp(Math.round(a * 255f), 0, 255);
        return (ai << 24) | (bi << 16) | (gi << 8) | ri;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
