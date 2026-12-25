package org.lwjgl.opengl;

public final class ARBMultitexture {
    public static final int GL_TEXTURE0_ARB = 0x84C0;
    public static final int GL_TEXTURE1_ARB = 0x84C1;
    public static final int GL_TEXTURE2_ARB = 0x84C2;
    private ARBMultitexture() {}
    public static void glActiveTextureARB(int t) { GL13.glActiveTexture(t); }
    public static void glClientActiveTextureARB(int t) { GL13.glClientActiveTexture(t); }
    public static void glMultiTexCoord2fARB(int t, float s, float u) { GL13.glMultiTexCoord2f(t, s, u); }
}
