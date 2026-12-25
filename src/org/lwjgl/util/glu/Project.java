package org.lwjgl.util.glu;

import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkRenderState;
import org.lwjgl.util.vector.Matrix4f;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class Project {
    private Project() {}

    public static void gluPerspective(float fovy, float aspect, float zNear, float zFar) {
        VkEngine.get().state.perspective(fovy, aspect, zNear, zFar);
    }

    public static void gluLookAt(
            float eyeX, float eyeY, float eyeZ,
            float centerX, float centerY, float centerZ,
            float upX, float upY, float upZ) {
        float fx = centerX - eyeX, fy = centerY - eyeY, fz = centerZ - eyeZ;
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fl > 1e-6f) { fx /= fl; fy /= fl; fz /= fl; }
        float sx = fy * upZ - fz * upY;
        float sy = fz * upX - fx * upZ;
        float sz = fx * upY - fy * upX;
        float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl > 1e-6f) { sx /= sl; sy /= sl; sz /= sl; }
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;
        float[] m = new float[]{
                sx, ux, -fx, 0f,
                sy, uy, -fy, 0f,
                sz, uz, -fz, 0f,
                0f, 0f,  0f, 1f
        };
        VkRenderState st = VkEngine.get().state;
        st.multMatrixArray(m);
        st.translate(-eyeX, -eyeY, -eyeZ);
    }

    public static boolean gluProject(
            float objx, float objy, float objz,
            FloatBuffer modelMatrix, FloatBuffer projMatrix, IntBuffer viewport,
            FloatBuffer winPos) {
        float[] mv = read16(modelMatrix);
        float[] pr = read16(projMatrix);
        float ex = mv[0]*objx + mv[4]*objy + mv[8]*objz + mv[12];
        float ey = mv[1]*objx + mv[5]*objy + mv[9]*objz + mv[13];
        float ez = mv[2]*objx + mv[6]*objy + mv[10]*objz + mv[14];
        float ew = mv[3]*objx + mv[7]*objy + mv[11]*objz + mv[15];

        float cx = pr[0]*ex + pr[4]*ey + pr[8]*ez + pr[12]*ew;
        float cy = pr[1]*ex + pr[5]*ey + pr[9]*ez + pr[13]*ew;
        float cz = pr[2]*ex + pr[6]*ey + pr[10]*ez + pr[14]*ew;
        float cw = pr[3]*ex + pr[7]*ey + pr[11]*ez + pr[15]*ew;
        if (Math.abs(cw) < 1e-8f) return false;
        cx /= cw; cy /= cw; cz /= cw;

        int vp = viewport.position();
        int wp = winPos.position();
        winPos.put(wp, viewport.get(vp) + (1f + cx) * viewport.get(vp + 2) * 0.5f);
        winPos.put(wp + 1, viewport.get(vp + 1) + (1f + cy) * viewport.get(vp + 3) * 0.5f);
        winPos.put(wp + 2, (1f + cz) * 0.5f);
        return true;
    }

    public static boolean gluUnProject(
            float winx, float winy, float winz,
            FloatBuffer modelMatrix, FloatBuffer projMatrix, IntBuffer viewport,
            FloatBuffer objPos) {
        float[] mv = read16(modelMatrix);
        float[] pr = read16(projMatrix);
        float[] mvp = new float[16];
        VkRenderState.mul4x4(pr, 0, mv, 0, mvp, 0);
        float[] inv = new float[16];
        if (!Matrix4f.invert4x4(mvp, inv)) return false;

        int vp = viewport.position();
        float nx = (winx - viewport.get(vp)) / viewport.get(vp + 2) * 2f - 1f;
        float ny = (winy - viewport.get(vp + 1)) / viewport.get(vp + 3) * 2f - 1f;
        float nz = 2f * winz - 1f;

        float ox = inv[0]*nx + inv[4]*ny + inv[8]*nz + inv[12];
        float oy = inv[1]*nx + inv[5]*ny + inv[9]*nz + inv[13];
        float oz = inv[2]*nx + inv[6]*ny + inv[10]*nz + inv[14];
        float ow = inv[3]*nx + inv[7]*ny + inv[11]*nz + inv[15];
        if (Math.abs(ow) < 1e-8f) return false;

        int op = objPos.position();
        objPos.put(op, ox / ow);
        objPos.put(op + 1, oy / ow);
        objPos.put(op + 2, oz / ow);
        return true;
    }

    private static float[] read16(FloatBuffer b) {
        float[] a = new float[16];
        int p = b.position();
        for (int i = 0; i < 16; i++) a[i] = b.get(p + i);
        return a;
    }
}
