package cn.sux1ng.client.render.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkBufferCopy;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Device-local mega-buffer slab allocator for Minecraft terrain chunk VBOs.
 * Eliminates per-chunk vkAllocateMemory calls, allows batching chunk draws with a single
 * VkBuffer binding per slab, and defers slab block freeing until in-flight frames finish.
 */
public final class VkChunkArena {
    private static final long SLAB_SIZE = 32L * 1024L * 1024L;
    // LCM(256, 28) = 1792: satisfies 256B Vulkan buffer alignment AND exact 28B chunk vertex stride so a whole slab binds once!
    private static final long BLOCK_ALIGN = 1792L;

    public static final class Allocation {
        public final int slabIndex;
        public final long buffer;
        public final long offset;
        public final long capacity;
        public int vertexCount;
        public int byteLength;

        Allocation(int slabIndex, long buffer, long offset, long capacity) {
            this.slabIndex = slabIndex;
            this.buffer = buffer;
            this.offset = offset;
            this.capacity = capacity;
        }
    }

    private static final class FreeSpan {
        long offset;
        long size;

        FreeSpan(long offset, long size) {
            this.offset = offset;
            this.size = size;
        }
    }

    private static final class Slab {
        final int index;
        final long buffer;
        final long memory;
        final long capacity;
        final List<FreeSpan> freeList = new ArrayList<>();
        long usedBytes;

        Slab(VkContext ctx, int index, long capacity) {
            this.index = index;
            this.capacity = capacity;
            long[] bm = ctx.createBuffer(capacity,
                    VK10.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                    VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            this.buffer = bm[0];
            this.memory = bm[1];
            this.freeList.add(new FreeSpan(0, capacity));
        }

        Allocation tryAlloc(long alignedSize) {
            for (int i = 0; i < freeList.size(); i++) {
                FreeSpan span = freeList.get(i);
                if (span.size >= alignedSize) {
                    long off = span.offset;
                    if (span.size == alignedSize) {
                        freeList.remove(i);
                    } else {
                        span.offset += alignedSize;
                        span.size -= alignedSize;
                    }
                    usedBytes += alignedSize;
                    return new Allocation(index, buffer, off, alignedSize);
                }
            }
            return null;
        }

        void release(long offset, long size) {
            usedBytes = Math.max(0, usedBytes - size);
            int insertAt = 0;
            while (insertAt < freeList.size() && freeList.get(insertAt).offset < offset) {
                insertAt++;
            }
            freeList.add(insertAt, new FreeSpan(offset, size));
            // Coalesce right neighbor
            if (insertAt + 1 < freeList.size()) {
                FreeSpan cur = freeList.get(insertAt);
                FreeSpan next = freeList.get(insertAt + 1);
                if (cur.offset + cur.size == next.offset) {
                    cur.size += next.size;
                    freeList.remove(insertAt + 1);
                }
            }
            // Coalesce left neighbor
            if (insertAt > 0) {
                FreeSpan prev = freeList.get(insertAt - 1);
                FreeSpan cur = freeList.get(insertAt);
                if (prev.offset + prev.size == cur.offset) {
                    prev.size += cur.size;
                    freeList.remove(insertAt);
                }
            }
        }

        void destroy(VkContext ctx) {
            VK10.vkDestroyBuffer(ctx.device, buffer, null);
            VK10.vkFreeMemory(ctx.device, memory, null);
        }
    }

    private static final class PendingFree {
        final Allocation alloc;
        final long retireFrame;

        PendingFree(Allocation alloc, long retireFrame) {
            this.alloc = alloc;
            this.retireFrame = retireFrame;
        }
    }

    private final VkContext ctx;
    private final List<Slab> slabs = new ArrayList<>();
    private final List<PendingFree> pendingFrees = new ArrayList<>();

    public VkChunkArena(VkContext ctx) {
        this.ctx = ctx;
    }

    public synchronized void processDeferredFrees(long frameCounter) {
        if (pendingFrees.isEmpty()) return;
        Iterator<PendingFree> it = pendingFrees.iterator();
        while (it.hasNext()) {
            PendingFree pf = it.next();
            if (frameCounter - pf.retireFrame >= VkContext.MAX_FRAMES_IN_FLIGHT) {
                if (pf.alloc.slabIndex >= 0 && pf.alloc.slabIndex < slabs.size()) {
                    slabs.get(pf.alloc.slabIndex).release(pf.alloc.offset, pf.alloc.capacity);
                }
                it.remove();
            }
        }
    }

    public synchronized Allocation allocate(int byteLength) {
        long aligned = ((Math.max(1L, (long) byteLength) + BLOCK_ALIGN - 1L) / BLOCK_ALIGN) * BLOCK_ALIGN;
        for (Slab slab : slabs) {
            Allocation a = slab.tryAlloc(aligned);
            if (a != null) return a;
        }
        long slabCap = Math.max(SLAB_SIZE, aligned + 4L * 1024L * 1024L);
        Slab slab = new Slab(ctx, slabs.size(), slabCap);
        slabs.add(slab);
        return slab.tryAlloc(aligned);
    }

    public synchronized void freeDeferred(Allocation alloc, long frameCounter) {
        if (alloc == null) return;
        pendingFrees.add(new PendingFree(alloc, frameCounter));
    }

    /**
     * Uploads vertex bytes into a DEVICE_LOCAL chunk allocation using the active command buffer's staging ring
     * (zero vkQueueWaitIdle) or a one-shot transfer when called outside a frame.
     */
    public Allocation upload(
            VkStagingRing ring,
            VkCommandBuffer activeCmd,
            int frameIndex,
            Allocation previous,
            ByteBuffer srcData,
            int vertexStride) {
        int byteLen = srcData.remaining();
        if (byteLen <= 0) {
            if (previous != null) freeDeferred(previous, ctx.frameCounter);
            return null;
        }
        if (previous != null) {
            freeDeferred(previous, ctx.frameCounter);
        }
        Allocation dst = allocate(byteLen);
        dst.byteLength = byteLen;
        dst.vertexCount = vertexStride > 0 ? (byteLen / vertexStride) : 0;

        if (activeCmd != null) {
            VkStagingRing.Slice stg = ring.allocStaging(frameIndex, byteLen, 16L);
            MemoryUtil.memCopy(MemoryUtil.memAddress(srcData), stg.address, byteLen);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkBufferCopy.Buffer copy = VkBufferCopy.calloc(1, stack)
                        .srcOffset(stg.offset)
                        .dstOffset(dst.offset)
                        .size(byteLen);
                VK10.vkCmdCopyBuffer(activeCmd, stg.buffer, dst.buffer, copy);
                VkContext.orderTransferBufferForVertexRead(activeCmd, dst.buffer, dst.offset, byteLen);
            }
        } else {
            long[] stg = ctx.createBuffer(byteLen, VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT,
                    VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                org.lwjgl.PointerBuffer pp = stack.mallocPointer(1);
                VkContext.check(VK10.vkMapMemory(ctx.device, stg[1], 0, byteLen, 0, pp), "mapChunkStaging");
                MemoryUtil.memCopy(MemoryUtil.memAddress(srcData), pp.get(0), byteLen);
                VK10.vkUnmapMemory(ctx.device, stg[1]);
                VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
                VkBufferCopy.Buffer copy = VkBufferCopy.calloc(1, stack)
                        .srcOffset(0)
                        .dstOffset(dst.offset)
                        .size(byteLen);
                VK10.vkCmdCopyBuffer(cmd, stg[0], dst.buffer, copy);
                VkContext.orderTransferBufferForVertexRead(cmd, dst.buffer, dst.offset, byteLen);
                ctx.endSingleTimeCommands(cmd);
            } finally {
                VK10.vkDestroyBuffer(ctx.device, stg[0], null);
                VK10.vkFreeMemory(ctx.device, stg[1], null);
            }
        }
        return dst;
    }

    public synchronized long usedBytes() {
        long sum = 0;
        for (Slab s : slabs) sum += s.usedBytes;
        return sum;
    }

    public synchronized long totalAllocatedBytes() {
        long sum = 0;
        for (Slab s : slabs) sum += s.capacity;
        return sum;
    }

    public synchronized int slabCount() {
        return slabs.size();
    }

    public synchronized void destroy() {
        pendingFrees.clear();
        for (Slab slab : slabs) {
            slab.destroy(ctx);
        }
        slabs.clear();
    }
}
