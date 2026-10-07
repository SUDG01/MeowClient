package cn.sux1ng.client.gui.csgo;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.*;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.ui.*;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import java.io.IOException;
import java.util.*;
import java.util.List;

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
        ensureSelection();
    }
    private List<Mod> modules() {
        List<Mod> result=new ArrayList<>();
        String query=search.trim().toLowerCase(Locale.ROOT);
        for(Mod mod:MeowClient.modManager.getMods()) {
            if(query.isEmpty()?mod.getCategory()==category:
                mod.getName().toLowerCase(Locale.ROOT).contains(query)||ClientLanguage.module(mod).toLowerCase(Locale.ROOT).contains(query)) result.add(mod);
        }
        return result;
    }
    private void ensureSelection() {
        List<Mod> mods=modules();
        if(!mods.contains(selected)) selected=mods.isEmpty()?null:mods.get(0);
        settings.select(selected);
    }
    private int step() { return Math.max(16,Math.min(29,(h-99)/Category.values().length)); }
    private void settingsLayout() { settings.layout(x+side+listWidth+12,y+80,w-side-listWidth-24,h-94); }
    @Override public void drawScreen(int mx,int my,float partialTicks) {
        if(dragging) { x=Math.max(6,Math.min(width-w-6,mx-dragX)); y=Math.max(6,Math.min(height-h-6,my-dragY)); }
        MeowTheme.Palette p=MeowTheme.current(); UiFont f=UiFont.get();
        MeowTheme.backdrop(width,height);
        MeowTheme.panel(x,y,w,h,12);
        DrawUtil.drawRoundedRect(x+5,y+5,side-5,h-10,9,p.sidebar);
        f.drawString("MeowClient",x+8,y+16,p.text);
        if(side>=90) f.drawString(MeowClient.VERSION,x+12,y+30,p.muted);
        int cy=y+53;
        for(Category entry:Category.values()) {
            boolean active=category==entry&&search.isEmpty();
            boolean hover=hit(mx,my,x+7,cy-3,side-12,step()-2);
            if(active||hover) DrawUtil.drawRoundedRect(x+7,cy-3,side-12,step()-2,6,active?p.accentSoft:p.card);
            ClientIcons.category(entry,x+18,cy+5,active?p.accent:p.muted);
            f.drawString(f.trimStringToWidth(ClientLanguage.category(entry),side-37),x+30,cy+1,active?p.text:p.muted);
            cy+=step();
        }
        int avatarX=x+side/2,avatarY=y+h-27;
        SkinAvatar.draw(mc,avatarX,avatarY,14,SkinAvatar.hit(mx,my,avatarX,avatarY,15));

        int listX=x+side+9;
        DrawUtil.drawRoundedRect(listX,y+12,listWidth-16,27,8,typing?p.hover:p.card);
        ClientIcons.search(listX+12,y+25,p.muted);
        String query=search.isEmpty()&&!typing?ClientLanguage.ui("Search"):search+(typing?"|":"");
        f.drawString(f.trimStringToWidth(query,listWidth-46),listX+25,y+22,search.isEmpty()?p.muted:p.text);
        List<Mod> mods=modules();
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
                Mod mod=mods.get(i);int top=y+47+i*30-scroll;
                if(top+28<y+47||top>y+h-10) continue;
                boolean hover=hit(mx,my,listX,top,listWidth-18,27);
                DrawUtil.drawRoundedRect(listX,top,listWidth-18,27,7,selected==mod?p.accentSoft:hover?p.hover:p.card);
                if(selected==mod) DrawUtil.drawRoundedRect(listX+1,top+8,2,11,1,p.accent);
                f.drawString(f.trimStringToWidth(ClientLanguage.module(mod),listWidth-53),listX+8,top+9,mod.isEnable()?p.text:p.muted);
                DrawUtil.drawCircle(listX+listWidth-31,top+13,4,mod.isEnable()?p.accent:p.outline);
            }
        }
        MeowTheme.scrollbar(x+side+listWidth-3,y+47,visible,mods.size()*30,scroll);
        int detailX=x+side+listWidth+12,detailW=w-side-listWidth-24;
        if(selected!=null) {
            ClientIcons.category(selected.getCategory(),detailX+7,y+25,p.accent);
            f.drawString(f.trimStringToWidth(ClientLanguage.module(selected),Math.max(20,detailW-28)),detailX+20,y+21,p.text);
            DrawUtil.drawRoundedRect(detailX,y+45,detailW,26,7,p.card);
            f.drawString(ClientLanguage.ui(selected.isEnable()?"Enabled":"Disabled"),detailX+8,y+54,p.muted);
            MeowTheme.toggle(detailX+detailW-32,y+52,selected.isEnable());
            settingsLayout();settings.draw(mx,my);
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
        int cy=y+53;
        for(Category entry:Category.values()) {
            if(hit(mx,my,x+7,cy-3,side-12,step()-2)) { category=entry;search="";scroll=0;ensureSelection();return; } cy+=step();
        }
        if(button==0&&hit(mx,my,x,y,w,40)) { dragging=true;dragX=mx-x;dragY=my-y;return; }
        if(hit(mx,my,x+side+9,y+47,listWidth-18,h-57)) {
            int index=(my-y-47+scroll)/30;
            List<Mod> mods=modules();
            if(index<mods.size()) {
                selected=mods.get(index);settings.select(selected);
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
        if(typing) {
            if(key==Keyboard.KEY_ESCAPE||key==Keyboard.KEY_RETURN) typing=false;
            else if(key==Keyboard.KEY_BACK) { if(!search.isEmpty())search=search.substring(0,search.length()-1); }
            else if(c>=32&&c!=127&&search.length()<60) search+=c;
            scroll=0;ensureSelection();return;
        }
        if(key==Keyboard.KEY_F&&Keyboard.isCreated()&&(Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)||Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) { typing=true;return; }
        super.keyTyped(c,key);
    }
    private static boolean hit(int mx,int my,int x,int y,int w,int h) { return mx>=x&&my>=y&&mx<x+w&&my<y+h; }
    @Override public void onGuiClosed() { settings.blur();dragging=false;typing=false;if(MeowClient.configManager!=null)MeowClient.configManager.save(); }
    @Override public boolean doesGuiPauseGame() { return false; }
}
