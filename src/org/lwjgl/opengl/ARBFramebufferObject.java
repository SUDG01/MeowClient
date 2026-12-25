package org.lwjgl.opengl;

public final class ARBFramebufferObject {
    public static final int GL_FRAMEBUFFER = GL30.GL_FRAMEBUFFER;
    public static final int GL_RENDERBUFFER = GL30.GL_RENDERBUFFER;
    public static final int GL_COLOR_ATTACHMENT0 = GL30.GL_COLOR_ATTACHMENT0;
    public static final int GL_DEPTH_ATTACHMENT = GL30.GL_DEPTH_ATTACHMENT;
    public static final int GL_FRAMEBUFFER_COMPLETE = GL30.GL_FRAMEBUFFER_COMPLETE;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT = GL30.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT = GL30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER = GL30.GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER = GL30.GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER;
    private ARBFramebufferObject() {}
    public static int glGenFramebuffers() { return GL30.glGenFramebuffers(); }
    public static void glBindFramebuffer(int t, int f) { GL30.glBindFramebuffer(t, f); }
    public static void glDeleteFramebuffers(int f) { GL30.glDeleteFramebuffers(f); }
    public static int glCheckFramebufferStatus(int t) { return GL30.glCheckFramebufferStatus(t); }
    public static void glFramebufferTexture2D(int t, int a, int tt, int tex, int l) { GL30.glFramebufferTexture2D(t, a, tt, tex, l); }
    public static int glGenRenderbuffers() { return GL30.glGenRenderbuffers(); }
    public static void glBindRenderbuffer(int t, int r) { GL30.glBindRenderbuffer(t, r); }
    public static void glDeleteRenderbuffers(int r) { GL30.glDeleteRenderbuffers(r); }
    public static void glRenderbufferStorage(int t, int f, int w, int h) { GL30.glRenderbufferStorage(t, f, w, h); }
    public static void glFramebufferRenderbuffer(int t, int a, int rt, int r) { GL30.glFramebufferRenderbuffer(t, a, rt, r); }
}
