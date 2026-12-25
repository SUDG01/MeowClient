package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Material 3 frosted telemetry card (FPS / BPS / XYZ). */
public class InfoHUDMod extends Mod {
    public NumberValue x = new NumberValue("X", 8.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 38.0, 0.0, 1000.0, 1.0);
    public BooleanValue rainbow = new BooleanValue("Rainbow", false);
    public ColorValue staticColor = new ColorValue("Color", new Color(246, 168, 204))
            .setVisibility(() -> !rainbow.getValue());
    public BooleanValue showFPS = new BooleanValue("FPS", true);
    public BooleanValue showBPS = new BooleanValue("BPS", true);
    public BooleanValue showXYZ = new BooleanValue("XYZ", true);
    public BooleanValue showBackground = new BooleanValue("Background", true);
    public BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false)
            .setVisibility(() -> showBackground.getValue());

    public InfoHUDMod() {
        super("InfoHUD", Category.HUD);
        addValues(x, y, rainbow, staticColor, showFPS, showBPS, showXYZ, showBackground, outlineGlow);
        setEnable(true);
    }

    public List<String> getLines() {
        List<String> lines = new ArrayList<>();
        if (mc == null || mc.thePlayer == null) return lines;
        if (showFPS.getValue()) {
            lines.add("FPS: " + Minecraft.getDebugFPS());
        }
        if (showBPS.getValue()) {
            double dist = Math.hypot(mc.thePlayer.posX - mc.thePlayer.lastTickPosX, mc.thePlayer.posZ - mc.thePlayer.lastTickPosZ);
            double bps = dist * 20.0 * mc.timer.timerSpeed;
            lines.add("BPS: " + String.format(Locale.ROOT, "%.2f", bps));
        }
        if (showXYZ.getValue()) {
            int px = MathHelper.floor_double(mc.thePlayer.posX);
            int py = MathHelper.floor_double(mc.thePlayer.posY);
            int pz = MathHelper.floor_double(mc.thePlayer.posZ);
            lines.add("XYZ: " + px + " " + py + " " + pz);
        }
        return lines;
    }

    public int contentWidth() {
        int width = 104;
        UiFont font = UiFont.get();
        for (String line : getLines()) {
            width = Math.max(width, font.getStringWidth(line) + 28);
        }
        return width;
    }

    public int contentHeight() {
        return Math.max(22, getLines().size() * 18 + 10);
    }

    @Override
    public void draw() {
        if (mc.thePlayer == null || mc.gameSettings.showDebugInfo) return;
        List<String> lines = getLines();
        if (lines.isEmpty()) return;

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            UiFont font = UiFont.get();
            TonalScheme s = MeowTheme.scheme();
            float left = x.getValue().floatValue();
            float top = y.getValue().floatValue();
            int width = contentWidth();
            int height = contentHeight();

            if (showBackground.getValue()) {
                int glowC1 = rainbow.getValue() ? getKawaiiRainbow(0) : staticColor.getRGB();
                MeowTheme.glassPanel(left, top, width, height, 11, outlineGlow.getValue(), glowC1, s.secondary, 0.95f);
            }
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                int colon = line.indexOf(':');
                String label = line.substring(0, colon);
                String value = line.substring(colon + 1).trim();
                int color = rainbow.getValue() ? getKawaiiRainbow(i * 220) : staticColor.getRGB();
                float rowY = top + 5 + i * 18;
                DrawUtil.drawCircle(left + 10, rowY + 9, 3.8, TonalScheme.withAlpha(color, 46));
                DrawUtil.drawCircle(left + 10, rowY + 9, 2.0, color);
                font.drawString(FontAtlas.TextStyle.CAPTION, label, left + 18,
                        font.centeredY(FontAtlas.TextStyle.CAPTION, rowY, 18), s.onSurfaceVariant);
                font.drawAligned(FontAtlas.TextStyle.BODY, value, left + width - 9,
                        font.centeredY(FontAtlas.TextStyle.BODY, rowY, 18), s.onSurface, false, FontAtlas.ALIGN_RIGHT);
            }
        }
    }

    private int getKawaiiRainbow(int offset) {
        float speed = 4000f;
        float hue = (float) (System.currentTimeMillis() % (int) speed + offset) / speed;
        return Color.getHSBColor(hue, 0.50f, 1.0f).getRGB();
    }
}
