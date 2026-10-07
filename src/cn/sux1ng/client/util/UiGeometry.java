package cn.sux1ng.client.util;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/** Batched fractional geometry, with a half-pixel feather instead of raster stair steps. */
final class UiGeometry {
    private UiGeometry() {}
    private static final double[] COS = new double[48], SIN = new double[48];
    static {
        for (int i=0;i<48;i++) {
            double angle=Math.toRadians(i/12*90-90+(i%12)*90.0/11);
            COS[i]=Math.cos(angle); SIN[i]=Math.sin(angle);
        }
    }
    static void rounded(double x,double y,double w,double h,double r,int left,int right) {
        if (!(w>0 && h>0)) return;
        r=Math.max(0,Math.min(r,Math.min(w,h)/2));
        try (State state=new State()) {
            WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();
            wr.begin(GL11.GL_TRIANGLE_FAN,DefaultVertexFormats.POSITION_COLOR);
            vertex(wr,x+w/2,y+h/2,DrawUtil.blend(left,right,.5f));
            for(int i=0;i<=48;i++) point(wr,x,y,w,h,r,i%48,left,right,false);
            Tessellator.getInstance().draw();
            wr.begin(GL11.GL_TRIANGLE_STRIP,DefaultVertexFormats.POSITION_COLOR);
            for(int i=0;i<=48;i++) {
                point(wr,x,y,w,h,r,i%48,left,right,false);
                point(wr,x-.5,y-.5,w+1,h+1,r+.5,i%48,left,right,true);
            }
            Tessellator.getInstance().draw();
        }
    }
    static void outline(double x,double y,double w,double h,double r,double b,int color) {
        if (!(w>0 && h>0)) return;
        r=Math.max(0,Math.min(r,Math.min(w,h)/2)); b=Math.max(.5,Math.min(b,Math.min(w,h)/2));
        try(State state=new State()) {
            WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();
            wr.begin(GL11.GL_TRIANGLE_STRIP,DefaultVertexFormats.POSITION_COLOR);
            for(int i=0;i<=48;i++) {
                point(wr,x,y,w,h,r,i%48,color,color,false);
                point(wr,x+b,y+b,w-b*2,h-b*2,Math.max(0,r-b),i%48,color,color,false);
            }
            Tessellator.getInstance().draw();
        }
    }
    static void gradient(double x,double y,double w,double h,int a,int b,int c,int d) {
        if (!(w>0 && h>0)) return;
        try(State state=new State()) {
            WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();
            wr.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_COLOR);
            vertex(wr,x,y,a); vertex(wr,x+w,y,b); vertex(wr,x+w,y+h,c); vertex(wr,x,y+h,d);
            Tessellator.getInstance().draw();
        }
    }
    static void line(double x1,double y1,double x2,double y2,double width,int color) {
        double length=Math.hypot(x2-x1,y2-y1); if(length==0) return;
        double dx=-(y2-y1)/length*width/2, dy=(x2-x1)/length*width/2;
        try(State state=new State()) {
            WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();
            wr.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_COLOR);
            vertex(wr,x1+dx,y1+dy,color); vertex(wr,x2+dx,y2+dy,color);
            vertex(wr,x2-dx,y2-dy,color); vertex(wr,x1-dx,y1-dy,color);
            Tessellator.getInstance().draw();
        }
    }
    private static void point(WorldRenderer wr,double x,double y,double w,double h,double r,int i,int a,int b,boolean transparent) {
        int corner=i/12;
        double px=x+(corner<2?w-r:r)+COS[i]*r, py=y+(corner==0||corner==3?r:h-r)+SIN[i]*r;
        int color=DrawUtil.blend(a,b,w==0?0:(float)((px-x)/w));
        vertex(wr,px,py,transparent?color&0xFFFFFF:color);
    }
    private static void vertex(WorldRenderer wr,double x,double y,int c) {
        wr.pos(x,y,0).color((c>>16)&255,(c>>8)&255,c&255,c>>>24).endVertex();
    }
    private static final class State implements AutoCloseable {
        final boolean texture=GL11.glIsEnabled(GL11.GL_TEXTURE_2D), blend=GL11.glIsEnabled(GL11.GL_BLEND),
                alpha=GL11.glIsEnabled(GL11.GL_ALPHA_TEST), cull=GL11.glIsEnabled(GL11.GL_CULL_FACE);
        final int shade=GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        final int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        State() {
            GlStateManager.disableTexture2D(); GlStateManager.disableAlpha(); GlStateManager.disableCull();
            GlStateManager.enableBlend(); GlStateManager.tryBlendFuncSeparate(770,771,1,0);
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
        }
        public void close() {
            if(texture) GlStateManager.enableTexture2D();
            if(alpha) GlStateManager.enableAlpha();
            if(cull) GlStateManager.enableCull();
            if(!blend) GlStateManager.disableBlend();
            GlStateManager.tryBlendFuncSeparate(src,dst,srcA,dstA);
            GlStateManager.shadeModel(shade);
        }
    }
}
