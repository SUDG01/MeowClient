package cn.sux1ng.client.gui.csgo;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.*;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.ui.*;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.Value;
import cn.sux1ng.client.value.ValueGroup;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Compact three-column client window. Saved module/config keys remain compatible with R7. */
public class CSGOGui extends GuiScreen {
    private int x,y,w,h,side,listWidth,scroll;
    private Category category=Category.COMBAT;
    private Mod selected;
    private String search="";
    private boolean typing,dragging;
    private int dragX,dragY;
    private final ModuleSettings settings=new ModuleSettings();

    @Override public void initGui() {
        w=Math.min(600,width-20); h=Math.min(370,height-20);
        side=w<420?66:92; listWidth=w<420?100:154;
        x=(width-w)/2; y=(height-h)/2;
        ensureSelection(modules());
    }
    private List<ModuleMatch> modules() {
        List<ModuleMatch> results = new ArrayList<>();
        List<ModuleMatch> settingMatches = new ArrayList<>();
        String query = search.trim().toLowerCase(Locale.ROOT);
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (query.isEmpty()) {
                if (mod.getCategory() == category) results.add(new ModuleMatch(mod, null));
            } else if (matches(mod.getName(), query) || matches(ClientLanguage.module(mod), query)) {
                results.add(new ModuleMatch(mod, null));
            } else {
                String label = matchingSetting(mod.getValues(), query);
                if (label != null) settingMatches.add(new ModuleMatch(mod, label));
            }
        }
        results.addAll(settingMatches);
        return results;
    }

    private static String matchingSetting(List<? extends Value> values, String query) {
        for (Value<?> value : values) {
            if (!value.isVisible()) continue;
            String label = ClientLanguage.value(value);
            if (matches(label, query) || matches(value.getName(), query)) return label;
            if (value instanceof ValueGroup) {
                String match = matchingSetting(((ValueGroup) value).getChildren(), query);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static boolean matches(String label, String query) {
        return label.toLowerCase(Locale.ROOT).contains(query);
    }

    private void ensureSelection(List<ModuleMatch> mods) {
        for (ModuleMatch match : mods) {
            if (match.module == selected) return;
        }
        selected = mods.isEmpty() ? null : mods.get(0).module;
        settings.select(selected);
    }

    private static final class ModuleMatch {
        final Mod module;
        final String settingLabel;

        ModuleMatch(Mod module, String settingLabel) {
            this.module = module;
            this.settingLabel = settingLabel;
        }
    }
    private int step() { return Math.max(16,Math.min(29,(h-99)/Category.values().length)); }
    private void settingsLayout() { settings.layout(x+side+listWidth+12,y+80,w-side-listWidth-24,h-94); }
    @Override public void drawScreen(int mx,int my,float partialTicks) {
        if(dragging) { x=Math.max(6,Math.min(width-w-6,mx-dragX)); y=Math.max(6,Math.min(height-h-6,my-dragY)); }
        MeowTheme.Palette p=MeowTheme.current(); UiFont f=UiFont.get();
        MeowTheme.backdrop(width,height);
        MeowTheme.panel(x,y,w,h,12);
        DrawUtil.roundedGradient(x+1,y+1,w-2,3,2,p.accent,p.secondary);
        DrawUtil.drawRoundedRect(x+5,y+5,side-5,h-10,9,p.sidebar);
        DrawUtil.drawCircle(x+20,y+22,5,p.accentSoft);
        ClientIcons.sparkle(x+20,y+22,3,p.accent);
        int titleX=x+28, titleWidth=x+side-5-titleX;
        String title=f.getStringWidth(MeowClient.NAME)<=titleWidth ? MeowClient.NAME : "Meow";
        f.drawStringWithShadow(f.trimStringToWidth(title,titleWidth),titleX,f.centeredY(y+9,13),p.text);
        f.drawString(f.trimStringToWidth(MeowClient.VERSION,titleWidth),titleX,f.centeredY(y+22,13),p.muted);
        int cy=y+50, categoryStep=step(), categoryHeight=categoryStep-2;
        for(Category entry:Category.values()) {
            int centerY=cy+categoryHeight/2;
            boolean active=category==entry&&search.trim().isEmpty();
            boolean hover=hit(mx,my,x+7,cy,side-12,categoryHeight);
            if(active||hover) DrawUtil.drawRoundedRect(x+7,cy,side-12,categoryHeight,6,active?p.accentSoft:p.card);
            if(active) DrawUtil.drawRoundedRect(x+8,centerY-6,2,12,1,p.accent);
            ClientIcons.category(entry,x+19,centerY,active?p.accent:p.muted);
            f.drawString(f.trimStringToWidth(ClientLanguage.category(entry),side-38),x+31,f.centeredY(cy,categoryHeight),active?p.text:p.muted);
            cy+=categoryStep;
        }
        int avatarX=x+side/2,avatarY=y+h-27;
        SkinAvatar.draw(mc,avatarX,avatarY,14,SkinAvatar.hit(mx,my,avatarX,avatarY,15));

        int listX=x+side+9;
        f.drawString(ClientLanguage.ui("MODULES"),listX,y+2,p.muted);
        DrawUtil.drawRoundedRect(listX,y+12,listWidth-16,27,8,typing?p.hover:p.card);
        if (typing) DrawUtil.drawRoundedOutline(listX, y+12, listWidth-16, 27, 8, 1, MeowTheme.withAlpha(p.accent, 155));
        ClientIcons.search(listX+12,y+12+27/2,typing?p.accent:p.muted);
        String query = search.isEmpty() && !typing ? ClientLanguage.ui("Search") : search;
        int queryWidth = listWidth - 46 - (typing ? f.getStringWidth("|") : 0);
        while (typing && !query.isEmpty() && f.getStringWidth(query) > queryWidth) {
            query = query.substring(query.offsetByCodePoints(0, 1));
        }
        query = f.trimStringToWidth(query, queryWidth) + (typing ? "|" : "");
        f.drawString(query,listX+25,f.centeredY(y+12,27),search.isEmpty()?p.muted:p.text);
        List<ModuleMatch> mods=modules();
        ensureSelection(mods);
        int visible=h-57;
        scroll=Math.max(0,Math.min(scroll,Math.max(0,mods.size()*30-visible)));
        if(selected!=null)settingsLayout();
        if(Mouse.isCreated()) {
            int wheel=Mouse.getDWheel();
            if(hit(mx,my,listX,y+47,listWidth-12,visible)) scroll=Math.max(0,Math.min(Math.max(0,mods.size()*30-visible),scroll-Integer.signum(wheel)*30));
            else if(hit(mx,my,x+side+listWidth,y+80,w-side-listWidth,h-94)) settings.wheel(wheel);
        }
        try(UiClip clip=new UiClip(listX,y+47,listWidth-12,visible)) {
            for(int i=0;i<mods.size();i++) {
                ModuleMatch match = mods.get(i);
                Mod mod = match.module;
                int top = y+47+i*30-scroll;
                if(top+28<y+47||top>y+h-10) continue;
                boolean hover=hit(mx,my,listX,top,listWidth-18,27);
                DrawUtil.drawRoundedRect(listX,top,listWidth-18,27,7,selected==mod?p.accentSoft:hover?p.hover:p.card);
                if(selected==mod) DrawUtil.drawRoundedRect(listX+1,top+8,2,11,1,p.accent);
                int labelWidth = listWidth - 53;
                int lines = match.settingLabel == null ? 1 : 2;
                int lineGap = 2;
                float labelTop = f.centeredY(top,27-(lines-1)*(f.FONT_HEIGHT+lineGap));
                int labelColor = selected == mod || mod.isEnable() ? p.text : p.muted;
                f.drawString(f.trimStringToWidth(ClientLanguage.module(mod),labelWidth),listX+8,labelTop,labelColor);
                if (match.settingLabel != null) {
                    f.drawString(f.trimStringToWidth(match.settingLabel,labelWidth),listX+8,labelTop+f.FONT_HEIGHT+lineGap,p.secondary);
                }
                DrawUtil.drawCircle(listX+listWidth-31,top+13,4,mod.isEnable()?p.accent:p.outline);
            }
        }
        MeowTheme.scrollbar(x+side+listWidth-3,y+47,visible,mods.size()*30,scroll);
        int detailX=x+side+listWidth+12,detailW=w-side-listWidth-24;
        f.drawString(ClientLanguage.ui("CONFIGURATION"),detailX,y+2,p.muted);
        if(selected!=null) {
            DrawUtil.drawRoundedRect(detailX,y+16,24,24,7,p.accentSoft);
            ClientIcons.category(selected.getCategory(),detailX+12,y+28,p.accent);
            int headerWidth = Math.max(0, detailW-32);
            f.drawString(f.trimStringToWidth(ClientLanguage.module(selected),headerWidth),detailX+32,f.centeredY(y+16,12),p.text);
            f.drawString(f.trimStringToWidth(ClientLanguage.category(selected.getCategory()),headerWidth),detailX+32,f.centeredY(y+28,12),p.muted);
            boolean enabled = selected.isEnable();
            boolean hover = hit(mx,my,detailX,y+45,detailW,26);
            DrawUtil.drawRoundedRect(detailX,y+45,detailW,26,7,hover?p.hover:enabled?p.accentSoft:p.card);
            f.drawString(f.trimStringToWidth(ClientLanguage.ui(enabled?"Enabled":"Disabled"),detailW-46),detailX+8,f.centeredY(y+45,26),enabled?p.text:p.muted);
            MeowTheme.toggle(detailX+detailW-32,y+52,enabled);
            settings.draw(mx,my);
        } else {
            f.drawString(ClientLanguage.ui("No results"),detailX,y+55,p.muted);
        }
        super.drawScreen(mx,my,partialTicks);
    }
    @Override public void mouseClicked(int mx,int my,int button) throws IOException {
        settings.blur();
        if(button==0&&SkinAvatar.hit(mx,my,x+side/2,y+h-27,15)) { mc.displayGuiScreen(new ClientSettingsScreen(this));return; }
        if(hit(mx,my,x+side+9,y+12,listWidth-16,27)) { typing=true;return; }
        typing=false;
        int cy=y+50, categoryStep=step();
        for(Category entry:Category.values()) {
            if(hit(mx,my,x+7,cy,side-12,categoryStep-2)) { category=entry;setSearch("");return; } cy+=categoryStep;
        }
        if(button==0&&hit(mx,my,x,y,w,40)) { dragging=true;dragX=mx-x;dragY=my-y;return; }
        if(hit(mx,my,x+side+9,y+47,listWidth-18,h-57)) {
            int index=(my-y-47+scroll)/30;
            List<ModuleMatch> mods=modules();
            if(index<mods.size()) {
                selected=mods.get(index).module;settings.select(selected);
                if(button==1||mx>=x+side+listWidth-35) toggle(selected);
            }
            return;
        }
        int detailX=x+side+listWidth+12,detailW=w-side-listWidth-24;
        if(button==0&&selected!=null&&hit(mx,my,detailX,y+45,detailW,26)) { toggle(selected);return; }
        settingsLayout();settings.click(mx,my,button);
    }
    private void toggle(Mod mod) { if(!(mod instanceof ClickGUIMod)) mod.setEnable(!mod.isEnable()); }
    @Override public void mouseReleased(int mx,int my,int state) { dragging=false;settings.release(); }
    @Override protected void keyTyped(char c,int key) throws IOException {
        if(settings.key(c,key)) return;
        if (typing) {
            if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) {
                typing = false;
            } else if (key == Keyboard.KEY_BACK && !search.isEmpty()) {
                setSearch(search.substring(0, search.offsetByCodePoints(search.length(), -1)));
            } else if (Keyboard.isCreated() && isKeyComboCtrlV(key)) {
                appendSearch(ChatAllowedCharacters.filterAllowedCharacters(getClipboardString()));
            } else if (ChatAllowedCharacters.isAllowedCharacter(c)) {
                appendSearch(String.valueOf(c));
            }
            return;
        }
        if(key==Keyboard.KEY_F&&Keyboard.isCreated()&&(Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)||Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) { typing=true;return; }
        super.keyTyped(c,key);
    }
    private void appendSearch(String text) {
        int length = Math.min(60 - search.codePointCount(0, search.length()), text.codePointCount(0, text.length()));
        if (length > 0) setSearch(search + text.substring(0, text.offsetByCodePoints(0, length)));
    }

    private void setSearch(String query) {
        search = query;
        scroll = 0;
        ensureSelection(modules());
    }

    private static boolean hit(int mx,int my,int x,int y,int w,int h) { return mx>=x&&my>=y&&mx<x+w&&my<y+h; }
    @Override public void onGuiClosed() { settings.blur();dragging=false;typing=false;if(MeowClient.configManager!=null)MeowClient.configManager.save(); }
    @Override public boolean doesGuiPauseGame() { return false; }
}
