import cn.sux1ng.client.render.vulkan.VkChunkArena;
import cn.sux1ng.client.render.vulkan.VkContext;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkPipelineCache;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.render.vulkan.VkTextureManager;
import cn.sux1ng.client.render.vulkan.VulkanDescriptorChecks;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.vulkan.VK10;

import java.nio.ByteBuffer;

/** Uploads and immediately draws a chunk in the shadow pass before any main pass. */
public final class VulkanFrameRegressionTest {
    public static void main(String[] args) {
        OpenGlHelper.defaultTexUnit = 0x84C0;
        OpenGlHelper.lightmapTexUnit = 0x84C1;
        VkEngine engine = VkEngine.get();
        engine.initHeadless(160, 90);
        try {
            VkContext ctx = engine.ctx;
            int texture = engine.textures.genTexture();
            ByteBuffer pixel = ByteBuffer.allocateDirect(4).putInt(0, 0xffffffff);
            assertTextureDescriptorStorageIdentity(engine, pixel);
            VulkanDescriptorChecks.run(engine);
            ByteBuffer quad = ByteBuffer.allocateDirect(4 * 28);
            VkChunkArena.Allocation chunk = null;
            // Exercise direct indexed draws even on GPUs that support indirect chunk batches.
            ctx.supportsMultiDrawIndirect = false;
            for (int i = 0; i < VkContext.MAX_FRAMES_IN_FLIGHT * 2; i++) {
                engine.ensureFrameRecording();
                long fence = ctx.inFlightFences[engine.activeFrameIndex()];
                chunk = engine.uploadChunkBuffer(chunk, quad, 28);
                engine.state.boundTexture[0] = texture;
                engine.textures.texImage2D(texture, 0, 1, 1, 0x80E1, pixel,
                        engine.ring, engine.activeCommandBuffer(), engine.activeFrameIndex());
                engine.uploadTexSubImage2D(0, 0, 0, 1, 1, 0x80E1, pixel);
                if (!engine.beginShadowPass(new VkShaderPackManager.ShadowLightSnapshot())) {
                    throw new AssertionError("Shadow pass did not start");
                }
                if (engine.textures.getTexture(texture).currentLayout != VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL) {
                    throw new AssertionError("Shadow pass sees an untransitioned uploaded texture");
                }
                engine.beginShadowCutoutChunks();
                engine.drawShadowChunkAllocation(chunk, 0, 0, 0);
                // A non-indexed read also lets synchronization validation resolve the vertex range.
                VK10.vkCmdDraw(engine.activeCommandBuffer(), 3, 1, (int) (chunk.offset / 28L), 0);
                if (VK10.vkGetFenceStatus(ctx.device, fence) != VK10.VK_SUCCESS) {
                    throw new AssertionError("Frame fence was reset before submission");
                }
                engine.endShadowPass();
                engine.flushIfRecording();
                if (VK10.vkGetFenceStatus(ctx.device, fence) != VK10.VK_SUCCESS) {
                    throw new AssertionError("Flushed frame did not signal its fence");
                }
            }
            System.out.println("PASS VulkanFrameRegressionTest");
        } finally {
            engine.shutdown();
        }
    }

    /** Recycled raw image-view handles must not make two texture allocations share a descriptor set. */
    private static void assertTextureDescriptorStorageIdentity(VkEngine engine, ByteBuffer pixel) {
        engine.ensureFrameRecording();
        int firstId = engine.textures.genTexture();
        int secondId = engine.textures.genTexture();
        engine.textures.texImage2D(firstId, 0, 1, 1, 0x80E1, pixel,
                engine.ring, engine.activeCommandBuffer(), engine.activeFrameIndex());
        engine.textures.texImage2D(secondId, 0, 1, 1, 0x80E1, pixel,
                engine.ring, engine.activeCommandBuffer(), engine.activeFrameIndex());
        long ubo = engine.ring.uboBuffer(engine.activeFrameIndex());
        int size = VkPipelineCache.WORLD_UBO_SIZE;
        long firstSet = engine.textures.getDescriptorSet(firstId, 0, ubo, size);
        long firstLightmap = engine.textures.getDescriptorSet(0, firstId, ubo, size);
        VkTextureManager.Texture first = engine.textures.getTexture(firstId);
        VkTextureManager.Texture second = engine.textures.getTexture(secondId);
        long secondView = second.imageView;
        second.imageView = first.imageView;
        try {
            long secondSet = engine.textures.getDescriptorSet(secondId, 0, ubo, size);
            long secondLightmap = engine.textures.getDescriptorSet(0, secondId, ubo, size);
            if (firstSet == secondSet || firstLightmap == secondLightmap) {
                throw new AssertionError("Different texture allocations shared a descriptor set after image-view handle reuse");
            }
            if (secondSet != engine.textures.getDescriptorSet(secondId, 0, ubo, size)) {
                throw new AssertionError("Repeated lookups of live storage did not hit the cache");
            }
        } finally {
            second.imageView = secondView;
            engine.textures.deleteTexture(firstId);
            engine.textures.deleteTexture(secondId);
        }
        engine.flushIfRecording();
    }
}
