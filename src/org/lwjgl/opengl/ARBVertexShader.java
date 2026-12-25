package org.lwjgl.opengl;

public final class ARBVertexShader {
    public static final int GL_VERTEX_SHADER_ARB = 0x8B31;
    public static final int GL_FRAGMENT_SHADER_ARB = 0x8B30;
    private ARBVertexShader() {}
    public static int glGetAttribLocationARB(int prog, CharSequence name) { return -1; }
    public static void glBindAttribLocationARB(int prog, int index, CharSequence name) {}
}
