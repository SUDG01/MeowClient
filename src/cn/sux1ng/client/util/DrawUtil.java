package cn.sux1ng.client.util;

import net.minecraft.client.gui.Gui;
public class DrawUtil {

    public static void drawRect(int x, int y, int width, int height, int color) {
        Gui.drawRect(x, y, x + width, y + height, color);
    }

    public static void drawRect(double x, double y, double width, double height, int color) {
        Gui.drawRect((int) x, (int) y, (int) (x + width), (int) (y + height), color);
    }

    public static void drawRoundedRect(double x, double y, double w, double h, double r, int color) {
        UiGeometry.rounded(x, y, w, h, r, color, color);
    }
    public static void roundedGradient(double x, double y, double w, double h, double r, int left, int right) {
        UiGeometry.rounded(x, y, w, h, r, left, right);
    }
    public static void drawRoundedOutline(double x, double y, double w, double h, double r, double b, int color) {
        UiGeometry.outline(x, y, w, h, r, b, color);
    }
    public static void drawGradientVertical(double x, double y, double w, double h, int top, int bottom) {
        UiGeometry.gradient(x, y, w, h, top, top, bottom, bottom);
    }
    public static void drawGradientHorizontal(double x, double y, double w, double h, int left, int right) {
        UiGeometry.gradient(x, y, w, h, left, right, right, left);
    }
    public static void drawCircle(double x, double y, double r, int color) {
        drawRoundedRect(x-r, y-r, r*2, r*2, r, color);
    }
    public static void line(double x1, double y1, double x2, double y2, double width, int color) {
        UiGeometry.line(x1,y1,x2,y2,width,color);
    }

    public static int blend(int first, int second, float amount) {
        float t = Math.max(0, Math.min(1, amount));
        int a = Math.round(((first >>> 24) & 255) * (1 - t) + ((second >>> 24) & 255) * t);
        int r = Math.round(((first >>> 16) & 255) * (1 - t) + ((second >>> 16) & 255) * t);
        int g = Math.round(((first >>> 8) & 255) * (1 - t) + ((second >>> 8) & 255) * t);
        int b = Math.round((first & 255) * (1 - t) + (second & 255) * t);
        return a << 24 | r << 16 | g << 8 | b;
    }
}
