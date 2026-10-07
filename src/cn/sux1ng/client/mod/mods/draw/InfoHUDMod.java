package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import cn.sux1ng.client.ui.UiFont;
import net.minecraft.util.MathHelper;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

public class InfoHUDMod extends Mod {

    // 1. 位置参数
    public NumberValue x = new NumberValue("X", 8.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 36.0, 0.0, 1000.0, 1.0);

    // 2. 颜色设置 — 使用 ColorValue 替代 R/G/B 三滑块
    public BooleanValue rainbow = new BooleanValue("Rainbow", false);
    public ColorValue staticColor = new ColorValue("Color", new Color(246, 175, 203))
            .setVisibility(() -> !rainbow.getValue());

    // 3. 内容开关
    public BooleanValue showFPS = new BooleanValue("FPS", true);
    public BooleanValue showBPS = new BooleanValue("BPS", true);
    public BooleanValue showXYZ = new BooleanValue("XYZ", true);
    public BooleanValue showBackground = new BooleanValue("Background", true);

    public InfoHUDMod() {
        super("InfoHUD", Category.HUD);
        addValues(x, y, rainbow, staticColor, showFPS, showBPS, showXYZ, showBackground);
        setEnable(true);
    }

    public List<String> getLines() {
        List<String> lines = new ArrayList<>();
        if (mc == null || mc.thePlayer == null) return lines;

        // 准备数据
        if (showFPS.getValue()) {
            lines.add("FPS: " + Minecraft.getDebugFPS());
        }

        if (showBPS.getValue()) {
            double dist = Math.hypot(mc.thePlayer.posX - mc.thePlayer.lastTickPosX, mc.thePlayer.posZ - mc.thePlayer.lastTickPosZ);
            double bps = dist * 20.0 * mc.timer.timerSpeed;
            lines.add("BPS: " + String.format(java.util.Locale.ROOT, "%.2f", bps));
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
        int width=100;
        for(String line:getLines()) width=Math.max(width,UiFont.get().getStringWidth(line)+22);
        return width;
    }
    public int contentHeight() { return Math.max(18,getLines().size()*18+8); }
    @Override public void draw() {
        if(mc.thePlayer==null||mc.gameSettings.showDebugInfo) return;
        UiFont font=UiFont.get();
        List<String> lines=getLines();
        if(lines.isEmpty()) return;
        float left=x.getValue().floatValue(),top=y.getValue().floatValue();
        int width=contentWidth(); MeowTheme.Palette p=MeowTheme.current();
        if(showBackground.getValue()) MeowTheme.panel(left,top,width,contentHeight(),8);
        for(int i=0;i<lines.size();i++) {
            String line=lines.get(i); int colon=line.indexOf(':');
            String label=line.substring(0,colon),value=line.substring(colon+1).trim();
            int color=rainbow.getValue()?getKawaiiRainbow(i*200):staticColor.getRGB();
            float row=top+8+i*18;
            DrawUtil.drawCircle(left+7,row+4,1.5,color);
            font.drawString(label,left+13,row,p.muted);
            font.drawString(value,left+width-8-font.getStringWidth(value),row,p.text);
        }
    }

    private int getKawaiiRainbow(int offset) {
        float speed = 4000f;
        float hue = (float) (System.currentTimeMillis() % (int)speed + offset) / speed;
        return Color.getHSBColor(hue, 0.55f, 1.0f).getRGB();
    }
}
