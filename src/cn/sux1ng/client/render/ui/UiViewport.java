package cn.sux1ng.client.render.ui;

/** Immutable viewport metrics shared across OpenGL and Vulkan UI backends. */
public final class UiViewport {
    public final float logicalWidth;
    public final float logicalHeight;
    public final int pixelWidth;
    public final int pixelHeight;
    public final float scaleFactor;

    public UiViewport(float logicalWidth, float logicalHeight, int pixelWidth, int pixelHeight, float scaleFactor) {
        this.logicalWidth = Math.max(1f, logicalWidth);
        this.logicalHeight = Math.max(1f, logicalHeight);
        this.pixelWidth = Math.max(1, pixelWidth);
        this.pixelHeight = Math.max(1, pixelHeight);
        this.scaleFactor = scaleFactor > 0f ? scaleFactor : 1f;
    }

    /** Size of one physical pixel in logical UI coordinates (used for SDF antialiasing). */
    public float pixelSize() {
        return 1f / scaleFactor;
    }
}
