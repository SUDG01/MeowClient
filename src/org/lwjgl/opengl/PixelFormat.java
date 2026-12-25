package org.lwjgl.opengl;

public class PixelFormat {
    private int bpp = 24;
    private int alpha = 8;
    private int depth = 24;
    private int stencil = 0;
    private int samples = 0;

    public PixelFormat() {}
    public PixelFormat withDepthBits(int depth) { this.depth = depth; return this; }
    public PixelFormat withAlphaBits(int alpha) { this.alpha = alpha; return this; }
    public PixelFormat withStencilBits(int stencil) { this.stencil = stencil; return this; }
    public PixelFormat withSamples(int samples) { this.samples = samples; return this; }
    public int getBitsPerPixel() { return bpp; }
    public int getAlphaBits() { return alpha; }
    public int getDepthBits() { return depth; }
    public int getStencilBits() { return stencil; }
    public int getSamples() { return samples; }
}
