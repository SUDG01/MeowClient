package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.EntityLivingBase;

import java.awt.Color;

/**
 * CS2 / VALORANT-grade dynamic crosshair supporting Cross, Dot, T-Shape, and Circle styles,
 * smooth movement/jump/bow dynamic spread, and crimson hit-feedback flash + diagonal hitmarker ticks.
 */
public final class CrosshairMod extends Mod {
    public final ModeValue style = new ModeValue("CrosshairStyle", "Cross", new String[]{"Cross", "Dot", "TShape", "Circle"});
    public final NumberValue length = new NumberValue("Length", 5.5, 1.5, 14.0, 0.5);
    public final NumberValue thickness = new NumberValue("Thickness", 1.4, 0.8, 3.5, 0.1);
    public final NumberValue gap = new NumberValue("Gap", 3.0, 0.0, 12.0, 0.5);
    public final BooleanValue centerDot = new BooleanValue("CenterDot", true);
    public final BooleanValue outline = new BooleanValue("Outline", true);
    public final BooleanValue dynamicSpread = new BooleanValue("DynamicSpread", true);
    public final BooleanValue hitFeedback = new BooleanValue("HitFeedback", true);
    public final BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public final ColorValue color = new ColorValue("Color", new Color(255, 255, 255));

    private static final int HIT_CRIMSON = 0xFFFF4D6D;
    private static final long HIT_DURATION_NANOS = 230_000_000L;

    private float smoothSpread = 0.0f;
    private long lastHitNanos = 0L;
    private long lastFrameNanos = 0L;

    public CrosshairMod() {
        super("Crosshair", Category.RENDER);
        color.setVisibility(() -> !themeColor.getValue());
        addValues(style, length, thickness, gap, centerDot, outline, dynamicSpread, hitFeedback, themeColor, color);
    }

    public static CrosshairMod get() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(CrosshairMod.class);
    }

    public static boolean isReplacingVanilla() {
        CrosshairMod mod = get();
        return mod != null && mod.isEnable();
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!hitFeedback.getValue()) return;
        if (mc == null || event.getPlayer() != mc.thePlayer) return;
        if (event.getTarget() instanceof EntityLivingBase) {
            triggerHitFeedback();
        }
    }

    /** Triggers hit-feedback pulse (called on combat hit or from visual tests). */
    public void triggerHitFeedback() {
        lastHitNanos = System.nanoTime();
    }

    /** Returns normalized hit-feedback intensity in [0, 1] at the given nanoTime. */
    public float hitIntensity(long nowNanos) {
        if (!hitFeedback.getValue() || lastHitNanos == 0L) return 0.0f;
        long elapsed = nowNanos - lastHitNanos;
        if (elapsed < 0L || elapsed >= HIT_DURATION_NANOS) return 0.0f;
        float t = 1.0f - (elapsed / (float) HIT_DURATION_NANOS);
        return t * t;
    }

    public void renderCrosshair(ScaledResolution sr) {
        if (!isEnable() || sr == null) return;
        float cx = sr.getScaledWidth() * 0.5f;
        float cy = sr.getScaledHeight() * 0.5f;
        float targetSpread = computeTargetSpread();
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : (now - lastFrameNanos) * 1.0e-9f;
        lastFrameNanos = now;
        dt = Math.max(0.001f, Math.min(0.05f, dt));
        float k = 1.0f - (float) Math.exp(-16.0f * dt);
        smoothSpread += (targetSpread - smoothSpread) * k;

        renderAt(cx, cy, smoothSpread, hitIntensity(now));
    }

    private float computeTargetSpread() {
        if (!dynamicSpread.getValue() || mc == null || mc.thePlayer == null) return 0.0f;
        double speed = Math.hypot(mc.thePlayer.motionX, mc.thePlayer.motionZ);
        float spread = (float) Math.min(4.2, speed * 14.0);
        if (mc.thePlayer.isSprinting()) spread += 1.4f;
        if (!mc.thePlayer.onGround) spread += 2.6f;
        if (mc.thePlayer.isUsingItem()) {
            float pull = Math.min(1.0f, mc.thePlayer.getItemInUseDuration() / 20.0f);
            spread = Math.max(0.0f, spread - 2.2f * pull);
        }
        return Math.min(7.5f, spread);
    }

    /** Direct rendering entry point used by both in-game overlay and GPU verification tests. */
    public void renderAt(float cx, float cy, float extraSpread, float hitPulse) {
        TonalScheme s = MeowTheme.scheme();
        int baseCol = themeColor.getValue()
                ? DrawUtil.blend(s.primary, 0xFFFFFFFF, 0.25f)
                : (0xFF000000 | (color.getRGB() & 0x00FFFFFF));
        float pulse = Math.max(0.0f, Math.min(1.0f, hitPulse));
        int mainCol = pulse > 0.01f ? DrawUtil.blend(baseCol, HIT_CRIMSON, pulse) : baseCol;
        int outCol = 0xD80A0810;

        float len = length.getValue().floatValue();
        float th = thickness.getValue().floatValue();
        float g = gap.getValue().floatValue() + Math.max(0.0f, extraSpread) + pulse * 3.0f;
        boolean out = outline.getValue();
        String mode = style.getValue();

        if ("Circle".equals(mode)) {
            float r = Math.max(2.5f, g + len * 0.55f);
            if (out) {
                DrawUtil.drawRoundedOutline(cx - r - 0.75f, cy - r - 0.75f, (r + 0.75f) * 2.0f, (r + 0.75f) * 2.0f,
                        r + 0.75f, th + 1.4f, outCol);
            }
            DrawUtil.drawRoundedOutline(cx - r, cy - r, r * 2.0f, r * 2.0f, r, th, mainCol);
        } else if (!"Dot".equals(mode)) {
            float halfT = th * 0.5f;
            // Left, Right, Bottom arms (and Top arm when style == Cross)
            drawArm(cx - g - len, cy - halfT, len, th, out, outCol, mainCol);
            drawArm(cx + g, cy - halfT, len, th, out, outCol, mainCol);
            drawArm(cx - halfT, cy + g, th, len, out, outCol, mainCol);
            if ("Cross".equals(mode)) {
                drawArm(cx - halfT, cy - g - len, th, len, out, outCol, mainCol);
            }
        }

        if (centerDot.getValue() || "Dot".equals(mode)) {
            float dotR = "Dot".equals(mode) ? Math.max(1.4f, th * 0.95f) : Math.max(0.95f, th * 0.55f);
            if (out) {
                DrawUtil.drawCircle(cx, cy, dotR + 0.8f, outCol);
            }
            DrawUtil.drawCircle(cx, cy, dotR, mainCol);
        }

        // Crisp VALORANT / CS2 diagonal hitmarker ticks during hit feedback
        if (pulse > 0.03f) {
            float d0 = g + 2.2f;
            float d1 = d0 + 3.6f * (0.65f + 0.35f * pulse);
            int hmCol = MeowTheme.withAlpha(HIT_CRIMSON, Math.round(240 * pulse));
            float lw = Math.max(1.1f, th * 0.85f);
            DrawUtil.line(cx - d0, cy - d0, cx - d1, cy - d1, lw, hmCol);
            DrawUtil.line(cx + d0, cy - d0, cx + d1, cy - d1, lw, hmCol);
            DrawUtil.line(cx - d0, cy + d0, cx - d1, cy + d1, lw, hmCol);
            DrawUtil.line(cx + d0, cy + d0, cx + d1, cy + d1, lw, hmCol);
        }
    }

    private static void drawArm(float x, float y, float w, float h, boolean outline, int outCol, int fillCol) {
        if (outline) {
            DrawUtil.drawRoundedRect(x - 0.8f, y - 0.8f, w + 1.6f, h + 1.6f, 0.9f, outCol);
        }
        DrawUtil.drawRoundedRect(x, y, w, h, 0.5f, fillCol);
    }
}
