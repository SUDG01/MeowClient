package cn.sux1ng.client.render.mmd;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java binary parser for MikuMikuDance Vocaloid Motion Data ({@code .vmd} version 0002).
 * Supports single-frame poses (e.g. {@code Pose01.vmd}) and full multi-frame 30 FPS skeletal dance
 * motions with Bezier curve interpolation and spherical linear quaternion interpolation (SLERP).
 */
public final class VmdMotion {
    private static final Charset SHIFT_JIS = resolveShiftJis();

    public static final class BoneFrame {
        public final int frame;
        public final float tx, ty, tz;
        public final float qx, qy, qz, qw;
        public final float x1, y1, x2, y2; // Rotation Bezier control points [0..1]

        BoneFrame(int frame, float tx, float ty, float tz, float qx, float qy, float qz, float qw,
                  float x1, float y1, float x2, float y2) {
            this.frame = frame;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            this.qx = qx;
            this.qy = qy;
            this.qz = qz;
            this.qw = qw;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
        }
    }

    public final String name;
    public final int maxFrame;
    public final float durationSec;
    public final Map<String, List<BoneFrame>> boneTracks;

    private VmdMotion(String name, int maxFrame, Map<String, List<BoneFrame>> boneTracks) {
        this.name = name;
        this.maxFrame = maxFrame;
        this.durationSec = maxFrame / 30.0f;
        this.boneTracks = Collections.unmodifiableMap(boneTracks);
    }

    public boolean isStaticPose() {
        return maxFrame <= 1;
    }

    /**
     * Evaluates a bone's local translation {@code out7[0..2]} and unit quaternion {@code out7[3..6]}
     * at {@code timeSec}. Returns {@code true} if the motion contains a track for {@code boneName}.
     */
    public boolean sampleBone(String boneName, float timeSec, float[] out7) {
        List<BoneFrame> list = boneTracks.get(boneName);
        if (list == null || list.isEmpty()) return false;
        int n = list.size();
        if (n == 1 || maxFrame <= 0) {
            BoneFrame f = list.get(0);
            out7[0] = f.tx; out7[1] = f.ty; out7[2] = f.tz;
            out7[3] = f.qx; out7[4] = f.qy; out7[5] = f.qz; out7[6] = f.qw;
            return true;
        }
        float frame = (timeSec * 30.0f) % (maxFrame + 1.0f);
        if (frame < 0f) frame += maxFrame + 1.0f;

        if (frame <= list.get(0).frame) {
            BoneFrame f = list.get(0);
            out7[0] = f.tx; out7[1] = f.ty; out7[2] = f.tz;
            out7[3] = f.qx; out7[4] = f.qy; out7[5] = f.qz; out7[6] = f.qw;
            return true;
        }
        BoneFrame last = list.get(n - 1);
        if (frame >= last.frame) {
            out7[0] = last.tx; out7[1] = last.ty; out7[2] = last.tz;
            out7[3] = last.qx; out7[4] = last.qy; out7[5] = last.qz; out7[6] = last.qw;
            return true;
        }

        // Binary search
        int lo = 0, hi = n - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (list.get(mid).frame <= frame) lo = mid;
            else hi = mid;
        }
        BoneFrame a = list.get(lo);
        BoneFrame b = list.get(hi);
        float t = (frame - a.frame) / Math.max(1e-4f, (float) (b.frame - a.frame));
        float eased = evalBezier(t, b.x1, b.y1, b.x2, b.y2);

        out7[0] = a.tx + (b.tx - a.tx) * eased;
        out7[1] = a.ty + (b.ty - a.ty) * eased;
        out7[2] = a.tz + (b.tz - a.tz) * eased;
        slerp(a.qx, a.qy, a.qz, a.qw, b.qx, b.qy, b.qz, b.qw, eased, out7, 3);
        return true;
    }

    public static VmdMotion parse(String name, byte[] data) {
        if (data == null || data.length < 54) return null;
        String header = new String(data, 0, 25, java.nio.charset.StandardCharsets.US_ASCII);
        if (!header.startsWith("Vocaloid Motion Data")) return null;

        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        buf.position(50);
        int count = buf.getInt();
        if (count < 0 || count > 2_000_000) return null;

        Map<String, List<BoneFrame>> tracks = new HashMap<>();
        int maxFrame = 0;
        byte[] nameBytes = new byte[15];
        byte[] interp = new byte[64];

        for (int i = 0; i < count && buf.remaining() >= 111; i++) {
            buf.get(nameBytes);
            int z = 0;
            while (z < 15 && nameBytes[z] != 0) z++;
            String bname = new String(nameBytes, 0, z, SHIFT_JIS);
            int frame = buf.getInt();
            float tx = buf.getFloat();
            float ty = buf.getFloat();
            float tz = buf.getFloat();
            float qx = buf.getFloat();
            float qy = buf.getFloat();
            float qz = buf.getFloat();
            float qw = buf.getFloat();
            float qlen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
            if (qlen > 1e-6f) {
                qx /= qlen; qy /= qlen; qz /= qlen; qw /= qlen;
            } else {
                qx = qy = qz = 0f; qw = 1f;
            }
            buf.get(interp);
            // Rotation Bezier control points live at indices 3, 7, 11, 15 in the 64-byte matrix
            float x1 = (interp[3] & 0xFF) / 127.0f;
            float y1 = (interp[7] & 0xFF) / 127.0f;
            float x2 = (interp[11] & 0xFF) / 127.0f;
            float y2 = (interp[15] & 0xFF) / 127.0f;

            if (frame > maxFrame) maxFrame = frame;
            tracks.computeIfAbsent(bname, k -> new ArrayList<>())
                    .add(new BoneFrame(frame, tx, ty, tz, qx, qy, qz, qw, x1, y1, x2, y2));
        }

        for (List<BoneFrame> list : tracks.values()) {
            list.sort((a, b) -> Integer.compare(a.frame, b.frame));
        }
        return new VmdMotion(name, maxFrame, tracks);
    }

    private static float evalBezier(float x, float x1, float y1, float x2, float y2) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        if (Math.abs(x1 - y1) < 0.01f && Math.abs(x2 - y2) < 0.01f) return x;
        float t = x;
        for (int i = 0; i < 6; i++) {
            float u = 1f - t;
            float bx = 3f * u * u * t * x1 + 3f * u * t * t * x2 + t * t * t;
            float dx = 3f * u * u * x1 + 6f * u * t * (x2 - x1) + 3f * t * t * (1f - x2);
            if (Math.abs(dx) < 1e-5f) break;
            t = Math.max(0f, Math.min(1f, t - (bx - x) / dx));
        }
        float u = 1f - t;
        return 3f * u * u * t * y1 + 3f * u * t * t * y2 + t * t * t;
    }

    public static void slerp(float ax, float ay, float az, float aw,
                             float bx, float by, float bz, float bw,
                             float t, float[] out, int off) {
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0f) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
            dot = -dot;
        }
        float rx, ry, rz, rw;
        if (dot > 0.9995f) {
            rx = ax + (bx - ax) * t;
            ry = ay + (by - ay) * t;
            rz = az + (bz - az) * t;
            rw = aw + (bw - aw) * t;
        } else {
            float theta0 = (float) Math.acos(Math.min(1f, dot));
            float theta = theta0 * t;
            float sin0 = (float) Math.sin(theta0);
            float s0 = (float) Math.cos(theta) - dot * (float) Math.sin(theta) / sin0;
            float s1 = (float) Math.sin(theta) / sin0;
            rx = s0 * ax + s1 * bx;
            ry = s0 * ay + s1 * by;
            rz = s0 * az + s1 * bz;
            rw = s0 * aw + s1 * bw;
        }
        float inv = 1f / (float) Math.max(1e-6, Math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw));
        out[off] = rx * inv;
        out[off + 1] = ry * inv;
        out[off + 2] = rz * inv;
        out[off + 3] = rw * inv;
    }

    private static Charset resolveShiftJis() {
        try {
            return Charset.forName("MS932");
        } catch (Throwable ignored) {
            try {
                return Charset.forName("Shift_JIS");
            } catch (Throwable ignored2) {
                return java.nio.charset.StandardCharsets.UTF_8;
            }
        }
    }
}
