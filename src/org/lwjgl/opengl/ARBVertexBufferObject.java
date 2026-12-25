package org.lwjgl.opengl;

import java.nio.ByteBuffer;

public final class ARBVertexBufferObject {
    public static final int GL_ARRAY_BUFFER_ARB = 0x8892;
    public static final int GL_STATIC_DRAW_ARB = 0x88E4;
    private ARBVertexBufferObject() {}
    public static int glGenBuffersARB() { return GL15.glGenBuffers(); }
    public static void glBindBufferARB(int t, int b) { GL15.glBindBuffer(t, b); }
    public static void glBufferDataARB(int t, ByteBuffer d, int u) { GL15.glBufferData(t, d, u); }
    public static void glDeleteBuffersARB(int b) { GL15.glDeleteBuffers(b); }
}
