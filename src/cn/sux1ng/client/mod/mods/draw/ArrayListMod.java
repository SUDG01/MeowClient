package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.ColorUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import net.minecraft.client.Minecraft;
import cn.sux1ng.client.ui.UiFont;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;

import java.awt.Color;
import java.util.Comparator;
import java.util.List;

public class ArrayListMod extends Mod {

    // 1. 颜色模式
    public ModeValue colorMode = new ModeValue("ColorMode", "Static", new String[]{"Rainbow", "Astolfo", "Pulse", "Static"});

    // 2. 视觉开关
    public BooleanValue background = new BooleanValue("Background", true);
    public BooleanValue sidebar = new BooleanValue("Sidebar", true);

    // 3. 静态/Pulse 颜色 — 使用 ColorValue 替代 R/G/B 三滑块
    public ColorValue staticColor = new ColorValue("StaticColor", new Color(246, 175, 203))
            .setVisibility(() -> colorMode.is("Static") || colorMode.is("Pulse"));

    public ArrayListMod() {
        super("ArrayList", Category.HUD);
        addValues(colorMode, background, sidebar, staticColor);
        setEnable(true);
    }

    @Override
    public void draw() {
        ScaledResolution sr = new ScaledResolution(Minecraft.getMinecraft());
        UiFont font = UiFont.get();

        Layout layout = layout(sr.getScaledHeight());
        List<Mod> enableMods = layout.modules;
        int columnRight = sr.getScaledWidth() - 6;

        int y = 6;
        int count = 0;

        for (Mod mod : enableMods) {
            String displayName = getDisplayName(mod);

            int moduleWidth = font.getStringWidth(displayName);
            if(count>0 && count%layout.rows==0) {
                columnRight-=layout.widths[count/layout.rows-1]+6;y=6;
            }
            int x = columnRight - moduleWidth - 8;
            int height = layout.rowHeight;

            // 根据模式获取颜色
            int color = 0;
            String mode = colorMode.getValue();

            switch (mode) {
                case "Rainbow":
                    color = ColorUtil.getRainbow(4000, count * 200);
                    break;
                case "Astolfo":
                    color = ColorUtil.getAstolfo(count * 200);
                    break;
                case "Pulse":
                    color = ColorUtil.getPulse(staticColor.getColor(), count, enableMods.size());
                    break;
                case "Static":
                    color = staticColor.getRGB();
                    break;
            }

            if(cn.sux1ng.client.mod.mods.draw.ClickGUIMod.theme.is("Light"))
                color=cn.sux1ng.client.util.DrawUtil.blend(color,MeowTheme.current().text,.55f);
            // 圆角背景
            if (background.getValue()) {
                cn.sux1ng.client.util.DrawUtil.drawRoundedRect(x - 7, y,
                        moduleWidth + 15, height - (height > 12 ? 2 : 0), Math.min(5,height/3),
                        MeowTheme.withAlpha(MeowTheme.current().surface, 215));
            }

            // 圆角侧边条
            if (sidebar.getValue()) {
                cn.sux1ng.client.util.DrawUtil.drawRoundedRect(columnRight - 2, y + (height-6)/2.0, 2, 6, 1, color);
            }

            // 文字
            font.drawStringWithShadow(displayName, x, y + (height-font.FONT_HEIGHT)/2f, color);

            y += height;
            count++;
        }
    }

    private Layout layout(int screenHeight) {
        List<Mod> modules=MeowClient.modManager.getEnableMods();
        modules.sort((a,b)->getWidth(b)-getWidth(a));
        int rows=Math.max(1,Math.min(modules.size(),Math.max(1,(screenHeight-12)/10)));
        int rowHeight=Math.max(10,Math.min(18,(screenHeight-12)/rows));
        int columns=Math.max(1,(modules.size()+rows-1)/rows);
        int[] widths=new int[columns];
        for(int i=0;i<modules.size();i++) widths[i/rows]=Math.max(widths[i/rows],getWidth(modules.get(i))+15);
        return new Layout(modules,rows,rowHeight,widths);
    }
    public cn.sux1ng.client.ui.HudLayout.Bounds bounds(int screenWidth,int screenHeight) {
        Layout l=layout(screenHeight);int width=0;
        for(int w:l.widths)width+=w;
        width+=Math.max(0,l.widths.length-1)*6;
        return new cn.sux1ng.client.ui.HudLayout.Bounds(screenWidth-width-6,6,width,Math.max(16,Math.min(l.rows,l.modules.size())*l.rowHeight));
    }
    private static final class Layout {
        final List<Mod> modules;final int rows,rowHeight;final int[] widths;
        Layout(List<Mod> modules,int rows,int rowHeight,int[] widths) { this.modules=modules;this.rows=rows;this.rowHeight=rowHeight;this.widths=widths; }
    }

    private int getWidth(Mod mod) {
        return UiFont.get().getStringWidth(getDisplayName(mod));
    }

    public String getDisplayName(Mod mod) {
        String suffix = mod.getSuffix();
        if (suffix != null && !suffix.isEmpty()) {
            return ClientLanguage.module(mod) + "  " + ClientLanguage.option(suffix);
        }
        return ClientLanguage.module(mod);
    }
}
