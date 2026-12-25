package cn.sux1ng.client.util;

import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;

/**
 * High-level 2D drawing facade backed by {@link UiContext} / {@link cn.sux1ng.client.render.ui.UiDrawList}.
 * Preserves legacy method signatures while routing all geometry through the backend-agnostic draw list.
 */
public class DrawUtil {

    private static void ensureBackend() {
        if (UiContext.defaultBackend() == null) {
            VkUiRenderer.installDefault();
        }
    }

    public static void drawRect(int x, int y, int width, int height, int color) {
        drawRect((double) x, (double) y, (double) width, (double) height, color);
    }

    public static void drawRect(double x, double y, double width, double height, int color) {
        ensureBackend();
        UiContext.emit(list -> list.rect((float) x, (float) y, (float) width, (float) height, color));
    }

    public static void drawRoundedRect(double x, double y, double w, double h, double r, int color) {
        ensureBackend();
        UiContext.emit(list -> list.roundedRect((float) x, (float) y, (float) w, (float) h, (float) r, color));
    }

    public static void drawRoundedRect(double x, double y, double w, double h,
                                       double rTL, double rTR, double rBR, double rBL, int color) {
        ensureBackend();
        UiContext.emit(list -> list.roundedRect((float) x, (float) y, (float) w, (float) h,
                (float) rTL, (float) rTR, (float) rBR, (float) rBL, color));
    }

    public static void roundedGradient(double x, double y, double w, double h, double r, int left, int right) {
        ensureBackend();
        UiContext.emit(list -> list.roundedGradientH((float) x, (float) y, (float) w, (float) h, (float) r, left, right));
    }

    public static void roundedGradientVertical(double x, double y, double w, double h, double r, int top, int bottom) {
        ensureBackend();
        UiContext.emit(list -> list.roundedGradientV((float) x, (float) y, (float) w, (float) h, (float) r, top, bottom));
    }

    public static void drawRoundedOutline(double x, double y, double w, double h, double r, double b, int color) {
        ensureBackend();
        UiContext.emit(list -> list.roundedOutline((float) x, (float) y, (float) w, (float) h, (float) r, (float) b, color));
    }

    public static void drawShadow(double x, double y, double w, double h, double r, double blur, double spread, double offsetY, int color) {
        ensureBackend();
        UiContext.emit(list -> list.shadow((float) x, (float) y, (float) w, (float) h,
                (float) r, (float) blur, (float) spread, (float) offsetY, color));
    }

    public static void drawBloom(double x, double y, double w, double h, double r, double spread, int color) {
        ensureBackend();
        UiContext.emit(list -> list.bloom((float) x, (float) y, (float) w, (float) h, (float) r, (float) spread, color));
    }

    public static void drawBlur(double x, double y, double w, double h, double r, double strength, int tintColor) {
        ensureBackend();
        UiContext.emit(list -> list.blurRect((float) x, (float) y, (float) w, (float) h, (float) r, (float) strength, tintColor));
    }

    public static void drawGradientVertical(double x, double y, double w, double h, int top, int bottom) {
        ensureBackend();
        UiContext.emit(list -> list.gradient((float) x, (float) y, (float) w, (float) h, top, top, bottom, bottom));
    }

    public static void drawGradientHorizontal(double x, double y, double w, double h, int left, int right) {
        ensureBackend();
        UiContext.emit(list -> list.gradient((float) x, (float) y, (float) w, (float) h, left, right, right, left));
    }

    public static void drawCircle(double x, double y, double r, int color) {
        ensureBackend();
        UiContext.emit(list -> list.circle((float) x, (float) y, (float) r, color));
    }

    public static void line(double x1, double y1, double x2, double y2, double width, int color) {
        ensureBackend();
        UiContext.emit(list -> list.line((float) x1, (float) y1, (float) x2, (float) y2, (float) width, color));
    }

    public static int blend(int first, int second, float amount) {
        return TonalScheme.mix(first, second, amount);
    }
}
