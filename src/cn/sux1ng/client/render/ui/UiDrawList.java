package cn.sux1ng.client.render.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java 2D UI command stream with zero OpenGL/Vulkan/Minecraft dependencies.
 *
 * <p>All high-level primitives (rounded rects, gradients, outlines, circles, soft shadows,
 * bloom halos, frosted backdrop blur regions, lines, textured/rounded quads, and glyph quads)
 * compile into a flat list of transformed, alpha-modulated commands with pre-intersected clip
 * rects. Both {@code GlUiBackend} and {@code VulkanUiBackend} consume this exact stream.</p>
 */
public final class UiDrawList {
    public static final int OP_SDF_RECT = 1;
    public static final int OP_LINE = 2;
    public static final int OP_BLUR_RECT = 3;
    public static final int OP_TEXTURE_QUAD = 4;
    public static final int OP_CLIP = 5;

    /** Flat command record (reused/pooled per frame to keep allocation overhead minimal). */
    public static final class Cmd {
        public int op;
        public float x, y, w, h;
        public float rTL, rTR, rBR, rBL;
        public int cTL, cTR, cBR, cBL;
        /** For SDF_RECT: 0 = fill, <0 = outline (-thickness), >0 = soft shadow/bloom feather. For LINE: thickness. For BLUR_RECT: blur strength. */
        public float param;
        /** For TEXTURE_QUAD: UV coordinates. */
        public float u0, v0, u1, v1;
        /** For TEXTURE_QUAD: backend-agnostic texture identifier (e.g. FontAtlas.Page, Integer GL id, ResourceLocation). */
        public Object texture;
        /** For CLIP: true enables scissor to (x,y,w,h), false disables scissor. */
        public boolean clipEnabled;
    }

    private final List<Cmd> commands = new ArrayList<>(256);
    private int count;

    // CPU-side state stacks eliminate per-draw GL state queries and matrix stack calls.
    private final float[] alphaStack = new float[32];
    private int alphaDepth;
    private float currentAlpha = 1f;

    private final UiRect[] clipStack = new UiRect[32];
    private int clipDepth;
    private UiRect emittedClip;

    private final float[] txStack = new float[32];
    private final float[] tyStack = new float[32];
    private final float[] sxStack = new float[32];
    private final float[] syStack = new float[32];
    private int transformDepth;
    private float tx, ty, sx = 1f, sy = 1f;

    public void clear() {
        for (int i = 0; i < count; i++) {
            commands.get(i).texture = null;
        }
        count = 0;
        alphaDepth = 0;
        currentAlpha = 1f;
        clipDepth = 0;
        emittedClip = null;
        transformDepth = 0;
        tx = 0f;
        ty = 0f;
        sx = 1f;
        sy = 1f;
    }

    public int size() {
        return count;
    }

    public boolean isEmpty() {
        return count == 0;
    }

    public Cmd get(int index) {
        return commands.get(index);
    }

    public float currentAlpha() {
        return currentAlpha;
    }

    public UiRect currentClip() {
        return clipDepth == 0 ? null : clipStack[clipDepth - 1];
    }

    private Cmd next(int op) {
        Cmd cmd;
        if (count < commands.size()) {
            cmd = commands.get(count);
        } else {
            cmd = new Cmd();
            commands.add(cmd);
        }
        count++;
        cmd.op = op;
        cmd.texture = null;
        cmd.clipEnabled = false;
        cmd.param = 0f;
        cmd.rTL = cmd.rTR = cmd.rBR = cmd.rBL = 0f;
        cmd.u0 = cmd.v0 = cmd.u1 = cmd.v1 = 0f;
        return cmd;
    }

    // ==================== State Stacks ====================

    public void pushAlpha(float factor) {
        if (alphaDepth < alphaStack.length) {
            alphaStack[alphaDepth++] = currentAlpha;
        }
        currentAlpha *= clamp01(factor);
    }

    public void popAlpha() {
        if (alphaDepth > 0) {
            currentAlpha = alphaStack[--alphaDepth];
        } else {
            currentAlpha = 1f;
        }
    }

    public void pushTransform(float translateX, float translateY, float scaleX, float scaleY) {
        if (transformDepth < txStack.length) {
            txStack[transformDepth] = tx;
            tyStack[transformDepth] = ty;
            sxStack[transformDepth] = sx;
            syStack[transformDepth] = sy;
            transformDepth++;
        }
        tx += translateX * sx;
        ty += translateY * sy;
        sx *= scaleX;
        sy *= scaleY;
    }

    public void pushTranslate(float translateX, float translateY) {
        pushTransform(translateX, translateY, 1f, 1f);
    }

    public void pushScale(float scaleX, float scaleY) {
        pushTransform(0f, 0f, scaleX, scaleY);
    }

    public void popTransform() {
        if (transformDepth > 0) {
            transformDepth--;
            tx = txStack[transformDepth];
            ty = tyStack[transformDepth];
            sx = sxStack[transformDepth];
            sy = syStack[transformDepth];
        } else {
            tx = 0f;
            ty = 0f;
            sx = 1f;
            sy = 1f;
        }
    }

    public void pushClip(float x, float y, float w, float h) {
        UiRect transformed = new UiRect(tx + x * sx, ty + y * sy, Math.max(0f, w) * sx, Math.max(0f, h) * sy);
        UiRect effective = clipDepth == 0 ? transformed : clipStack[clipDepth - 1].intersect(transformed);
        if (clipDepth < clipStack.length) {
            clipStack[clipDepth++] = effective;
        }
        syncClip(effective);
    }

    public void popClip() {
        if (clipDepth > 0) {
            clipDepth--;
        }
        UiRect effective = clipDepth == 0 ? null : clipStack[clipDepth - 1];
        syncClip(effective);
    }

    private void syncClip(UiRect nextClip) {
        if (sameRect(emittedClip, nextClip)) return;
        emittedClip = nextClip;
        Cmd cmd = next(OP_CLIP);
        if (nextClip != null) {
            cmd.clipEnabled = true;
            cmd.x = nextClip.x;
            cmd.y = nextClip.y;
            cmd.w = nextClip.w;
            cmd.h = nextClip.h;
        } else {
            cmd.clipEnabled = false;
        }
    }

    // ==================== Primitives ====================

    public void rect(float x, float y, float w, float h, int color) {
        roundedRect(x, y, w, h, 0f, 0f, 0f, 0f, color, color, color, color);
    }

    public void roundedRect(float x, float y, float w, float h, float radius, int color) {
        roundedRect(x, y, w, h, radius, radius, radius, radius, color, color, color, color);
    }

    public void roundedRect(float x, float y, float w, float h, float rTL, float rTR, float rBR, float rBL, int color) {
        roundedRect(x, y, w, h, rTL, rTR, rBR, rBL, color, color, color, color);
    }

    public void roundedGradientH(float x, float y, float w, float h, float radius, int leftColor, int rightColor) {
        roundedRect(x, y, w, h, radius, radius, radius, radius, leftColor, rightColor, rightColor, leftColor);
    }

    public void roundedGradientV(float x, float y, float w, float h, float radius, int topColor, int bottomColor) {
        roundedRect(x, y, w, h, radius, radius, radius, radius, topColor, topColor, bottomColor, bottomColor);
    }

    public void gradient(float x, float y, float w, float h, int cTL, int cTR, int cBR, int cBL) {
        roundedRect(x, y, w, h, 0f, 0f, 0f, 0f, cTL, cTR, cBR, cBL);
    }

    public void roundedRect(float x, float y, float w, float h,
                            float rTL, float rTR, float rBR, float rBL,
                            int cTL, int cTR, int cBR, int cBL) {
        if (!(w > 0f && h > 0f) || currentAlpha <= 0.001f) return;
        int mTL = applyAlpha(cTL), mTR = applyAlpha(cTR), mBR = applyAlpha(cBR), mBL = applyAlpha(cBL);
        if (((mTL | mTR | mBR | mBL) >>> 24) == 0) return;
        float tw = w * sx, th = h * sy;
        float rScale = Math.min(sx, sy);
        float maxR = Math.min(tw, th) * 0.5f;
        Cmd cmd = next(OP_SDF_RECT);
        cmd.x = tx + x * sx;
        cmd.y = ty + y * sy;
        cmd.w = tw;
        cmd.h = th;
        cmd.rTL = clamp(rTL * rScale, 0f, maxR);
        cmd.rTR = clamp(rTR * rScale, 0f, maxR);
        cmd.rBR = clamp(rBR * rScale, 0f, maxR);
        cmd.rBL = clamp(rBL * rScale, 0f, maxR);
        cmd.cTL = mTL;
        cmd.cTR = mTR;
        cmd.cBR = mBR;
        cmd.cBL = mBL;
        cmd.param = 0f;
    }

    public void roundedOutline(float x, float y, float w, float h, float radius, float thickness, int color) {
        roundedOutline(x, y, w, h, radius, radius, radius, radius, thickness, color);
    }

    public void roundedOutline(float x, float y, float w, float h,
                               float rTL, float rTR, float rBR, float rBL,
                               float thickness, int color) {
        if (!(w > 0f && h > 0f) || thickness <= 0f || currentAlpha <= 0.001f) return;
        int mc = applyAlpha(color);
        if ((mc >>> 24) == 0) return;
        float tw = w * sx, th = h * sy;
        float rScale = Math.min(sx, sy);
        float maxR = Math.min(tw, th) * 0.5f;
        Cmd cmd = next(OP_SDF_RECT);
        cmd.x = tx + x * sx;
        cmd.y = ty + y * sy;
        cmd.w = tw;
        cmd.h = th;
        cmd.rTL = clamp(rTL * rScale, 0f, maxR);
        cmd.rTR = clamp(rTR * rScale, 0f, maxR);
        cmd.rBR = clamp(rBR * rScale, 0f, maxR);
        cmd.rBL = clamp(rBL * rScale, 0f, maxR);
        cmd.cTL = cmd.cTR = cmd.cBR = cmd.cBL = mc;
        cmd.param = -Math.max(0.5f, Math.min(thickness * rScale, maxR));
    }

    /** Analytical soft drop shadow or bloom halo rendered via the SDF softness path. */
    public void shadow(float x, float y, float w, float h, float radius, float blurRadius, float spread, float offsetY, int color) {
        if (!(w > 0f && h > 0f) || blurRadius <= 0f || currentAlpha <= 0.001f) return;
        int mc = applyAlpha(color);
        if ((mc >>> 24) == 0) return;
        float sx0 = x - spread;
        float sy0 = y - spread + offsetY;
        float sw = w + spread * 2f;
        float sh = h + spread * 2f;
        float tw = sw * sx, th = sh * sy;
        float rScale = Math.min(sx, sy);
        float maxR = Math.min(tw, th) * 0.5f;
        float r = clamp((radius + spread) * rScale, 0f, maxR);
        Cmd cmd = next(OP_SDF_RECT);
        cmd.x = tx + sx0 * sx;
        cmd.y = ty + sy0 * sy;
        cmd.w = tw;
        cmd.h = th;
        cmd.rTL = cmd.rTR = cmd.rBR = cmd.rBL = r;
        cmd.cTL = cmd.cTR = cmd.cBR = cmd.cBL = mc;
        cmd.param = Math.max(0.5f, blurRadius * rScale);
    }

    public void bloom(float x, float y, float w, float h, float radius, float spread, int color) {
        shadow(x, y, w, h, radius, spread * 1.4f, spread * 0.45f, 0f, color);
    }

    public void blurRect(float x, float y, float w, float h, float radius, float strength, int tintColor) {
        blurRect(x, y, w, h, radius, radius, radius, radius, strength, tintColor);
    }

    public void blurRect(float x, float y, float w, float h,
                         float rTL, float rTR, float rBR, float rBL,
                         float strength, int tintColor) {
        if (!(w > 0f && h > 0f) || currentAlpha <= 0.001f) return;
        float tw = w * sx, th = h * sy;
        float rScale = Math.min(sx, sy);
        float maxR = Math.min(tw, th) * 0.5f;
        Cmd cmd = next(OP_BLUR_RECT);
        cmd.x = tx + x * sx;
        cmd.y = ty + y * sy;
        cmd.w = tw;
        cmd.h = th;
        cmd.rTL = clamp(rTL * rScale, 0f, maxR);
        cmd.rTR = clamp(rTR * rScale, 0f, maxR);
        cmd.rBR = clamp(rBR * rScale, 0f, maxR);
        cmd.rBL = clamp(rBL * rScale, 0f, maxR);
        cmd.param = Math.max(0f, strength);
        cmd.cTL = cmd.cTR = cmd.cBR = cmd.cBL = applyAlpha(tintColor);
    }

    public void circle(float cx, float cy, float radius, int color) {
        if (radius <= 0f) return;
        roundedRect(cx - radius, cy - radius, radius * 2f, radius * 2f, radius, color);
    }

    public void line(float x1, float y1, float x2, float y2, float thickness, int color) {
        line(x1, y1, x2, y2, thickness, color, color);
    }

    public void line(float x1, float y1, float x2, float y2, float thickness, int colorStart, int colorEnd) {
        if (thickness <= 0f || currentAlpha <= 0.001f) return;
        int m1 = applyAlpha(colorStart), m2 = applyAlpha(colorEnd);
        if (((m1 | m2) >>> 24) == 0) return;
        Cmd cmd = next(OP_LINE);
        cmd.x = tx + x1 * sx;
        cmd.y = ty + y1 * sy;
        cmd.w = tx + x2 * sx;
        cmd.h = ty + y2 * sy;
        cmd.param = thickness * Math.min(sx, sy);
        cmd.cTL = m1;
        cmd.cTR = m2;
    }

    public void texturedQuad(Object texture, float x, float y, float w, float h,
                             float u0, float v0, float u1, float v1, int color, float radius) {
        if (texture == null || !(w > 0f && h > 0f) || currentAlpha <= 0.001f) return;
        int mc = applyAlpha(color);
        if ((mc >>> 24) == 0) return;
        float tw = w * sx, th = h * sy;
        float rScale = Math.min(sx, sy);
        float maxR = Math.min(tw, th) * 0.5f;
        float r = clamp(radius * rScale, 0f, maxR);
        Cmd cmd = next(OP_TEXTURE_QUAD);
        cmd.texture = texture;
        cmd.x = tx + x * sx;
        cmd.y = ty + y * sy;
        cmd.w = tw;
        cmd.h = th;
        cmd.u0 = u0;
        cmd.v0 = v0;
        cmd.u1 = u1;
        cmd.v1 = v1;
        cmd.cTL = cmd.cTR = cmd.cBR = cmd.cBL = mc;
        cmd.rTL = cmd.rTR = cmd.rBR = cmd.rBL = r;
    }

    private int applyAlpha(int argb) {
        if (currentAlpha >= 0.999f) return argb;
        int a = Math.round(((argb >>> 24) & 0xFF) * currentAlpha);
        return (Math.max(0, Math.min(255, a)) << 24) | (argb & 0x00FFFFFF);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static float clamp01(float value) {
        return clamp(value, 0f, 1f);
    }

    private static boolean sameRect(UiRect a, UiRect b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return Math.abs(a.x - b.x) < 1e-3f && Math.abs(a.y - b.y) < 1e-3f
                && Math.abs(a.w - b.w) < 1e-3f && Math.abs(a.h - b.h) < 1e-3f;
    }
}
