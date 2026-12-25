package cn.sux1ng.client.render.vulkan;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkBufferCopy;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Per-frame persistent-mapped GPU ring buffers (streaming vertices, uniforms, texture/chunk staging)
 * plus a single static DEVICE_LOCAL Quad Index Buffer shared by all terrain chunks and immediate draws.
 */
public final class VkStagingRing {
    public static final int MAX_QUADS = 262_144;
    private static final long INITIAL_VERTEX_BYTES = 16L * 1024L * 1024L;
    private static final long INITIAL_UBO_BYTES = 16L * 1024L * 1024L;
    private static final long INITIAL_STAGING_BYTES = 48L * 1024L * 1024L;
    private static final long INITIAL_INDIRECT_BYTES = 512L * 1024L; // 26,214 indirect cmds / frame
    public static final long CHUNK_SSBO_BYTES = 1024L * 1024L;       // 65,536 vec4 chunk offsets / frame (fixed handle)
    public static final long SHADOW_UBO_BYTES = 384L;                // mat4 uShadowVP + params + 4 dyn lights + mat4 uCameraInv + sun/sky / frame

    public static final class Slice {
        public long buffer;
        public long offset;
        public long address;
        public int size;
    }

    private static final class RingBuffer {
        long buffer;
        long memory;
        long mappedAddress;
        long capacity;
        long head;
        final int usage;

        RingBuffer(VkContext ctx, long cap, int usage) {
            this.usage = usage;
            allocate(ctx, cap);
        }

        void allocate(VkContext ctx, long cap) {
            long[] bm = ctx.createBuffer(cap, usage,
                    VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            this.buffer = bm[0];
            this.memory = bm[1];
            this.capacity = cap;
            this.head = 0;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer pp = stack.mallocPointer(1);
                VkContext.check(VK10.vkMapMemory(ctx.device, memory, 0, cap, 0, pp), "vkMapMemory(ring)");
                this.mappedAddress = pp.get(0);
            }
        }

        void destroy(VkContext ctx) {
            if (memory != VK10.VK_NULL_HANDLE) {
                VK10.vkUnmapMemory(ctx.device, memory);
                VK10.vkDestroyBuffer(ctx.device, buffer, null);
                VK10.vkFreeMemory(ctx.device, memory, null);
                buffer = memory = mappedAddress = 0;
            }
        }
    }

    private static final class RetiredBuffer {
        final long buffer;
        final long memory;
        final long retireFrame;

        RetiredBuffer(long buffer, long memory, long retireFrame) {
            this.buffer = buffer;
            this.memory = memory;
            this.retireFrame = retireFrame;
        }
    }

    private final VkContext ctx;
    private final LongConsumer onUboRetired;
    private final RingBuffer[] vertexRings = new RingBuffer[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final RingBuffer[] uboRings = new RingBuffer[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final RingBuffer[] stagingRings = new RingBuffer[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final RingBuffer[] indirectRings = new RingBuffer[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final RingBuffer[] chunkSsboRings = new RingBuffer[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final RingBuffer[] shadowUboRings = new RingBuffer[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final List<RetiredBuffer> retired = new ArrayList<>();

    public long quadIndexBuffer;
    private long quadIndexMemory;
    private final Slice vertexSlice = new Slice();
    private final Slice uboSlice = new Slice();
    private final Slice stagingSlice = new Slice();
    private final Slice indirectSlice = new Slice();
    private final Slice ssboSlice = new Slice();

    public VkStagingRing(VkContext ctx, LongConsumer onUboRetired) {
        this.ctx = ctx;
        this.onUboRetired = onUboRetired;
        for (int i = 0; i < VkContext.MAX_FRAMES_IN_FLIGHT; i++) {
            vertexRings[i] = new RingBuffer(ctx, INITIAL_VERTEX_BYTES, VK10.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
            uboRings[i] = new RingBuffer(ctx, INITIAL_UBO_BYTES, VK10.VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT);
            stagingRings[i] = new RingBuffer(ctx, INITIAL_STAGING_BYTES, VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
            indirectRings[i] = new RingBuffer(ctx, INITIAL_INDIRECT_BYTES, VK10.VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT);
            chunkSsboRings[i] = new RingBuffer(ctx, CHUNK_SSBO_BYTES, VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
            shadowUboRings[i] = new RingBuffer(ctx, SHADOW_UBO_BYTES, VK10.VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT);
            MemoryUtil.memSet(shadowUboRings[i].mappedAddress, 0, SHADOW_UBO_BYTES);
        }
        buildStaticQuadIndexBuffer();
    }

    private void buildStaticQuadIndexBuffer() {
        long bytes = (long) MAX_QUADS * 6L * 4L;
        long[] stg = ctx.createBuffer(bytes, VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT,
                VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        long[] dev = ctx.createBuffer(bytes,
                VK10.VK_BUFFER_USAGE_INDEX_BUFFER_BIT | VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pp = stack.mallocPointer(1);
            VkContext.check(VK10.vkMapMemory(ctx.device, stg[1], 0, bytes, 0, pp), "mapQuadIndices");
            IntBuffer idx = MemoryUtil.memIntBuffer(pp.get(0), MAX_QUADS * 6);
            for (int q = 0; q < MAX_QUADS; q++) {
                int v = q << 2;
                idx.put(v);
                idx.put(v + 1);
                idx.put(v + 2);
                idx.put(v);
                idx.put(v + 2);
                idx.put(v + 3);
            }
            VK10.vkUnmapMemory(ctx.device, stg[1]);

            VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
            VkBufferCopy.Buffer region = VkBufferCopy.calloc(1, stack).srcOffset(0).dstOffset(0).size(bytes);
            VK10.vkCmdCopyBuffer(cmd, stg[0], dev[0], region);
            ctx.endSingleTimeCommands(cmd);
        } finally {
            VK10.vkDestroyBuffer(ctx.device, stg[0], null);
            VK10.vkFreeMemory(ctx.device, stg[1], null);
        }
        this.quadIndexBuffer = dev[0];
        this.quadIndexMemory = dev[1];
    }

    public void beginFrame(int frameIndex, long frameCounter) {
        vertexRings[frameIndex].head = 0;
        uboRings[frameIndex].head = 0;
        stagingRings[frameIndex].head = 0;
        indirectRings[frameIndex].head = 0;
        chunkSsboRings[frameIndex].head = 0;

        if (!retired.isEmpty()) {
            Iterator<RetiredBuffer> it = retired.iterator();
            while (it.hasNext()) {
                RetiredBuffer rb = it.next();
                if (frameCounter - rb.retireFrame >= VkContext.MAX_FRAMES_IN_FLIGHT) {
                    VK10.vkUnmapMemory(ctx.device, rb.memory);
                    VK10.vkDestroyBuffer(ctx.device, rb.buffer, null);
                    VK10.vkFreeMemory(ctx.device, rb.memory, null);
                    it.remove();
                }
            }
        }
    }

    public Slice allocVertices(int frameIndex, int bytes) {
        return allocFrom(vertexRings[frameIndex], bytes, 16L, vertexSlice);
    }

    public Slice allocUbo(int frameIndex, int bytes) {
        RingBuffer ring = uboRings[frameIndex];
        long previous = ring.buffer;
        Slice slice = allocFrom(ring, bytes, ctx.minUboAlignment, uboSlice);
        if (previous != ring.buffer) onUboRetired.accept(previous);
        return slice;
    }

    public Slice allocStaging(int frameIndex, int bytes, long align) {
        return allocFrom(stagingRings[frameIndex], bytes, Math.max(16L, align), stagingSlice);
    }

    public Slice allocIndirect(int frameIndex, int bytes) {
        return allocFrom(indirectRings[frameIndex], bytes, 4L, indirectSlice);
    }

    /** Allocates 16-byte-aligned vec4 entries in the fixed per-frame chunk SSBO (returns null if full). */
    public Slice allocChunkSsbo(int frameIndex, int bytes) {
        RingBuffer ring = chunkSsboRings[frameIndex];
        long aligned = (ring.head + 15L) & ~15L;
        if (aligned + bytes > ring.capacity) {
            return null;
        }
        ring.head = aligned + bytes;
        ssboSlice.buffer = ring.buffer;
        ssboSlice.offset = aligned;
        ssboSlice.address = ring.mappedAddress + aligned;
        ssboSlice.size = bytes;
        return ssboSlice;
    }

    public long chunkSsboBuffer(int frameIndex) {
        return chunkSsboRings[frameIndex].buffer;
    }

    public long shadowUboBuffer(int frameIndex) {
        return shadowUboRings[frameIndex].buffer;
    }

    public long shadowUboAddress(int frameIndex) {
        return shadowUboRings[frameIndex].mappedAddress;
    }

    public long stagingUsed(int frameIndex) {
        return stagingRings[frameIndex].head;
    }

    public long uboBuffer(int frameIndex) {
        return uboRings[frameIndex].buffer;
    }

    public long uboCapacity(int frameIndex) {
        return uboRings[frameIndex].capacity;
    }

    private Slice allocFrom(RingBuffer ring, int bytes, long align, Slice out) {
        int size = Math.max(16, bytes);
        long aligned = (ring.head + align - 1L) & ~(align - 1L);
        if (aligned + size > ring.capacity) {
            long newCap = Math.max(ring.capacity * 2L, aligned + size + 1024L * 1024L);
            retired.add(new RetiredBuffer(ring.buffer, ring.memory, ctx.frameCounter));
            ring.allocate(ctx, newCap);
            aligned = 0;
        }
        ring.head = aligned + size;
        out.buffer = ring.buffer;
        out.offset = aligned;
        out.address = ring.mappedAddress + aligned;
        out.size = size;
        return out;
    }

    public void writeBytes(Slice slice, ByteBuffer src, int count) {
        long srcAddr = MemoryUtil.memAddress(src);
        MemoryUtil.memCopy(srcAddr, slice.address, count);
    }

    public void destroy() {
        for (int i = 0; i < VkContext.MAX_FRAMES_IN_FLIGHT; i++) {
            if (vertexRings[i] != null) vertexRings[i].destroy(ctx);
            if (uboRings[i] != null) uboRings[i].destroy(ctx);
            if (stagingRings[i] != null) stagingRings[i].destroy(ctx);
            if (indirectRings[i] != null) indirectRings[i].destroy(ctx);
            if (chunkSsboRings[i] != null) chunkSsboRings[i].destroy(ctx);
            if (shadowUboRings[i] != null) shadowUboRings[i].destroy(ctx);
        }
        for (RetiredBuffer rb : retired) {
            VK10.vkUnmapMemory(ctx.device, rb.memory);
            VK10.vkDestroyBuffer(ctx.device, rb.buffer, null);
            VK10.vkFreeMemory(ctx.device, rb.memory, null);
        }
        retired.clear();
        if (quadIndexBuffer != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyBuffer(ctx.device, quadIndexBuffer, null);
            VK10.vkFreeMemory(ctx.device, quadIndexMemory, null);
            quadIndexBuffer = quadIndexMemory = 0;
        }
    }
}
