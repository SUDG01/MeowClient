package cn.sux1ng.client.gui;

/**
 * Framerate-independent exponential inertial scroll helper adapted from NeoRaven B2.6
 * for smooth scrolling across vanilla {@code GuiSlot} lists and {@code GuiContainerCreative}.
 */
public final class SmoothScroll {
    private static final double TIME_CONSTANT_NS = 45_000_000.0;
    private static final long IDLE_RESET_NS = 300_000_000L;

    private float position;
    private long lastFrameNs;

    public float position() {
        return position;
    }

    public float update(float target) {
        return updateAt(target, System.nanoTime());
    }

    /** Deterministic timestamp variant exposed for unit tests and frame-stepped rendering. */
    public float updateAt(float target, long nowNs) {
        long elapsed = nowNs - lastFrameNs;
        if (lastFrameNs == 0L || elapsed < 0L || elapsed >= IDLE_RESET_NS) {
            position = target;
        } else {
            float remaining = (float) Math.exp(-elapsed / TIME_CONSTANT_NS);
            position = target + (position - target) * remaining;
            if (Math.abs(position - target) < 0.01F) {
                position = target;
            }
        }
        lastFrameNs = nowNs;
        return position;
    }

    public void snap(float value) {
        snapAt(value, System.nanoTime());
    }

    public void snapAt(float value, long nowNs) {
        this.position = value;
        this.lastFrameNs = nowNs;
    }
}
