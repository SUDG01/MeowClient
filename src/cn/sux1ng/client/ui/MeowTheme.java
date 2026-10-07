package cn.sux1ng.client.ui;

import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.util.DrawUtil;

/** Shared sakura and violet colors for the client UI and HUD. */
public final class MeowTheme {
    public static final class Palette {
        public final int backdropTop, backdropBottom, surface, sidebar, card, hover;
        public final int accent, accentSoft, secondary, outline, text, muted;

        private Palette(int backdropTop, int backdropBottom, int surface, int sidebar,
                        int card, int hover, int accent, int accentSoft, int secondary,
                        int outline, int text, int muted) {
            this.backdropTop = backdropTop;
            this.backdropBottom = backdropBottom;
            this.surface = surface;
            this.sidebar = sidebar;
            this.card = card;
            this.hover = hover;
            this.accent = accent;
            this.accentSoft = accentSoft;
            this.secondary = secondary;
            this.outline = outline;
            this.text = text;
            this.muted = muted;
        }
    }

    private static final Palette SAKURA = new Palette(
            0xBD171322, 0xDD352139, 0xF3242032, 0xEB1E1B2B,
            0xF1312B42, 0xF044354F, 0xFFF4B4D0, 0x805D405C,
            0xFFC6B9F8, 0x405F4E70, 0xFFFFF3FA, 0xFFB9ABC7);
    private static final Palette TWILIGHT = new Palette(
            0xBD141829, 0xDD25233E, 0xF3212438, 0xEB1B1F31,
            0xF12B3049, 0xF03D4161, 0xFFCDC0FF, 0x80554879,
            0xFFA9D8EC, 0x405F658E, 0xFFF5F3FF, 0xFFACAFCB);
    private static final Palette CREAM = new Palette(
            0xDDEDDDE5, 0xDFDCD2E8, 0xF8FFF8FA, 0xF7F5ECF3,
            0xE9F4EAF1, 0xF3ECDCE9, 0xFFB55283, 0x40CB9AAD,
            0xFF8263B1, 0x30775D78, 0xFF3D324A, 0xFF746278);

    private MeowTheme() {}

    public static Palette current() {
        if (ClickGUIMod.theme.is("Light")) return CREAM;
        if (ClickGUIMod.theme.is("Skeet")) return TWILIGHT;
        return SAKURA;
    }

    public static void backdrop(int width, int height) {
        Palette palette = current();
        DrawUtil.drawGradientVertical(0, 0, width, height,
                palette.backdropTop, palette.backdropBottom);
        DrawUtil.drawCircle(width - 30, 35, 110, withAlpha(palette.secondary, 10));
        DrawUtil.drawCircle(20, height - 15, 130, withAlpha(palette.accent, 12));
        // A few static glints keep the motif quiet, even on a high refresh rate display.
        ClientIcons.sparkle(width - 53, 31, 5, withAlpha(palette.secondary, 100));
        ClientIcons.sparkle(24, height - 73, 3, withAlpha(palette.accent, 80));
    }

    public static void panel(double x, double y, double width, double height, double radius) {
        Palette palette = current();
        for (int i = 3; i > 0; i--) DrawUtil.drawRoundedRect(x - i, y - i + 2,
                width + i * 2, height + i * 2, radius + i, 0x0B080511);
        DrawUtil.roundedGradient(x, y, width, height, radius, palette.surface,
                DrawUtil.blend(palette.surface, withAlpha(palette.card, 243), .35f));
        DrawUtil.drawRoundedOutline(x, y, width, height, radius, 1, palette.outline);
    }

    public static void toggle(double x, double y, boolean enabled) {
        Palette p = current();
        DrawUtil.drawRoundedRect(x, y, 24, 12, 6, enabled ? p.accent : p.outline);
        DrawUtil.drawCircle(x + (enabled ? 18 : 6), y + 6, 4, enabled ? p.sidebar : p.muted);
    }
    public static void progress(double x, double y, double width, double height, double value, int color) {
        double t = Double.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0;
        DrawUtil.drawRoundedRect(x, y, width, height, height / 2, current().outline);
        if(t > 0) DrawUtil.roundedGradient(x, y, width * t, height, height / 2,
                color, DrawUtil.blend(color, current().secondary, .45f));
    }
    public static int health(double fraction) {
        float t = Double.isFinite(fraction) ? (float)Math.max(0, Math.min(1, fraction)) : 0;
        return DrawUtil.blend(0xFFEF829D, 0xFFAEE5D0, t);
    }
    public static java.awt.Color effect(java.awt.Color custom, boolean themed, double phase) {
        if(!themed) return custom;
        return new java.awt.Color(withAlpha(DrawUtil.blend(current().accent,current().secondary,
                (float)(.5+.5*Math.sin(phase))),custom.getAlpha()),true);
    }
    public static void scrollbar(int x, int y, int visible, int content, int scroll) {
        if(content <= visible || visible <= 0) return;
        int thumb = Math.max(14, visible * visible / content);
        DrawUtil.drawRoundedRect(x,y,2,visible,1,current().outline);
        DrawUtil.drawRoundedRect(x,y+(visible-thumb)*(double)scroll/(content-visible),2,thumb,1,current().accent);
    }

    public static void paw(double x, double y, int color) {
        DrawUtil.drawCircle(x, y + 4, 4.4, color);
        DrawUtil.drawCircle(x - 6, y - 2, 1.8, color);
        DrawUtil.drawCircle(x - 2, y - 5, 1.8, color);
        DrawUtil.drawCircle(x + 3, y - 5, 1.8, color);
        DrawUtil.drawCircle(x + 7, y - 2, 1.8, color);
    }

    public static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }
}
