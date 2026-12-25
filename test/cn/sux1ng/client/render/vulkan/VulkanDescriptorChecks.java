package cn.sux1ng.client.render.vulkan;

import java.util.HashSet;
import java.util.Set;

/** Uses the offscreen engine to exercise allocation, retirement and descriptor pool growth. */
public final class VulkanDescriptorChecks {
    public static void run(VkEngine engine) {
        VkTextureManager textures = engine.textures;
        VkUiRenderer ui = engine.uiRenderer;
        int id = textures.genTexture();
        engine.ensureFrameRecording();
        int frame = engine.activeFrameIndex();
        textures.texImage2D(id, 0, 1, 1, 0x80E1, null, engine.ring, engine.activeCommandBuffer(), frame);
        VkTextureManager.Texture texture = textures.getTexture(id);
        long first = ui.textureDescriptor(texture);
        long firstSerial = texture.storageSerial;
        textures.texImage2D(id, 0, 2, 2, 0x80E1, null, engine.ring, engine.activeCommandBuffer(), frame);
        long second = ui.textureDescriptor(texture);
        if (firstSerial == texture.storageSerial || first == second || second != ui.textureDescriptor(texture)) {
            throw new AssertionError("UI descriptor did not follow the texture storage lifetime");
        }

        // A UBO growth must invalidate lookups for the old handle, even while it is still live.
        long oldBuffer = engine.ring.uboBuffer(frame);
        int size = VkPipelineCache.WORLD_UBO_SIZE;
        long oldSet = textures.getDescriptorSet(id, 0, oldBuffer, size);
        engine.ring.allocUbo(frame, (int) engine.ring.uboCapacity(frame) + 1);
        if (oldBuffer == engine.ring.uboBuffer(frame) || oldSet == textures.getDescriptorSet(id, 0, oldBuffer, size)) {
            throw new AssertionError("Retired UBO remained in the descriptor cache");
        }
        textures.forgetUbo(oldBuffer);
        engine.flushIfRecording();

        // Simulate independent UI allocations using one live view, without allocating thousands of images.
        VkTextureManager.Texture probe = new VkTextureManager.Texture(-1);
        probe.imageView = texture.imageView;
        Set<Long> live = new HashSet<>();
        live.add(first);
        live.add(second);
        for (int i = 1; i <= 2050; i++) {
            probe.storageSerial = -i;
            if (!live.add(ui.textureDescriptor(probe))) {
                throw new AssertionError("UI descriptor reused while still in flight at allocation " + i);
            }
        }
        for (int i = 1; i < VkContext.MAX_FRAMES_IN_FLIGHT; i++) {
            engine.ensureFrameRecording();
            engine.flushIfRecording();
        }
        engine.ensureFrameRecording();
        probe.storageSerial = -2051;
        if (ui.textureDescriptor(probe) != first || ui.textureDescriptor(texture) != second) {
            throw new AssertionError("Only the completed allocation should have been recycled");
        }
        for (int i = 1; i <= 2051; i++) ui.releaseTextureDescriptor(-i);
        textures.deleteTexture(id);
        engine.flushIfRecording();
    }
}
