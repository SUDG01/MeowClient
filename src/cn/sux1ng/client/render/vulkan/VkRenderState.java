package cn.sux1ng.client.render.vulkan;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * Zero-allocation CPU fixed-function graphics state machine replacing OpenGL's driver-side
 * matrix stacks, blend/depth/cull/fog/alpha/lighting/texenv/viewport/scissor state.
 */
public final class VkRenderState {
    public static final int GL_MODELVIEW = 0x1700;
    public static final int GL_PROJECTION = 0x1701;
    public static final int GL_TEXTURE = 0x1702;

    public static final int GL_NEVER = 0x0200;
    public static final int GL_LESS = 0x0201;
    public static final int GL_EQUAL = 0x0202;
    public static final int GL_LEQUAL = 0x0203;
    public static final int GL_GREATER = 0x0204;
    public static final int GL_NOTEQUAL = 0x0205;
    public static final int GL_GEQUAL = 0x0206;
    public static final int GL_ALWAYS = 0x0207;

    public static final int GL_ZERO = 0;
    public static final int GL_ONE = 1;
    public static final int GL_SRC_COLOR = 0x0300;
    public static final int GL_ONE_MINUS_SRC_COLOR = 0x0301;
    public static final int GL_SRC_ALPHA = 0x0302;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int GL_DST_ALPHA = 0x0304;
    public static final int GL_ONE_MINUS_DST_ALPHA = 0x0305;
    public static final int GL_DST_COLOR = 0x0306;
    public static final int GL_ONE_MINUS_DST_COLOR = 0x0307;

    public static final int GL_FRONT = 0x0404;
    public static final int GL_BACK = 0x0405;
    public static final int GL_FRONT_AND_BACK = 0x0408;

    public static final int GL_LINEAR = 0x2601;
    public static final int GL_EXP = 0x0800;
    public static final int GL_EXP2 = 0x0801;

    private static final int MV_DEPTH = 48;
    private static final int PROJ_DEPTH = 16;
    private static final int TEX_DEPTH = 16;

    // Flat column-major 4x4 matrix stacks (zero heap allocation during rendering)
    private final float[] mvStack = new float[MV_DEPTH * 16];
    private final float[] projStack = new float[PROJ_DEPTH * 16];
    private final float[] tex0Stack = new float[TEX_DEPTH * 16];
    private final float[] tex1Stack = new float[TEX_DEPTH * 16];
    private int mvTop = 0;
    private int projTop = 0;
    private int tex0Top = 0;
    private int tex1Top = 0;
    private int matrixMode = GL_MODELVIEW;
    private final float[] scratch = new float[16];
    private final float[] scratch2 = new float[16];

    // Active texture units (0 = diffuse/albedo, 1 = lightmap)
    public int activeTextureUnit = 0;
    public int clientActiveTextureUnit = 0;
    public final boolean[] tex2dEnabled = new boolean[8];
    public final int[] boundTexture = new int[8];
    public float lightmapU = 240f;
    public float lightmapV = 240f;

    // Color & normal
    public float colorR = 1f, colorG = 1f, colorB = 1f, colorA = 1f;
    public float normalX = 0f, normalY = 1f, normalZ = 0f;

    // Alpha test
    public boolean alphaTestEnabled = false;
    public int alphaFunc = GL_ALWAYS;
    public float alphaRef = 0f;

    // Depth
    public boolean depthTestEnabled = false;
    public boolean depthMask = true;
    public int depthFunc = GL_LESS;
    public float clearDepth = 1.0f;

    // Blend
    public boolean blendEnabled = false;
    public int blendSrcRgb = GL_ONE;
    public int blendDstRgb = GL_ZERO;
    public int blendSrcAlpha = GL_ONE;
    public int blendDstAlpha = GL_ZERO;

    // Cull & rasterizer
    public boolean cullEnabled = false;
    public int cullFace = GL_BACK;
    public boolean polygonOffsetEnabled = false;
    public float polygonOffsetFactor = 0f;
    public float polygonOffsetUnits = 0f;
    public float lineWidth = 1.0f;
    public int shadeModel = 0x1D01; // GL_SMOOTH

    // Color mask & clear color
    public boolean maskR = true, maskG = true, maskB = true, maskA = true;
    public float clearR = 0f, clearG = 0f, clearB = 0f, clearA = 1f;

    // Viewport & Scissor (OpenGL bottom-left coordinates)
    public int vpX = 0, vpY = 0, vpW = 1280, vpH = 720;
    public boolean scissorEnabled = false;
    public int scX = 0, scY = 0, scW = 1280, scH = 720;

    // Fog
    public boolean fogEnabled = false;
    public int fogMode = GL_EXP;
    public float fogDensity = 1.0f;
    public float fogStart = 0.0f;
    public float fogEnd = 1.0f;
    public float fogR = 0f, fogG = 0f, fogB = 0f, fogA = 1f;

    // Lighting (matches MC RenderHelper 2 directional lights + ambient)
    public boolean lightingEnabled = false;
    public boolean colorMaterialEnabled = false;
    public boolean rescaleNormalEnabled = false;
    public boolean normalizeEnabled = false;
    public final boolean[] lightEnabled = new boolean[8];
    public final float[] light0DirEye = new float[]{0.2f, 1.0f, -0.7f, 0f};
    public final float[] light1DirEye = new float[]{-0.2f, 1.0f, 0.7f, 0f};
    public float light0Diffuse = 0.6f;
    public float light1Diffuse = 0.6f;
    public float lightAmbient = 0.4f;

    // TexEnv overlay (used by RendererLivingEntity for red hurt flash / white creeper flash)
    public boolean texEnvCombine = false;
    public float texEnvR = 1f, texEnvG = 0f, texEnvB = 0f, texEnvA = 0f;
    public int texEnvModeUnit0 = 0x2100; // GL_MODULATE

    // Small attrib stack for GlStateManager.pushAttrib / popAttrib
    private static final class AttribSnapshot {
        boolean lighting, colorMaterial, alphaTest, blend, depthTest, depthMask, cull, fog, texEnvCombine;
        boolean[] tex2d = new boolean[4];
        boolean[] lights = new boolean[4];
        int alphaFunc, depthFunc, blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha, cullFace, shadeModel;
        float alphaRef, colorR, colorG, colorB, colorA;
        boolean maskR, maskG, maskB, maskA;
    }

    private final AttribSnapshot[] attribStack = new AttribSnapshot[16];
    private int attribTop = 0;

    public VkRenderState() {
        reset();
    }

    public void reset() {
        mvTop = projTop = tex0Top = tex1Top = 0;
        setIdentity(mvStack, 0);
        setIdentity(projStack, 0);
        setIdentity(tex0Stack, 0);
        setIdentity(tex1Stack, 0);
        matrixMode = GL_MODELVIEW;
        activeTextureUnit = 0;
        clientActiveTextureUnit = 0;
        Arrays.fill(tex2dEnabled, false);
        Arrays.fill(boundTexture, 0);
        lightmapU = 240f;
        lightmapV = 240f;
        colorR = colorG = colorB = colorA = 1f;
        normalX = 0f;
        normalY = 1f;
        normalZ = 0f;
        alphaTestEnabled = false;
        alphaFunc = GL_ALWAYS;
        alphaRef = 0f;
        depthTestEnabled = false;
        depthMask = true;
        depthFunc = GL_LESS;
        clearDepth = 1f;
        blendEnabled = false;
        blendSrcRgb = GL_ONE;
        blendDstRgb = GL_ZERO;
        blendSrcAlpha = GL_ONE;
        blendDstAlpha = GL_ZERO;
        cullEnabled = false;
        cullFace = GL_BACK;
        polygonOffsetEnabled = false;
        polygonOffsetFactor = 0f;
        polygonOffsetUnits = 0f;
        lineWidth = 1f;
        shadeModel = 0x1D01;
        maskR = maskG = maskB = maskA = true;
        clearR = clearG = clearB = 0f;
        clearA = 1f;
        scissorEnabled = false;
        fogEnabled = false;
        fogMode = GL_EXP;
        fogDensity = 1f;
        fogStart = 0f;
        fogEnd = 1f;
        fogR = fogG = fogB = 0f;
        fogA = 1f;
        lightingEnabled = false;
        colorMaterialEnabled = false;
        Arrays.fill(lightEnabled, false);
        texEnvCombine = false;
        texEnvA = 0f;
        texEnvModeUnit0 = 0x2100;
        attribTop = 0;
    }

    // ==================== Matrix Operations ====================

    public void matrixMode(int mode) {
        this.matrixMode = mode;
    }

    public int getMatrixMode() {
        return matrixMode;
    }

    private float[] currentStack() {
        if (matrixMode == GL_PROJECTION) return projStack;
        if (matrixMode == GL_TEXTURE) return activeTextureUnit == 1 ? tex1Stack : tex0Stack;
        return mvStack;
    }

    private int currentOffset() {
        if (matrixMode == GL_PROJECTION) return projTop * 16;
        if (matrixMode == GL_TEXTURE) return (activeTextureUnit == 1 ? tex1Top : tex0Top) * 16;
        return mvTop * 16;
    }

    public void pushMatrix() {
        if (matrixMode == GL_PROJECTION) {
            if (projTop + 1 < PROJ_DEPTH) {
                System.arraycopy(projStack, projTop * 16, projStack, (projTop + 1) * 16, 16);
                projTop++;
            }
        } else if (matrixMode == GL_TEXTURE) {
            if (activeTextureUnit == 1) {
                if (tex1Top + 1 < TEX_DEPTH) {
                    System.arraycopy(tex1Stack, tex1Top * 16, tex1Stack, (tex1Top + 1) * 16, 16);
                    tex1Top++;
                }
            } else {
                if (tex0Top + 1 < TEX_DEPTH) {
                    System.arraycopy(tex0Stack, tex0Top * 16, tex0Stack, (tex0Top + 1) * 16, 16);
                    tex0Top++;
                }
            }
        } else {
            if (mvTop + 1 < MV_DEPTH) {
                System.arraycopy(mvStack, mvTop * 16, mvStack, (mvTop + 1) * 16, 16);
                mvTop++;
            }
        }
    }

    public void popMatrix() {
        if (matrixMode == GL_PROJECTION) {
            if (projTop > 0) projTop--;
        } else if (matrixMode == GL_TEXTURE) {
            if (activeTextureUnit == 1) {
                if (tex1Top > 0) tex1Top--;
            } else {
                if (tex0Top > 0) tex0Top--;
            }
        } else {
            if (mvTop > 0) mvTop--;
        }
    }

    public int getModelViewStackDepth() {
        return mvTop + 1;
    }

    public int getProjectionStackDepth() {
        return projTop + 1;
    }

    public void loadIdentity() {
        setIdentity(currentStack(), currentOffset());
    }

    public void translate(float x, float y, float z) {
        if (x == 0f && y == 0f && z == 0f) return;
        float[] m = currentStack();
        int o = currentOffset();
        m[o + 12] += m[o] * x + m[o + 4] * y + m[o + 8] * z;
        m[o + 13] += m[o + 1] * x + m[o + 5] * y + m[o + 9] * z;
        m[o + 14] += m[o + 2] * x + m[o + 6] * y + m[o + 10] * z;
        m[o + 15] += m[o + 3] * x + m[o + 7] * y + m[o + 11] * z;
    }

    public void scale(float x, float y, float z) {
        if (x == 1f && y == 1f && z == 1f) return;
        float[] m = currentStack();
        int o = currentOffset();
        m[o] *= x;     m[o + 1] *= x;  m[o + 2] *= x;  m[o + 3] *= x;
        m[o + 4] *= y; m[o + 5] *= y;  m[o + 6] *= y;  m[o + 7] *= y;
        m[o + 8] *= z; m[o + 9] *= z;  m[o + 10] *= z; m[o + 11] *= z;
    }

    public void rotate(float angleDeg, float x, float y, float z) {
        if (angleDeg == 0f) return;
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len < 1e-7f) return;
        x /= len;
        y /= len;
        z /= len;
        double rad = Math.toRadians(angleDeg);
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        float omc = 1f - c;

        float[] r = scratch;
        r[0] = x * x * omc + c;      r[4] = x * y * omc - z * s;  r[8] = x * z * omc + y * s;  r[12] = 0f;
        r[1] = y * x * omc + z * s;  r[5] = y * y * omc + c;      r[9] = y * z * omc - x * s;  r[13] = 0f;
        r[2] = z * x * omc - y * s;  r[6] = z * y * omc + x * s;  r[10] = z * z * omc + c;     r[14] = 0f;
        r[3] = 0f;                   r[7] = 0f;                   r[11] = 0f;                  r[15] = 1f;
        multMatrixArray(r);
    }

    public void ortho(double left, double right, double bottom, double top, double zNear, double zFar) {
        float rl = (float) (right - left);
        float tb = (float) (top - bottom);
        float fn = (float) (zFar - zNear);
        if (rl == 0f || tb == 0f || fn == 0f) return;
        float[] m = scratch;
        Arrays.fill(m, 0f);
        m[0] = 2f / rl;
        m[5] = 2f / tb;
        m[10] = -2f / fn;
        m[12] = (float) (-(right + left) / rl);
        m[13] = (float) (-(top + bottom) / tb);
        m[14] = (float) (-(zFar + zNear) / fn);
        m[15] = 1f;
        multMatrixArray(m);
    }

    public void perspective(float fovyDeg, float aspect, float zNear, float zFar) {
        float f = (float) (1.0 / Math.tan(Math.toRadians(fovyDeg) * 0.5));
        float[] m = scratch;
        Arrays.fill(m, 0f);
        m[0] = f / aspect;
        m[5] = f;
        m[10] = (zFar + zNear) / (zNear - zFar);
        m[11] = -1f;
        m[14] = (2f * zFar * zNear) / (zNear - zFar);
        multMatrixArray(m);
    }

    public void multMatrix(FloatBuffer buf) {
        int pos = buf.position();
        for (int i = 0; i < 16; i++) scratch[i] = buf.get(pos + i);
        multMatrixArray(scratch);
    }

    public void multMatrixArray(float[] rhs) {
        float[] lhs = currentStack();
        int o = currentOffset();
        mul4x4(lhs, o, rhs, 0, scratch2, 0);
        System.arraycopy(scratch2, 0, lhs, o, 16);
    }

    public void copyModelView(float[] dst, int dstOff) {
        System.arraycopy(mvStack, mvTop * 16, dst, dstOff, 16);
    }

    public void copyProjection(float[] dst, int dstOff) {
        System.arraycopy(projStack, projTop * 16, dst, dstOff, 16);
    }

    public void copyTex0Matrix(float[] dst, int dstOff) {
        System.arraycopy(tex0Stack, tex0Top * 16, dst, dstOff, 16);
    }

    public void copyMvp(float[] dst, int dstOff) {
        mul4x4(projStack, projTop * 16, mvStack, mvTop * 16, dst, dstOff);
    }

    public boolean isPerspectiveProjection() {
        return Math.abs(projStack[projTop * 16 + 15]) < 0.01f
                && Math.abs(projStack[projTop * 16 + 11] + 1.0f) < 0.1f;
    }

    public void getMatrix(int pname, FloatBuffer out) {
        int pos = out.position();
        float[] src;
        int off;
        if (pname == 0x0BA7) { // GL_PROJECTION_MATRIX
            src = projStack;
            off = projTop * 16;
        } else if (pname == 0x0BA8) { // GL_TEXTURE_MATRIX
            src = activeTextureUnit == 1 ? tex1Stack : tex0Stack;
            off = (activeTextureUnit == 1 ? tex1Top : tex0Top) * 16;
        } else {
            src = mvStack;
            off = mvTop * 16;
        }
        for (int i = 0; i < 16; i++) out.put(pos + i, src[off + i]);
    }

    // ==================== Lighting ====================

    public void setLight(int light, int pname, FloatBuffer params) {
        int idx = light - 0x4000;
        if (idx < 0 || idx > 1 || params == null) return;
        int p = params.position();
        if (pname == 0x1203) { // GL_POSITION
            float x = params.get(p), y = params.get(p + 1), z = params.get(p + 2), w = params.get(p + 3);
            // OpenGL transforms light position by current ModelView matrix at call time!
            float[] mv = mvStack;
            int o = mvTop * 16;
            float ex = mv[o] * x + mv[o + 4] * y + mv[o + 8] * z + mv[o + 12] * w;
            float ey = mv[o + 1] * x + mv[o + 5] * y + mv[o + 9] * z + mv[o + 13] * w;
            float ez = mv[o + 2] * x + mv[o + 6] * y + mv[o + 10] * z + mv[o + 14] * w;
            float len = (float) Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (len > 1e-6f) {
                ex /= len;
                ey /= len;
                ez /= len;
            }
            float[] dst = idx == 0 ? light0DirEye : light1DirEye;
            dst[0] = ex;
            dst[1] = ey;
            dst[2] = ez;
            dst[3] = 0f;
        } else if (pname == 0x1201) { // GL_DIFFUSE
            float d = params.get(p);
            if (idx == 0) light0Diffuse = d;
            else light1Diffuse = d;
        }
    }

    public void setLightModel(int pname, FloatBuffer params) {
        if (pname == 0x0B53 && params != null) { // GL_LIGHT_MODEL_AMBIENT
            lightAmbient = params.get(params.position());
        }
    }

    // ==================== TexEnv ====================

    public void setTexEnvi(int target, int pname, int param) {
        if (target != 0x2300) return; // GL_TEXTURE_ENV
        if (pname == 0x2200) { // GL_TEXTURE_ENV_MODE
            if (activeTextureUnit == 0) {
                texEnvModeUnit0 = param;
            }
            if (activeTextureUnit == 1 && param != 0x8570) { // not GL_COMBINE
                texEnvCombine = false;
            }
        } else if (pname == 0x8571) { // GL_COMBINE_RGB
            // RendererLivingEntity enables hurt/creeper flash by setting Unit 1 GL_COMBINE_RGB = GL_INTERPOLATE (0x8575)
            // and disables it in unsetBrightness() by resetting Unit 1 GL_COMBINE_RGB = GL_MODULATE (0x2100).
            if (activeTextureUnit == 1) {
                texEnvCombine = (param == 0x8575);
            }
        }
    }

    public void setTexEnv(int target, int pname, FloatBuffer params) {
        if (target == 0x2300 && pname == 0x2201 && params != null) { // GL_TEXTURE_ENV_COLOR
            int p = params.position();
            texEnvR = params.get(p);
            texEnvG = params.get(p + 1);
            texEnvB = params.get(p + 2);
            texEnvA = params.get(p + 3);
        }
    }

    // ==================== Attrib Stack ====================

    public void pushAttrib() {
        if (attribTop >= attribStack.length) return;
        AttribSnapshot s = attribStack[attribTop];
        if (s == null) s = attribStack[attribTop] = new AttribSnapshot();
        attribTop++;
        s.lighting = lightingEnabled;
        s.colorMaterial = colorMaterialEnabled;
        s.alphaTest = alphaTestEnabled;
        s.blend = blendEnabled;
        s.depthTest = depthTestEnabled;
        s.depthMask = depthMask;
        s.cull = cullEnabled;
        s.fog = fogEnabled;
        s.texEnvCombine = texEnvCombine;
        System.arraycopy(tex2dEnabled, 0, s.tex2d, 0, 4);
        System.arraycopy(lightEnabled, 0, s.lights, 0, 4);
        s.alphaFunc = alphaFunc;
        s.alphaRef = alphaRef;
        s.depthFunc = depthFunc;
        s.blendSrcRgb = blendSrcRgb;
        s.blendDstRgb = blendDstRgb;
        s.blendSrcAlpha = blendSrcAlpha;
        s.blendDstAlpha = blendDstAlpha;
        s.cullFace = cullFace;
        s.shadeModel = shadeModel;
        s.colorR = colorR;
        s.colorG = colorG;
        s.colorB = colorB;
        s.colorA = colorA;
        s.maskR = maskR;
        s.maskG = maskG;
        s.maskB = maskB;
        s.maskA = maskA;
    }

    public void popAttrib() {
        if (attribTop <= 0) return;
        AttribSnapshot s = attribStack[--attribTop];
        lightingEnabled = s.lighting;
        colorMaterialEnabled = s.colorMaterial;
        alphaTestEnabled = s.alphaTest;
        blendEnabled = s.blend;
        depthTestEnabled = s.depthTest;
        depthMask = s.depthMask;
        cullEnabled = s.cull;
        fogEnabled = s.fog;
        texEnvCombine = s.texEnvCombine;
        System.arraycopy(s.tex2d, 0, tex2dEnabled, 0, 4);
        System.arraycopy(s.lights, 0, lightEnabled, 0, 4);
        alphaFunc = s.alphaFunc;
        alphaRef = s.alphaRef;
        depthFunc = s.depthFunc;
        blendSrcRgb = s.blendSrcRgb;
        blendDstRgb = s.blendDstRgb;
        blendSrcAlpha = s.blendSrcAlpha;
        blendDstAlpha = s.blendDstAlpha;
        cullFace = s.cullFace;
        shadeModel = s.shadeModel;
        colorR = s.colorR;
        colorG = s.colorG;
        colorB = s.colorB;
        colorA = s.colorA;
        maskR = s.maskR;
        maskG = s.maskG;
        maskB = s.maskB;
        maskA = s.maskA;
    }

    // ==================== Enable / Query Helpers ====================

    public void setCap(int cap, boolean enabled) {
        switch (cap) {
            case 0x0DE1: tex2dEnabled[activeTextureUnit] = enabled; break;
            case 0x0BE2: blendEnabled = enabled; break;
            case 0x0B71: depthTestEnabled = enabled; break;
            case 0x0B44: cullEnabled = enabled; break;
            case 0x0BC0: alphaTestEnabled = enabled; break;
            case 0x0B60: fogEnabled = enabled; break;
            case 0x0B50: lightingEnabled = enabled; break;
            case 0x0B57: colorMaterialEnabled = enabled; break;
            case 0x0C11: scissorEnabled = enabled; break;
            case 0x8037: polygonOffsetEnabled = enabled; break;
            case 0x0BA1: normalizeEnabled = enabled; break;
            case 0x803A: rescaleNormalEnabled = enabled; break;
            default:
                if (cap >= 0x4000 && cap < 0x4008) {
                    lightEnabled[cap - 0x4000] = enabled;
                }
                break;
        }
    }

    public boolean isEnabled(int cap) {
        switch (cap) {
            case 0x0DE1: return tex2dEnabled[activeTextureUnit];
            case 0x0BE2: return blendEnabled;
            case 0x0B71: return depthTestEnabled;
            case 0x0B44: return cullEnabled;
            case 0x0BC0: return alphaTestEnabled;
            case 0x0B60: return fogEnabled;
            case 0x0B50: return lightingEnabled;
            case 0x0B57: return colorMaterialEnabled;
            case 0x0C11: return scissorEnabled;
            case 0x8037: return polygonOffsetEnabled;
            case 0x0BA1: return normalizeEnabled;
            case 0x803A: return rescaleNormalEnabled;
            default:
                if (cap >= 0x4000 && cap < 0x4008) return lightEnabled[cap - 0x4000];
                return false;
        }
    }

    public int getInteger(int pname) {
        switch (pname) {
            case 0x0BA0: return matrixMode;
            case 0x0BA3: return getModelViewStackDepth();
            case 0x0BA4: return getProjectionStackDepth();
            case 0x0B54: return shadeModel;
            case 0x80C9: return blendSrcRgb;
            case 0x80C8: return blendDstRgb;
            case 0x80CB: return blendSrcAlpha;
            case 0x80CA: return blendDstAlpha;
            case 0x8069: return boundTexture[activeTextureUnit];
            case 0x84E0: return 0x84C0 + activeTextureUnit;
            case 0x0D33: return VkEngine.get().maxTextureSize();
            case 0x8CA6: return VkEngine.get().boundFramebufferId();
            default: return 0;
        }
    }

    public void getInteger(int pname, IntBuffer out) {
        int p = out.position();
        if (pname == 0x0BA2) { // GL_VIEWPORT
            out.put(p, vpX);
            out.put(p + 1, vpY);
            out.put(p + 2, vpW);
            out.put(p + 3, vpH);
        } else if (pname == 0x0C10) { // GL_SCISSOR_BOX
            out.put(p, scX);
            out.put(p + 1, scY);
            out.put(p + 2, scW);
            out.put(p + 3, scH);
        } else {
            out.put(p, getInteger(pname));
        }
    }

    public boolean getBoolean(int pname) {
        if (pname == 0x0B72) return depthMask; // GL_DEPTH_WRITEMASK
        return isEnabled(pname);
    }

    public float getFloat(int pname) {
        if (pname == 0x0B21) return lineWidth; // GL_LINE_WIDTH
        if (pname == 0x84FF) { // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
            VkEngine e = VkEngine.get();
            return e.isReady() ? e.ctx.maxAnisotropy : 16f;
        }
        return 0f;
    }

    public void getFloat(int pname, FloatBuffer out) {
        if (pname == 0x0BA6 || pname == 0x0BA7 || pname == 0x0BA8) {
            getMatrix(pname, out);
        } else if (pname == 0x0B00) { // GL_CURRENT_COLOR
            int p = out.position();
            out.put(p, colorR);
            out.put(p + 1, colorG);
            out.put(p + 2, colorB);
            out.put(p + 3, colorA);
        } else {
            out.put(out.position(), getFloat(pname));
        }
    }

    // ==================== Static Matrix Helpers ====================

    public static void setIdentity(float[] m, int o) {
        m[o] = 1f;     m[o + 1] = 0f;  m[o + 2] = 0f;  m[o + 3] = 0f;
        m[o + 4] = 0f; m[o + 5] = 1f;  m[o + 6] = 0f;  m[o + 7] = 0f;
        m[o + 8] = 0f; m[o + 9] = 0f;  m[o + 10] = 1f; m[o + 11] = 0f;
        m[o + 12] = 0f; m[o + 13] = 0f; m[o + 14] = 0f; m[o + 15] = 1f;
    }

    public static void mul4x4(float[] a, int ao, float[] b, int bo, float[] dst, int d) {
        for (int col = 0; col < 4; col++) {
            float b0 = b[bo + col * 4];
            float b1 = b[bo + col * 4 + 1];
            float b2 = b[bo + col * 4 + 2];
            float b3 = b[bo + col * 4 + 3];
            dst[d + col * 4] = a[ao] * b0 + a[ao + 4] * b1 + a[ao + 8] * b2 + a[ao + 12] * b3;
            dst[d + col * 4 + 1] = a[ao + 1] * b0 + a[ao + 5] * b1 + a[ao + 9] * b2 + a[ao + 13] * b3;
            dst[d + col * 4 + 2] = a[ao + 2] * b0 + a[ao + 6] * b1 + a[ao + 10] * b2 + a[ao + 14] * b3;
            dst[d + col * 4 + 3] = a[ao + 3] * b0 + a[ao + 7] * b1 + a[ao + 11] * b2 + a[ao + 15] * b3;
        }
    }
}
