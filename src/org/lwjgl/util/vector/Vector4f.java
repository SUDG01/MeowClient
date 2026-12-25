package org.lwjgl.util.vector;

public class Vector4f {
    public float x, y, z, w;

    public Vector4f() {}
    public Vector4f(float x, float y, float z, float w) { this.x = x; this.y = y; this.z = z; this.w = w; }
    public Vector4f(Vector4f src) { this.x = src.x; this.y = src.y; this.z = src.z; this.w = src.w; }

    public float getX() { return this.x; }
    public float getY() { return this.y; }
    public float getZ() { return this.z; }
    public float getW() { return this.w; }
    public void setX(float x) { this.x = x; }
    public void setY(float y) { this.y = y; }
    public void setZ(float z) { this.z = z; }
    public void setW(float w) { this.w = w; }

    public void set(float x, float y, float z, float w) { this.x = x; this.y = y; this.z = z; this.w = w; }

    @Override
    public String toString() {
        return "Vector4f[" + x + ", " + y + ", " + z + ", " + w + "]";
    }
}
