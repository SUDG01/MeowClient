package cn.sux1ng.client.ui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.util.RenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;

/** Client-only typography. Measurement needs no GL context; atlas allocation happens on draw. */
public final class UiFont {
    private static final UiFont INSTANCE = new UiFont();
    public final int FONT_HEIGHT = 9;
    private static final int CELL=32, SIZE=512, MAX_PAGES=8;
    private final Font[] fonts=new Font[4];
    private final FontMetrics[] metrics=new FontMetrics[4];
    private final LinkedHashMap<Integer,Page> pages=new LinkedHashMap<>(16,.75f,true);
    private final Map<Integer,Glyph> glyphs=new HashMap<>();
    private int nextPage;
    private ModManager manager;
    private Mod better;
    private int moduleCount=-1;

    private UiFont() {
        // Java's logical font supplies CJK fallback and avoids redistributing a system font.
        BufferedImage image=new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        Set<String> available=new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        String family="Dialog";
        for(String candidate:new String[]{"Microsoft YaHei UI","Microsoft YaHei","Noto Sans CJK SC","Noto Sans SC","PingFang SC","WenQuanYi Zen Hei"}) {
            if(available.contains(candidate)) { family=candidate;break; }
        }
        for(int i=0;i<4;i++) { fonts[i]=new Font(family,i,18); metrics[i]=g.getFontMetrics(fonts[i]); }
        g.dispose();
    }
    public static UiFont get() { return INSTANCE; }
    private boolean smooth() {
        ModManager current=MeowClient.modManager;
        int count=current==null?0:current.getMods().size();
        if(manager!=current || moduleCount!=count) {
            manager=current; moduleCount=count; better=current==null?null:current.getByName("BetterFont");
        }
        return better!=null && better.isEnable();
    }
    public int getStringWidth(String text) {
        if(text==null) return 0;
        if(!smooth()) return Minecraft.getMinecraft().fontRendererObj.getStringWidth(text);
        float width=0; int style=0;
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(c=='§' && i+1<text.length()) { style=style(style,text.charAt(++i)); continue; }
            width+=advance(c,style);
        }
        return (int)Math.ceil(width);
    }
    public String trimStringToWidth(String text,int width) {
        if(text==null || width<=0) return "";
        if(!smooth()) return Minecraft.getMinecraft().fontRendererObj.trimStringToWidth(text,width);
        float used=0; int style=0,i=0;
        for(;i<text.length();i++) {
            char c=text.charAt(i);
            if(c=='§' && i+1<text.length()) { style=style(style,text.charAt(++i)); continue; }
            used+=advance(c,style); if(used>width) break;
        }
        return text.substring(0,i);
    }
    public float centeredY(float top, float height) {
        return top + (height - FONT_HEIGHT) / 2f;
    }
    public int drawString(String text,float x,float y,int color) { return drawString(text,x,y,color,false); }
    public int drawStringWithShadow(String text,float x,float y,int color) { return drawString(text,x,y,color,true); }
    public int drawString(String text,float x,float y,int color,boolean shadow) {
        if(text==null || text.isEmpty()) return (int)x;
        if(!smooth()) return Minecraft.getMinecraft().fontRendererObj.drawString(text,x,y,color,shadow);
        if((color&0xFF000000)==0) color|=0xFF000000;
        try(RenderState state=RenderState.capture()) {
            GlStateManager.enableTexture2D(); GlStateManager.enableBlend(); GlStateManager.disableAlpha();
            GlStateManager.disableLighting(); GlStateManager.disableCull();
            GlStateManager.tryBlendFuncSeparate(770,771,1,0);
            // Prepare before batching: no texture uploads while a tessellator draw is open.
            int style=0;
            for(int i=0;i<text.length();i++) {
                char c=text.charAt(i);
                if(c=='§' && i+1<text.length()) { style=style(style,text.charAt(++i)); continue; }
                glyph(c,style);
            }
            for(Page page:pages.values()) page.upload();
            if(shadow) draw(text,x+.5f,y+.5f,(color&0xFF000000)|0x11101B,true);
            draw(text,x,y,color,false);
        }
        return (int)x+getStringWidth(text);
    }
    private void draw(String text,float x,float y,int initial,boolean shadow) {
        int style=0,color=initial,bound=-1; boolean underline=false,strike=false;
        WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(c=='§' && i+1<text.length()) {
                char code=Character.toLowerCase(text.charAt(++i)); style=style(style,code);
                int n="0123456789abcdef".indexOf(code);
                if(n>=0 || code=='r') {
                    underline=strike=false;
                    color=n>=0&&!shadow ? (initial&0xFF000000)|formatColor(n) : initial;
                } else if(code=='n') underline=true; else if(code=='m') strike=true;
                continue;
            }
            Glyph glyph=glyphs.get((style<<16)|c);
            if(glyph==null) continue;
            Page page=pages.get(glyph.page);
            if(page==null) continue;
            if(bound!=page.texture.getGlTextureId()) {
                if(bound!=-1) Tessellator.getInstance().draw();
                bound=page.texture.getGlTextureId(); GlStateManager.bindTexture(bound);
                wr.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_TEX_COLOR);
            }
            float u=glyph.column*CELL/(float)SIZE,v=glyph.row*CELL/(float)SIZE,uv=CELL/(float)SIZE;
            quad(wr,x-1,y-1,x+15,y+15,u,v,u+uv,v+uv,color);
            if(underline || strike) {
                // Solid white texel reserved at the very bottom right of each atlas.
                float solid=(SIZE-.5f)/SIZE;
                if(underline) quad(wr,x,y+9,x+advance(c,style),y+9.5f,solid,solid,solid,solid,color);
                if(strike) quad(wr,x,y+5,x+advance(c,style),y+5.5f,solid,solid,solid,solid,color);
            }
            x+=advance(c,style);
        }
        if(bound!=-1) Tessellator.getInstance().draw();
    }
    private static void quad(WorldRenderer wr,float x,float y,float right,float bottom,float u,float v,float u2,float v2,int c) {
        wr.pos(x,bottom,0).tex(u,v2).color((c>>16)&255,(c>>8)&255,c&255,c>>>24).endVertex();
        wr.pos(right,bottom,0).tex(u2,v2).color((c>>16)&255,(c>>8)&255,c&255,c>>>24).endVertex();
        wr.pos(right,y,0).tex(u2,v).color((c>>16)&255,(c>>8)&255,c&255,c>>>24).endVertex();
        wr.pos(x,y,0).tex(u,v).color((c>>16)&255,(c>>8)&255,c&255,c>>>24).endVertex();
    }
    private Glyph glyph(char c,int style) {
        int key=(style<<16)|c;
        Glyph known=glyphs.get(key); if(known!=null) { pages.get(known.page); return known; }
        Page page=null;
        for(Page candidate:pages.values()) if(candidate.used<255) { page=candidate; break; }
        if(page==null) {
            if(pages.size()>=MAX_PAGES) {
                int id=pages.keySet().iterator().next();
                pages.remove(id).texture.deleteGlTexture();
                glyphs.values().removeIf(g->g.page==id);
            }
            page=new Page(nextPage++); pages.put(page.id,page);
        }
        int index=page.used++,col=index%16,row=index/16;
        Graphics2D g=page.image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(fonts[style]); g.setColor(Color.WHITE);
        // Common baseline: keeps Latin and CJK aligned inside a 9px line.
        g.drawString(String.valueOf(c),col*CELL+2,row*CELL+18); g.dispose();
        page.dirty=true;
        Glyph created=new Glyph(page.id,col,row); glyphs.put(key,created); return created;
    }
    private float advance(char c,int style) { return metrics[style].charWidth(c)/2f; }
    private static int style(int previous,char code) {
        code=Character.toLowerCase(code);
        if(code=='l') return previous|Font.BOLD;
        if(code=='o') return previous|Font.ITALIC;
        if(code=='r' || "0123456789abcdef".indexOf(code)>=0) return 0;
        return previous;
    }
    private static int formatColor(int n) {
        int j=(n>>3&1)*85,r=(n>>2&1)*170+j,g=(n>>1&1)*170+j,b=(n&1)*170+j;
        if(n==6) r+=85; return r<<16|g<<8|b;
    }
    private static final class Glyph {
        final int page,column,row;
        Glyph(int page,int column,int row) { this.page=page;this.column=column;this.row=row; }
    }
    private static final class Page {
        final int id; int used; boolean dirty;
        final BufferedImage image=new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_ARGB);
        final DynamicTexture texture=new DynamicTexture(SIZE,SIZE);
        Page(int id) { this.id=id; image.setRGB(SIZE-1,SIZE-1,0xFFFFFFFF); }
        void upload() {
            if(!dirty) return;
            image.getRGB(0,0,SIZE,SIZE,texture.getTextureData(),0,SIZE); texture.updateDynamicTexture();
            GlStateManager.bindTexture(texture.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
            dirty=false;
        }
    }
}
