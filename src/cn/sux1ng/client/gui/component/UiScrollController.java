package cn.sux1ng.client.gui.component;

import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;

/** Smoothly damped scroll offset controller with Material 3 pill scrollbar rendering. */
public final class UiScrollController {
    private final UiAnim offset = new UiAnim(0f);
    private float target;
    private float contentHeight;
    private float viewportHeight;

    public void setBounds(float viewportHeight, float contentHeight) {
        this.viewportHeight = Math.max(0f, viewportHeight);
        this.contentHeight = Math.max(0f, contentHeight);
        float max = maxScroll();
        if (target > max) target = max;
        if (target < 0f) target = 0f;
        if (offset.value() > max) offset.set(max);
    }

    public float maxScroll() {
        return Math.max(0f, contentHeight - viewportHeight);
    }

    public boolean isScrollable() {
        return maxScroll() > 0.5f;
    }

    public void wheel(int wheelDelta, float stepPx) {
        if (wheelDelta == 0) return;
        target = clamp(target - Integer.signum(wheelDelta) * stepPx, 0f, maxScroll());
        offset.to(target, 180f, UiEase.DECELERATE);
    }

    public void scrollTo(float nextTarget) {
        target = clamp(nextTarget, 0f, maxScroll());
        offset.to(target, 200f, UiEase.EMPHASIZED_DECELERATE);
    }

    public void reset() {
        target = 0f;
        offset.set(0f);
    }

    public void update(float deltaMs) {
        offset.to(target, 180f, UiEase.DECELERATE);
        offset.update(deltaMs);
    }

    public float value() {
        return offset.value();
    }

    public float target() {
        return target;
    }

    public void jumpTo(float nextTarget) {
        target = Math.max(0f, nextTarget);
        if (contentHeight > 0f) {
            target = clamp(target, 0f, maxScroll());
        }
        offset.set(target);
    }

    public int intValue() {
        return Math.round(offset.value());
    }

    public void drawScrollbar(float x, float y, float width, boolean hovered) {
        float max = maxScroll();
        if (max <= 0.5f || viewportHeight <= 0f) return;
        TonalScheme s = MeowTheme.scheme();
        float thumbH = Math.max(18f, viewportHeight * viewportHeight / contentHeight);
        float thumbY = y + (viewportHeight - thumbH) * (offset.value() / max);
        float r = width * 0.5f;
        DrawUtil.drawRoundedRect(x, y, width, viewportHeight, r, TonalScheme.withAlpha(s.outlineVariant, 70));
        DrawUtil.drawRoundedRect(x, thumbY, width, thumbH, r,
                TonalScheme.withAlpha(hovered ? s.primary : s.onSurfaceVariant, hovered ? 220 : 120));
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
