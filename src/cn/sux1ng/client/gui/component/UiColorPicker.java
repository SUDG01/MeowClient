package cn.sux1ng.client.gui.component;

import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.ColorValue;
import net.minecraft.client.gui.GuiScreen;

import java.awt.Color;

/**
 * Interactive visual HSV + Alpha color picker for {@link ColorValue}.
 * Renders a true bilinear SV square, 6-segment rainbow hue strip, checkerboard alpha slider,
 * click-to-copy hex badge, and 8 NeoRaven preset color swatches.
 */
public final class UiColorPicker {
    public static final float HEIGHT = 112f;

    private static final int[] PRESETS = {
            0xFFF6A8CC, // Sakura
            0xFFB498F5, // Lavender
            0xFF8CE3C0, // Mint
            0xFF7CC8FF, // Sky
            0xFFFF6B8B, // Coral
            0xFFFFD278, // Gold
            0xFFFFFFFF, // Snow
            0xFF2A2438  // Obsidian
    };

    private static final int DRAG_NONE = 0;
    private static final int DRAG_SV = 1;
    private static final int DRAG_HUE = 2;
    private static final int DRAG_ALPHA = 3;

    private int dragMode = DRAG_NONE;
    private ColorValue draggingValue;
    private long copiedUntilMs;

    public boolean isDragging() {
        return dragMode != DRAG_NONE;
    }

    public void release() {
        dragMode = DRAG_NONE;
        draggingValue = null;
    }

    public void draw(ColorValue cv, float x, float y, float w, float mx, float my) {
        if (draggingValue == cv && dragMode != DRAG_NONE) {
            applyDrag(cv, x, y, w, mx, my);
        }
        TonalScheme s = MeowTheme.scheme();
        DrawUtil.drawRoundedRect(x, y, w, HEIGHT, 9, s.surfaceLowest);
        DrawUtil.drawRoundedOutline(x, y, w, HEIGHT, 9, 0.75, s.outlineVariant);

        float pad = 7f;
        float svX = x + pad;
        float svY = y + pad;
        float svH = 52f;
        float svW = Math.max(40f, w - pad * 2f);

        int pureHue = Color.HSBtoRGB(cv.getHue(), 1f, 1f) | 0xFF000000;
        UiContext.emit(list -> list.roundedRect(svX, svY, svW, svH, 6f, 6f, 6f, 6f,
                0xFFFFFFFF, pureHue, 0xFF000000, 0xFF000000));
        DrawUtil.drawRoundedOutline(svX, svY, svW, svH, 6f, 0.75f, TonalScheme.withAlpha(s.outlineVariant, 150));

        float svKnobX = svX + clamp01(cv.getSaturation()) * svW;
        float svKnobY = svY + (1f - clamp01(cv.getBrightness())) * svH;
        DrawUtil.drawCircle(svKnobX, svKnobY, 4.2f, 0xFFFFFFFF);
        DrawUtil.drawCircle(svKnobX, svKnobY, 2.8f, cv.getRGB() | 0xFF000000);

        // Hue strip (6 rainbow segments)
        float hueY = svY + svH + 7f;
        float barH = 7f;
        float segW = svW / 6f;
        int[] stops = {0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000};
        for (int i = 0; i < 6; i++) {
            float rL = i == 0 ? barH * 0.5f : 0f;
            float rR = i == 5 ? barH * 0.5f : 0f;
            final int leftC = stops[i], rightC = stops[i + 1];
            final float sx = svX + i * segW;
            UiContext.emit(list -> list.roundedRect(sx, hueY, segW + 0.35f, barH, rL, rR, rR, rL,
                    leftC, rightC, rightC, leftC));
        }
        float hueKnobX = svX + clamp01(cv.getHue()) * svW;
        DrawUtil.drawCircle(hueKnobX, hueY + barH * 0.5f, 4.4f, 0xFFFFFFFF);
        DrawUtil.drawCircle(hueKnobX, hueY + barH * 0.5f, 3.0f, pureHue);

        // Alpha bar with subtle checkerboard backing + click-to-copy hex readout
        float alphaY = hueY + barH + 7f;
        float alphaW = Math.max(24f, svW - 56f);
        int opaqueColor = cv.getRGB() | 0xFF000000;
        DrawUtil.drawRoundedRect(svX, alphaY, alphaW, barH, barH * 0.5f, s.surfaceHigh);
        int checkerLight = TonalScheme.withAlpha(s.onSurface, 36);
        float cell = barH * 0.5f;
        int cols = Math.max(1, (int) Math.floor((alphaW - 2f) / cell));
        for (int c = 0; c < cols; c++) {
            float cx = svX + 1f + c * cell;
            float cw = Math.min(cell, svX + alphaW - 1f - cx);
            if (cw <= 0.5f) break;
            float cy = (c & 1) == 0 ? alphaY : alphaY + cell;
            DrawUtil.drawRect(cx, cy, cw, cell, checkerLight);
        }
        DrawUtil.roundedGradient(svX, alphaY, alphaW, barH, barH * 0.5f,
                TonalScheme.withAlpha(opaqueColor, 0), opaqueColor);
        float alphaFrac = clamp01(cv.getAlpha() / 255f);
        float alphaKnobX = svX + alphaFrac * alphaW;
        DrawUtil.drawCircle(alphaKnobX, alphaY + barH * 0.5f, 4.2f, 0xFFFFFFFF);
        DrawUtil.drawCircle(alphaKnobX, alphaY + barH * 0.5f, 2.8f, opaqueColor);

        // Click-to-copy Hex label pill on right
        boolean copied = System.currentTimeMillis() < copiedUntilMs;
        String hex = copied ? ClientLanguage.ui("Copied") : ("#" + cv.getHexCode());
        float hexX = svX + alphaW + 6f;
        float hexW = svW - alphaW - 6f;
        boolean hexHover = mx >= hexX && mx <= hexX + hexW && my >= alphaY - 2f && my <= alphaY + 9f;
        DrawUtil.drawRoundedRect(hexX, alphaY - 2f, hexW, 11f, 4f,
                copied ? s.primaryContainer : (hexHover ? s.surfaceHigh : s.surface));
        if (copied || hexHover) {
            DrawUtil.drawRoundedOutline(hexX, alphaY - 2f, hexW, 11f, 4f, 0.7f,
                    copied ? s.primary : s.outlineVariant);
        }
        UiFont.get().drawAligned(FontAtlas.TextStyle.CAPTION,
                UiFont.get().trimStringToWidth(FontAtlas.TextStyle.CAPTION, hex, (int) hexW - 4),
                hexX + hexW * 0.5f,
                UiFont.get().centeredY(FontAtlas.TextStyle.CAPTION, alphaY - 2f, 11f),
                copied ? s.onPrimaryContainer : s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);

        // NeoRaven quick preset color swatches row
        float swatchY = alphaY + barH + 8f;
        float swatchH = 12f;
        float gap = 4f;
        float swatchW = (svW - gap * (PRESETS.length - 1)) / PRESETS.length;
        int curRgb = cv.getRGB() & 0x00FFFFFF;
        for (int i = 0; i < PRESETS.length; i++) {
            float sx = svX + i * (swatchW + gap);
            int preset = PRESETS[i];
            boolean hovered = mx >= sx && mx <= sx + swatchW && my >= swatchY && my <= swatchY + swatchH;
            boolean selected = colorNear(curRgb, preset & 0x00FFFFFF);
            DrawUtil.drawRoundedRect(sx, swatchY, swatchW, swatchH, 4f, preset);
            if (selected) {
                DrawUtil.drawRoundedOutline(sx - 0.6f, swatchY - 0.6f, swatchW + 1.2f, swatchH + 1.2f, 4.4f, 1.15f, s.primary);
            } else if (hovered) {
                DrawUtil.drawRoundedOutline(sx, swatchY, swatchW, swatchH, 4f, 0.9f, 0xFFFFFFFF);
            } else {
                DrawUtil.drawRoundedOutline(sx, swatchY, swatchW, swatchH, 4f, 0.65f, TonalScheme.withAlpha(s.outlineVariant, 140));
            }
        }
    }

    public boolean mouseClicked(ColorValue cv, float x, float y, float w, float mx, float my, int button) {
        if (button != 0 || mx < x || my < y || mx >= x + w || my >= y + HEIGHT) return false;
        float pad = 7f;
        float svX = x + pad;
        float svY = y + pad;
        float svH = 52f;
        float svW = Math.max(40f, w - pad * 2f);
        float hueY = svY + svH + 7f;
        float barH = 7f;
        float alphaY = hueY + barH + 7f;
        float alphaW = Math.max(24f, svW - 56f);
        float hexX = svX + alphaW + 6f;
        float hexW = svW - alphaW - 6f;
        float swatchY = alphaY + barH + 8f;
        float swatchH = 12f;

        if (my >= svY - 2f && my <= svY + svH + 2f) {
            dragMode = DRAG_SV;
        } else if (my >= hueY - 3f && my <= hueY + barH + 3f) {
            dragMode = DRAG_HUE;
        } else if (my >= alphaY - 3f && my <= alphaY + barH + 3f) {
            if (mx >= hexX && mx <= hexX + hexW) {
                try {
                    GuiScreen.setClipboardString("#" + cv.getHexCode());
                } catch (Throwable ignored) {
                    // Headless environments without AWT clipboard ignore copy errors cleanly
                }
                copiedUntilMs = System.currentTimeMillis() + 1200L;
                return true;
            }
            if (mx >= svX - 3f && mx <= svX + alphaW + 3f) {
                dragMode = DRAG_ALPHA;
            } else {
                return true;
            }
        } else if (my >= swatchY - 2f && my <= swatchY + swatchH + 2f) {
            float gap = 4f;
            float swatchW = (svW - gap * (PRESETS.length - 1)) / PRESETS.length;
            for (int i = 0; i < PRESETS.length; i++) {
                float sx = svX + i * (swatchW + gap);
                if (mx >= sx - 1f && mx <= sx + swatchW + 1f) {
                    int p = PRESETS[i];
                    float[] hsb = Color.RGBtoHSB((p >> 16) & 0xFF, (p >> 8) & 0xFF, p & 0xFF, null);
                    cv.setHue(hsb[0]);
                    cv.setSaturation(hsb[1]);
                    cv.setBrightness(hsb[2]);
                    return true;
                }
            }
            return true;
        } else {
            return true;
        }
        draggingValue = cv;
        applyDrag(cv, x, y, w, mx, my);
        return true;
    }

    private void applyDrag(ColorValue cv, float x, float y, float w, float mx, float my) {
        float pad = 7f;
        float svX = x + pad;
        float svY = y + pad;
        float svH = 52f;
        float svW = Math.max(40f, w - pad * 2f);
        if (dragMode == DRAG_SV) {
            cv.setSaturation(clamp01((mx - svX) / svW));
            cv.setBrightness(clamp01(1f - (my - svY) / svH));
        } else if (dragMode == DRAG_HUE) {
            cv.setHue(clamp01((mx - svX) / svW));
        } else if (dragMode == DRAG_ALPHA) {
            float alphaW = Math.max(24f, svW - 56f);
            cv.setAlpha(Math.round(clamp01((mx - svX) / alphaW) * 255f));
        }
    }

    private static boolean colorNear(int rgbA, int rgbB) {
        int dr = Math.abs(((rgbA >> 16) & 0xFF) - ((rgbB >> 16) & 0xFF));
        int dg = Math.abs(((rgbA >> 8) & 0xFF) - ((rgbB >> 8) & 0xFF));
        int db = Math.abs((rgbA & 0xFF) - (rgbB & 0xFF));
        return dr <= 5 && dg <= 5 && db <= 5;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
