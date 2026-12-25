package org.lwjgl.opengl;

public final class EXTFramebufferObject {
    public static final int GL_FRAMEBUFFER_EXT = GL30.GL_FRAMEBUFFER;
    public static final int GL_RENDERBUFFER_EXT = GL30.GL_RENDERBUFFER;
    public static final int GL_COLOR_ATTACHMENT0_EXT = GL30.GL_COLOR_ATTACHMENT0;
    public static final int GL_DEPTH_ATTACHMENT_EXT = GL30.GL_DEPTH_ATTACHMENT;
    public static final int GL_FRAMEBUFFER_COMPLETE_EXT = GL30.GL_FRAMEBUFFER_COMPLETE;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT_EXT = GL30.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT_EXT = GL30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER_EXT = GL30.GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER_EXT = GL30.GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER;
    private EXTFramebufferObject() {}
    public static int glGenFramebuffersEXT() { return GL30.glGenFramebuffers(); }
    public static void glBindFramebufferEXT(int t, int f) { GL30.glBindFramebuffer(t, f); }
    public static void glDeleteFramebuffersEXT(int f) { GL30.glDeleteFramebuffers(f); }
    public static int glCheckFramebufferStatusEXT(int t) { return GL30.glCheckFramebufferStatus(t); }
    public static void glFramebufferTexture2DEXT(int t, int a, int tt, int tex, int l) { GL30.glFramebufferTexture2D(t, a, tt, tex, l); }
    public static int glGenRenderbuffersEXT() { return GL30.glGenRenderbuffers(); }
    public static void glBindRenderbufferEXT(int t, int r) { GL30.glBindRenderbuffer(t, r); }
    public static void glDeleteRenderbuffersEXT(int r) { GL30.glDeleteRenderbuffers(r); }
    public static void glRenderbufferStorageEXT(int t, int f, int w, int h) { GL30.glRenderbufferStorage(t, f, w, h); }
    public static void glFramebufferRenderbufferEXT(int t, int a, int rt, int r) { GL30.glFramebufferRenderbuffer(t, a, rt, r); }
}
