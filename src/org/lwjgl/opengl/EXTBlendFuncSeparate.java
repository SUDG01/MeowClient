package org.lwjgl.opengl;

public final class EXTBlendFuncSeparate {
    private EXTBlendFuncSeparate() {}
    public static void glBlendFuncSeparateEXT(int sr, int dr, int sa, int da) { GL14.glBlendFuncSeparate(sr, dr, sa, da); }
}
