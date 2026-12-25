package cn.sux1ng.client.ui;

import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.util.DrawUtil;

/**
 * Shared Material 3 tonal palette and NeoRaven-inspired elevated surface primitives
 * for Sakura, Twilight, and Cream themes.
 */
public final class MeowTheme {
    public static final class Palette {
        public final int backdropTop, backdropBottom, surface, sidebar, card, hover;
        public final int accent, accentSoft, secondary, outline, text, muted;

        private Palette(TonalScheme s) {
            this.backdropTop = s.backdropTop;
            this.backdropBottom = s.backdropBottom;
            this.surface = s.surfaceLow;
            this.sidebar = s.surfaceLowest;
            this.card = s.surface;
            this.hover = s.surfaceHigh;
            this.accent = s.primary;
            this.accentSoft = s.primaryContainer;
            this.secondary = s.secondary;
            this.outline = s.outlineVariant;
            this.text = s.onSurface;
            this.muted = s.onSurfaceVariant;
        }
    }

    private static final Palette SAKURA = new Palette(TonalScheme.SAKURA);
    private static final Palette TWILIGHT = new Palette(TonalScheme.TWILIGHT);
    private static final Palette CREAM = new Palette(TonalScheme.CREAM);

    private MeowTheme() {
    }

    public static TonalScheme scheme() {
        if (ClickGUIMod.theme.is("Light")) return TonalScheme.CREAM;
        if (ClickGUIMod.theme.is("Skeet")) return TonalScheme.TWILIGHT;
        return TonalScheme.SAKURA;
    }

    public static Palette current() {
        if (ClickGUIMod.theme.is("Light")) return CREAM;
        if (ClickGUIMod.theme.is("Skeet")) return TWILIGHT;
        return SAKURA;
    }

    public static void backdrop(int width, int height) {
        TonalScheme s = scheme();
        DrawUtil.drawGradientVertical(0, 0, width, height, s.backdropTop, s.backdropBottom);
        DrawUtil.drawBloom(width - 140, -50, 190, 190, 95, 45, withAlpha(s.secondary, s.dark ? 18 : 26));
        DrawUtil.drawBloom(-60, height - 130, 210, 210, 105, 50, withAlpha(s.primary, s.dark ? 20 : 28));
    }

    /**
     * Lightweight translucent world scrim for frosted-glass ClickGUIs so the live 3D Minecraft world
     * remains clearly visible around the GUI while optical Kawase blur shines cleanly through each panel.
     */
    public static void clickGuiBackdrop(int width, int height) {
        if (!ClickGUIMod.frosted.getValue()) {
            backdrop(width, height);
            return;
        }
        TonalScheme s = scheme();
        DrawUtil.drawGradientVertical(0, 0, width, height,
                withAlpha(s.backdropTop, s.dark ? 62 : 42),
                withAlpha(s.backdropBottom, s.dark ? 88 : 58));
        DrawUtil.drawBloom(width - 140, -50, 190, 190, 95, 45, withAlpha(s.secondary, s.dark ? 16 : 20));
        DrawUtil.drawBloom(-60, height - 130, 210, 210, 105, 50, withAlpha(s.primary, s.dark ? 18 : 22));
    }

    /** Returns true when ClickGUI frosted-glass rendering is enabled. */
    public static boolean isClickGuiFrosted() {
        return ClickGUIMod.frosted.getValue();
    }

    /**
     * Calibrates an inner ClickGUI card/surface alpha for frosted mode so the blurred world shines
     * smoothly behind cards without ever hurting text readability.
     */
    public static int glassSurface(int argb, int darkFrostedAlpha, int lightFrostedAlpha) {
        if (!ClickGUIMod.frosted.getValue()) return argb;
        TonalScheme s = scheme();
        float op = ClickGUIMod.glassOpacity.getValue().floatValue();
        float scale = Math.max(0.65f, Math.min(1.35f, op / 0.56f));
        int base = s.dark ? darkFrostedAlpha : lightFrostedAlpha;
        return withAlpha(argb, Math.max(32, Math.min(238, Math.round(base * scale))));
    }

    /**
     * Optical acrylic frosted-glass shell tailored for both Window and Panels ClickGUIs:
     * wide Dual-Kawase backdrop blur, contrast-safe translucent tint, subtle specular glass sheen,
     * and crisp luminous bevel border.
     */
    public static void clickGuiGlass(double x, double y, double width, double height, double radius) {
        if (!ClickGUIMod.frosted.getValue()) {
            glassPanel(x, y, width, height, radius);
            return;
        }
        TonalScheme s = scheme();
        float op = ClickGUIMod.glassOpacity.getValue().floatValue();
        float tintFrac = s.dark ? op : Math.min(0.88f, op + 0.12f);
        int blurTint = withAlpha(s.frostTint, Math.round(tintFrac * 255f));

        DrawUtil.drawShadow(x, y, width, height, radius, 16, 1.5, 6, s.shadow);
        DrawUtil.drawBlur(x, y, width, height, radius, 8.0, blurTint);
        // Delicate translucent optical sheen (never opaque!) so blurred scene glows softly behind text
        DrawUtil.roundedGradientVertical(x, y, width, height, radius,
                withAlpha(s.surfaceLow, s.dark ? 34 : 52),
                withAlpha(s.surfaceDim, s.dark ? 54 : 38));
        // Crisp glass outer bevel rim + inner luminous specular edge
        DrawUtil.drawRoundedOutline(x, y, width, height, radius, 1.05, s.frostBorder);
        if (width > 12 && height > 12) {
            DrawUtil.drawRoundedOutline(x + 0.9, y + 0.9, width - 1.8, height - 1.8,
                    Math.max(0.5, radius - 0.9), 0.65, s.frostHighlight);
        }
    }

    /** Elevated frosted glass shell with soft SDF drop shadow and subtle rim border. */
    public static void glassPanel(double x, double y, double width, double height, double radius) {
        TonalScheme s = scheme();
        DrawUtil.drawShadow(x, y, width, height, radius, 14, 1.5, 5, s.shadow);
        DrawUtil.drawBlur(x, y, width, height, radius, 5.5, s.frostTint);
        DrawUtil.roundedGradientVertical(x, y, width, height, radius,
                withAlpha(s.surfaceLow, s.dark ? 215 : 232),
                withAlpha(s.surfaceDim, s.dark ? 228 : 240));
        DrawUtil.drawRoundedOutline(x, y, width, height, radius, 1.0, s.frostBorder);
    }

    /**
     * Multi-layer SDF neon outer outline glow + luminous gradient contour rim for HUD cards & panels.
     * Call directly before/around a panel so the wide halo blooms behind the surface while the bright rim hugs the edge.
     */
    public static void outlineGlowBackdrop(double x, double y, double width, double height, double radius,
                                           int primaryColor, int secondaryColor, float intensity) {
        float k = Math.max(0.15f, Math.min(2.2f, intensity));
        float phase = (float) (0.5 + 0.5 * Math.sin(System.nanoTime() * 1.8e-9));
        int cOuter = DrawUtil.blend(primaryColor, secondaryColor, phase * 0.65f);
        int cInner = DrawUtil.blend(secondaryColor, primaryColor, phase * 0.65f);
        DrawUtil.drawBloom(x - 1.5, y - 1.5, width + 3.0, height + 3.0, radius + 1.5, 11.0 * Math.min(1.5f, k),
                withAlpha(cOuter, Math.min(255, Math.round(72 * k))));
        DrawUtil.drawBloom(x - 0.5, y - 0.5, width + 1.0, height + 1.0, radius + 0.5, 5.2 * Math.min(1.4f, k),
                withAlpha(cInner, Math.min(255, Math.round(118 * k))));
    }

    /** Crisp luminous neon rim drawn on top of a panel's border when OutlineGlow is enabled. */
    public static void outlineGlowRim(double x, double y, double width, double height, double radius,
                                      int primaryColor, int secondaryColor, float intensity) {
        float k = Math.max(0.15f, Math.min(2.2f, intensity));
        float phase = (float) (0.5 + 0.5 * Math.sin(System.nanoTime() * 1.8e-9));
        int rimCol = DrawUtil.blend(primaryColor, secondaryColor, phase);
        int brightRim = DrawUtil.blend(rimCol, 0xFFFFFFFF, 0.28f);
        DrawUtil.drawRoundedOutline(x, y, width, height, radius, 1.25,
                withAlpha(brightRim, Math.min(255, Math.round(215 * Math.min(1.18f, k)))));
    }

    /** Convenience wrapper for theme-tinted HUD glass panel with optional OutlineGlow. */
    public static void glassPanel(double x, double y, double width, double height, double radius,
                                  boolean outlineGlow, int primaryColor, int secondaryColor, float glowIntensity) {
        if (outlineGlow) {
            outlineGlowBackdrop(x, y, width, height, radius, primaryColor, secondaryColor, glowIntensity);
        }
        glassPanel(x, y, width, height, radius);
        if (outlineGlow) {
            outlineGlowRim(x, y, width, height, radius, primaryColor, secondaryColor, glowIntensity);
        }
    }

    public static void glassPanel(double x, double y, double width, double height, double radius, boolean outlineGlow) {
        TonalScheme s = scheme();
        glassPanel(x, y, width, height, radius, outlineGlow, s.primary, s.secondary, 1.0f);
    }

    public static void panel(double x, double y, double width, double height, double radius) {
        TonalScheme s = scheme();
        DrawUtil.drawShadow(x, y, width, height, radius, 10, 1, 3, s.shadow);
        DrawUtil.roundedGradientVertical(x, y, width, height, radius, s.surfaceLow, s.surfaceDim);
        DrawUtil.drawRoundedOutline(x, y, width, height, radius, 1.0, s.outlineVariant);
    }

    public static void card(double x, double y, double width, double height, double radius, boolean elevated) {
        TonalScheme s = scheme();
        DrawUtil.drawRoundedRect(x, y, width, height, radius, elevated ? s.surfaceHigh : s.surface);
        DrawUtil.drawRoundedOutline(x, y, width, height, radius, 0.75, withAlpha(s.outlineVariant, s.dark ? 110 : 140));
    }

    public static void divider(double x, double y, double width) {
        DrawUtil.drawRect(x, y, width, 0.75, scheme().outlineVariant);
    }

    public static void stateLayer(double x, double y, double width, double height, double radius, float hover, float press) {
        float alpha = press > 0.01f ? 0.12f * press : 0.075f * hover;
        if (alpha <= 0.002f) return;
        TonalScheme s = scheme();
        DrawUtil.drawRoundedRect(x, y, width, height, radius, TonalScheme.withAlpha(s.onSurface, alpha));
    }

    /** Material 3 animated toggle switch (progress in [0, 1]). */
    public static void m3Toggle(double x, double y, double width, double height, float progress, float hover, boolean pressed) {
        TonalScheme s = scheme();
        float t = Math.max(0f, Math.min(1f, progress));
        double radius = height * 0.5;
        int track = TonalScheme.mix(s.surfaceHighest, s.primary, t);
        int knob = TonalScheme.mix(s.outline, s.onPrimary, t);
        DrawUtil.drawRoundedRect(x, y, width, height, radius, track);
        if (hover > 0.01f || pressed) {
            float st = pressed ? 0.12f : 0.08f * hover;
            DrawUtil.drawRoundedRect(x, y, width, height, radius,
                    TonalScheme.withAlpha(TonalScheme.mix(s.onSurfaceVariant, s.primary, t), st));
        }
        if (t < 0.99f) {
            DrawUtil.drawRoundedOutline(x, y, width, height, radius, 1.15,
                    TonalScheme.withAlpha(s.outline, 1f - t));
        }
        double travel = width - height;
        double cx = x + radius + travel * t;
        double cy = y + radius;
        double knobR = height * (0.27 + 0.11 * t + (pressed ? 0.05 : 0.0));
        DrawUtil.drawCircle(cx, cy, knobR, knob);
    }

    public static void toggle(double x, double y, boolean enabled) {
        m3Toggle(x, y, 26, 14, enabled ? 1f : 0f, 0f, false);
    }

    public static void progress(double x, double y, double width, double height, double value, int color) {
        double t = Double.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0;
        TonalScheme s = scheme();
        DrawUtil.drawRoundedRect(x, y, width, height, height / 2, s.surfaceHighest);
        if (t > 0.001) {
            DrawUtil.roundedGradient(x, y, Math.max(height, width * t), height, height / 2,
                    color, DrawUtil.blend(color, s.secondary, .42f));
        }
    }

    public static int health(double fraction) {
        float t = Double.isFinite(fraction) ? (float) Math.max(0, Math.min(1, fraction)) : 0;
        return DrawUtil.blend(0xFFFF7A96, 0xFF8CE3C0, t);
    }

    public static java.awt.Color effect(java.awt.Color custom, boolean themed, double phase) {
        if (!themed) return custom;
        TonalScheme s = scheme();
        return new java.awt.Color(withAlpha(DrawUtil.blend(s.primary, s.secondary,
                (float) (.5 + .5 * Math.sin(phase))), custom.getAlpha()), true);
    }

    public static void scrollbar(int x, int y, int visible, int content, int scroll) {
        if (content <= visible || visible <= 0) return;
        TonalScheme s = scheme();
        int thumb = Math.max(16, visible * visible / content);
        DrawUtil.drawRoundedRect(x, y, 2.5, visible, 1.25, withAlpha(s.outlineVariant, 90));
        DrawUtil.drawRoundedRect(x, y + (visible - thumb) * (double) scroll / (content - visible),
                2.5, thumb, 1.25, withAlpha(s.primary, 200));
    }

    public static void paw(double x, double y, int color) {
        DrawUtil.drawCircle(x, y + 4, 4.4, color);
        DrawUtil.drawCircle(x - 6, y - 2, 1.8, color);
        DrawUtil.drawCircle(x - 2, y - 5, 1.8, color);
        DrawUtil.drawCircle(x + 3, y - 5, 1.8, color);
        DrawUtil.drawCircle(x + 7, y - 2, 1.8, color);
    }

    public static int withAlpha(int color, int alpha) {
        return TonalScheme.withAlpha(color, alpha);
    }
}
