package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;

public final class GL13 {
    public static final int GL_TEXTURE0 = 0x84C0;
    public static final int GL_TEXTURE1 = 0x84C1;
    public static final int GL_TEXTURE2 = 0x84C2;
    public static final int GL_ACTIVE_TEXTURE = 0x84E0;
    public static final int GL_COMBINE = 0x8570;
    public static final int GL_COMBINE_RGB = 0x8571;
    public static final int GL_COMBINE_ALPHA = 0x8572;
    public static final int GL_INTERPOLATE = 0x8575;
    public static final int GL_CONSTANT = 0x8576;
    public static final int GL_PRIMARY_COLOR = 0x8577;
    public static final int GL_PREVIOUS = 0x8578;
    public static final int GL_SOURCE0_RGB = 0x8580;
    public static final int GL_SOURCE1_RGB = 0x8581;
    public static final int GL_SOURCE2_RGB = 0x8582;
    public static final int GL_SOURCE0_ALPHA = 0x8588;
    public static final int GL_SOURCE1_ALPHA = 0x8589;
    public static final int GL_SOURCE2_ALPHA = 0x858A;
    public static final int GL_OPERAND0_RGB = 0x8590;
    public static final int GL_OPERAND1_RGB = 0x8591;
    public static final int GL_OPERAND2_RGB = 0x8592;
    public static final int GL_OPERAND0_ALPHA = 0x8598;
    public static final int GL_OPERAND1_ALPHA = 0x8599;
    public static final int GL_OPERAND2_ALPHA = 0x859A;

    private GL13() {}

    public static void glActiveTexture(int texture) {
        int unit = Math.max(0, Math.min(7, texture - GL_TEXTURE0));
        VkEngine.get().state.activeTextureUnit = unit;
    }

    public static void glClientActiveTexture(int texture) {
        int unit = Math.max(0, Math.min(7, texture - GL_TEXTURE0));
        VkEngine.get().state.clientActiveTextureUnit = unit;
    }

    public static void glMultiTexCoord2f(int target, float s, float t) {
        if (target == GL_TEXTURE1) {
            VkEngine.get().state.lightmapU = s;
            VkEngine.get().state.lightmapV = t;
        }
    }
}
