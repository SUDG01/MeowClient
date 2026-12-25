package cn.sux1ng.client.render.ui;

/** Immutable axis-aligned rectangle in logical UI coordinates. */
public final class UiRect {
    public final float x;
    public final float y;
    public final float w;
    public final float h;

    public UiRect(float x, float y, float w, float h) {
        this.x = x;
        this.y = y;
        this.w = Math.max(0f, w);
        this.h = Math.max(0f, h);
    }

    public float right() {
        return x + w;
    }

    public float bottom() {
        return y + h;
    }

    public boolean isEmpty() {
        return w <= 0f || h <= 0f;
    }

    public boolean contains(float px, float py) {
        return px >= x && py >= y && px < x + w && py < y + h;
    }

    public UiRect intersect(UiRect other) {
        if (other == null) return this;
        float left = Math.max(this.x, other.x);
        float top = Math.max(this.y, other.y);
        float right = Math.min(this.x + this.w, other.x + other.w);
        float bottom = Math.min(this.y + this.h, other.y + other.h);
        return new UiRect(left, top, Math.max(0f, right - left), Math.max(0f, bottom - top));
    }
}
