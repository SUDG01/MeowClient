package org.lwjgl.opengl;

public final class DisplayMode {
    private final int width;
    private final int height;
    private final int bpp;
    private final int freq;
    private final boolean fullscreenCapable;

    public DisplayMode(int width, int height) {
        this(width, height, 32, 60, false);
    }

    public DisplayMode(int width, int height, int bpp, int freq) {
        this(width, height, bpp, freq, true);
    }

    public DisplayMode(int width, int height, int bpp, int freq, boolean fullscreenCapable) {
        this.width = width;
        this.height = height;
        this.bpp = bpp;
        this.freq = freq;
        this.fullscreenCapable = fullscreenCapable;
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getBitsPerPixel() { return bpp; }
    public int getFrequency() { return freq; }
    public boolean isFullscreenCapable() { return fullscreenCapable; }

    @Override
    public String toString() {
        return width + " x " + height + " x " + bpp + " @" + freq + "Hz";
    }
}
