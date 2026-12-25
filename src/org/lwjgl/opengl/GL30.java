package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;

public final class GL30 {
    public static final int GL_FRAMEBUFFER = 0x8D40;
    public static final int GL_RENDERBUFFER = 0x8D41;
    public static final int GL_COLOR_ATTACHMENT0 = 0x8CE0;
    public static final int GL_DEPTH_ATTACHMENT = 0x8D00;
    public static final int GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT = 0x8CD6;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT = 0x8CD7;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER = 0x8CDB;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER = 0x8CDC;
    public static final int GL_FRAMEBUFFER_BINDING = 0x8CA6;

    private GL30() {}

    public static int glGenFramebuffers() { return VkEngine.get().genFramebufferId(); }
    public static void glBindFramebuffer(int target, int fbo) { VkEngine.get().bindFramebufferId(fbo); }
    public static void glDeleteFramebuffers(int fbo) {}
    public static int glCheckFramebufferStatus(int target) { return GL_FRAMEBUFFER_COMPLETE; }
    public static void glFramebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {}
    public static int glGenRenderbuffers() { return 1; }
    public static void glBindRenderbuffer(int target, int rbo) {}
    public static void glDeleteRenderbuffers(int rbo) {}
    public static void glRenderbufferStorage(int target, int internalformat, int width, int height) {}
    public static void glFramebufferRenderbuffer(int target, int attachment, int renderbuffertarget, int renderbuffer) {}
    public static String glGetStringi(int name, int index) { return ""; }
    public static void glGenerateMipmap(int target) {}
}
