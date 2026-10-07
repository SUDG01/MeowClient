package cn.sux1ng.client.ui.notification;

import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import cn.sux1ng.client.ui.UiFont;
import net.minecraft.client.gui.ScaledResolution;

public class Notification {
    private final String description;
    private final String title;
    private final NotificationType type;
    private final long duration;
    private final long start;

    private float y;
    private float width;
    private final float height = 36;
    private boolean isExiting = false;
    private final Minecraft mc = Minecraft.getMinecraft();

    private float animX;
    private long lastFrame;

    public Notification(String title, String description, NotificationType type, long duration) {
        this.title = title;
        this.description = description;
        this.type = type;
        this.duration = duration;
        this.start = System.currentTimeMillis();

        UiFont fr = UiFont.get();
        this.width = Math.max(138, Math.max(fr.getStringWidth(title),
                fr.getStringWidth(description)) + 49);
        ScaledResolution sr = new ScaledResolution(mc);
        this.animX = sr.getScaledWidth();
    }

    public void render(float targetY) {
        long timeElapsed = System.currentTimeMillis() - start;
        ScaledResolution sr = new ScaledResolution(mc);
        UiFont fr = UiFont.get();

        width=Math.min(sr.getScaledWidth()-16,Math.max(138,Math.max(fr.getStringWidth(title),fr.getStringWidth(description))+49));
        double entering=Math.max(0,Math.min(1,timeElapsed/220.0));
        double exiting=Math.max(0,Math.min(1,(timeElapsed-duration)/180.0));
        isExiting=timeElapsed>duration;
        double visible=isExiting?1-exiting*exiting*(3-2*exiting):1-Math.pow(1-entering,3);
        animX=(float)(sr.getScaledWidth()+8-(width+16)*visible);
        long now=System.nanoTime();
        double dt=lastFrame==0?1:Math.min(.1,(now-lastFrame)/1e9);
        this.y=lastFrame==0?targetY:(float)(this.y+(targetY-this.y)*(1-Math.exp(-dt*14)));
        lastFrame=now;

        float x = animX;

        MeowTheme.Palette theme = MeowTheme.current();
        int typeColor = type == NotificationType.ERROR ? 0xFFE592AD
                : type == NotificationType.WARNING ? theme.secondary : theme.accent;
        DrawUtil.drawRoundedRect(x + 2, y + 3, width, height, 8, 0x55000000);
        DrawUtil.drawRoundedRect(x, y, width, height, 8, theme.surface);
        DrawUtil.drawRoundedOutline(x, y, width, height, 8, 1, theme.outline);
        DrawUtil.drawCircle(x + 17, y + 17, 8, typeColor);
        DrawUtil.drawCircle(x + 17, y + 17, 3, theme.surface);
        fr.drawStringWithShadow(fr.trimStringToWidth(title,(int)width-42), x + 32, y + 6, theme.text);
        fr.drawString(fr.trimStringToWidth(description,(int)width-42), (int) (x + 32), (int)(y + 20), theme.muted);

        float progress = 1.0f - (float) timeElapsed / duration;
        progress = Math.max(0, Math.min(1, progress));
        float barWidth = (width - 14) * progress;
        DrawUtil.drawRoundedRect(x + 7, y + height - 4, barWidth, 2, 1, typeColor);
    }

    public boolean shouldDelete() {
        return System.currentTimeMillis()-start > duration+180;
    }
}
