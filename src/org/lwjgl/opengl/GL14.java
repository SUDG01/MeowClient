package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkRenderState;
import java.nio.IntBuffer;

public final class GL14 {
    public static final int GL_BLEND_DST_RGB = 0x80C8;
    public static final int GL_BLEND_SRC_RGB = 0x80C9;
    public static final int GL_BLEND_DST_ALPHA = 0x80CA;
    public static final int GL_BLEND_SRC_ALPHA = 0x80CB;
    public static final int GL_TEXTURE_LOD_BIAS = 0x8501;
    public static final int GL_FUNC_ADD = 0x8006;
    public static final int GL_DEPTH_TEXTURE_MODE = 0x884B;
    public static final int GL_TEXTURE_COMPARE_MODE = 0x884C;
    public static final int GL_COMPARE_R_TO_TEXTURE = 0x884E;

    private GL14() {}

    public static void glBlendFuncSeparate(int sfactorRGB, int dfactorRGB, int sfactorAlpha, int dfactorAlpha) {
        VkRenderState s = VkEngine.get().state;
        s.blendSrcRgb = sfactorRGB;
        s.blendDstRgb = dfactorRGB;
        s.blendSrcAlpha = sfactorAlpha;
        s.blendDstAlpha = dfactorAlpha;
    }

    public static void glBlendEquation(int mode) {}
    public static void glMultiDrawArrays(int mode, IntBuffer piFirst, IntBuffer piCount) {}
}
