package cn.sux1ng.client.render.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

/**
 * Native Vulkan texture, sampler, and descriptor-set registry for Minecraft textures,
 * lightmap, animated block atlases, capes, and dynamic textures.
 * Uses VK_FORMAT_B8G8R8A8_UNORM so MC's ARGB int[] / GL_BGRA uploads require ZERO channel swizzling.
 */
public final class VkTextureManager {
    private static final int MAX_COMBINED_SETS = 8192;

    public static final class Texture {
        public final int id;
        public long image;
        public long memory;
        public long imageView;
        public int width;
        public int height;
        public int mipLevels = 1;
        public int minFilter = 0x2600; // GL_NEAREST
        public int magFilter = 0x2600; // GL_NEAREST
        public int wrapS = 0x2901;     // GL_REPEAT
        public int wrapT = 0x2901;     // GL_REPEAT
        public int maxLevel = 0;
        public float maxAnisotropy = 0f; // 0 = auto, 1..16 = explicit OptiFine AF level
        public int generation = 1;
        /** Unique for every backing image allocation, even when the driver reuses a Vulkan handle. */
        long storageSerial;
        public int currentLayout = VK10.VK_IMAGE_LAYOUT_UNDEFINED;

        Texture(int id) {
            this.id = id;
        }
    }

    private static final class RetiredImage {
        final long image, view, memory, storageSerial, retireFrame;

        RetiredImage(Texture texture, long retireFrame) {
            this.image = texture.image;
            this.view = texture.imageView;
            this.memory = texture.memory;
            this.storageSerial = texture.storageSerial;
            this.retireFrame = retireFrame;
        }
    }

    private static final class RetiredPool {
        final long pool, retireFrame;
        RetiredPool(long pool, long retireFrame) {
            this.pool = pool;
            this.retireFrame = retireFrame;
        }
    }

    /** Storage serials distinguish reused handles. Only the lookup key is mutable while probing. */
    private static final class DescriptorKey {
        long storage0, sampler0, storage1, sampler1, ubo;
        int range;

        void set(long storage0, long sampler0, long storage1, long sampler1, long ubo, int range) {
            this.storage0 = storage0;
            this.sampler0 = sampler0;
            this.storage1 = storage1;
            this.sampler1 = sampler1;
            this.ubo = ubo;
            this.range = range;
        }

        @Override public int hashCode() {
            int h = Long.hashCode(storage0);
            h = 31 * h + Long.hashCode(sampler0);
            h = 31 * h + Long.hashCode(storage1);
            h = 31 * h + Long.hashCode(sampler1);
            h = 31 * h + Long.hashCode(ubo);
            return 31 * h + range;
        }

        @Override public boolean equals(Object obj) {
            if (!(obj instanceof DescriptorKey)) return false;
            DescriptorKey k = (DescriptorKey) obj;
            return storage0 == k.storage0 && sampler0 == k.sampler0 && storage1 == k.storage1
                    && sampler1 == k.sampler1 && ubo == k.ubo && range == k.range;
        }
    }

    private final VkContext ctx;
    public final long descriptorSetLayout;
    private long descriptorPool;
    private int descriptorPoolAllocated;
    private final List<RetiredPool> retiredPools = new ArrayList<>();
    private final java.util.ArrayDeque<Long> readyPools = new java.util.ArrayDeque<>();
    private int nextTextureId = 1;
    private long nextStorageSerial = 1L;
    private final Map<Integer, Texture> textures = new HashMap<>();
    private final Map<Long, Long> samplerCache = new HashMap<>();
    private final Map<DescriptorKey, Long> descriptorSetCache = new HashMap<>();
    private DescriptorKey lookup = new DescriptorKey();
    private LongConsumer onStorageFreed;
    private final List<Texture> pendingTransitionToRead = new ArrayList<>();
    private final List<RetiredImage> retiredImages = new ArrayList<>();
    private final Texture whiteFallback;

    public VkTextureManager(VkContext ctx) {
        this.ctx = ctx;
        this.descriptorSetLayout = createDescriptorSetLayout();
        this.descriptorPool = createDescriptorPool();
        this.whiteFallback = createWhiteFallback();
    }

    void setStorageReleaseListener(LongConsumer listener) {
        onStorageFreed = listener;
    }

    private long createDescriptorSetLayout() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(3, stack);
            bindings.get(0)
                    .binding(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            bindings.get(1)
                    .binding(1)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            bindings.get(2)
                    .binding(2)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);

            VkDescriptorSetLayoutCreateInfo ci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(bindings);
            LongBuffer pLayout = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorSetLayout(ctx.device, ci, null, pLayout), "createTexDescLayout");
            return pLayout.get(0);
        }
    }

    private long createDescriptorPool() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(2, stack);
            sizes.get(0).type(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).descriptorCount(MAX_COMBINED_SETS);
            sizes.get(1).type(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(MAX_COMBINED_SETS * 2);

            VkDescriptorPoolCreateInfo ci = VkDescriptorPoolCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                    .maxSets(MAX_COMBINED_SETS)
                    .pPoolSizes(sizes);
            LongBuffer pPool = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorPool(ctx.device, ci, null, pPool), "createTexDescPool");
            return pPool.get(0);
        }
    }

    private Texture createWhiteFallback() {
        Texture t = new Texture(0);
        t.minFilter = 0x2600;
        t.magFilter = 0x2600;
        t.wrapS = 0x812F; // CLAMP_TO_EDGE
        t.wrapT = 0x812F;
        allocateTextureStorage(t, 1, 1, 1, null, null, 0, false);
        ByteBuffer px = MemoryUtil.memAlloc(4);
        try {
            px.putInt(0xFFFFFFFF).flip();
            uploadSubPixels(t, 0, 0, 0, 1, 1, 0x80E1, px, null, null, 0);
        } finally {
            MemoryUtil.memFree(px);
        }
        return t;
    }

    public synchronized int genTexture() {
        int id = nextTextureId++;
        textures.put(id, new Texture(id));
        return id;
    }

    public synchronized Texture getTexture(int id) {
        if (id <= 0) return whiteFallback;
        Texture t = textures.get(id);
        if (t == null) {
            t = new Texture(id);
            textures.put(id, t);
        }
        return t;
    }

    public synchronized Texture getValidTextureOrWhite(int id) {
        if (id <= 0) return whiteFallback;
        Texture t = textures.get(id);
        return (t != null && t.imageView != VK10.VK_NULL_HANDLE) ? t : whiteFallback;
    }

    public synchronized boolean hasTexture(int id) {
        if (id <= 0) return false;
        Texture t = textures.get(id);
        return t != null && t.imageView != VK10.VK_NULL_HANDLE;
    }

    public synchronized void deleteTexture(int id) {
        if (id <= 0) return;
        Texture t = textures.remove(id);
        if (t != null && t.image != VK10.VK_NULL_HANDLE) {
            retiredImages.add(new RetiredImage(t, ctx.frameCounter));
            t.image = t.imageView = t.memory = 0;
            t.generation++;
        }
    }

    public synchronized void setTexParameter(int texId, int pname, int param) {
        if (texId <= 0) return;
        Texture t = getTexture(texId);
        switch (pname) {
            case 0x2801: t.minFilter = param; break;
            case 0x2800: t.magFilter = param; break;
            case 0x2802: t.wrapS = param; break;
            case 0x2803: t.wrapT = param; break;
            case 0x813D: t.maxLevel = Math.max(0, param); break;
            case 0x84FE: t.maxAnisotropy = Math.max(1f, Math.min(ctx.maxAnisotropy, (float) param)); break;
            default: break;
        }
    }

    public synchronized void texImage2D(
            int texId, int level, int width, int height, int glFormat,
            ByteBuffer pixels, VkStagingRing ring, VkCommandBuffer activeCmd, int frameIndex) {
        if (texId <= 0 || width <= 0 || height <= 0) return;
        Texture t = getTexture(texId);
        if (level == 0) {
            int maxPossible = 1;
            int s = Math.max(width, height);
            while (s > 1) { s >>= 1; maxPossible++; }
            int mips = Math.min(maxPossible, Math.max(1, t.maxLevel + 1));
            if (t.image == VK10.VK_NULL_HANDLE || t.width != width || t.height != height || t.mipLevels != mips) {
                boolean willUploadNow = (pixels != null && level < mips);
                allocateTextureStorage(t, width, height, mips, ring, activeCmd, frameIndex, !willUploadNow);
            }
        }
        if (pixels != null && t.image != VK10.VK_NULL_HANDLE && level < t.mipLevels) {
            uploadSubPixels(t, level, 0, 0, width, height, glFormat, pixels, ring, activeCmd, frameIndex);
        }
    }

    public synchronized void texSubImage2D(
            int texId, int level, int xOff, int yOff, int width, int height, int glFormat,
            ByteBuffer pixels, VkStagingRing ring, VkCommandBuffer activeCmd, int frameIndex) {
        if (texId <= 0 || pixels == null || width <= 0 || height <= 0) return;
        Texture t = getTexture(texId);
        if (t.image == VK10.VK_NULL_HANDLE) {
            allocateTextureStorage(t, Math.max(1, xOff + width), Math.max(1, yOff + height), Math.max(1, level + 1),
                    ring, activeCmd, frameIndex, false);
        }
        if (level >= t.mipLevels) return;
        uploadSubPixels(t, level, xOff, yOff, width, height, glFormat, pixels, ring, activeCmd, frameIndex);
    }

    public synchronized void texSubImage2DInts(
            int texId, int level, int xOff, int yOff, int width, int height, int glFormat,
            IntBuffer pixels, VkStagingRing ring, VkCommandBuffer activeCmd, int frameIndex) {
        if (pixels == null || width <= 0 || height <= 0) return;
        int byteLen = width * height * 4;
        ByteBuffer view = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(pixels), byteLen);
        texSubImage2D(texId, level, xOff, yOff, width, height, glFormat, view, ring, activeCmd, frameIndex);
    }

    private void allocateTextureStorage(
            Texture t, int width, int height, int mipLevels,
            VkStagingRing ring, VkCommandBuffer activeCmd, int frameIndex, boolean transitionToReadNow) {
        if (t.image != VK10.VK_NULL_HANDLE) {
            retiredImages.add(new RetiredImage(t, ctx.frameCounter));
        }
        long[] im = ctx.createImage(width, height, mipLevels, VK10.VK_FORMAT_B8G8R8A8_UNORM,
                VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        t.image = im[0];
        t.memory = im[1];
        t.imageView = ctx.createImageView(t.image, VK10.VK_FORMAT_B8G8R8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, mipLevels);
        t.storageSerial = nextStorageSerial++;
        t.width = width;
        t.height = height;
        t.mipLevels = mipLevels;
        t.currentLayout = VK10.VK_IMAGE_LAYOUT_UNDEFINED;
        t.generation++;

        // Transition immediately to SHADER_READ_ONLY_OPTIMAL only when no pixel upload immediately follows
        if (transitionToReadNow) {
            if (activeCmd != null) {
                VkContext.cmdTransitionImage(activeCmd, t.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, mipLevels,
                        VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        0, VK10.VK_ACCESS_SHADER_READ_BIT,
                        VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
            } else {
                VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
                VkContext.cmdTransitionImage(cmd, t.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, mipLevels,
                        VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        0, VK10.VK_ACCESS_SHADER_READ_BIT,
                        VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
                ctx.endSingleTimeCommands(cmd);
            }
            t.currentLayout = VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        }
    }

    private void uploadSubPixels(
            Texture t, int level, int xOff, int yOff, int width, int height, int glFormat,
            ByteBuffer pixels, VkStagingRing ring, VkCommandBuffer activeCmd, int frameIndex) {
        int mipW = Math.max(1, t.width >> level);
        int mipH = Math.max(1, t.height >> level);
        if (xOff < 0 || yOff < 0 || xOff + width > mipW || yOff + height > mipH) {
            width = Math.min(width, Math.max(0, mipW - xOff));
            height = Math.min(height, Math.max(0, mipH - yOff));
            if (width <= 0 || height <= 0) return;
        }
        int byteLen = width * height * 4;
        if (pixels.remaining() < byteLen) return;
        boolean needsRgbaToBgra = (glFormat == 0x1908); // GL_RGBA -> VK_FORMAT_B8G8R8A8_UNORM

        if (activeCmd != null && ring != null) {
            VkStagingRing.Slice stg = ring.allocStaging(frameIndex, byteLen, 16L);
            copyPixelsToAddress(pixels, stg.address, width * height, needsRgbaToBgra);
            recordCopy(activeCmd, t, level, xOff, yOff, width, height, stg.buffer, stg.offset, true);
        } else {
            long[] stg = ctx.createBuffer(byteLen, VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT,
                    VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                org.lwjgl.PointerBuffer pp = stack.mallocPointer(1);
                VkContext.check(VK10.vkMapMemory(ctx.device, stg[1], 0, byteLen, 0, pp), "mapTexUpload");
                copyPixelsToAddress(pixels, pp.get(0), width * height, needsRgbaToBgra);
                VK10.vkUnmapMemory(ctx.device, stg[1]);
                VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
                recordCopy(cmd, t, level, xOff, yOff, width, height, stg[0], 0, false);
                ctx.endSingleTimeCommands(cmd);
            } finally {
                VK10.vkDestroyBuffer(ctx.device, stg[0], null);
                VK10.vkFreeMemory(ctx.device, stg[1], null);
            }
        }
    }

    private static void copyPixelsToAddress(ByteBuffer src, long dstAddr, int pixelCount, boolean swapRB) {
        long srcAddr = MemoryUtil.memAddress(src);
        if (!swapRB) {
            MemoryUtil.memCopy(srcAddr, dstAddr, (long) pixelCount * 4L);
            return;
        }
        for (int i = 0; i < pixelCount; i++) {
            int p = MemoryUtil.memGetInt(srcAddr + (i << 2));
            int swizzled = (p & 0xFF00FF00) | ((p & 0x000000FF) << 16) | ((p & 0x00FF0000) >>> 16);
            MemoryUtil.memPutInt(dstAddr + (i << 2), swizzled);
        }
    }

    private void recordCopy(
            VkCommandBuffer cmd, Texture t, int level,
            int xOff, int yOff, int width, int height,
            long srcBuffer, long srcOffset, boolean deferReadTransition) {
        if (t.currentLayout != VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL) {
            int srcAccess = t.currentLayout == VK10.VK_IMAGE_LAYOUT_UNDEFINED ? 0 : VK10.VK_ACCESS_SHADER_READ_BIT;
            int srcStage = t.currentLayout == VK10.VK_IMAGE_LAYOUT_UNDEFINED
                    ? VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT : VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
            VkContext.cmdTransitionImage(cmd, t.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, t.mipLevels,
                    t.currentLayout, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    srcAccess, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                    srcStage, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
            t.currentLayout = VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        } else {
            // Multiple animation ticks may update the same atlas region before the next draw.
            VkContext.orderTransferWrites(cmd, t.image, t.mipLevels);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack)
                    .bufferOffset(srcOffset)
                    .bufferRowLength(0)
                    .bufferImageHeight(0);
            region.imageSubresource()
                    .aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT)
                    .mipLevel(level)
                    .baseArrayLayer(0)
                    .layerCount(1);
            region.imageOffset().set(xOff, yOff, 0);
            region.imageExtent().set(width, height, 1);
            VK10.vkCmdCopyBufferToImage(cmd, srcBuffer, t.image, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
        }
        if (deferReadTransition) {
            if (!pendingTransitionToRead.contains(t)) {
                pendingTransitionToRead.add(t);
            }
        } else {
            VkContext.cmdTransitionImage(cmd, t.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, t.mipLevels,
                    VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                    VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
            t.currentLayout = VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        }
    }

    /** Transitions all textures uploaded in a batch from TRANSFER_DST -> SHADER_READ_ONLY once before render pass. */
    public synchronized void flushPendingTransitions(VkCommandBuffer cmd) {
        if (pendingTransitionToRead.isEmpty()) return;
        for (int i = 0; i < pendingTransitionToRead.size(); i++) {
            Texture t = pendingTransitionToRead.get(i);
            if (t.image != VK10.VK_NULL_HANDLE && t.currentLayout == VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL) {
                VkContext.cmdTransitionImage(cmd, t.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, t.mipLevels,
                        VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                        VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
                t.currentLayout = VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            }
        }
        pendingTransitionToRead.clear();
    }

    public synchronized long getDescriptorSet(int tex0Id, int tex1Id, long uboBuffer, int uboStructSize) {
        Texture t0 = getValidTextureOrWhite(tex0Id);
        Texture t1 = getValidTextureOrWhite(tex1Id);
        long sampler0 = getOrCreateSampler(t0);
        long sampler1 = getOrCreateSampler(t1);
        lookup.set(t0.storageSerial, sampler0, t1.storageSerial, sampler1, uboBuffer, uboStructSize);
        Long existing = descriptorSetCache.get(lookup);
        if (existing != null) return existing;

        if (descriptorPoolAllocated >= MAX_COMBINED_SETS - 16) {
            // Never reset an active descriptor pool mid-command-buffer or call vkDeviceWaitIdle!
            // Retire the full pool until in-flight frames finish and switch to a clean pool immediately.
            retiredPools.add(new RetiredPool(descriptorPool, ctx.frameCounter));
            descriptorPool = readyPools.isEmpty() ? createDescriptorPool() : readyPools.removeFirst();
            descriptorPoolAllocated = 0;
            descriptorSetCache.clear();
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetAllocateInfo ai = VkDescriptorSetAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                    .descriptorPool(descriptorPool)
                    .pSetLayouts(stack.longs(descriptorSetLayout));
            LongBuffer pSet = stack.mallocLong(1);
            VkContext.check(VK10.vkAllocateDescriptorSets(ctx.device, ai, pSet), "allocTexDescSet");
            descriptorPoolAllocated++;
            long set = pSet.get(0);

            VkDescriptorBufferInfo.Buffer bufInfo = VkDescriptorBufferInfo.calloc(1, stack)
                    .buffer(uboBuffer)
                    .offset(0)
                    .range(uboStructSize);
            VkDescriptorImageInfo.Buffer img0 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(sampler0)
                    .imageView(t0.imageView)
                    .imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkDescriptorImageInfo.Buffer img1 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(sampler1)
                    .imageView(t1.imageView)
                    .imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(3, stack);
            writes.get(0)
                    .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(set)
                    .dstBinding(0)
                    .descriptorCount(1)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC)
                    .pBufferInfo(bufInfo);
            writes.get(1)
                    .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(set)
                    .dstBinding(1)
                    .descriptorCount(1)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .pImageInfo(img0);
            writes.get(2)
                    .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(set)
                    .dstBinding(2)
                    .descriptorCount(1)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .pImageInfo(img1);

            VK10.vkUpdateDescriptorSets(ctx.device, writes, null);
            // Freeze the inserted key. Cache hits reuse the separate lookup key without allocation.
            descriptorSetCache.put(lookup, set);
            lookup = new DescriptorKey();
            return set;
        }
    }

    private long getOrCreateSampler(Texture t) {
        boolean linearMin = (t.minFilter == 0x2601 || t.minFilter == 0x2701 || t.minFilter == 0x2703);
        boolean linearMag = (t.magFilter == 0x2601);
        boolean useMip = (t.minFilter == 0x2700 || t.minFilter == 0x2701 || t.minFilter == 0x2702 || t.minFilter == 0x2703)
                && t.mipLevels > 1;
        boolean linearMip = (t.minFilter == 0x2702 || t.minFilter == 0x2703);
        int addrS = mapWrap(t.wrapS);
        int addrT = mapWrap(t.wrapT);
        int maxLod = useMip ? Math.max(0, t.mipLevels - 1) : 0;
        float aniso = !ctx.supportsAnisotropy ? 1f
                : (t.maxAnisotropy > 0f ? Math.min(ctx.maxAnisotropy, t.maxAnisotropy)
                : (useMip ? Math.min(4f, ctx.maxAnisotropy) : 1f));
        int anisoInt = Math.max(1, Math.min(16, Math.round(aniso)));

        long key = (linearMin ? 1L : 0L)
                | (linearMag ? 2L : 0L)
                | (useMip ? 4L : 0L)
                | (linearMip ? 8L : 0L)
                | ((long) addrS << 8)
                | ((long) addrT << 12)
                | ((long) maxLod << 16)
                | ((long) anisoInt << 24);
        Long cached = samplerCache.get(key);
        if (cached != null) return cached;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSamplerCreateInfo ci = VkSamplerCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO)
                    .minFilter(linearMin ? VK10.VK_FILTER_LINEAR : VK10.VK_FILTER_NEAREST)
                    .magFilter(linearMag ? VK10.VK_FILTER_LINEAR : VK10.VK_FILTER_NEAREST)
                    .mipmapMode(linearMip ? VK10.VK_SAMPLER_MIPMAP_MODE_LINEAR : VK10.VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .addressModeU(addrS)
                    .addressModeV(addrT)
                    .addressModeW(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .minLod(0f)
                    .maxLod(maxLod)
                    .anisotropyEnable(ctx.supportsAnisotropy && anisoInt > 1)
                    .maxAnisotropy(anisoInt > 1 ? (float) anisoInt : 1f)
                    .borderColor(VK10.VK_BORDER_COLOR_INT_OPAQUE_BLACK);
            LongBuffer pSamp = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateSampler(ctx.device, ci, null, pSamp), "createSampler");
            long s = pSamp.get(0);
            samplerCache.put(key, s);
            return s;
        }
    }

    synchronized void forgetUbo(long buffer) {
        // The old sets remain valid for recorded draws until their pool is retired.
        descriptorSetCache.keySet().removeIf(key -> key.ubo == buffer);
    }

    private static int mapWrap(int glWrap) {
        if (glWrap == 0x2900 || glWrap == 0x812F) { // GL_CLAMP or GL_CLAMP_TO_EDGE
            return VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        }
        return VK10.VK_SAMPLER_ADDRESS_MODE_REPEAT;
    }

    public synchronized void processDeferredFrees(long frameCounter) {
        if (!retiredImages.isEmpty()) {
            Iterator<RetiredImage> it = retiredImages.iterator();
            while (it.hasNext()) {
                RetiredImage ri = it.next();
                if (frameCounter - ri.retireFrame >= VkContext.MAX_FRAMES_IN_FLIGHT) {
                    if (onStorageFreed != null) onStorageFreed.accept(ri.storageSerial);
                    VK10.vkDestroyImageView(ctx.device, ri.view, null);
                    VK10.vkDestroyImage(ctx.device, ri.image, null);
                    VK10.vkFreeMemory(ctx.device, ri.memory, null);
                    it.remove();
                }
            }
        }
        if (!retiredPools.isEmpty()) {
            Iterator<RetiredPool> pit = retiredPools.iterator();
            while (pit.hasNext()) {
                RetiredPool rp = pit.next();
                if (frameCounter - rp.retireFrame >= VkContext.MAX_FRAMES_IN_FLIGHT) {
                    if (readyPools.size() < 4) {
                        VK10.vkResetDescriptorPool(ctx.device, rp.pool, 0);
                        readyPools.addLast(rp.pool);
                    } else {
                        VK10.vkDestroyDescriptorPool(ctx.device, rp.pool, null);
                    }
                    pit.remove();
                }
            }
        }
    }

    public synchronized void destroy() {
        for (RetiredImage ri : retiredImages) {
            VK10.vkDestroyImageView(ctx.device, ri.view, null);
            VK10.vkDestroyImage(ctx.device, ri.image, null);
            VK10.vkFreeMemory(ctx.device, ri.memory, null);
        }
        retiredImages.clear();
        for (Texture t : textures.values()) {
            if (t.imageView != VK10.VK_NULL_HANDLE) VK10.vkDestroyImageView(ctx.device, t.imageView, null);
            if (t.image != VK10.VK_NULL_HANDLE) VK10.vkDestroyImage(ctx.device, t.image, null);
            if (t.memory != VK10.VK_NULL_HANDLE) VK10.vkFreeMemory(ctx.device, t.memory, null);
        }
        textures.clear();
        if (whiteFallback.imageView != VK10.VK_NULL_HANDLE) VK10.vkDestroyImageView(ctx.device, whiteFallback.imageView, null);
        if (whiteFallback.image != VK10.VK_NULL_HANDLE) VK10.vkDestroyImage(ctx.device, whiteFallback.image, null);
        if (whiteFallback.memory != VK10.VK_NULL_HANDLE) VK10.vkFreeMemory(ctx.device, whiteFallback.memory, null);
        for (long s : samplerCache.values()) {
            VK10.vkDestroySampler(ctx.device, s, null);
        }
        samplerCache.clear();
        descriptorSetCache.clear();
        for (RetiredPool rp : retiredPools) {
            VK10.vkDestroyDescriptorPool(ctx.device, rp.pool, null);
        }
        retiredPools.clear();
        while (!readyPools.isEmpty()) {
            VK10.vkDestroyDescriptorPool(ctx.device, readyPools.removeFirst(), null);
        }
        if (descriptorPool != VK10.VK_NULL_HANDLE) VK10.vkDestroyDescriptorPool(ctx.device, descriptorPool, null);
        if (descriptorSetLayout != VK10.VK_NULL_HANDLE) VK10.vkDestroyDescriptorSetLayout(ctx.device, descriptorSetLayout, null);
    }
}
