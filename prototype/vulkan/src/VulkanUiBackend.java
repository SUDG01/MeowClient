import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.UiBackend;
import cn.sux1ng.client.render.ui.UiDrawList;
import cn.sux1ng.client.render.ui.UiViewport;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.glfw.GLFWVulkan.*;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK10.*;

/**
 * Vulkan 1.0 implementation of {@link UiBackend} consuming the exact shared {@link UiDrawList}
 * and {@link FontAtlas} used by the OpenGL client.
 *
 * <p>Pipeline graph per frame:
 * 1) Procedural/scene backdrop -> offscreen {@code sceneImage} (R8G8B8A8_UNORM)
 * 2) Dual Kawase blur: {@code sceneImage} -> {@code blurHalf} -> {@code blurQuarter} -> {@code blurHalf}
 * 3) UI overlay pass over {@code sceneImage}: instanced SDF shapes/shadows/outlines/lines/frosted blur
 *    + instanced {@link FontAtlas} / rounded-avatar textured quads + dynamic {@code vkCmdSetScissor}
 * 4) Present pass: {@code sceneImage} -> swapchain (or direct staging readback to PNG for pixel verification).</p>
 */
public final class VulkanUiBackend implements UiBackend, FontAtlas.EvictionListener, AutoCloseable {
    private static final int INSTANCE_STRIDE = 64;
    private static final int MAX_SDF_INSTANCES = 4096;
    private static final int MAX_TEX_INSTANCES = 8192;
    private static final int MAX_DESCRIPTOR_SETS = 96;
    private static final int UPLOAD_STAGING_BYTES = FontAtlas.ATLAS_SIZE * FontAtlas.ATLAS_SIZE * 4;

    private final Path shaderDir;
    private final long window;
    private long surface;

    private VkInstance instance;
    private VkPhysicalDevice gpu;
    private VkDevice device;
    private VkQueue queue;
    private int queueFamily = -1;

    private long commandPool;
    private VkCommandBuffer frameCmd;
    private VkCommandBuffer uploadCmd;
    private long imageAcquiredSem;
    private long frameFence;
    private long uploadFence;

    private long linearSampler;
    private long samplerSetLayout;
    private long descriptorPool;
    private long backdropLayout;
    private long samplerPushLayout;

    // Offscreen render passes (format fixed to R8G8B8A8_UNORM so pipelines never rebuild on resize)
    private long offscreenOverwritePass;
    private long offscreenOverlayPass;

    // Pipelines (using dynamic viewport + scissor)
    private long backdropPipeline;
    private long kawaseDownPipeline;
    private long kawaseUpPipeline;
    private long uiSdfPipeline;
    private long uiTexPipeline;

    // Shader modules
    private long fullscreenVert, backdropFrag, kawaseDownFrag, kawaseUpFrag;
    private long uiSdfVert, uiSdfFrag, uiTexVert, uiTexFrag, presentFrag;

    // Mapped dynamic instance buffers + texture upload staging buffer
    private MappedBuffer sdfBuffer;
    private MappedBuffer texBuffer;
    private MappedBuffer uploadStaging;
    private MappedBuffer readbackStaging;

    // Offscreen scene + Kawase blur targets
    private OffscreenTargets targets;
    private Swapchain swapchain;
    private int swapchainGenerations;

    // Uploaded FontAtlas pages and arbitrary RGBA textures
    private final Map<Integer, VkTexture> atlasPages = new HashMap<>();
    private final Map<Object, VkTexture> customTextures = new HashMap<>();

    // Scene state for the backdrop pass
    private float backdropTime;
    private float backdropThemeMode; // 0=Sakura, 1=Twilight, 2=Cream
    private boolean swapchainDirty;

    public VulkanUiBackend(long glfwWindow, Path shaderDir) throws IOException {
        this.window = glfwWindow;
        this.shaderDir = shaderDir;
        initVulkan();
        FontAtlas.shared().addEvictionListener(this);
    }

    public void setBackdrop(float timeSec, int themeMode) {
        this.backdropTime = timeSec;
        this.backdropThemeMode = themeMode;
    }

    public void markSwapchainDirty() {
        this.swapchainDirty = true;
    }

    public int swapchainGenerations() {
        return swapchainGenerations;
    }

    public int swapchainWidth() {
        return swapchain == null ? 0 : swapchain.width;
    }

    public int swapchainHeight() {
        return swapchain == null ? 0 : swapchain.height;
    }

    private void initVulkan() throws IOException {
        try (MemoryStack s = stackPush()) {
            PointerBuffer extensions = glfwGetRequiredInstanceExtensions();
            if (extensions == null) throw new IllegalStateException("GLFW Vulkan extensions unavailable");
            VkApplicationInfo app = VkApplicationInfo.calloc(s).sType$Default()
                    .pApplicationName(s.UTF8("MeowClient Vulkan UI"))
                    .apiVersion(VK_API_VERSION_1_0);
            VkInstanceCreateInfo createInfo = VkInstanceCreateInfo.calloc(s).sType$Default()
                    .pApplicationInfo(app)
                    .ppEnabledExtensionNames(extensions);
            PointerBuffer pInst = s.mallocPointer(1);
            check(vkCreateInstance(createInfo, null, pInst), "vkCreateInstance");
            instance = new VkInstance(pInst.get(0), createInfo);

            LongBuffer pSurface = s.mallocLong(1);
            check(glfwCreateWindowSurface(instance, window, null, pSurface), "glfwCreateWindowSurface");
            surface = pSurface.get(0);
        }

        createDevice();
        createSyncAndCommands();
        createLayoutsAndDescriptors();
        createOffscreenRenderPasses();
        loadShadersAndCreatePipelines();

        sdfBuffer = createMappedBuffer(MAX_SDF_INSTANCES * INSTANCE_STRIDE, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
        texBuffer = createMappedBuffer(MAX_TEX_INSTANCES * INSTANCE_STRIDE, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
        uploadStaging = createMappedBuffer(UPLOAD_STAGING_BYTES, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
    }

    private void createDevice() {
        try (MemoryStack s = stackPush()) {
            IntBuffer count = s.ints(0);
            check(vkEnumeratePhysicalDevices(instance, count, null), "count physical devices");
            if (count.get(0) == 0) throw new IllegalStateException("No Vulkan physical devices found");
            PointerBuffer handles = s.mallocPointer(count.get(0));
            check(vkEnumeratePhysicalDevices(instance, count, handles), "enumerate physical devices");

            // Prefer discrete GPU when available.
            VkPhysicalDevice fallbackGpu = null;
            int fallbackFamily = -1;
            for (int i = 0; i < count.get(0); i++) {
                VkPhysicalDevice candidate = new VkPhysicalDevice(handles.get(i), instance);
                int fam = findQueueFamily(candidate);
                if (fam < 0) continue;
                VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(s);
                vkGetPhysicalDeviceProperties(candidate, props);
                if (props.deviceType() == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) {
                    gpu = candidate;
                    queueFamily = fam;
                    System.out.println("Vulkan GPU: " + props.deviceNameString());
                    break;
                }
                if (fallbackGpu == null) {
                    fallbackGpu = candidate;
                    fallbackFamily = fam;
                }
            }
            if (gpu == null) {
                gpu = fallbackGpu;
                queueFamily = fallbackFamily;
                if (gpu != null) {
                    VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(s);
                    vkGetPhysicalDeviceProperties(gpu, props);
                    System.out.println("Vulkan GPU: " + props.deviceNameString());
                }
            }
            if (gpu == null) throw new IllegalStateException("No Vulkan device supports swapchain + graphics/present");

            VkDeviceQueueCreateInfo.Buffer qInfo = VkDeviceQueueCreateInfo.calloc(1, s).sType$Default()
                    .queueFamilyIndex(queueFamily)
                    .pQueuePriorities(s.floats(1.0f));
            VkDeviceCreateInfo devInfo = VkDeviceCreateInfo.calloc(s).sType$Default()
                    .pQueueCreateInfos(qInfo)
                    .ppEnabledExtensionNames(s.pointers(s.UTF8(VK_KHR_SWAPCHAIN_EXTENSION_NAME)));
            PointerBuffer pDev = s.mallocPointer(1);
            check(vkCreateDevice(gpu, devInfo, null, pDev), "vkCreateDevice");
            device = new VkDevice(pDev.get(0), gpu, devInfo);
            vkGetDeviceQueue(device, queueFamily, 0, pDev);
            queue = new VkQueue(pDev.get(0), device);
        }
    }

    private int findQueueFamily(VkPhysicalDevice candidate) {
        try (MemoryStack s = stackPush()) {
            IntBuffer count = s.ints(0);
            check(vkEnumerateDeviceExtensionProperties(candidate, (ByteBuffer) null, count, null), "count ext");
            VkExtensionProperties.Buffer exts = VkExtensionProperties.calloc(count.get(0), s);
            check(vkEnumerateDeviceExtensionProperties(candidate, (ByteBuffer) null, count, exts), "enum ext");
            boolean hasSwapchain = false;
            for (int i = 0; i < count.get(0); i++) {
                if (VK_KHR_SWAPCHAIN_EXTENSION_NAME.equals(exts.get(i).extensionNameString())) {
                    hasSwapchain = true;
                    break;
                }
            }
            if (!hasSwapchain) return -1;
            check(vkGetPhysicalDeviceSurfaceFormatsKHR(candidate, surface, count, null), "surface formats");
            if (count.get(0) == 0) return -1;
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, null);
            VkQueueFamilyProperties.Buffer fams = VkQueueFamilyProperties.calloc(count.get(0), s);
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, fams);
            IntBuffer present = s.ints(0);
            for (int i = 0; i < count.get(0); i++) {
                if ((fams.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) == 0) continue;
                check(vkGetPhysicalDeviceSurfaceSupportKHR(candidate, i, surface, present), "surface support");
                if (present.get(0) == VK_TRUE) return i;
            }
            return -1;
        }
    }

    private void createSyncAndCommands() {
        try (MemoryStack s = stackPush()) {
            LongBuffer out = s.mallocLong(1);
            VkCommandPoolCreateInfo poolInfo = VkCommandPoolCreateInfo.calloc(s).sType$Default()
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT)
                    .queueFamilyIndex(queueFamily);
            check(vkCreateCommandPool(device, poolInfo, null, out), "vkCreateCommandPool");
            commandPool = out.get(0);

            VkCommandBufferAllocateInfo allocInfo = VkCommandBufferAllocateInfo.calloc(s).sType$Default()
                    .commandPool(commandPool)
                    .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                    .commandBufferCount(2);
            PointerBuffer cmds = s.mallocPointer(2);
            check(vkAllocateCommandBuffers(device, allocInfo, cmds), "vkAllocateCommandBuffers");
            frameCmd = new VkCommandBuffer(cmds.get(0), device);
            uploadCmd = new VkCommandBuffer(cmds.get(1), device);

            imageAcquiredSem = createSemaphore(s);
            VkFenceCreateInfo signaled = VkFenceCreateInfo.calloc(s).sType$Default().flags(VK_FENCE_CREATE_SIGNALED_BIT);
            check(vkCreateFence(device, signaled, null, out), "frame fence");
            frameFence = out.get(0);
            VkFenceCreateInfo unsignaled = VkFenceCreateInfo.calloc(s).sType$Default();
            check(vkCreateFence(device, unsignaled, null, out), "upload fence");
            uploadFence = out.get(0);
        }
    }

    private void createLayoutsAndDescriptors() {
        try (MemoryStack s = stackPush()) {
            LongBuffer out = s.mallocLong(1);
            VkSamplerCreateInfo samplerInfo = VkSamplerCreateInfo.calloc(s).sType$Default()
                    .magFilter(VK_FILTER_LINEAR)
                    .minFilter(VK_FILTER_LINEAR)
                    .mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .maxLod(1f);
            check(vkCreateSampler(device, samplerInfo, null, out), "vkCreateSampler");
            linearSampler = out.get(0);

            VkDescriptorSetLayoutBinding.Buffer binding = VkDescriptorSetLayoutBinding.calloc(1, s)
                    .binding(0)
                    .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1)
                    .stageFlags(VK_SHADER_STAGE_FRAGMENT_BIT);
            VkDescriptorSetLayoutCreateInfo setLayoutInfo = VkDescriptorSetLayoutCreateInfo.calloc(s).sType$Default()
                    .pBindings(binding);
            check(vkCreateDescriptorSetLayout(device, setLayoutInfo, null, out), "vkCreateDescriptorSetLayout");
            samplerSetLayout = out.get(0);

            VkDescriptorPoolSize.Buffer poolSize = VkDescriptorPoolSize.calloc(1, s)
                    .type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(MAX_DESCRIPTOR_SETS);
            VkDescriptorPoolCreateInfo descPoolInfo = VkDescriptorPoolCreateInfo.calloc(s).sType$Default()
                    .flags(VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT)
                    .maxSets(MAX_DESCRIPTOR_SETS)
                    .pPoolSizes(poolSize);
            check(vkCreateDescriptorPool(device, descPoolInfo, null, out), "vkCreateDescriptorPool");
            descriptorPool = out.get(0);

            VkPushConstantRange.Buffer fragPush = VkPushConstantRange.calloc(1, s)
                    .stageFlags(VK_SHADER_STAGE_FRAGMENT_BIT).offset(0).size(16);
            check(vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(s).sType$Default()
                    .pPushConstantRanges(fragPush), null, out), "backdrop layout");
            backdropLayout = out.get(0);

            VkPushConstantRange.Buffer vfPush = VkPushConstantRange.calloc(1, s)
                    .stageFlags(VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT).offset(0).size(16);
            check(vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(s).sType$Default()
                    .pSetLayouts(s.longs(samplerSetLayout))
                    .pPushConstantRanges(vfPush), null, out), "sampler+push layout");
            samplerPushLayout = out.get(0);
        }
    }

    private void createOffscreenRenderPasses() {
        offscreenOverwritePass = createColorRenderPass(VK_FORMAT_R8G8B8A8_UNORM,
                VK_ATTACHMENT_LOAD_OP_DONT_CARE, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        offscreenOverlayPass = createColorRenderPass(VK_FORMAT_R8G8B8A8_UNORM,
                VK_ATTACHMENT_LOAD_OP_LOAD, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }

    private long createColorRenderPass(int format, int loadOp, int initialLayout, int finalLayout) {
        try (MemoryStack s = stackPush()) {
            VkAttachmentDescription.Buffer att = VkAttachmentDescription.calloc(1, s)
                    .format(format)
                    .samples(VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(loadOp)
                    .storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                    .stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(initialLayout)
                    .finalLayout(finalLayout);
            VkAttachmentReference.Buffer colorRef = VkAttachmentReference.calloc(1, s)
                    .attachment(0)
                    .layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, s)
                    .pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS)
                    .colorAttachmentCount(1)
                    .pColorAttachments(colorRef);
            VkSubpassDependency.Buffer deps = VkSubpassDependency.calloc(2, s);
            deps.get(0)
                    .srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0)
                    .srcStageMask(VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT)
                    .dstStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT)
                    .srcAccessMask(VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT)
                    .dstAccessMask(VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
            deps.get(1)
                    .srcSubpass(0).dstSubpass(VK_SUBPASS_EXTERNAL)
                    .srcStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT)
                    .dstStageMask(VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT)
                    .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT)
                    .dstAccessMask(VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT);
            VkRenderPassCreateInfo rpInfo = VkRenderPassCreateInfo.calloc(s).sType$Default()
                    .pAttachments(att).pSubpasses(subpass).pDependencies(deps);
            LongBuffer out = s.mallocLong(1);
            check(vkCreateRenderPass(device, rpInfo, null, out), "vkCreateRenderPass");
            return out.get(0);
        }
    }

    private void loadShadersAndCreatePipelines() throws IOException {
        fullscreenVert = compileShader("fullscreen.vert", shaderc_glsl_vertex_shader);
        backdropFrag = compileShader("scene_backdrop.frag", shaderc_glsl_fragment_shader);
        kawaseDownFrag = compileShader("kawase_down.frag", shaderc_glsl_fragment_shader);
        kawaseUpFrag = compileShader("kawase_up.frag", shaderc_glsl_fragment_shader);
        uiSdfVert = compileShader("ui_sdf.vert", shaderc_glsl_vertex_shader);
        uiSdfFrag = compileShader("ui_sdf.frag", shaderc_glsl_fragment_shader);
        uiTexVert = compileShader("ui_tex.vert", shaderc_glsl_vertex_shader);
        uiTexFrag = compileShader("ui_tex.frag", shaderc_glsl_fragment_shader);
        presentFrag = compileShader("present.frag", shaderc_glsl_fragment_shader);

        backdropPipeline = createFullscreenPipeline(fullscreenVert, backdropFrag, backdropLayout, offscreenOverwritePass);
        kawaseDownPipeline = createFullscreenPipeline(fullscreenVert, kawaseDownFrag, samplerPushLayout, offscreenOverwritePass);
        kawaseUpPipeline = createFullscreenPipeline(fullscreenVert, kawaseUpFrag, samplerPushLayout, offscreenOverwritePass);
        uiSdfPipeline = createInstancedUiPipeline(uiSdfVert, uiSdfFrag, false);
        uiTexPipeline = createInstancedUiPipeline(uiTexVert, uiTexFrag, true);
    }

    private long createFullscreenPipeline(long vert, long frag, long layout, long pass) {
        try (MemoryStack s = stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = shaderStages(s, vert, frag);
            VkPipelineColorBlendAttachmentState.Buffer blend = VkPipelineColorBlendAttachmentState.calloc(1, s)
                    .blendEnable(false)
                    .colorWriteMask(0xF);
            VkPipelineDynamicStateCreateInfo dynamicState = VkPipelineDynamicStateCreateInfo.calloc(s).sType$Default()
                    .pDynamicStates(s.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR));
            VkGraphicsPipelineCreateInfo.Buffer info = VkGraphicsPipelineCreateInfo.calloc(1, s).sType$Default()
                    .pStages(stages)
                    .pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(s).sType$Default())
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(s).sType$Default()
                            .topology(VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(s).sType$Default()
                            .viewportCount(1).scissorCount(1))
                    .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(s).sType$Default()
                            .polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE).lineWidth(1f))
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(s).sType$Default()
                            .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(s).sType$Default().pAttachments(blend))
                    .pDynamicState(dynamicState)
                    .layout(layout).renderPass(pass).subpass(0);
            LongBuffer out = s.mallocLong(1);
            check(vkCreateGraphicsPipelines(device, 0, info, null, out), "create fullscreen pipeline");
            return out.get(0);
        }
    }

    private long createInstancedUiPipeline(long vert, long frag, boolean texLayout) {
        try (MemoryStack s = stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = shaderStages(s, vert, frag);
            VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(1, s)
                    .binding(0).stride(INSTANCE_STRIDE).inputRate(VK_VERTEX_INPUT_RATE_INSTANCE);
            VkVertexInputAttributeDescription.Buffer attrs = VkVertexInputAttributeDescription.calloc(4, s);
            attrs.get(0).location(0).binding(0).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(0);
            attrs.get(1).location(1).binding(0).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(16);
            if (texLayout) {
                attrs.get(2).location(2).binding(0).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(32);
                attrs.get(3).location(3).binding(0).format(VK_FORMAT_R32G32B32A32_UINT).offset(48);
            } else {
                attrs.get(2).location(2).binding(0).format(VK_FORMAT_R32G32B32A32_UINT).offset(32);
                attrs.get(3).location(3).binding(0).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(48);
            }
            VkPipelineVertexInputStateCreateInfo vertexInput = VkPipelineVertexInputStateCreateInfo.calloc(s).sType$Default()
                    .pVertexBindingDescriptions(binding)
                    .pVertexAttributeDescriptions(attrs);
            VkPipelineColorBlendAttachmentState.Buffer blend = VkPipelineColorBlendAttachmentState.calloc(1, s)
                    .blendEnable(true)
                    .srcColorBlendFactor(VK_BLEND_FACTOR_SRC_ALPHA)
                    .dstColorBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .colorBlendOp(VK_BLEND_OP_ADD)
                    .srcAlphaBlendFactor(VK_BLEND_FACTOR_ONE)
                    .dstAlphaBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .alphaBlendOp(VK_BLEND_OP_ADD)
                    .colorWriteMask(0xF);
            VkPipelineDynamicStateCreateInfo dynamicState = VkPipelineDynamicStateCreateInfo.calloc(s).sType$Default()
                    .pDynamicStates(s.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR));
            VkGraphicsPipelineCreateInfo.Buffer info = VkGraphicsPipelineCreateInfo.calloc(1, s).sType$Default()
                    .pStages(stages)
                    .pVertexInputState(vertexInput)
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(s).sType$Default()
                            .topology(VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(s).sType$Default()
                            .viewportCount(1).scissorCount(1))
                    .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(s).sType$Default()
                            .polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE).lineWidth(1f))
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(s).sType$Default()
                            .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(s).sType$Default().pAttachments(blend))
                    .pDynamicState(dynamicState)
                    .layout(samplerPushLayout).renderPass(offscreenOverlayPass).subpass(0);
            LongBuffer out = s.mallocLong(1);
            check(vkCreateGraphicsPipelines(device, 0, info, null, out), "create UI pipeline");
            return out.get(0);
        }
    }

    private VkPipelineShaderStageCreateInfo.Buffer shaderStages(MemoryStack s, long vert, long frag) {
        ByteBuffer main = s.UTF8("main");
        VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, s);
        stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vert).pName(main);
        stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(frag).pName(main);
        return stages;
    }

    private long compileShader(String fileName, int kind) throws IOException {
        Path path = shaderDir.resolve(fileName);
        String source = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        long compiler = shaderc_compiler_initialize();
        if (compiler == 0) throw new IllegalStateException("shaderc_compiler_initialize failed");
        try {
            long result = shaderc_compile_into_spv(compiler, source, kind, fileName, "main", 0);
            if (result == 0) throw new IllegalStateException("Shaderc returned null for " + fileName);
            try (MemoryStack s = stackPush()) {
                if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
                    throw new IllegalStateException("Shader " + fileName + " failed:\n" + shaderc_result_get_error_message(result));
                }
                VkShaderModuleCreateInfo info = VkShaderModuleCreateInfo.calloc(s).sType$Default()
                        .pCode(shaderc_result_get_bytes(result));
                LongBuffer out = s.mallocLong(1);
                check(vkCreateShaderModule(device, info, null, out), "vkCreateShaderModule " + fileName);
                return out.get(0);
            } finally {
                shaderc_result_release(result);
            }
        } finally {
            shaderc_compiler_release(compiler);
        }
    }

    /** Registers or updates a custom ARGB texture (e.g. avatar or icon atlas) for OP_TEXTURE_QUAD. */
    public void registerArgbTexture(Object key, int width, int height, int[] argbPixels) {
        if (key == null || argbPixels == null || width <= 0 || height <= 0) return;
        VkTexture existing = customTextures.get(key);
        if (existing != null && (existing.width != width || existing.height != height)) {
            check(vkDeviceWaitIdle(device), "wait before texture replace");
            existing.close();
            existing = null;
        }
        if (existing == null) {
            existing = createTextureImage(width, height);
            customTextures.put(key, existing);
        }
        uploadArgbToTexture(existing, argbPixels, width, height);
    }

    @Override
    public void onPageEvicted(int pageId) {
        VkTexture tex = atlasPages.remove(pageId);
        if (tex != null && device != null) {
            check(vkDeviceWaitIdle(device), "wait before atlas eviction");
            tex.close();
        }
    }

    private void ensureAllTexturesUploaded(UiDrawList list) {
        for (int i = 0; i < list.size(); i++) {
            UiDrawList.Cmd cmd = list.get(i);
            if (cmd.op == UiDrawList.OP_TEXTURE_QUAD && cmd.texture instanceof FontAtlas.Page) {
                FontAtlas.Page page = (FontAtlas.Page) cmd.texture;
                page.syncPixels();
                VkTexture tex = atlasPages.get(page.id);
                if (tex == null) {
                    tex = createTextureImage(FontAtlas.ATLAS_SIZE, FontAtlas.ATLAS_SIZE);
                    atlasPages.put(page.id, tex);
                }
                if (tex.uploadedRevision != page.revision) {
                    uploadArgbToTexture(tex, page.pixels, FontAtlas.ATLAS_SIZE, FontAtlas.ATLAS_SIZE);
                    tex.uploadedRevision = page.revision;
                }
            }
        }
    }

    private VkTexture resolveTexture(Object key) {
        if (key instanceof FontAtlas.Page) {
            return atlasPages.get(((FontAtlas.Page) key).id);
        }
        return customTextures.get(key);
    }

    /** Renders the UI draw list offscreen into {@code sceneImage} and presents it to the window swapchain. */
    @Override
    public void execute(UiDrawList list, UiViewport viewport) {
        presentFrame(list, viewport);
    }

    public boolean presentFrame(UiDrawList list, UiViewport viewport) {
        int fbW = viewport.pixelWidth;
        int fbH = viewport.pixelHeight;
        if (fbW <= 0 || fbH <= 0) return false;
        if (swapchain == null || swapchainDirty || swapchain.width != fbW || swapchain.height != fbH) {
            rebuildSwapchain(fbW, fbH);
        }
        ensureOffscreenTargets(swapchain.width, swapchain.height);
        UiViewport effectiveVp = new UiViewport(
                swapchain.width / viewport.scaleFactor,
                swapchain.height / viewport.scaleFactor,
                swapchain.width, swapchain.height, viewport.scaleFactor);

        try (MemoryStack s = stackPush()) {
            check(vkWaitForFences(device, frameFence, true, Long.MAX_VALUE), "wait frame fence");
            ensureAllTexturesUploaded(list);

            IntBuffer imageIdx = s.mallocInt(1);
            int res = vkAcquireNextImageKHR(device, swapchain.handle, Long.MAX_VALUE, imageAcquiredSem, 0, imageIdx);
            if (res == VK_ERROR_OUT_OF_DATE_KHR) {
                swapchainDirty = true;
                return false;
            }
            if (res == VK_SUBOPTIMAL_KHR) swapchainDirty = true;
            else check(res, "vkAcquireNextImageKHR");

            int img = imageIdx.get(0);
            check(vkResetCommandBuffer(frameCmd, 0), "reset frameCmd");
            recordFrameCommands(frameCmd, list, effectiveVp, img, s);

            check(vkResetFences(device, frameFence), "reset frameFence");
            VkSubmitInfo submit = VkSubmitInfo.calloc(s).sType$Default()
                    .waitSemaphoreCount(1)
                    .pWaitSemaphores(s.longs(imageAcquiredSem))
                    .pWaitDstStageMask(s.ints(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT))
                    .pCommandBuffers(s.pointers(frameCmd.address()))
                    .pSignalSemaphores(s.longs(swapchain.renderFinished[img]));
            check(vkQueueSubmit(queue, submit, frameFence), "vkQueueSubmit");

            VkPresentInfoKHR present = VkPresentInfoKHR.calloc(s).sType$Default()
                    .pWaitSemaphores(s.longs(swapchain.renderFinished[img]))
                    .swapchainCount(1)
                    .pSwapchains(s.longs(swapchain.handle))
                    .pImageIndices(imageIdx);
            res = vkQueuePresentKHR(queue, present);
            if (res == VK_ERROR_OUT_OF_DATE_KHR || res == VK_SUBOPTIMAL_KHR) {
                swapchainDirty = true;
                return res == VK_SUBOPTIMAL_KHR;
            }
            check(res, "vkQueuePresentKHR");
            return true;
        }
    }

    /**
     * Renders the backdrop + Kawase blur + {@link UiDrawList} purely offscreen and reads back
     * exact composited pixels into a {@link BufferedImage} for automated visual verification.
     */
    public BufferedImage renderOffscreenReadback(UiDrawList list, UiViewport viewport) {
        int w = viewport.pixelWidth;
        int h = viewport.pixelHeight;
        check(vkDeviceWaitIdle(device), "wait before offscreen readback");
        ensureOffscreenTargets(w, h);
        ensureAllTexturesUploaded(list);

        int byteCount = w * h * 4;
        if (readbackStaging == null || readbackStaging.size < byteCount) {
            if (readbackStaging != null) readbackStaging.close();
            readbackStaging = createMappedBuffer(byteCount, VK_BUFFER_USAGE_TRANSFER_DST_BIT);
        }

        try (MemoryStack s = stackPush()) {
            check(vkResetCommandBuffer(frameCmd, 0), "reset offscreen cmd");
            recordFrameCommands(frameCmd, list, viewport, -1, s);

            // Transition sceneImage from SHADER_READ_ONLY_OPTIMAL -> TRANSFER_SRC_OPTIMAL, copy, restore.
            // Re-open uploadCmd for clean barrier+copy after frameCmd finishes, or append right before end!
            check(vkResetFences(device, frameFence), "reset frameFence");
            VkSubmitInfo submit = VkSubmitInfo.calloc(s).sType$Default()
                    .pCommandBuffers(s.pointers(frameCmd.address()));
            check(vkQueueSubmit(queue, submit, frameFence), "submit offscreen frame");
            check(vkWaitForFences(device, frameFence, true, Long.MAX_VALUE), "wait offscreen frame");

            // Copy sceneImage to host-visible readbackStaging.
            check(vkResetCommandBuffer(uploadCmd, 0), "reset readback cmd");
            check(vkBeginCommandBuffer(uploadCmd, VkCommandBufferBeginInfo.calloc(s).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "begin readback");
            imageBarrier(uploadCmd, targets.sceneImage,
                    VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    VK_ACCESS_SHADER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT,
                    VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, s);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, s);
            region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.imageExtent().set(w, h, 1);
            vkCmdCopyImageToBuffer(uploadCmd, targets.sceneImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    readbackStaging.buffer, region);
            imageBarrier(uploadCmd, targets.sceneImage,
                    VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, s);
            check(vkEndCommandBuffer(uploadCmd), "end readback");

            check(vkResetFences(device, uploadFence), "reset uploadFence");
            check(vkQueueSubmit(queue, VkSubmitInfo.calloc(s).sType$Default()
                    .pCommandBuffers(s.pointers(uploadCmd.address())), uploadFence), "submit readback");
            check(vkWaitForFences(device, uploadFence, true, Long.MAX_VALUE), "wait readback");
        }

        ByteBuffer buf = readbackStaging.view;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            int base = y * w * 4;
            for (int x = 0; x < w; x++) {
                int i = base + x * 4;
                int r = buf.get(i) & 0xFF;
                int g = buf.get(i + 1) & 0xFF;
                int b = buf.get(i + 2) & 0xFF;
                row[x] = (r << 16) | (g << 8) | b;
            }
            img.setRGB(0, y, w, 1, row, 0, w);
        }
        return img;
    }

    private void recordFrameCommands(VkCommandBuffer cmd, UiDrawList list, UiViewport viewport, int swapchainImageIdx, MemoryStack s) {
        check(vkBeginCommandBuffer(cmd, VkCommandBufferBeginInfo.calloc(s).sType$Default()
                .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "vkBeginCommandBuffer");

        int w = targets.width, h = targets.height;
        ByteBuffer push = s.malloc(16);

        // Pass 1: Procedural scenic backdrop -> sceneImage
        beginPass(cmd, offscreenOverwritePass, targets.sceneFb, w, h, s);
        setDynamicViewportScissor(cmd, w, h, s);
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, backdropPipeline);
        push.putFloat(0, w).putFloat(4, h).putFloat(8, backdropTime).putFloat(12, backdropThemeMode);
        vkCmdPushConstants(cmd, backdropLayout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, push);
        vkCmdDraw(cmd, 3, 1, 0, 0);
        vkCmdEndRenderPass(cmd);

        // Pass 2: Dual Kawase Blur (scene -> half -> quarter -> half)
        boolean needsBlur = false;
        float blurStrength = 5.0f;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).op == UiDrawList.OP_BLUR_RECT) {
                needsBlur = true;
                blurStrength = Math.max(1f, list.get(i).param);
                break;
            }
        }
        if (needsBlur) {
            float offset = Math.max(1.0f, Math.min(4.5f, blurStrength * 0.45f));
            // 2a: scene -> blurHalf
            runBlurPass(cmd, kawaseDownPipeline, targets.sceneSet, targets.halfFb, targets.halfW, targets.halfH,
                    0.5f / w, 0.5f / h, offset, push, s);
            // 2b: blurHalf -> blurQuarter
            runBlurPass(cmd, kawaseDownPipeline, targets.halfSet, targets.quarterFb, targets.quarterW, targets.quarterH,
                    0.5f / targets.halfW, 0.5f / targets.halfH, offset * 1.15f, push, s);
            // 2c: blurQuarter -> blurHalf (upsample)
            runBlurPass(cmd, kawaseUpPipeline, targets.quarterSet, targets.halfFb, targets.halfW, targets.halfH,
                    0.5f / targets.quarterW, 0.5f / targets.quarterH, offset * 1.15f, push, s);
        }

        // Pass 3: UI Overlay over sceneImage (consumes UiDrawList with instanced SDF + FontAtlas + dynamic scissor)
        beginPass(cmd, offscreenOverlayPass, targets.sceneFb, w, h, s);
        setDynamicViewportScissor(cmd, w, h, s);
        recordDrawList(cmd, list, viewport, w, h, push, s);
        vkCmdEndRenderPass(cmd);

        // Pass 4: Present sceneImage -> Swapchain (skipped in pure offscreen readback)
        if (swapchainImageIdx >= 0 && swapchain != null) {
            beginPass(cmd, swapchain.presentPass, swapchain.framebuffers[swapchainImageIdx], swapchain.width, swapchain.height, s);
            setDynamicViewportScissor(cmd, swapchain.width, swapchain.height, s);
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, swapchain.presentPipeline);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, samplerPushLayout, 0,
                    s.longs(targets.sceneSet), null);
            push.putFloat(0, swapchain.isSrgb ? 1.0f : 0.0f).putFloat(4, 0f).putFloat(8, 0f).putFloat(12, 0f);
            vkCmdPushConstants(cmd, samplerPushLayout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, push);
            vkCmdDraw(cmd, 3, 1, 0, 0);
            vkCmdEndRenderPass(cmd);
        }

        check(vkEndCommandBuffer(cmd), "vkEndCommandBuffer");
    }

    private void runBlurPass(VkCommandBuffer cmd, long pipeline, long srcSet, long dstFb, int dstW, int dstH,
                             float halfX, float halfY, float offset, ByteBuffer push, MemoryStack s) {
        beginPass(cmd, offscreenOverwritePass, dstFb, dstW, dstH, s);
        setDynamicViewportScissor(cmd, dstW, dstH, s);
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, samplerPushLayout, 0, s.longs(srcSet), null);
        push.putFloat(0, halfX).putFloat(4, halfY).putFloat(8, offset).putFloat(12, 0f);
        vkCmdPushConstants(cmd, samplerPushLayout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, push);
        vkCmdDraw(cmd, 3, 1, 0, 0);
        vkCmdEndRenderPass(cmd);
    }

    private void recordDrawList(VkCommandBuffer cmd, UiDrawList list, UiViewport viewport, int fbW, int fbH,
                                ByteBuffer push, MemoryStack s) {
        push.putFloat(0, viewport.logicalWidth)
                .putFloat(4, viewport.logicalHeight)
                .putFloat(8, viewport.pixelSize())
                .putFloat(12, 0f);

        int sdfCount = 0;
        int texCount = 0;
        long activePipeline = 0;
        long activeSet = 0;

        ByteBuffer sdfOut = sdfBuffer.view;
        ByteBuffer texOut = texBuffer.view;
        int n = list.size();
        int i = 0;

        while (i < n) {
            UiDrawList.Cmd c = list.get(i);
            if (c.op == UiDrawList.OP_CLIP) {
                VkRect2D.Buffer sc = VkRect2D.calloc(1, s);
                if (c.clipEnabled) {
                    int sx = clampInt(Math.round(c.x * viewport.scaleFactor), 0, fbW);
                    int sy = clampInt(Math.round(c.y * viewport.scaleFactor), 0, fbH);
                    int ex = clampInt(Math.round((c.x + c.w) * viewport.scaleFactor), sx, fbW);
                    int ey = clampInt(Math.round((c.y + c.h) * viewport.scaleFactor), sy, fbH);
                    sc.offset().set(sx, sy);
                    sc.extent().set(Math.max(0, ex - sx), Math.max(0, ey - sy));
                } else {
                    sc.offset().set(0, 0);
                    sc.extent().set(fbW, fbH);
                }
                vkCmdSetScissor(cmd, 0, sc);
                i++;
                continue;
            }

            if (c.op == UiDrawList.OP_SDF_RECT || c.op == UiDrawList.OP_BLUR_RECT || c.op == UiDrawList.OP_LINE) {
                int batchStart = sdfCount;
                while (i < n && sdfCount < MAX_SDF_INSTANCES) {
                    UiDrawList.Cmd cur = list.get(i);
                    if (cur.op != UiDrawList.OP_SDF_RECT && cur.op != UiDrawList.OP_BLUR_RECT && cur.op != UiDrawList.OP_LINE) {
                        break;
                    }
                    int off = sdfCount * INSTANCE_STRIDE;
                    sdfOut.putFloat(off, cur.x);
                    sdfOut.putFloat(off + 4, cur.y);
                    sdfOut.putFloat(off + 8, cur.w);
                    sdfOut.putFloat(off + 12, cur.h);
                    sdfOut.putFloat(off + 16, cur.rTL);
                    sdfOut.putFloat(off + 20, cur.rTR);
                    sdfOut.putFloat(off + 24, cur.rBR);
                    sdfOut.putFloat(off + 28, cur.rBL);
                    if (cur.op == UiDrawList.OP_LINE) {
                        sdfOut.putInt(off + 32, cur.cTL);
                        sdfOut.putInt(off + 36, cur.cTR);
                        sdfOut.putInt(off + 40, cur.cTR);
                        sdfOut.putInt(off + 44, cur.cTL);
                        sdfOut.putFloat(off + 48, cur.param);
                        sdfOut.putFloat(off + 52, 2.0f);
                    } else if (cur.op == UiDrawList.OP_BLUR_RECT) {
                        sdfOut.putInt(off + 32, cur.cTL);
                        sdfOut.putInt(off + 36, cur.cTL);
                        sdfOut.putInt(off + 40, cur.cTL);
                        sdfOut.putInt(off + 44, cur.cTL);
                        sdfOut.putFloat(off + 48, 0.0f);
                        sdfOut.putFloat(off + 52, 1.0f);
                    } else {
                        sdfOut.putInt(off + 32, cur.cTL);
                        sdfOut.putInt(off + 36, cur.cTR);
                        sdfOut.putInt(off + 40, cur.cBR);
                        sdfOut.putInt(off + 44, cur.cBL);
                        sdfOut.putFloat(off + 48, cur.param);
                        sdfOut.putFloat(off + 52, 0.0f);
                    }
                    sdfOut.putFloat(off + 56, 0f);
                    sdfOut.putFloat(off + 60, 0f);
                    sdfCount++;
                    i++;
                }
                int batchSize = sdfCount - batchStart;
                if (batchSize > 0) {
                    if (activePipeline != uiSdfPipeline) {
                        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, uiSdfPipeline);
                        vkCmdBindVertexBuffers(cmd, 0, s.longs(sdfBuffer.buffer), s.longs(0));
                        vkCmdPushConstants(cmd, samplerPushLayout,
                                VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, push);
                        activePipeline = uiSdfPipeline;
                        activeSet = 0;
                    }
                    if (activeSet != targets.halfSet) {
                        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, samplerPushLayout, 0,
                                s.longs(targets.halfSet), null);
                        activeSet = targets.halfSet;
                    }
                    vkCmdDraw(cmd, 6, batchSize, 0, batchStart);
                }
                continue;
            }

            if (c.op == UiDrawList.OP_TEXTURE_QUAD) {
                VkTexture tex = resolveTexture(c.texture);
                if (tex == null) {
                    i++;
                    continue;
                }
                int batchStart = texCount;
                while (i < n && texCount < MAX_TEX_INSTANCES) {
                    UiDrawList.Cmd cur = list.get(i);
                    if (cur.op != UiDrawList.OP_TEXTURE_QUAD) break;
                    if (resolveTexture(cur.texture) != tex) break;
                    int off = texCount * INSTANCE_STRIDE;
                    texOut.putFloat(off, cur.x);
                    texOut.putFloat(off + 4, cur.y);
                    texOut.putFloat(off + 8, cur.w);
                    texOut.putFloat(off + 12, cur.h);
                    texOut.putFloat(off + 16, cur.u0);
                    texOut.putFloat(off + 20, cur.v0);
                    texOut.putFloat(off + 24, cur.u1);
                    texOut.putFloat(off + 28, cur.v1);
                    texOut.putFloat(off + 32, cur.rTL);
                    texOut.putFloat(off + 36, cur.rTR);
                    texOut.putFloat(off + 40, cur.rBR);
                    texOut.putFloat(off + 44, cur.rBL);
                    texOut.putInt(off + 48, cur.cTL);
                    texOut.putInt(off + 52, 0);
                    texOut.putInt(off + 56, 0);
                    texOut.putInt(off + 60, 0);
                    texCount++;
                    i++;
                }
                int batchSize = texCount - batchStart;
                if (batchSize > 0) {
                    if (activePipeline != uiTexPipeline) {
                        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, uiTexPipeline);
                        vkCmdBindVertexBuffers(cmd, 0, s.longs(texBuffer.buffer), s.longs(0));
                        vkCmdPushConstants(cmd, samplerPushLayout,
                                VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, push);
                        activePipeline = uiTexPipeline;
                        activeSet = 0;
                    }
                    if (activeSet != tex.descriptorSet) {
                        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, samplerPushLayout, 0,
                                s.longs(tex.descriptorSet), null);
                        activeSet = tex.descriptorSet;
                    }
                    vkCmdDraw(cmd, 6, batchSize, 0, batchStart);
                }
                continue;
            }
            i++;
        }
    }

    private void beginPass(VkCommandBuffer cmd, long pass, long framebuffer, int w, int h, MemoryStack s) {
        VkRenderPassBeginInfo begin = VkRenderPassBeginInfo.calloc(s).sType$Default()
                .renderPass(pass).framebuffer(framebuffer);
        begin.renderArea().extent().set(w, h);
        vkCmdBeginRenderPass(cmd, begin, VK_SUBPASS_CONTENTS_INLINE);
    }

    private void setDynamicViewportScissor(VkCommandBuffer cmd, int w, int h, MemoryStack s) {
        VkViewport.Buffer vp = VkViewport.calloc(1, s).width(w).height(h).minDepth(0f).maxDepth(1f);
        VkRect2D.Buffer sc = VkRect2D.calloc(1, s);
        sc.extent().set(w, h);
        vkCmdSetViewport(cmd, 0, vp);
        vkCmdSetScissor(cmd, 0, sc);
    }

    private void ensureOffscreenTargets(int w, int h) {
        if (targets != null && targets.width == w && targets.height == h) return;
        check(vkDeviceWaitIdle(device), "wait before offscreen rebuild");
        if (targets != null) targets.close();
        targets = new OffscreenTargets(w, h);
    }

    private void rebuildSwapchain(int fbW, int fbH) {
        check(vkDeviceWaitIdle(device), "wait before swapchain rebuild");
        if (swapchain != null) swapchain.close();
        swapchain = new Swapchain(fbW, fbH);
        swapchainDirty = false;
        swapchainGenerations++;
    }

    // ==================== Resource Helpers ====================

    private MappedBuffer createMappedBuffer(int sizeBytes, int usage) {
        try (MemoryStack s = stackPush()) {
            VkBufferCreateInfo bInfo = VkBufferCreateInfo.calloc(s).sType$Default()
                    .size(sizeBytes).usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
            LongBuffer out = s.mallocLong(1);
            check(vkCreateBuffer(device, bInfo, null, out), "vkCreateBuffer");
            long buf = out.get(0);

            VkMemoryRequirements req = VkMemoryRequirements.calloc(s);
            vkGetBufferMemoryRequirements(device, buf, req);
            int memType = findMemoryType(req.memoryTypeBits(),
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            VkMemoryAllocateInfo alloc = VkMemoryAllocateInfo.calloc(s).sType$Default()
                    .allocationSize(req.size()).memoryTypeIndex(memType);
            check(vkAllocateMemory(device, alloc, null, out), "vkAllocateMemory buffer");
            long mem = out.get(0);
            check(vkBindBufferMemory(device, buf, mem, 0), "vkBindBufferMemory");

            PointerBuffer pMap = s.mallocPointer(1);
            check(vkMapMemory(device, mem, 0, sizeBytes, 0, pMap), "vkMapMemory");
            ByteBuffer view = MemoryUtil.memByteBuffer(pMap.get(0), sizeBytes).order(ByteOrder.nativeOrder());
            return new MappedBuffer(buf, mem, sizeBytes, view);
        }
    }

    private VkTexture createTextureImage(int w, int h) {
        try (MemoryStack s = stackPush()) {
            LongBuffer out = s.mallocLong(1);
            VkImageCreateInfo imgInfo = VkImageCreateInfo.calloc(s).sType$Default()
                    .imageType(VK_IMAGE_TYPE_2D)
                    .format(VK_FORMAT_R8G8B8A8_UNORM)
                    .mipLevels(1).arrayLayers(1)
                    .samples(VK_SAMPLE_COUNT_1_BIT)
                    .tiling(VK_IMAGE_TILING_OPTIMAL)
                    .usage(VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
            imgInfo.extent().set(w, h, 1);
            check(vkCreateImage(device, imgInfo, null, out), "vkCreateImage texture");
            long image = out.get(0);

            VkMemoryRequirements req = VkMemoryRequirements.calloc(s);
            vkGetImageMemoryRequirements(device, image, req);
            int memType = findMemoryType(req.memoryTypeBits(), VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            check(vkAllocateMemory(device, VkMemoryAllocateInfo.calloc(s).sType$Default()
                    .allocationSize(req.size()).memoryTypeIndex(memType), null, out), "alloc texture");
            long mem = out.get(0);
            check(vkBindImageMemory(device, image, mem, 0), "bind texture");

            long view = createImageView(image, VK_FORMAT_R8G8B8A8_UNORM, s);
            long set = allocateSamplerSet(view, s);
            return new VkTexture(image, mem, view, set, w, h);
        }
    }

    private void uploadArgbToTexture(VkTexture tex, int[] argb, int w, int h) {
        int needed = w * h * 4;
        if (needed > uploadStaging.size) {
            throw new IllegalArgumentException("Texture exceeds staging buffer: " + w + "x" + h);
        }
        ByteBuffer dst = uploadStaging.view;
        for (int i = 0; i < w * h; i++) {
            int c = argb[i];
            int o = i * 4;
            dst.put(o, (byte) ((c >> 16) & 0xFF));
            dst.put(o + 1, (byte) ((c >> 8) & 0xFF));
            dst.put(o + 2, (byte) (c & 0xFF));
            dst.put(o + 3, (byte) ((c >>> 24) & 0xFF));
        }
        try (MemoryStack s = stackPush()) {
            check(vkResetCommandBuffer(uploadCmd, 0), "reset uploadCmd");
            check(vkBeginCommandBuffer(uploadCmd, VkCommandBufferBeginInfo.calloc(s).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "begin uploadCmd");
            imageBarrier(uploadCmd, tex.image,
                    VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    0, VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, s);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, s);
            region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.imageExtent().set(w, h, 1);
            vkCmdCopyBufferToImage(uploadCmd, uploadStaging.buffer, tex.image,
                    VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
            imageBarrier(uploadCmd, tex.image,
                    VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, s);
            check(vkEndCommandBuffer(uploadCmd), "end uploadCmd");

            check(vkResetFences(device, uploadFence), "reset uploadFence");
            check(vkQueueSubmit(queue, VkSubmitInfo.calloc(s).sType$Default()
                    .pCommandBuffers(s.pointers(uploadCmd.address())), uploadFence), "submit texture upload");
            check(vkWaitForFences(device, uploadFence, true, Long.MAX_VALUE), "wait texture upload");
        }
    }

    private void imageBarrier(VkCommandBuffer cmd, long image, int oldLayout, int newLayout,
                              int srcAccess, int dstAccess, int srcStage, int dstStage, MemoryStack s) {
        VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, s).sType$Default()
                .oldLayout(oldLayout).newLayout(newLayout)
                .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                .dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                .image(image)
                .srcAccessMask(srcAccess).dstAccessMask(dstAccess);
        barrier.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
        vkCmdPipelineBarrier(cmd, srcStage, dstStage, 0, null, null, barrier);
    }

    private long createImageView(long image, int format, MemoryStack s) {
        VkImageViewCreateInfo info = VkImageViewCreateInfo.calloc(s).sType$Default()
                .image(image).viewType(VK_IMAGE_VIEW_TYPE_2D).format(format);
        info.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
        LongBuffer out = s.mallocLong(1);
        check(vkCreateImageView(device, info, null, out), "vkCreateImageView");
        return out.get(0);
    }

    private long allocateSamplerSet(long imageView, MemoryStack s) {
        VkDescriptorSetAllocateInfo alloc = VkDescriptorSetAllocateInfo.calloc(s).sType$Default()
                .descriptorPool(descriptorPool)
                .pSetLayouts(s.longs(samplerSetLayout));
        LongBuffer out = s.mallocLong(1);
        check(vkAllocateDescriptorSets(device, alloc, out), "vkAllocateDescriptorSets");
        long set = out.get(0);
        VkDescriptorImageInfo.Buffer imgInfo = VkDescriptorImageInfo.calloc(1, s)
                .sampler(linearSampler)
                .imageView(imageView)
                .imageLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, s).sType$Default()
                .dstSet(set).dstBinding(0)
                .descriptorCount(1)
                .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                .pImageInfo(imgInfo);
        vkUpdateDescriptorSets(device, write, null);
        return set;
    }

    private long createFramebuffer(long pass, long view, int w, int h, MemoryStack s) {
        VkFramebufferCreateInfo fb = VkFramebufferCreateInfo.calloc(s).sType$Default()
                .renderPass(pass).pAttachments(s.longs(view)).width(w).height(h).layers(1);
        LongBuffer out = s.mallocLong(1);
        check(vkCreateFramebuffer(device, fb, null, out), "vkCreateFramebuffer");
        return out.get(0);
    }

    private long createSemaphore(MemoryStack s) {
        LongBuffer out = s.mallocLong(1);
        check(vkCreateSemaphore(device, VkSemaphoreCreateInfo.calloc(s).sType$Default(), null, out), "vkCreateSemaphore");
        return out.get(0);
    }

    private int findMemoryType(int typeFilter, int requiredProps) {
        try (MemoryStack s = stackPush()) {
            VkPhysicalDeviceMemoryProperties props = VkPhysicalDeviceMemoryProperties.calloc(s);
            vkGetPhysicalDeviceMemoryProperties(gpu, props);
            for (int i = 0; i < props.memoryTypeCount(); i++) {
                if ((typeFilter & (1 << i)) != 0
                        && (props.memoryTypes(i).propertyFlags() & requiredProps) == requiredProps) {
                    return i;
                }
            }
            throw new IllegalStateException("No matching Vulkan memory type for flags " + requiredProps);
        }
    }

    private final class OffscreenTargets implements AutoCloseable {
        final int width, height, halfW, halfH, quarterW, quarterH;
        final long sceneImage, sceneMem, sceneView, sceneFb, sceneSet;
        final long halfImage, halfMem, halfView, halfFb, halfSet;
        final long quarterImage, quarterMem, quarterView, quarterFb, quarterSet;

        OffscreenTargets(int w, int h) {
            this.width = w;
            this.height = h;
            this.halfW = Math.max(1, w / 2);
            this.halfH = Math.max(1, h / 2);
            this.quarterW = Math.max(1, w / 4);
            this.quarterH = Math.max(1, h / 4);
            try (MemoryStack s = stackPush()) {
                long[] sc = makeColorImage(w, h, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT, s);
                sceneImage = sc[0]; sceneMem = sc[1];
                sceneView = createImageView(sceneImage, VK_FORMAT_R8G8B8A8_UNORM, s);
                sceneFb = createFramebuffer(offscreenOverwritePass, sceneView, w, h, s);
                sceneSet = allocateSamplerSet(sceneView, s);

                long[] hf = makeColorImage(halfW, halfH, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, s);
                halfImage = hf[0]; halfMem = hf[1];
                halfView = createImageView(halfImage, VK_FORMAT_R8G8B8A8_UNORM, s);
                halfFb = createFramebuffer(offscreenOverwritePass, halfView, halfW, halfH, s);
                halfSet = allocateSamplerSet(halfView, s);

                long[] qt = makeColorImage(quarterW, quarterH, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, s);
                quarterImage = qt[0]; quarterMem = qt[1];
                quarterView = createImageView(quarterImage, VK_FORMAT_R8G8B8A8_UNORM, s);
                quarterFb = createFramebuffer(offscreenOverwritePass, quarterView, quarterW, quarterH, s);
                quarterSet = allocateSamplerSet(quarterView, s);
            }
        }

        private long[] makeColorImage(int w, int h, int usage, MemoryStack s) {
            VkImageCreateInfo info = VkImageCreateInfo.calloc(s).sType$Default()
                    .imageType(VK_IMAGE_TYPE_2D)
                    .format(VK_FORMAT_R8G8B8A8_UNORM)
                    .mipLevels(1).arrayLayers(1)
                    .samples(VK_SAMPLE_COUNT_1_BIT)
                    .tiling(VK_IMAGE_TILING_OPTIMAL)
                    .usage(usage)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
            info.extent().set(w, h, 1);
            LongBuffer out = s.mallocLong(1);
            check(vkCreateImage(device, info, null, out), "vkCreateImage target");
            long img = out.get(0);
            VkMemoryRequirements req = VkMemoryRequirements.calloc(s);
            vkGetImageMemoryRequirements(device, img, req);
            int memType = findMemoryType(req.memoryTypeBits(), VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            check(vkAllocateMemory(device, VkMemoryAllocateInfo.calloc(s).sType$Default()
                    .allocationSize(req.size()).memoryTypeIndex(memType), null, out), "alloc target");
            long mem = out.get(0);
            check(vkBindImageMemory(device, img, mem, 0), "bind target");
            return new long[]{img, mem};
        }

        @Override
        public void close() {
            try (MemoryStack s = stackPush()) {
                vkFreeDescriptorSets(device, descriptorPool, s.longs(sceneSet, halfSet, quarterSet));
            }
            vkDestroyFramebuffer(device, quarterFb, null);
            vkDestroyFramebuffer(device, halfFb, null);
            vkDestroyFramebuffer(device, sceneFb, null);
            vkDestroyImageView(device, quarterView, null);
            vkDestroyImageView(device, halfView, null);
            vkDestroyImageView(device, sceneView, null);
            vkDestroyImage(device, quarterImage, null);
            vkDestroyImage(device, halfImage, null);
            vkDestroyImage(device, sceneImage, null);
            vkFreeMemory(device, quarterMem, null);
            vkFreeMemory(device, halfMem, null);
            vkFreeMemory(device, sceneMem, null);
        }
    }

    private final class Swapchain implements AutoCloseable {
        final int width, height, format;
        final boolean isSrgb;
        final long handle, presentPass, presentPipeline;
        final long[] views, framebuffers, renderFinished;

        Swapchain(int fbW, int fbH) {
            try (MemoryStack s = stackPush()) {
                VkSurfaceCapabilitiesKHR caps = VkSurfaceCapabilitiesKHR.calloc(s);
                check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(gpu, surface, caps), "surface caps");
                IntBuffer count = s.ints(0);
                check(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, count, null), "count formats");
                VkSurfaceFormatKHR.Buffer formats = VkSurfaceFormatKHR.calloc(count.get(0), s);
                check(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, count, formats), "enum formats");

                VkSurfaceFormatKHR chosen = formats.get(0);
                for (int i = 0; i < count.get(0); i++) {
                    VkSurfaceFormatKHR cand = formats.get(i);
                    if (cand.format() == VK_FORMAT_B8G8R8A8_UNORM) {
                        chosen = cand;
                        break;
                    }
                    if (cand.format() == VK_FORMAT_B8G8R8A8_SRGB && cand.colorSpace() == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
                        chosen = cand;
                    }
                }
                format = chosen.format() == VK_FORMAT_UNDEFINED ? VK_FORMAT_B8G8R8A8_UNORM : chosen.format();
                isSrgb = format == VK_FORMAT_B8G8R8A8_SRGB || format == VK_FORMAT_R8G8B8A8_SRGB;

                int w = caps.currentExtent().width();
                int h = caps.currentExtent().height();
                if (w == -1) {
                    w = clampInt(fbW, caps.minImageExtent().width(), caps.maxImageExtent().width());
                    h = clampInt(fbH, caps.minImageExtent().height(), caps.maxImageExtent().height());
                }
                this.width = w;
                this.height = h;

                int images = caps.minImageCount() + 1;
                if (caps.maxImageCount() != 0) images = Math.min(images, caps.maxImageCount());
                int alpha = (caps.supportedCompositeAlpha() & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR) != 0
                        ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR : Integer.lowestOneBit(caps.supportedCompositeAlpha());

                VkSwapchainCreateInfoKHR info = VkSwapchainCreateInfoKHR.calloc(s).sType$Default()
                        .surface(surface)
                        .minImageCount(images)
                        .imageFormat(format)
                        .imageColorSpace(chosen.colorSpace())
                        .imageArrayLayers(1)
                        .imageUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)
                        .imageSharingMode(VK_SHARING_MODE_EXCLUSIVE)
                        .preTransform(caps.currentTransform())
                        .compositeAlpha(alpha)
                        .presentMode(VK_PRESENT_MODE_FIFO_KHR)
                        .clipped(true);
                info.imageExtent().set(width, height);
                LongBuffer out = s.mallocLong(1);
                check(vkCreateSwapchainKHR(device, info, null, out), "vkCreateSwapchainKHR");
                handle = out.get(0);

                check(vkGetSwapchainImagesKHR(device, handle, count, null), "count swap images");
                LongBuffer imgs = s.mallocLong(count.get(0));
                check(vkGetSwapchainImagesKHR(device, handle, count, imgs), "get swap images");

                presentPass = createColorRenderPass(format, VK_ATTACHMENT_LOAD_OP_DONT_CARE,
                        VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
                presentPipeline = createFullscreenPipeline(fullscreenVert, presentFrag, samplerPushLayout, presentPass);

                views = new long[count.get(0)];
                framebuffers = new long[views.length];
                renderFinished = new long[views.length];
                for (int i = 0; i < views.length; i++) {
                    views[i] = createImageView(imgs.get(i), format, s);
                    framebuffers[i] = createFramebuffer(presentPass, views[i], width, height, s);
                    renderFinished[i] = createSemaphore(s);
                }
            }
        }

        @Override
        public void close() {
            if (presentPipeline != 0) vkDestroyPipeline(device, presentPipeline, null);
            for (long fb : framebuffers) if (fb != 0) vkDestroyFramebuffer(device, fb, null);
            if (presentPass != 0) vkDestroyRenderPass(device, presentPass, null);
            for (long v : views) if (v != 0) vkDestroyImageView(device, v, null);
            for (long sem : renderFinished) if (sem != 0) vkDestroySemaphore(device, sem, null);
            if (handle != 0) vkDestroySwapchainKHR(device, handle, null);
        }
    }

    private final class MappedBuffer implements AutoCloseable {
        final long buffer, memory;
        final int size;
        final ByteBuffer view;

        MappedBuffer(long buffer, long memory, int size, ByteBuffer view) {
            this.buffer = buffer;
            this.memory = memory;
            this.size = size;
            this.view = view;
        }

        @Override
        public void close() {
            vkUnmapMemory(device, memory);
            vkDestroyBuffer(device, buffer, null);
            vkFreeMemory(device, memory, null);
        }
    }

    private final class VkTexture implements AutoCloseable {
        final long image, memory, view, descriptorSet;
        final int width, height;
        int uploadedRevision = -1;

        VkTexture(long image, long memory, long view, long descriptorSet, int width, int height) {
            this.image = image;
            this.memory = memory;
            this.view = view;
            this.descriptorSet = descriptorSet;
            this.width = width;
            this.height = height;
        }

        @Override
        public void close() {
            try (MemoryStack s = stackPush()) {
                vkFreeDescriptorSets(device, descriptorPool, s.longs(descriptorSet));
            }
            vkDestroyImageView(device, view, null);
            vkDestroyImage(device, image, null);
            vkFreeMemory(device, memory, null);
        }
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void check(int result, String op) {
        if (result != VK_SUCCESS) throw new IllegalStateException(op + " failed: VkResult " + result);
    }

    @Override
    public void dispose() {
        close();
    }

    @Override
    public void close() {
        FontAtlas.shared().removeEvictionListener(this);
        if (device != null) {
            vkDeviceWaitIdle(device);
            for (VkTexture t : atlasPages.values()) t.close();
            atlasPages.clear();
            for (VkTexture t : customTextures.values()) t.close();
            customTextures.clear();
            if (swapchain != null) { swapchain.close(); swapchain = null; }
            if (targets != null) { targets.close(); targets = null; }
            if (readbackStaging != null) { readbackStaging.close(); readbackStaging = null; }
            if (uploadStaging != null) { uploadStaging.close(); uploadStaging = null; }
            if (texBuffer != null) { texBuffer.close(); texBuffer = null; }
            if (sdfBuffer != null) { sdfBuffer.close(); sdfBuffer = null; }
            if (uiTexPipeline != 0) vkDestroyPipeline(device, uiTexPipeline, null);
            if (uiSdfPipeline != 0) vkDestroyPipeline(device, uiSdfPipeline, null);
            if (kawaseUpPipeline != 0) vkDestroyPipeline(device, kawaseUpPipeline, null);
            if (kawaseDownPipeline != 0) vkDestroyPipeline(device, kawaseDownPipeline, null);
            if (backdropPipeline != 0) vkDestroyPipeline(device, backdropPipeline, null);
            if (offscreenOverlayPass != 0) vkDestroyRenderPass(device, offscreenOverlayPass, null);
            if (offscreenOverwritePass != 0) vkDestroyRenderPass(device, offscreenOverwritePass, null);
            for (long sh : new long[]{fullscreenVert, backdropFrag, kawaseDownFrag, kawaseUpFrag,
                    uiSdfVert, uiSdfFrag, uiTexVert, uiTexFrag, presentFrag}) {
                if (sh != 0) vkDestroyShaderModule(device, sh, null);
            }
            if (samplerPushLayout != 0) vkDestroyPipelineLayout(device, samplerPushLayout, null);
            if (backdropLayout != 0) vkDestroyPipelineLayout(device, backdropLayout, null);
            if (descriptorPool != 0) vkDestroyDescriptorPool(device, descriptorPool, null);
            if (samplerSetLayout != 0) vkDestroyDescriptorSetLayout(device, samplerSetLayout, null);
            if (linearSampler != 0) vkDestroySampler(device, linearSampler, null);
            if (uploadFence != 0) vkDestroyFence(device, uploadFence, null);
            if (frameFence != 0) vkDestroyFence(device, frameFence, null);
            if (imageAcquiredSem != 0) vkDestroySemaphore(device, imageAcquiredSem, null);
            if (commandPool != 0) vkDestroyCommandPool(device, commandPool, null);
            vkDestroyDevice(device, null);
            device = null;
        }
        if (surface != 0 && instance != null) {
            vkDestroySurfaceKHR(instance, surface, null);
            surface = 0;
        }
        if (instance != null) {
            vkDestroyInstance(instance, null);
            instance = null;
        }
    }
}
