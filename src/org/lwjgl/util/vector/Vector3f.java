package org.lwjgl.util.vector;

public class Vector3f {
    public float x, y, z;

    public Vector3f() {}
    public Vector3f(float x, float y, float z) { this.x = x; this.y = y; this.z = z; }
    public Vector3f(Vector3f src) { this.x = src.x; this.y = src.y; this.z = src.z; }

    public float getX() { return this.x; }
    public float getY() { return this.y; }
    public float getZ() { return this.z; }
    public void setX(float x) { this.x = x; }
    public void setY(float y) { this.y = y; }
    public void setZ(float z) { this.z = z; }

    public void set(float x, float y, float z) { this.x = x; this.y = y; this.z = z; }

    public Vector3f scale(float s) {
        this.x *= s; this.y *= s; this.z *= s;
        return this;
    }

    public static Vector3f add(Vector3f left, Vector3f right, Vector3f dest) {
        if (dest == null) dest = new Vector3f();
        dest.set(left.x + right.x, left.y + right.y, left.z + right.z);
        return dest;
    }

    public static Vector3f sub(Vector3f left, Vector3f right, Vector3f dest) {
        if (dest == null) dest = new Vector3f();
        dest.set(left.x - right.x, left.y - right.y, left.z - right.z);
        return dest;
    }

    public static Vector3f cross(Vector3f left, Vector3f right, Vector3f dest) {
        if (dest == null) dest = new Vector3f();
        float nx = left.y * right.z - left.z * right.y;
        float ny = left.z * right.x - left.x * right.z;
        float nz = left.x * right.y - left.y * right.x;
        dest.set(nx, ny, nz);
        return dest;
    }

    public static float dot(Vector3f left, Vector3f right) {
        return left.x * right.x + left.y * right.y + left.z * right.z;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Vector3f)) return false;
        Vector3f v = (Vector3f) o;
        return Float.compare(x, v.x) == 0 && Float.compare(y, v.y) == 0 && Float.compare(z, v.z) == 0;
    }

    @Override
    public int hashCode() {
        int r = Float.floatToIntBits(x);
        r = 31 * r + Float.floatToIntBits(y);
        r = 31 * r + Float.floatToIntBits(z);
        return r;
    }

    @Override
    public String toString() {
        return "Vector3f[" + x + ", " + y + ", " + z + "]";
    }
}
