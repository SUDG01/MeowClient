package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;
import org.lwjgl.LWJGLException;

/**
 * Headless offscreen Vulkan render surface replacing LWJGL 2's OpenGL Pbuffer.
 * Allows all render regression tests to run 100% natively on Vulkan with zero OpenGL context.
 */
public class Pbuffer {
    private final int width;
    private final int height;

    public Pbuffer(int width, int height, PixelFormat pixelFormat, Object renderTexture, Object sharedDrawable) throws LWJGLException {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    public void makeCurrent() throws LWJGLException {
        VkEngine.get().initHeadless(width, height);
        VkEngine.get().state.reset();
        VkEngine.get().state.vpX = 0;
        VkEngine.get().state.vpY = 0;
        VkEngine.get().state.vpW = width;
        VkEngine.get().state.vpH = height;
    }

    public void destroy() {
        VkEngine.get().shutdown();
    }
}
