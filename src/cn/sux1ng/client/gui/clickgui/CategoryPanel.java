package cn.sux1ng.client.gui.clickgui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import cn.sux1ng.client.ui.UiFont;

import java.util.ArrayList;
import java.util.List;

public class CategoryPanel {
    public int x, y;
    private final Category category;
    private final int width = 118;
    private final int height = 28;

    private int prevX, prevY;
    private boolean press;
    private boolean hovered;
    private final List<ModPanel> modPanels = new ArrayList<>();
    private boolean displayMod = true;

    public CategoryPanel(int x, int y, Category category){
        this.x = x;
        this.y = y;
        this.category = category;
        for (Mod mod : MeowClient.modManager.getByCategory(category)) {
            modPanels.add(new ModPanel(mod));
        }
    }

    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (press) {
            net.minecraft.client.gui.ScaledResolution screen =
                    new net.minecraft.client.gui.ScaledResolution(Minecraft.getMinecraft());
            x = Math.max(8, Math.min(screen.getScaledWidth() - width - 8, mouseX + prevX));
            y = Math.max(50, Math.min(screen.getScaledHeight() - 58 - height, mouseY + prevY));
        }

        hovered = mouseX >= x && mouseY >= y && mouseX < x + this.width && mouseY < this.y + this.height;

        MeowTheme.Palette theme = MeowTheme.current();
        MeowTheme.panel(x,y,width,getContentHeight(),9);
        DrawUtil.drawRoundedRect(x+3,y+3,width-6,height-6,7,hovered?theme.hover:theme.card);
        cn.sux1ng.client.ui.ClientIcons.category(category,x+14,y+14,theme.accent);
        UiFont fr=UiFont.get();
        fr.drawString(fr.trimStringToWidth(ClientLanguage.category(category),width-46),x+27,fr.centeredY(y,height),theme.text);
        cn.sux1ng.client.ui.ClientIcons.chevron(x+width-12,y+14,displayMod,theme.muted);

        // 展开模块列表
        if (displayMod) {
            int currentY = y + height;
            for (ModPanel modPanel : modPanels) {
                modPanel.x = x;
                modPanel.y = currentY;
                modPanel.width = width;
                modPanel.drawScreen(mouseX, mouseY, partialTicks);
                currentY += modPanel.finalHeight;
            }
        }
    }

    public void mouseClicked(int mouseX, int mouseY, int mouseButton)  {
        if (hovered && mouseButton == 0){
            press = true;
            prevX = x - mouseX;
            prevY = y - mouseY;
        } else if (hovered && mouseButton == 1) {
            displayMod = !displayMod;
        }

        if (displayMod) {
            modPanels.forEach(it -> it.mouseClicked(mouseX, mouseY, mouseButton));
        }
    }

    public boolean keyTyped(char typedChar, int keyCode) {
        if (displayMod) {
            for (ModPanel modPanel : modPanels) {
                if (modPanel.keyTyped(typedChar, keyCode)) return true;
            }
        }
        return false;
    }

    public void mouseReleased(int mouseX, int mouseY, int state) {
        press = false;
        if (displayMod) {
            modPanels.forEach(it -> it.mouseReleased(mouseX, mouseY, state));
        }
    }

    public int getContentHeight() {
        int total = height;
        if (displayMod) {
            for (ModPanel panel : modPanels) total += Math.max(panel.height, panel.finalHeight);
        }
        return total;
    }
}
