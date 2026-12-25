package cn.sux1ng.client.gui.component;

import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;

/**
 * Stateless Material 3 Expressive widget renderers shared across Windowed ClickGUI,
 * Dropdown ClickGUI, ClientSetting, and HUD Editor.
 */
public final class UiControls {
    public static final float MENU_ROW_H = 22f;
    public static final float MENU_PAD = 4f;

    private UiControls() {
    }

    /** Material 3 Expressive slider with glowing thumb on hover/drag. */
    public static void slider(float x, float y, float w, float fraction, float hover, boolean dragging) {
        TonalScheme s = MeowTheme.scheme();
        float t = clamp01(fraction);
        float trackH = dragging ? 4.2f : 3.4f;
        float cy = y + 2f;
        DrawUtil.drawRoundedRect(x, cy - trackH * 0.5f, w, trackH, trackH * 0.5f, s.surfaceHighest);
        float fillW = w * t;
        if (fillW > 0.5f) {
            DrawUtil.roundedGradient(x, cy - trackH * 0.5f, Math.max(trackH, fillW), trackH, trackH * 0.5f,
                    s.primary, s.secondary);
        }
        float thumbX = x + fillW;
        if (dragging || hover > 0.05f) {
            float haloR = dragging ? 7.2f : 5.8f * hover;
            DrawUtil.drawCircle(thumbX, cy, haloR, TonalScheme.withAlpha(s.primary, dragging ? 55 : Math.round(38 * hover)));
        }
        float thumbR = 3.5f + 0.8f * hover + (dragging ? 0.7f : 0f);
        DrawUtil.drawCircle(thumbX, cy, thumbR, s.primary);
        DrawUtil.drawCircle(thumbX, cy, thumbR * 0.45f, s.onPrimary);
    }

    /** Floating Material 3 dropdown menu surface for ModeValue selection. */
    public static void modeMenu(float x, float y, float w, float maxH, String[] labels,
                                int selectedIdx, int hoveredIdx, float scroll, float openProgress) {
        if (labels == null || labels.length == 0 || openProgress <= 0.01f) return;
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        float fullH = labels.length * MENU_ROW_H + MENU_PAD * 2f;
        float h = Math.min(fullH, maxH);
        float animH = Math.max(12f, h * openProgress);

        DrawUtil.drawShadow(x, y, w, animH, 10, 14, 1.2, 5, s.shadow);
        if (MeowTheme.isClickGuiFrosted()) {
            DrawUtil.drawBlur(x, y, w, animH, 10, 7.0,
                    TonalScheme.withAlpha(s.frostTint, s.dark ? 172 : 204));
            DrawUtil.drawRoundedRect(x, y, w, animH, 10,
                    TonalScheme.withAlpha(s.surfaceHigh, s.dark ? 150 : 185));
        } else {
            DrawUtil.drawRoundedRect(x, y, w, animH, 10, s.surfaceHigh);
        }
        DrawUtil.drawRoundedOutline(x, y, w, animH, 10, 0.95, s.frostBorder);

        try (UiClip clip = new UiClip(x, y, w, animH)) {
            for (int i = 0; i < labels.length; i++) {
                float ry = y + MENU_PAD + i * MENU_ROW_H - scroll;
                if (ry + MENU_ROW_H < y || ry > y + animH) continue;
                boolean selected = i == selectedIdx;
                boolean hovered = i == hoveredIdx;
                if (selected) {
                    DrawUtil.drawRoundedRect(x + 4, ry + 1, w - 8, MENU_ROW_H - 2, 6, s.primaryContainer);
                } else if (hovered) {
                    DrawUtil.drawRoundedRect(x + 4, ry + 1, w - 8, MENU_ROW_H - 2, 6, TonalScheme.withAlpha(s.onSurface, 20));
                }
                font.drawString(FontAtlas.TextStyle.BODY,
                        font.trimStringToWidth(FontAtlas.TextStyle.BODY, labels[i], (int) w - 26),
                        x + 10, font.centeredY(FontAtlas.TextStyle.BODY, ry, MENU_ROW_H),
                        selected ? s.onPrimaryContainer : s.onSurface);
                if (selected) {
                    // Minimal crisp checkmark on the right
                    float cx = x + w - 13f;
                    float cy = ry + MENU_ROW_H * 0.5f;
                    DrawUtil.line(cx - 3f, cy, cx - 0.8f, cy + 2.2f, 1.3f, s.primary);
                    DrawUtil.line(cx - 0.8f, cy + 2.2f, cx + 3.2f, cy - 2.3f, 1.3f, s.primary);
                }
            }
        }
    }

    public static float menuFullHeight(int count) {
        return count * MENU_ROW_H + MENU_PAD * 2f;
    }

    public static int menuIndexAt(float y, float mouseY, float scroll, int count) {
        float rel = mouseY - (y + MENU_PAD) + scroll;
        if (rel < 0f) return -1;
        int idx = (int) (rel / MENU_ROW_H);
        return idx >= 0 && idx < count ? idx : -1;
    }

    /** Crisp pill badge used for mode values, numeric values, keybinds, and status tags. */
    public static void pill(float x, float y, float w, float h, String text, int bg, int fg, int border) {
        float r = h * 0.5f;
        DrawUtil.drawRoundedRect(x, y, w, h, r, bg);
        if ((border >>> 24) > 0) {
            DrawUtil.drawRoundedOutline(x, y, w, h, r, 0.75f, border);
        }
        UiFont font = UiFont.get();
        String trimmed = font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, text, Math.max(4, (int) w - 8));
        font.drawAligned(FontAtlas.TextStyle.CAPTION, trimmed, x + w * 0.5f,
                font.centeredY(FontAtlas.TextStyle.CAPTION, y, h), fg, false, FontAtlas.ALIGN_CENTER);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
