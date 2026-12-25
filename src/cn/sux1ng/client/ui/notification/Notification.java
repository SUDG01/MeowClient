package cn.sux1ng.client.ui.notification;

import cn.sux1ng.client.mod.mods.draw.NotificationsMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

/**
 * NeoRaven-inspired compact frosted dark pill toast (with circular glyph badge & optional glow)
 * and classic Material 3 card toast with smooth cubic slide & stack animations.
 */
public class Notification {
    private final String description;
    private final String title;
    private final NotificationType type;
    private final long duration;
    private final long start;

    private float y;
    private float width;
    private boolean isExiting = false;
    private final Minecraft mc = Minecraft.getMinecraft();

    private float animX;
    private long lastFrame;

    public Notification(String title, String description, NotificationType type, long duration) {
        this.title = title == null ? "" : title;
        this.description = description == null ? "" : description;
        this.type = type == null ? NotificationType.INFO : type;
        this.duration = Math.max(900L, duration);
        this.start = System.currentTimeMillis();

        UiFont fr = UiFont.get();
        this.width = computeWidth(fr, isPillStyle());
        this.animX = currentScaledWidth();
    }

    private float currentScaledWidth() {
        if (mc != null && mc.gameSettings != null) {
            return new ScaledResolution(mc).getScaledWidth();
        }
        cn.sux1ng.client.render.ui.UiViewport vp = cn.sux1ng.client.render.ui.UiContext.activeViewport();
        return vp != null ? vp.logicalWidth : 640f;
    }

    private static boolean isPillStyle() {
        NotificationsMod mod = NotificationsMod.getInstance();
        return mod == null || mod.style.is("Pill");
    }

    private float computeWidth(UiFont fr, boolean pill) {
        int textW = Math.max(
                fr.getStringWidth(FontAtlas.TextStyle.BODY, title),
                fr.getStringWidth(FontAtlas.TextStyle.CAPTION, description));
        float minW = pill ? 112f : 146f;
        float pad = pill ? 44f : 48f;
        return Math.max(minW, Math.min(230f, textW + pad));
    }

    public float cardHeight() {
        return isPillStyle() ? 33f : 38f;
    }

    public void render(float targetY) {
        long timeElapsed = System.currentTimeMillis() - start;
        float scaledW = currentScaledWidth();
        UiFont fr = UiFont.get();
        NotificationsMod mod = NotificationsMod.getInstance();
        boolean pill = mod == null || mod.style.is("Pill");

        width = Math.min(scaledW - 16f, computeWidth(fr, pill));

        double entering = Math.max(0.0, Math.min(1.0, timeElapsed / 220.0));
        double exiting = Math.max(0.0, Math.min(1.0, (timeElapsed - duration) / 180.0));
        isExiting = timeElapsed > duration;
        double visible = isExiting
                ? 1.0 - exiting * exiting * (3.0 - 2.0 * exiting)
                : 1.0 - Math.pow(1.0 - entering, 3.0);
        animX = (float) (scaledW + 10.0 - (width + 18.0) * visible);

        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 1.0 : Math.min(0.1, (now - lastFrame) / 1e9);
        this.y = lastFrame == 0 ? targetY : (float) (this.y + (targetY - this.y) * (1.0 - Math.exp(-dt * 14.0)));
        lastFrame = now;

        float progress = Math.max(0f, Math.min(1f, 1.0f - (float) timeElapsed / duration));
        renderAt(animX, this.y, progress);
    }

    public void renderAt(float x, float y, float progress) {
        UiFont fr = UiFont.get();
        NotificationsMod mod = NotificationsMod.getInstance();
        boolean pill = mod == null || mod.style.is("Pill");
        boolean frosted = mod == null || mod.frosted.getValue();
        boolean showProgress = mod == null || mod.progressBar.getValue();
        boolean glow = mod != null && mod.outlineGlow.getValue();
        float height = pill ? 33f : 38f;
        this.width = computeWidth(fr, pill);
        TonalScheme s = MeowTheme.scheme();
        int typeColor = type == NotificationType.ERROR ? s.error
                : (type == NotificationType.WARNING ? s.warning
                : (type == NotificationType.SUCCESS ? s.success : s.primary));

        if (pill) {
            // NeoRaven dark frosted pill matching screenshot ([i] Zoom / Disabled)
            double radius = 12.0;
            if (glow) {
                MeowTheme.outlineGlowBackdrop(x, y, width, height, radius, typeColor, s.secondary, 0.85f);
            }
            DrawUtil.drawShadow(x, y, width, height, radius, 12, 1.0, 4, s.shadow);
            if (frosted) {
                DrawUtil.drawBlur(x, y, width, height, radius, 6.0, 0x30101218);
            }
            int bgTop = s.dark ? 0xD612131A : TonalScheme.withAlpha(s.surfaceLow, 232);
            int bgBot = s.dark ? 0xE20C0D12 : TonalScheme.withAlpha(s.surfaceDim, 240);
            DrawUtil.roundedGradientVertical(x, y, width, height, radius, bgTop, bgBot);
            DrawUtil.drawRoundedOutline(x, y, width, height, radius, 0.85,
                    s.dark ? 0x3AFFFFFF : s.frostBorder);
            if (glow) {
                MeowTheme.outlineGlowRim(x, y, width, height, radius, typeColor, s.secondary, 0.85f);
            }

            // Left circular icon badge (crisp white/accent ring + glyph)
            double cx = x + 16.5;
            double cy = y + height * 0.5;
            int badgeBg = type == NotificationType.INFO ? 0xEBE8ECF5
                    : TonalScheme.withAlpha(typeColor, 225);
            DrawUtil.drawCircle(cx, cy, 8.6, TonalScheme.withAlpha(badgeBg, 38));
            DrawUtil.drawCircle(cx, cy, 6.4, badgeBg);
            int glyphColor = s.dark ? 0xFF101218 : 0xFFFFFFFF;
            if (type == NotificationType.SUCCESS) {
                // Crisp 2-stroke vector checkmark (immune to missing font glyph boxes)
                DrawUtil.line(cx - 2.9, cy + 0.1, cx - 0.7, cy + 2.3, 1.45, glyphColor);
                DrawUtil.line(cx - 0.7, cy + 2.3, cx + 3.2, cy - 2.2, 1.45, glyphColor);
            } else {
                String glyph = (type == NotificationType.ERROR || type == NotificationType.WARNING) ? "!" : "i";
                int gw = fr.getStringWidth(FontAtlas.TextStyle.CAPTION, glyph);
                fr.drawString(FontAtlas.TextStyle.CAPTION, glyph,
                        (float) (cx - gw * 0.5),
                        fr.centeredY(FontAtlas.TextStyle.CAPTION, (float) (cy - 6.0), 12.0f),
                        glyphColor);
            }

            float textX = x + 30f;
            int maxTextW = Math.max(24, (int) width - 38);
            fr.drawString(FontAtlas.TextStyle.BODY,
                    fr.trimStringToWidth(FontAtlas.TextStyle.BODY, title, maxTextW),
                    textX, y + 5.5f, s.onSurface);
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, description, maxTextW),
                    textX, y + 17.5f, s.onSurfaceVariant);

            if (showProgress && progress > 0.01f) {
                float trackW = width - 22f;
                DrawUtil.drawRoundedRect(x + 11f, y + height - 3.6f, trackW, 1.6, 0.8, 0x26FFFFFF);
                DrawUtil.drawRoundedRect(x + 11f, y + height - 3.6f, trackW * progress, 1.6, 0.8,
                        TonalScheme.withAlpha(type == NotificationType.INFO ? 0xFFE2E6F2 : typeColor, 210));
            }
        } else {
            // Classic Material 3 elevated glass card
            MeowTheme.glassPanel(x, y, width, height, 11, glow, typeColor, s.secondary, 0.9f);
            DrawUtil.drawCircle(x + 17, y + 18, 9, TonalScheme.withAlpha(typeColor, 44));
            DrawUtil.drawCircle(x + 17, y + 18, 4.2, typeColor);

            fr.drawString(FontAtlas.TextStyle.BODY,
                    fr.trimStringToWidth(FontAtlas.TextStyle.BODY, title, (int) width - 44),
                    x + 33, y + 7, s.onSurface);
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, description, (int) width - 44),
                    x + 33, y + 20, s.onSurfaceVariant);

            if (showProgress) {
                float trackW = width - 20f;
                DrawUtil.drawRoundedRect(x + 10, y + height - 5, trackW, 2.2, 1.1, s.surfaceHighest);
                if (progress > 0.01f) {
                    DrawUtil.drawRoundedRect(x + 10, y + height - 5, trackW * progress, 2.2, 1.1, typeColor);
                }
            }
        }
    }

    public boolean shouldDelete() {
        return System.currentTimeMillis() - start > duration + 180;
    }
}
