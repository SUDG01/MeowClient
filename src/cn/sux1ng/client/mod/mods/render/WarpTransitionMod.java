package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.ScaledResolution;

/**
 * Smooth radial glowing wave-front world &amp; teleport transition adapted from NeoRaven B2.6.
 * <p>
 * Automatically triggers on {@code S07PacketRespawn}, cross-server {@code S01PacketJoinGame}
 * (ignoring initial login), and {@code S08PacketPlayerPosLook} teleports exceeding
 * {@link #minDistance} blocks (while ignoring Ender Pearl landings and minor rubberbands).
 */
public final class WarpTransitionMod extends Mod {
    private static final long LOGIN_GRACE_MS = 2500L;
    private static final long PEARL_GRACE_MS = 2200L;
    private static final long MIN_RETRIGGER_MS = 350L;

    public final NumberValue duration = new NumberValue("Duration", 0.85, 0.40, 1.80, 0.05);
    public final ModeValue colorMode = new ModeValue("Color", "Theme",
            new String[]{"Theme", "Cyan", "Violet", "Gold"});
    public final NumberValue minDistance = new NumberValue("MinDistance", 8.0, 4.0, 32.0, 1.0);
    public final BooleanValue onDimension = new BooleanValue("DimensionChange", true);

    private long firstJoinMs;
    private long lastPearlMs;
    private long activeStartNs;
    private boolean active;

    public WarpTransitionMod() {
        super("WarpTransition", Category.RENDER);
        addValues(duration, colorMode, minDistance, onDimension);
    }

    public static WarpTransitionMod instance() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(WarpTransitionMod.class);
    }

    public boolean isTransitionActive() {
        if (!active) return false;
        double elapsed = (System.nanoTime() - activeStartNs) * 1e-9;
        if (elapsed >= duration.getValue()) {
            active = false;
            return false;
        }
        return true;
    }

    @Override
    public void disable() {
        active = false;
    }

    /** Manually previews the warp wave transition (ClickGUI "Test Warp" button or {@code .victory warp}). */
    public void triggerPreview() {
        activeStartNs = System.nanoTime();
        active = true;
    }

    /** Marks a player Ender Pearl throw so its landing S08 teleport does not trigger a warp flash. */
    public static void markEnderPearlThrown() {
        WarpTransitionMod mod = instance();
        if (mod != null) {
            mod.lastPearlMs = System.currentTimeMillis();
        }
    }

    /** Hooked from {@code NetHandlerPlayClient.handleJoinGame}. */
    public static void onJoinGame() {
        WarpTransitionMod mod = instance();
        if (mod == null) return;
        long now = System.currentTimeMillis();
        if (mod.firstJoinMs == 0L) {
            // Suppress transition on initial login into the server
            mod.firstJoinMs = now;
            return;
        }
        if (mod.isEnable() && mod.onDimension.getValue() && (now - mod.firstJoinMs) > LOGIN_GRACE_MS) {
            mod.triggerSafe(now);
        }
    }

    /** Hooked from {@code NetHandlerPlayClient.handleRespawn}. */
    public static void onRespawn() {
        WarpTransitionMod mod = instance();
        if (mod == null || !mod.isEnable() || !mod.onDimension.getValue()) return;
        long now = System.currentTimeMillis();
        if (mod.firstJoinMs > 0L && (now - mod.firstJoinMs) <= LOGIN_GRACE_MS) return;
        mod.triggerSafe(now);
    }

    /** Hooked from {@code NetHandlerPlayClient.handlePlayerPosLook} with pre/post coordinates. */
    public static void onTeleportPacket(double oldX, double oldY, double oldZ,
                                        double newX, double newY, double newZ) {
        WarpTransitionMod mod = instance();
        if (mod == null || !mod.isEnable()) return;
        long now = System.currentTimeMillis();
        double distSq = (newX - oldX) * (newX - oldX)
                + (newY - oldY) * (newY - oldY)
                + (newZ - oldZ) * (newZ - oldZ);
        if (shouldTriggerTeleport(distSq, mod.minDistance.getValue(), now, mod.firstJoinMs, mod.lastPearlMs)) {
            mod.triggerSafe(now);
        }
    }

    /** Pure teleport trigger predicate exposed for headless regression tests. */
    public static boolean shouldTriggerTeleport(double distSq, double minDist,
                                                long nowMs, long firstJoinMs, long lastPearlMs) {
        if (distSq < minDist * minDist) return false;
        if (firstJoinMs > 0L && (nowMs - firstJoinMs) <= LOGIN_GRACE_MS) return false;
        if (lastPearlMs > 0L && (nowMs - lastPearlMs) <= PEARL_GRACE_MS) return false;
        return true;
    }

    private void triggerSafe(long nowMs) {
        long nowNs = System.nanoTime();
        if (active && (nowNs - activeStartNs) < MIN_RETRIGGER_MS * 1_000_000L) return;
        activeStartNs = nowNs;
        active = true;
    }

    private int resolveAccentRgb() {
        if (colorMode.is("Cyan")) return 0xFF38E4FF;
        if (colorMode.is("Violet")) return 0xFFB86BFF;
        if (colorMode.is("Gold")) return 0xFFFFBA38;
        return MeowTheme.scheme().primary;
    }

    @Override
    public void draw() {
        if (!active || mc == null) return;
        double dur = Math.max(0.2, duration.getValue());
        double elapsed = (System.nanoTime() - activeStartNs) * 1e-9;
        if (elapsed < 0.0 || elapsed >= dur) {
            active = false;
            return;
        }
        ScaledResolution sr = new ScaledResolution(mc);
        drawTransitionFrame(sr.getScaledWidth(), sr.getScaledHeight(),
                (float) (elapsed / dur), resolveAccentRgb());
    }

    /** Single-batch Vulkan radial wave-front overlay (usable live &amp; in GPU visual checks). */
    public static void drawTransitionFrame(int screenW, int screenH, float t, int accentArgb) {
        if (t <= 0.0F || t >= 1.0F) return;
        float cx = screenW * 0.5F;
        float cy = screenH * 0.5F;
        float maxR = (float) Math.hypot(cx, cy) * 1.18F;

        // Smooth ease-out wave expansion with peak energy around t = 0.30
        float ease = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
        float waveR = maxR * ease;
        float envelope = t < 0.25F ? (t / 0.25F) : (1.0F - (t - 0.25F) / 0.75F);
        envelope = Math.max(0.0F, Math.min(1.0F, envelope));

        int deepTint = TonalScheme.mix(0xFF070912, accentArgb, 0.22F);

        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            // Subtle atmospheric veil fading out cleanly as the shockwave clears the screen
            int veilAlpha = Math.round(96.0F * envelope * (1.0F - 0.55F * ease));
            if (veilAlpha > 1) {
                DrawUtil.drawRect(0, 0, screenW, screenH, TonalScheme.withAlpha(deepTint, veilAlpha));
            }

            // Concentric luminous wave-front rings (outer soft halo + crisp glowing core + trailing echo)
            int haloAlpha = Math.round(72.0F * envelope);
            int coreAlpha = Math.round(215.0F * envelope);
            int echoAlpha = Math.round(95.0F * envelope);

            if (waveR > 4.0F) {
                float dHalo = waveR * 2.0F;
                DrawUtil.drawRoundedOutline(cx - waveR, cy - waveR, dHalo, dHalo, waveR, 14.0,
                        TonalScheme.withAlpha(accentArgb, haloAlpha));
                DrawUtil.drawRoundedOutline(cx - waveR, cy - waveR, dHalo, dHalo, waveR, 3.0,
                        TonalScheme.withAlpha(0xFFFFFFFF, coreAlpha));
            }
            float echoR = waveR * 0.76F;
            if (echoR > 4.0F) {
                DrawUtil.drawRoundedOutline(cx - echoR, cy - echoR, echoR * 2.0, echoR * 2.0, echoR, 2.0,
                        TonalScheme.withAlpha(accentArgb, echoAlpha));
            }

            // 16 subtle warp speed-lines streaking radially behind the wave-front
            int streakAlpha = Math.round(135.0F * envelope);
            if (streakAlpha > 2) {
                float inner = Math.max(8.0F, waveR * 0.62F);
                float outer = Math.max(inner + 4.0F, waveR * 0.98F);
                int streakCol = TonalScheme.withAlpha(accentArgb, streakAlpha);
                for (int i = 0; i < 16; i++) {
                    double a = i * (Math.PI / 8.0) + ease * 0.35;
                    float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                    DrawUtil.line(cx + ca * inner, cy + sa * inner, cx + ca * outer, cy + sa * outer, 1.5, streakCol);
                }
            }
        }
    }
}
