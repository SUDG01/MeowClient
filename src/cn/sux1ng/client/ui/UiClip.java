package cn.sux1ng.client.ui;

import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiDrawList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.IntBuffer;

/**
 * Intersects nested GUI clips and restores the caller's exact scissor rectangle.
 * Uses CPU-side clip tracking when inside a {@link UiContext} frame, falling back to direct
 * {@code GL_SCISSOR_TEST} when invoked standalone outside a frame.
 */
public final class UiClip implements AutoCloseable {
    private final UiDrawList recordedList;
    private final boolean enabled;
    private final IntBuffer previous;

    public UiClip(int x, int y, int width, int height) {
        this((float) x, (float) y, (float) width, (float) height);
    }

    public UiClip(float x, float y, float width, float height) {
        UiDrawList active = UiContext.activeList();
        if (active != null) {
            this.recordedList = active;
            this.enabled = false;
            this.previous = null;
            active.pushClip(x, y, width, height);
            return;
        }
        this.recordedList = null;
        this.enabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        this.previous = BufferUtils.createIntBuffer(16);
        GL11.glGetInteger(GL11.GL_SCISSOR_BOX, previous);
        ScaledResolution sr = new ScaledResolution(Minecraft.getMinecraft());
        int scale = sr.getScaleFactor();
        int left = Math.round(x * scale);
        int bottom = Math.round((sr.getScaledHeight() - y - height) * scale);
        int right = left + Math.max(0, Math.round(width * scale));
        int top = bottom + Math.max(0, Math.round(height * scale));
        if (enabled) {
            left = Math.max(left, previous.get(0));
            bottom = Math.max(bottom, previous.get(1));
            right = Math.min(right, previous.get(0) + previous.get(2));
            top = Math.min(top, previous.get(1) + previous.get(3));
        }
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(left, bottom, Math.max(0, right - left), Math.max(0, top - bottom));
    }

    @Override
    public void close() {
        if (recordedList != null) {
            recordedList.popClip();
            return;
        }
        GL11.glScissor(previous.get(0), previous.get(1), previous.get(2), previous.get(3));
        if (!enabled) GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }
}
