package cn.sux1ng.client.ui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.UiContext;
import net.minecraft.client.Minecraft;

import java.util.Map;

/**
 * Client-only typography facade over the backend-agnostic {@link FontAtlas}.
 * Falls back to vanilla {@code fontRendererObj} when {@code BetterFont} is disabled.
 */
public final class UiFont {
    private static final UiFont INSTANCE = new UiFont();
    public final int FONT_HEIGHT = 9;

    // Preserved field name for R8VisualRegressionTest atlas page bound verification.
    private final Map<Integer, FontAtlas.Page> pages = FontAtlas.shared().pages();

    private ModManager manager;
    private Mod better;
    private int moduleCount = -1;

    private UiFont() {
    }

    public static UiFont get() {
        return INSTANCE;
    }

    public FontAtlas atlas() {
        return FontAtlas.shared();
    }

    private boolean smooth() {
        ModManager current = MeowClient.modManager;
        int count = current == null ? 0 : current.getMods().size();
        if (manager != current || moduleCount != count) {
            manager = current;
            moduleCount = count;
            better = current == null ? null : current.getByName("BetterFont");
        }
        return better != null && better.isEnable();
    }

    private void syncRasterScale() {
        cn.sux1ng.client.render.ui.UiViewport vp = UiContext.activeViewport();
        if (vp != null) {
            FontAtlas.shared().setRasterScale(vp.scaleFactor);
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.gameSettings != null && mc.displayWidth > 0 && mc.displayHeight > 0) {
            try {
                net.minecraft.client.gui.ScaledResolution sr = new net.minecraft.client.gui.ScaledResolution(mc);
                FontAtlas.shared().setRasterScale(Math.max(1f, sr.getScaleFactor()));
            } catch (Throwable ignored) {
            }
        }
    }

    public int getStringWidth(String text) {
        return getStringWidth(FontAtlas.TextStyle.BODY, text);
    }

    public int getStringWidth(FontAtlas.TextStyle style, String text) {
        if (text == null || text.isEmpty()) return 0;
        if (!smooth()) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.fontRendererObj != null) {
                float factor = style.lineHeight / (float) FONT_HEIGHT;
                return Math.round(mc.fontRendererObj.getStringWidth(text) * factor);
            }
        }
        syncRasterScale();
        return (int) Math.ceil(FontAtlas.shared().measureWidth(style, text));
    }

    public String trimStringToWidth(String text, int width) {
        return trimStringToWidth(FontAtlas.TextStyle.BODY, text, width);
    }

    public String trimStringToWidth(FontAtlas.TextStyle style, String text, int width) {
        if (text == null || width <= 0) return "";
        if (!smooth()) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.fontRendererObj != null) {
                return mc.fontRendererObj.trimStringToWidth(text, width);
            }
        }
        syncRasterScale();
        return FontAtlas.shared().trimToWidth(style, text, width);
    }

    public float centeredY(float top, float height) {
        return centeredY(FontAtlas.TextStyle.BODY, top, height);
    }

    public float centeredY(FontAtlas.TextStyle style, float top, float height) {
        return FontAtlas.centeredY(style, top, height);
    }

    public int drawString(String text, float x, float y, int color) {
        return drawString(FontAtlas.TextStyle.BODY, text, x, y, color, false, FontAtlas.ALIGN_LEFT);
    }

    public int drawStringWithShadow(String text, float x, float y, int color) {
        return drawString(FontAtlas.TextStyle.BODY, text, x, y, color, true, FontAtlas.ALIGN_LEFT);
    }

    public int drawString(String text, float x, float y, int color, boolean shadow) {
        return drawString(FontAtlas.TextStyle.BODY, text, x, y, color, shadow, FontAtlas.ALIGN_LEFT);
    }

    public int drawString(FontAtlas.TextStyle style, String text, float x, float y, int color) {
        return drawString(style, text, x, y, color, false, FontAtlas.ALIGN_LEFT);
    }

    public int drawStringWithShadow(FontAtlas.TextStyle style, String text, float x, float y, int color) {
        return drawString(style, text, x, y, color, true, FontAtlas.ALIGN_LEFT);
    }

    public int drawAligned(FontAtlas.TextStyle style, String text, float x, float y, int color, boolean shadow, int align) {
        return drawString(style, text, x, y, color, shadow, align);
    }

    public int drawString(FontAtlas.TextStyle style, String text, float x, float y, int color, boolean shadow, int align) {
        if (text == null || text.isEmpty()) return (int) x;
        if (!smooth()) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.fontRendererObj != null) {
                float drawX = x;
                if (align == FontAtlas.ALIGN_CENTER) drawX -= mc.fontRendererObj.getStringWidth(text) * 0.5f;
                else if (align == FontAtlas.ALIGN_RIGHT) drawX -= mc.fontRendererObj.getStringWidth(text);
                return mc.fontRendererObj.drawString(text, drawX, y, color, shadow);
            }
        }
        if (UiContext.defaultBackend() == null) {
            VkUiRenderer.installDefault();
        }
        syncRasterScale();
        UiContext.emit(list -> FontAtlas.shared().emitText(list, style, text, x, y, color, shadow, align));
        return (int) Math.ceil(x + FontAtlas.shared().measureWidth(style, text));
    }
}
