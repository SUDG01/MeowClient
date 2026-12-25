package cn.sux1ng.client.render.ui;

/** Frame-rate independent float interpolator driven by explicit deltaMs. */
public final class UiAnim {
    private float start;
    private float target;
    private float durationMs;
    private float elapsedMs;
    private UiEase ease = UiEase.EMPHASIZED_DECELERATE;

    public UiAnim(float initial) {
        this.start = initial;
        this.target = initial;
    }

    public UiAnim to(float nextTarget, float durationMs, UiEase easing) {
        if (Math.abs(nextTarget - this.target) < 1e-5f) {
            return this;
        }
        this.start = value();
        this.target = nextTarget;
        this.durationMs = Math.max(0f, durationMs);
        this.elapsedMs = 0f;
        this.ease = easing == null ? UiEase.LINEAR : easing;
        return this;
    }

    public void set(float immediate) {
        this.start = immediate;
        this.target = immediate;
        this.durationMs = 0f;
        this.elapsedMs = 0f;
    }

    public void update(float deltaMs) {
        if (deltaMs <= 0f || isDone()) return;
        this.elapsedMs = Math.min(this.durationMs, this.elapsedMs + deltaMs);
    }

    public boolean isDone() {
        return durationMs <= 0f || elapsedMs >= durationMs;
    }

    public float target() {
        return target;
    }

    public float progress() {
        return durationMs <= 0f ? 1f : Math.min(1f, elapsedMs / durationMs);
    }

    public float value() {
        if (durationMs <= 0f || elapsedMs >= durationMs) {
            return target;
        }
        return start + (target - start) * ease.eval(elapsedMs / durationMs);
    }

    /** Clamps elapsed nanoseconds to a safe animation step in milliseconds. */
    public static float deltaMs(long previousNanos, long nowNanos) {
        if (previousNanos == 0L || nowNanos <= previousNanos) return 16f;
        return Math.min(80f, (nowNanos - previousNanos) / 1_000_000f);
    }
}
