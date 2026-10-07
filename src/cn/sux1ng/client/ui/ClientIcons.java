package cn.sux1ng.client.ui;

import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import net.minecraft.client.renderer.GlStateManager;

/** Small vector icons for the two tools in ClientSetting. */
public final class ClientIcons {
    private ClientIcons() {}
    public static void sparkle(double x,double y,double size,int color) {
        DrawUtil.line(x-size,y,x+size,y,1,color);
        DrawUtil.line(x,y-size,x,y+size,1,color);
        DrawUtil.drawCircle(x,y,1.4,color);
    }
    public static void chevron(double x,double y,boolean down,int color) {
        if(down) {
            DrawUtil.line(x-2.5,y-1,x,y+1.5,1,color); DrawUtil.line(x,y+1.5,x+2.5,y-1,1,color);
        } else {
            DrawUtil.line(x-1,y-2.5,x+1.5,y,1,color); DrawUtil.line(x+1.5,y,x-1,y+2.5,1,color);
        }
    }
    public static void search(double x,double y,int color) {
        DrawUtil.drawRoundedOutline(x-4,y-4,8,8,4,1,color);
        DrawUtil.line(x+3,y+3,x+6,y+6,1,color);
    }
    public static void category(cn.sux1ng.client.mod.Category category,int x,int y,int color) {
        switch(category) {
            case COMBAT:
                DrawUtil.line(x-4,y+5,x+4,y-5,1.5,color);
                DrawUtil.line(x-5,y+1,x-1,y+5,1.5,color); break;
            case MOVEMENT:
                DrawUtil.line(x-5,y,x+4,y,1.4,color); chevron(x+4,y,false,color);
                DrawUtil.line(x-5,y+4,x,y+4,1,color); break;
            case PLAYER:
                DrawUtil.drawCircle(x,y-3,2.5,color);
                DrawUtil.drawRoundedOutline(x-5,y+1,10,6,3,1,color); break;
            case RENDER:
                DrawUtil.drawRoundedOutline(x-6,y-3,12,7,4,1,color);
                DrawUtil.drawCircle(x,y+.5,1.8,color); break;
            case WORLD:
                DrawUtil.drawRoundedOutline(x-5,y-5,10,10,5,1,color);
                DrawUtil.line(x-5,y,x+5,y,1,color); DrawUtil.line(x,y-5,x,y+5,1,color); break;
            case HUD:
                DrawUtil.drawRoundedOutline(x-5,y-4,10,8,2,1,color);
                DrawUtil.line(x-2,y-3,x-2,y+3,1,color); break;
            case DRAW: sparkle(x,y,6,color); break;
            default:
                for(int i=-1;i<=1;i+=2) for(int j=-1;j<=1;j+=2)
                    DrawUtil.drawRoundedRect(x+i*3-2,y+j*3-2,4,4,1,color);
        }
    }
    public static void brush(int x, int y, int color) {
        try (RenderState state = RenderState.capture()) {
            GlStateManager.translate(x, y, 0);
            GlStateManager.rotate(38, 0, 0, 1);
            DrawUtil.drawRoundedRect(-1.5, -9, 3, 11, 1, color);
            DrawUtil.drawRect(-3, 2, 6, 3, color);
            DrawUtil.drawRoundedRect(-4, 5, 8, 5, 2, color);
            DrawUtil.drawRect(-3, 9, 2, 2, color);
        }
    }
    public static void keyboard(int x, int y, int color) {
        DrawUtil.drawRoundedOutline(x - 9, y - 6, 18, 12, 3, 1, color);
        for (int row = 0; row < 2; row++) for (int column = 0; column < 4; column++) {
            DrawUtil.drawRect(x - 6 + column * 3, y - 3 + row * 3, 2, 2, color);
        }
        DrawUtil.drawRect(x - 4, y + 3, 8, 1, color);
    }
    public static boolean hit(int mx, int my, int cx, int cy, int radius) {
        int dx = mx - cx, dy = my - cy;
        return dx * dx + dy * dy <= radius * radius;
    }
}
