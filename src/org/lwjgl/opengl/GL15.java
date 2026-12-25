package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;
import java.nio.ByteBuffer;

public final class GL15 {
    public static final int GL_ARRAY_BUFFER = 0x8892;
    public static final int GL_STATIC_DRAW = 0x88E4;
    private GL15() {}
    public static int glGenBuffers() { return VkEngine.get().genVboId(); }
    public static void glBindBuffer(int target, int buffer) { VkEngine.get().bindVboId(buffer); }
    public static void glBufferData(int target, ByteBuffer data, int usage) {}
    public static void glDeleteBuffers(int buffer) { VkEngine.get().deleteVboId(buffer); }
}
