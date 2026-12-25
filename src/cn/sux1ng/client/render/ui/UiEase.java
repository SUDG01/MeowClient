package cn.sux1ng.client.render.ui;

/**
 * Cubic-bezier easing curves (including Material 3 emphasized curves) with exact numerical solving.
 * Zero Minecraft/GL/Vulkan dependencies so OpenGL and Vulkan UIs share identical motion.
 */
public final class UiEase {
    public static final UiEase LINEAR = new UiEase(0.0, 0.0, 1.0, 1.0);
    public static final UiEase STANDARD = new UiEase(0.2, 0.0, 0.0, 1.0);
    public static final UiEase DECELERATE = new UiEase(0.0, 0.0, 0.0, 1.0);
    public static final UiEase EMPHASIZED = new UiEase(0.05, 0.7, 0.1, 1.0);
    public static final UiEase EMPHASIZED_DECELERATE = new UiEase(0.05, 0.7, 0.1, 1.0);
    public static final UiEase EMPHASIZED_ACCELERATE = new UiEase(0.3, 0.0, 0.8, 0.15);
    public static final UiEase SOFT_SPRING = new UiEase(0.18, 0.89, 0.32, 1.08);

    private final double x1;
    private final double y1;
    private final double x2;
    private final double y2;

    public UiEase(double x1, double y1, double x2, double y2) {
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
    }

    public float eval(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return (float) sampleY(solveX(t));
    }

    private double solveX(double x) {
        double guess = x;
        for (int i = 0; i < 8; i++) {
            double err = sampleX(guess) - x;
            if (Math.abs(err) < 1e-6) return guess;
            double deriv = sampleDX(guess);
            if (Math.abs(deriv) < 1e-6) break;
            guess -= err / deriv;
        }
        double lo = 0.0, hi = 1.0;
        guess = x;
        for (int i = 0; i < 32; i++) {
            double err = sampleX(guess) - x;
            if (Math.abs(err) < 1e-6) return guess;
            if (err < 0.0) lo = guess;
            else hi = guess;
            guess = 0.5 * (lo + hi);
        }
        return guess;
    }

    private double sampleX(double t) {
        double inv = 1.0 - t;
        return 3.0 * inv * inv * t * x1 + 3.0 * inv * t * t * x2 + t * t * t;
    }

    private double sampleY(double t) {
        double inv = 1.0 - t;
        return 3.0 * inv * inv * t * y1 + 3.0 * inv * t * t * y2 + t * t * t;
    }

    private double sampleDX(double t) {
        double inv = 1.0 - t;
        return 3.0 * inv * inv * x1 + 6.0 * inv * t * (x2 - x1) + 3.0 * t * t * (1.0 - x2);
    }
}
