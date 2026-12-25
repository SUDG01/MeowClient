package cn.sux1ng.client.ui;

import cn.sux1ng.client.util.DrawUtil;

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
        // Pure coordinate-space diagonal paintbrush (backend-agnostic for OpenGL + Vulkan)
        DrawUtil.line(x + 5.4, y - 5.4, x - 0.6, y + 0.6, 2.2, color);
        DrawUtil.line(x - 1.8, y - 0.2, x + 0.2, y + 1.8, 2.4, color);
        DrawUtil.drawCircle(x - 2.6, y + 2.6, 2.5, color);
        DrawUtil.line(x - 2.8, y + 2.8, x - 5.6, y + 5.4, 1.8, color);
    }
    public static void keyboard(int x, int y, int color) {
        DrawUtil.drawRoundedOutline(x - 9, y - 6, 18, 12, 3, 1, color);
        for (int row = 0; row < 2; row++) for (int column = 0; column < 4; column++) {
            DrawUtil.drawRect(x - 6 + column * 3, y - 3 + row * 3, 2, 2, color);
        }
        DrawUtil.drawRect(x - 4, y + 3, 8, 1, color);
    }
    public static void profiles(int x, int y, int color) {
        DrawUtil.drawRoundedOutline(x - 6, y - 5, 12, 10, 2.5, 1.1, color);
        DrawUtil.line(x - 3.5, y - 1.5, x + 3.5, y - 1.5, 1.0, color);
        DrawUtil.line(x - 3.5, y + 1.8, x + 1.8, y + 1.8, 1.0, color);
    }
    public static void star(double x, double y, double r, boolean filled, int color) {
        double inner = r * 0.45;
        double[] vx = new double[10];
        double[] vy = new double[10];
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI * 0.5 + i * (Math.PI / 5.0);
            double rad = (i & 1) == 0 ? r : inner;
            vx[i] = x + Math.cos(angle) * rad;
            vy[i] = y + Math.sin(angle) * rad;
        }
        if (filled) {
            DrawUtil.drawCircle(x, y, inner * 1.02, color);
            for (int i = 0; i < 10; i += 2) {
                DrawUtil.line(x, y, vx[i], vy[i], Math.max(1.15, r * 0.34), color);
            }
        }
        for (int i = 0; i < 10; i++) {
            int next = (i + 1) % 10;
            DrawUtil.line(vx[i], vy[i], vx[next], vy[next], filled ? 1.1 : 0.95, color);
        }
    }
    public static void eye(double x, double y, boolean visible, int color) {
        DrawUtil.drawRoundedOutline(x - 6, y - 3.2, 12, 6.4, 3.2, 1.05, color);
        DrawUtil.drawCircle(x, y, visible ? 1.85 : 1.35, color);
        if (!visible) {
            DrawUtil.line(x - 5.2, y + 4.4, x + 5.2, y - 4.4, 1.25, color);
        }
    }
    public static void filterList(double x, double y, int color) {
        DrawUtil.line(x - 5, y - 3.2, x + 5, y - 3.2, 1.2, color);
        DrawUtil.line(x - 3.5, y, x + 3.5, y, 1.2, color);
        DrawUtil.line(x - 2, y + 3.2, x + 2, y + 3.2, 1.2, color);
    }

    /** Beamed eighth-note music icon for ClientSetting and the NetEase player. */
    public static void music(double x, double y, int color) {
        DrawUtil.drawCircle(x - 3.2, y + 3.4, 2.0, color);
        DrawUtil.drawCircle(x + 2.8, y + 2.2, 2.0, color);
        DrawUtil.line(x - 1.5, y + 3.2, x - 1.5, y - 4.0, 1.35, color);
        DrawUtil.line(x + 4.5, y + 2.0, x + 4.5, y - 5.2, 1.35, color);
        DrawUtil.line(x - 1.5, y - 4.0, x + 4.5, y - 5.2, 1.8, color);
    }

    public static void playTriangle(double x, double y, double r, int color) {
        // Crisp filled right-pointing play icon using layered horizontal strokes
        int steps = Math.max(4, (int) Math.ceil(r * 2.4));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps; // 0 (left base) -> 1 (right tip)
            double px = x - r * 0.55 + t * (r * 1.45);
            double halfH = Math.max(0.4, (1.0 - t) * r * 0.92);
            DrawUtil.line(px, y - halfH, px, y + halfH, 1.25, color);
        }
    }

    public static void pauseBars(double x, double y, double h, int color) {
        double hh = h * 0.5;
        DrawUtil.drawRoundedRect(x - 3.2, y - hh, 2.2, h, 0.9, color);
        DrawUtil.drawRoundedRect(x + 1.0, y - hh, 2.2, h, 0.9, color);
    }

    public static void prevTrack(double x, double y, int color) {
        DrawUtil.drawRoundedRect(x - 4.4, y - 3.8, 1.5, 7.6, 0.6, color);
        DrawUtil.line(x - 2.2, y, x + 3.6, y - 3.5, 1.35, color);
        DrawUtil.line(x - 2.2, y, x + 3.6, y + 3.5, 1.35, color);
        DrawUtil.line(x + 3.6, y - 3.5, x + 3.6, y + 3.5, 1.35, color);
    }

    public static void nextTrack(double x, double y, int color) {
        DrawUtil.drawRoundedRect(x + 2.9, y - 3.8, 1.5, 7.6, 0.6, color);
        DrawUtil.line(x + 2.2, y, x - 3.6, y - 3.5, 1.35, color);
        DrawUtil.line(x + 2.2, y, x - 3.6, y + 3.5, 1.35, color);
        DrawUtil.line(x - 3.6, y - 3.5, x - 3.6, y + 3.5, 1.35, color);
    }

    public static void volume(double x, double y, float vol, int color) {
        DrawUtil.drawRoundedRect(x - 4.8, y - 1.8, 2.4, 3.6, 0.6, color);
        DrawUtil.line(x - 2.4, y - 1.8, x + 0.4, y - 4.0, 1.25, color);
        DrawUtil.line(x - 2.4, y + 1.8, x + 0.4, y + 4.0, 1.25, color);
        DrawUtil.line(x + 0.4, y - 4.0, x + 0.4, y + 4.0, 1.35, color);
        if (vol <= 0.01f) {
            DrawUtil.line(x + 2.2, y - 2.2, x + 5.6, y + 2.2, 1.2, color);
            DrawUtil.line(x + 5.6, y - 2.2, x + 2.2, y + 2.2, 1.2, color);
        } else {
            DrawUtil.line(x + 2.6, y - 1.8, x + 2.6, y + 1.8, 1.15, color);
            if (vol > 0.45f) {
                DrawUtil.line(x + 4.8, y - 3.2, x + 4.8, y + 3.2, 1.15, color);
            }
        }
    }

    public static void playMode(double x, double y, cn.sux1ng.client.music.NetEaseModels.PlayMode mode, int color) {
        if (mode == cn.sux1ng.client.music.NetEaseModels.PlayMode.SHUFFLE) {
            DrawUtil.line(x - 4.5, y - 2.5, x - 1.2, y - 2.5, 1.15, color);
            DrawUtil.line(x - 1.2, y - 2.5, x + 1.6, y + 2.5, 1.15, color);
            DrawUtil.line(x + 1.6, y + 2.5, x + 4.5, y + 2.5, 1.15, color);
            DrawUtil.line(x - 4.5, y + 2.5, x - 1.2, y + 2.5, 1.15, color);
            DrawUtil.line(x - 1.2, y + 2.5, x + 1.6, y - 2.5, 1.15, color);
            DrawUtil.line(x + 1.6, y - 2.5, x + 4.5, y - 2.5, 1.15, color);
            DrawUtil.line(x + 3.0, y - 4.0, x + 4.7, y - 2.5, 1.1, color);
            DrawUtil.line(x + 3.0, y + 4.0, x + 4.7, y + 2.5, 1.1, color);
        } else if (mode == cn.sux1ng.client.music.NetEaseModels.PlayMode.REPEAT_ONE) {
            DrawUtil.drawRoundedOutline(x - 4.8, y - 3.2, 9.6, 6.4, 2.8, 1.1, color);
            DrawUtil.line(x, y - 1.6, x, y + 1.8, 1.35, color);
            DrawUtil.line(x - 1.0, y - 0.8, x, y - 1.6, 1.1, color);
        } else {
            // Order / loop list arrows
            DrawUtil.line(x - 4.5, y - 2.5, x + 4.2, y - 2.5, 1.15, color);
            DrawUtil.line(x + 2.5, y - 4.1, x + 4.5, y - 2.5, 1.15, color);
            DrawUtil.line(x + 2.5, y - 0.9, x + 4.5, y - 2.5, 1.15, color);
            DrawUtil.line(x + 4.5, y + 2.5, x - 4.2, y + 2.5, 1.15, color);
            DrawUtil.line(x - 2.5, y + 0.9, x - 4.5, y + 2.5, 1.15, color);
            DrawUtil.line(x - 2.5, y + 4.1, x - 4.5, y + 2.5, 1.15, color);
        }
    }

    public static void refresh(double x, double y, int color) {
        DrawUtil.drawRoundedOutline(x - 4.0, y - 4.0, 8.0, 8.0, 4.0, 1.15, color);
        DrawUtil.line(x + 2.2, y - 4.4, x + 4.6, y - 2.4, 1.2, color);
        DrawUtil.line(x + 4.6, y - 2.4, x + 2.0, y - 1.6, 1.2, color);
    }

    public static boolean hit(int mx, int my, int cx, int cy, int radius) {
        int dx = mx - cx, dy = my - cy;
        return dx * dx + dy * dy <= radius * radius;
    }
}
