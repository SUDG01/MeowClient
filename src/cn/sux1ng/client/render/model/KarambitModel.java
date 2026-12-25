package cn.sux1ng.client.render.model;

import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java 3D CS2 Karambit (weapon_knife_karambit) mesh, AnimGraph2 dual-bone animation bank,
 * skin texture cache, and static DEVICE_LOCAL Vulkan renderer.
 *
 * <p>Geometry and animation clips are baked directly from CS2's Source 2 VPK assets
 * ({@code weapon_knife_karambit.vmdl_c} and {@code viewmodel/knife/knife_karambit/*.vnmclip_c})
 * into compact little-endian binaries under {@code /assets/meowclient/karambit/}.
 */
public final class KarambitModel {

    public static final String MESH_RESOURCE = "/assets/meowclient/karambit/karambit.mkm";
    public static final String ANIMS_RESOURCE = "/assets/meowclient/karambit/karambit_anims.mka";
    public static final String SKIN_BASE_PATH = "/assets/meowclient/karambit/skins/";

    public enum Skin {
        VANILLA("Vanilla", "vanilla.png"),
        LORE("Lore", "lore.png"),
        AUTOTRONIC("Autotronic", "autotronic.png"),
        BLACK_LAMINATE("BlackLaminate", "black_laminate.png"),
        DOPPLER_RUBY("DopplerRuby", "doppler_ruby.png"),
        DOPPLER_SAPPHIRE("DopplerSapphire", "doppler_sapphire.png"),
        EMERALD("Emerald", "emerald.png"),
        FADE("Fade", "fade.png"),
        TIGER_TOOTH("TigerTooth", "tiger_tooth.png");

        public final String modeName;
        public final String fileName;

        Skin(String modeName, String fileName) {
            this.modeName = modeName;
            this.fileName = fileName;
        }

        public static String[] modeNames() {
            Skin[] vals = values();
            String[] out = new String[vals.length];
            for (int i = 0; i < vals.length; i++) {
                out[i] = vals[i].modeName;
            }
            return out;
        }

        public static Skin fromModeName(String name) {
            if (name != null) {
                for (Skin s : values()) {
                    if (s.modeName.equalsIgnoreCase(name)) {
                        return s;
                    }
                }
            }
            return VANILLA;
        }
    }

    public static final class MeshData {
        public final int vertexCount;
        public final int indexCount;
        /** Interleaved 9 floats/vert: px, py, pz, nx, ny, nz, u, v, metalness (bone local space). */
        public final float[] vertices;
        /** Unsigned 16-bit triangle indices stored as non-negative ints. */
        public final int[] indices;

        MeshData(int vertexCount, int indexCount, float[] vertices, int[] indices) {
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
            this.vertices = vertices;
            this.indices = indices;
        }
    }

    public static final class Track {
        public final float[] times;
        public final float[] values;
        public final int comps;

        Track(float[] times, float[] values, int comps) {
            this.times = times;
            this.values = values;
            this.comps = comps;
        }

        public void sampleVec3(float t, float[] out, int off) {
            int n = times.length;
            if (n == 0) {
                out[off] = 0f; out[off + 1] = 0f; out[off + 2] = 0f;
                return;
            }
            if (n == 1 || t <= times[0]) {
                out[off] = values[0]; out[off + 1] = values[1]; out[off + 2] = values[2];
                return;
            }
            if (t >= times[n - 1]) {
                int b = (n - 1) * 3;
                out[off] = values[b]; out[off + 1] = values[b + 1]; out[off + 2] = values[b + 2];
                return;
            }
            int idx = findInterval(times, t);
            float dt = times[idx + 1] - times[idx];
            float f = dt > 1e-6f ? (t - times[idx]) / dt : 0f;
            int a = idx * 3, b = (idx + 1) * 3;
            out[off] = values[a] + (values[b] - values[a]) * f;
            out[off + 1] = values[a + 1] + (values[b + 1] - values[a + 1]) * f;
            out[off + 2] = values[a + 2] + (values[b + 2] - values[a + 2]) * f;
        }

        public void sampleQuat(float t, float[] out, int off) {
            int n = times.length;
            if (n == 0) {
                out[off] = 0f; out[off + 1] = 0f; out[off + 2] = 0f; out[off + 3] = 1f;
                return;
            }
            if (n == 1 || t <= times[0]) {
                out[off] = values[0]; out[off + 1] = values[1]; out[off + 2] = values[2]; out[off + 3] = values[3];
                return;
            }
            if (t >= times[n - 1]) {
                int b = (n - 1) * 4;
                out[off] = values[b]; out[off + 1] = values[b + 1]; out[off + 2] = values[b + 2]; out[off + 3] = values[b + 3];
                return;
            }
            int idx = findInterval(times, t);
            float dt = times[idx + 1] - times[idx];
            float f = dt > 1e-6f ? (t - times[idx]) / dt : 0f;
            int a = idx * 4, b = (idx + 1) * 4;
            slerp(values[a], values[a + 1], values[a + 2], values[a + 3],
                    values[b], values[b + 1], values[b + 2], values[b + 3],
                    f, out, off);
        }

        private static int findInterval(float[] ts, float t) {
            int lo = 0, hi = ts.length - 2;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (t < ts[mid]) {
                    hi = mid - 1;
                } else if (t > ts[mid + 1]) {
                    lo = mid + 1;
                } else {
                    return mid;
                }
            }
            return Math.max(0, Math.min(ts.length - 2, lo));
        }
    }

    public static final class AnimClip {
        public final String name;
        public final float duration;
        public final Track wpnPos;
        public final Track wpnRot;
        public final Track offPos;
        public final Track offRot;
        public final Track armRPos;
        public final Track armRRot;
        public final Track armLPos;
        public final Track armLRot;

        AnimClip(String name, float duration,
                 Track wpnPos, Track wpnRot, Track offPos, Track offRot,
                 Track armRPos, Track armRRot, Track armLPos, Track armLRot) {
            this.name = name;
            this.duration = duration;
            this.wpnPos = wpnPos;
            this.wpnRot = wpnRot;
            this.offPos = offPos;
            this.offRot = offRot;
            this.armRPos = armRPos;
            this.armRRot = armRRot;
            this.armLPos = armLPos;
            this.armLRot = armLRot;
        }

        public boolean hasArms() {
            return armRPos != null && armRRot != null && armLPos != null && armLRot != null;
        }
    }

    /** Full CS2 viewmodel pose in Source 2 camera space (wpn + weapon_offset + right/left arm). */
    public static final class Pose {
        public final float[] wpnPos = new float[3];
        public final float[] wpnRot = new float[]{0f, 0f, 0f, 1f};
        public final float[] offPos = new float[3];
        public final float[] offRot = new float[]{0f, 0f, 0f, 1f};
        public final float[] armRPos = new float[3];
        public final float[] armRRot = new float[]{0f, 0f, 0f, 1f};
        public final float[] armLPos = new float[3];
        public final float[] armLRot = new float[]{0f, 0f, 0f, 1f};
        public boolean hasArms;
    }

    private static final KarambitModel INSTANCE = new KarambitModel();

    public static KarambitModel get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;
    private MeshData mesh;
    private Map<String, AnimClip> clips = Collections.emptyMap();

    // GPU-side cached resources (render thread only)
    private VkEngine.StaticMeshHandle gpuMesh;
    private final Map<Skin, ResourceLocation> skinTextures = new HashMap<>();
    private TextureManager boundTexManager;
    private ModelPlayer classicArmModel;
    private ModelPlayer slimArmModel;

    // Reusable scratch buffers for zero per-frame allocation on render thread
    private final Pose scratchPoseA = new Pose();
    private final Pose scratchPoseB = new Pose();
    private final Pose scratchPoseOut = new Pose();
    private final float[] scratchMat = new float[16];
    private final float[] scratchArmMat = new float[16];
    private final FloatBuffer matBuf = BufferUtils.createFloatBuffer(16);

    private KarambitModel() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream mis = KarambitModel.class.getResourceAsStream(MESH_RESOURCE)) {
                if (mis == null) {
                    loadFailed = true;
                    return false;
                }
                this.mesh = loadMesh(mis);
            }
            try (InputStream ais = KarambitModel.class.getResourceAsStream(ANIMS_RESOURCE)) {
                if (ais == null) {
                    loadFailed = true;
                    return false;
                }
                this.clips = loadAnimations(ais);
            }
            assetsLoaded = (mesh != null && !clips.isEmpty());
            return assetsLoaded;
        } catch (Throwable t) {
            System.err.println("[MeowClient][Karambit] Failed to load Karambit assets: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public MeshData getMesh() {
        ensureAssetsLoaded();
        return mesh;
    }

    public Map<String, AnimClip> getClips() {
        ensureAssetsLoaded();
        return clips;
    }

    public AnimClip getClip(String name) {
        ensureAssetsLoaded();
        AnimClip c = clips.get(name);
        return c != null ? c : clips.get("idle1");
    }

    public static MeshData loadMesh(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 12) throw new IOException("Truncated MKM file");
        byte m0 = bb.get(), m1 = bb.get(), m2 = bb.get(), m3 = bb.get();
        if (m0 != 'M' || m1 != 'K' || m2 != 'M' || m3 != '1') {
            throw new IOException("Invalid MKM magic");
        }
        int vCount = bb.getInt();
        int iCount = bb.getInt();
        if (vCount <= 0 || iCount <= 0 || (iCount % 3) != 0) {
            throw new IOException("Invalid MKM counts: v=" + vCount + " i=" + iCount);
        }
        float[] verts = new float[vCount * 9];
        for (int i = 0; i < verts.length; i++) {
            verts[i] = bb.getFloat();
        }
        int[] indices = new int[iCount];
        for (int i = 0; i < iCount; i++) {
            indices[i] = bb.getShort() & 0xFFFF;
        }
        return new MeshData(vCount, iCount, verts, indices);
    }

    public static Map<String, AnimClip> loadAnimations(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 8) throw new IOException("Truncated MKA file");
        byte m0 = bb.get(), m1 = bb.get(), m2 = bb.get(), m3 = bb.get();
        boolean isV2 = (m0 == 'M' && m1 == 'K' && m2 == 'A' && m3 == '2');
        boolean isV1 = (m0 == 'M' && m1 == 'K' && m2 == 'A' && m3 == '1');
        if (!isV1 && !isV2) {
            throw new IOException("Invalid MKA magic");
        }
        int clipCount = bb.getInt();
        Map<String, AnimClip> map = new HashMap<>(clipCount * 2);
        for (int i = 0; i < clipCount; i++) {
            int nameLen = bb.getShort() & 0xFFFF;
            byte[] nb = new byte[nameLen];
            bb.get(nb);
            String name = new String(nb, StandardCharsets.UTF_8);
            float duration = bb.getFloat();
            Track wpnPos = readTrack(bb, 3);
            Track wpnRot = readTrack(bb, 4);
            Track offPos = readTrack(bb, 3);
            Track offRot = readTrack(bb, 4);
            Track armRPos = isV2 ? readTrack(bb, 3) : null;
            Track armRRot = isV2 ? readTrack(bb, 4) : null;
            Track armLPos = isV2 ? readTrack(bb, 3) : null;
            Track armLRot = isV2 ? readTrack(bb, 4) : null;
            map.put(name, new AnimClip(name, duration, wpnPos, wpnRot, offPos, offRot, armRPos, armRRot, armLPos, armLRot));
        }
        return Collections.unmodifiableMap(map);
    }

    private static Track readTrack(ByteBuffer bb, int comps) {
        int n = bb.getInt();
        float[] times = new float[n];
        for (int i = 0; i < n; i++) times[i] = bb.getFloat();
        float[] vals = new float[n * comps];
        for (int i = 0; i < vals.length; i++) vals[i] = bb.getFloat();
        return new Track(times, vals, comps);
    }

    public static void sampleClip(AnimClip clip, float timeSec, Pose out) {
        if (clip == null) {
            out.wpnPos[0] = 0.4889f; out.wpnPos[1] = -0.1059f; out.wpnPos[2] = -0.124f;
            out.wpnRot[0] = 0.6921f; out.wpnRot[1] = -0.35f; out.wpnRot[2] = 0.0031f; out.wpnRot[3] = 0.6313f;
            out.offPos[0] = 0f; out.offPos[1] = 0f; out.offPos[2] = 0f;
            out.offRot[0] = 0f; out.offRot[1] = 0f; out.offRot[2] = 0f; out.offRot[3] = 1f;
            out.hasArms = false;
            return;
        }
        float t = Math.max(0f, Math.min(clip.duration, timeSec));
        clip.wpnPos.sampleVec3(t, out.wpnPos, 0);
        clip.wpnRot.sampleQuat(t, out.wpnRot, 0);
        clip.offPos.sampleVec3(t, out.offPos, 0);
        clip.offRot.sampleQuat(t, out.offRot, 0);
        if (clip.hasArms()) {
            clip.armRPos.sampleVec3(t, out.armRPos, 0);
            clip.armRRot.sampleQuat(t, out.armRRot, 0);
            clip.armLPos.sampleVec3(t, out.armLPos, 0);
            clip.armLRot.sampleQuat(t, out.armLRot, 0);
            out.hasArms = true;
        } else {
            out.hasArms = false;
        }
    }

    public static void blendPoses(Pose a, Pose b, float alpha, Pose out) {
        float f = Math.max(0f, Math.min(1f, alpha));
        float inv = 1f - f;
        out.wpnPos[0] = a.wpnPos[0] * inv + b.wpnPos[0] * f;
        out.wpnPos[1] = a.wpnPos[1] * inv + b.wpnPos[1] * f;
        out.wpnPos[2] = a.wpnPos[2] * inv + b.wpnPos[2] * f;
        slerp(a.wpnRot[0], a.wpnRot[1], a.wpnRot[2], a.wpnRot[3],
                b.wpnRot[0], b.wpnRot[1], b.wpnRot[2], b.wpnRot[3], f, out.wpnRot, 0);

        out.offPos[0] = a.offPos[0] * inv + b.offPos[0] * f;
        out.offPos[1] = a.offPos[1] * inv + b.offPos[1] * f;
        out.offPos[2] = a.offPos[2] * inv + b.offPos[2] * f;
        slerp(a.offRot[0], a.offRot[1], a.offRot[2], a.offRot[3],
                b.offRot[0], b.offRot[1], b.offRot[2], b.offRot[3], f, out.offRot, 0);

        if (a.hasArms && b.hasArms) {
            out.armRPos[0] = a.armRPos[0] * inv + b.armRPos[0] * f;
            out.armRPos[1] = a.armRPos[1] * inv + b.armRPos[1] * f;
            out.armRPos[2] = a.armRPos[2] * inv + b.armRPos[2] * f;
            slerp(a.armRRot[0], a.armRRot[1], a.armRRot[2], a.armRRot[3],
                    b.armRRot[0], b.armRRot[1], b.armRRot[2], b.armRRot[3], f, out.armRRot, 0);

            out.armLPos[0] = a.armLPos[0] * inv + b.armLPos[0] * f;
            out.armLPos[1] = a.armLPos[1] * inv + b.armLPos[1] * f;
            out.armLPos[2] = a.armLPos[2] * inv + b.armLPos[2] * f;
            slerp(a.armLRot[0], a.armLRot[1], a.armLRot[2], a.armLRot[3],
                    b.armLRot[0], b.armLRot[1], b.armLRot[2], b.armLRot[3], f, out.armLRot, 0);
            out.hasArms = true;
        } else {
            out.hasArms = false;
        }
    }

    /** Converts a single Source 2 bone transform (pos3, quat4) into a right-handed MC view-space column-major 4x4 matrix. */
    public static void boneToMinecraftMatrix(float[] pos, float[] rot, float[] m) {
        float qx = rot[0], qy = rot[1], qz = rot[2], qw = rot[3];
        float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qLen > 1e-6f) {
            float inv = 1f / qLen;
            qx *= inv; qy *= inv; qz *= inv; qw *= inv;
        }
        float xx = qx * qx, yy = qy * qy, zz = qz * qz;
        float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        float qwx = qw * qx, qwy = qw * qy, qwz = qw * qz;

        float r00 = 1f - 2f * (yy + zz), r01 = 2f * (xy - qwz),     r02 = 2f * (xz + qwy);
        float r10 = 2f * (xy + qwz),     r11 = 1f - 2f * (xx + zz), r12 = 2f * (yz - qwx);
        float r20 = 2f * (xz - qwy),     r21 = 2f * (yz + qwx),     r22 = 1f - 2f * (xx + yy);

        // S2 -> MC: Row0_mc = -Row1_s2, Row1_mc = +Row2_s2, Row2_mc = -Row0_s2
        m[0] = -r10; m[1] =  r20; m[2] = -r00; m[3] = 0f;
        m[4] = -r11; m[5] =  r21; m[6] = -r01; m[7] = 0f;
        m[8] = -r12; m[9] =  r22; m[10] = -r02; m[11] = 0f;
        m[12] = -pos[1];
        m[13] =  pos[2];
        m[14] = -pos[0];
        m[15] = 1f;
    }

    /**
     * Converts a CS2 dual-bone Source 2 pose ({@code M_wpn * M_offset}) into an OpenGL/Vulkan
     * column-major 4x4 model matrix in Minecraft view space ({@code +X=Right, +Y=Up, -Z=Forward}).
     *
     * <p>Exact coordinate mapping ({@code det = +1}): {@code X_mc = -Y_s2}, {@code Y_mc = +Z_s2}, {@code Z_mc = -X_s2}.
     */
    public static void poseToMinecraftMatrix(Pose pose, float[] m) {
        // 1) Combine Source 2 transforms: M_s2 = M_wpn * M_offset
        float wx = pose.wpnRot[0], wy = pose.wpnRot[1], wz = pose.wpnRot[2], ww = pose.wpnRot[3];
        float ox = pose.offRot[0], oy = pose.offRot[1], oz = pose.offRot[2], ow = pose.offRot[3];

        // q_s2 = q_wpn * q_off
        float qx = ww * ox + wx * ow + wy * oz - wz * oy;
        float qy = ww * oy - wx * oz + wy * ow + wz * ox;
        float qz = ww * oz + wx * oy - wy * ox + wz * ow;
        float qw = ww * ow - wx * ox - wy * oy - wz * oz;
        float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qLen > 1e-6f) {
            float inv = 1f / qLen;
            qx *= inv; qy *= inv; qz *= inv; qw *= inv;
        }

        // t_s2 = quatRotate(q_wpn, t_off) + t_wpn
        float vx = pose.offPos[0], vy = pose.offPos[1], vz = pose.offPos[2];
        float rx = 2f * (wy * vz - wz * vy);
        float ry = 2f * (wz * vx - wx * vz);
        float rz = 2f * (wx * vy - wy * vx);
        float tx = vx + ww * rx + (wy * rz - wz * ry) + pose.wpnPos[0];
        float ty = vy + ww * ry + (wz * rx - wx * rz) + pose.wpnPos[1];
        float tz = vz + ww * rz + (wx * ry - wy * rx) + pose.wpnPos[2];

        // 2) Rotation matrix R_s2 (rows r0, r1, r2)
        float xx = qx * qx, yy = qy * qy, zz = qz * qz;
        float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        float qwx = qw * qx, qwy = qw * qy, qwz = qw * qz;

        float r00 = 1f - 2f * (yy + zz), r01 = 2f * (xy - qwz),     r02 = 2f * (xz + qwy);
        float r10 = 2f * (xy + qwz),     r11 = 1f - 2f * (xx + zz), r12 = 2f * (yz - qwx);
        float r20 = 2f * (xz - qwy),     r21 = 2f * (yz + qwx),     r22 = 1f - 2f * (xx + yy);

        // 3) Apply R_s2_to_mc to rows: Row0_mc = -Row1_s2, Row1_mc = +Row2_s2, Row2_mc = -Row0_s2
        // Column 0
        m[0] = -r10;
        m[1] =  r20;
        m[2] = -r00;
        m[3] =  0f;
        // Column 1
        m[4] = -r11;
        m[5] =  r21;
        m[6] = -r01;
        m[7] =  0f;
        // Column 2
        m[8] = -r12;
        m[9] =  r22;
        m[10] = -r02;
        m[11] =  0f;
        // Column 3 (Translation)
        m[12] = -ty;
        m[13] =  tz;
        m[14] = -tx;
        m[15] =  1f;
    }

    /**
     * Renders the CS2 Karambit (plus CS2 3D Sport Gloves & Forearms, or Minecraft player skin arms)
     * in first-person view space with smooth crossfade animation, user offset/scale tuning, block
     * guard blend, sway, and PBR metallic specular shading.
     */
    public void renderFirstPerson(
            AbstractClientPlayer player,
            Skin skin,
            KarambitArmsModel.GloveSkin gloveSkin,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float scale, float offX, float offY, float offZ,
            float swayYaw, float swayPitch,
            float blockBlend, float lightBrightness,
            boolean renderCs2Arms, boolean renderMcRightArm, boolean renderMcLeftArm) {
        if (!ensureGpuReady()) return;
        ResourceLocation tex = resolveSkinTexture(skin);
        if (tex == null) return;

        AnimClip toClip = getClip(toClipName);
        if (blendAlpha < 0.999f && fromClipName != null) {
            AnimClip fromClip = getClip(fromClipName);
            sampleClip(fromClip, fromTime, scratchPoseA);
            sampleClip(toClip, toTime, scratchPoseB);
            blendPoses(scratchPoseA, scratchPoseB, blendAlpha, scratchPoseOut);
        } else {
            sampleClip(toClip, toTime, scratchPoseOut);
        }
        poseToMinecraftMatrix(scratchPoseOut, scratchMat);

        GlStateManager.pushMatrix();
        // When full CS2 dual arms are visible, keep centered CS2 native framing so both left & right forearms frame cleanly;
        // otherwise shift slightly lower-right for unobtrusive MC PvP framing.
        float baseX = renderCs2Arms ? 0.020f : 0.075f;
        float baseY = renderCs2Arms ? -0.020f : -0.045f;
        float baseZ = renderCs2Arms ? 0.025f : 0.040f;
        GlStateManager.translate(baseX + offX, baseY + offY, baseZ + offZ);
        if (Math.abs(swayYaw) > 0.001f || Math.abs(swayPitch) > 0.001f) {
            GlStateManager.rotate(swayPitch, 1f, 0f, 0f);
            GlStateManager.rotate(swayYaw, 0f, 1f, 0f);
        }
        // Smooth 1.8.9 PvP sword-block guard tilt
        if (blockBlend > 0.001f) {
            float b = smoothstep(blockBlend);
            GlStateManager.translate(-0.10f * b, 0.055f * b, -0.02f * b);
            GlStateManager.rotate(18f * b, 1f, 0f, 0f);
            GlStateManager.rotate(26f * b, 0f, 1f, 0f);
            GlStateManager.rotate(-22f * b, 0f, 0f, 1f);
        }
        // Shared uniform scale around the knife pivot so hands & Karambit remain 100% locked together!
        float effectiveScale = scale * (renderCs2Arms ? 1.04f : 1.08f);
        if (Math.abs(effectiveScale - 1.0f) > 0.001f) {
            float px = scratchMat[12], py = scratchMat[13], pz = scratchMat[14];
            GlStateManager.translate(px, py, pz);
            GlStateManager.scale(effectiveScale, effectiveScale, effectiveScale);
            GlStateManager.translate(-px, -py, -pz);
        }

        // 1) Draw the 3D CS2 Karambit mesh
        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(scratchMat).flip();
        GlStateManager.multMatrix(matBuf);
        drawMeshWithSkin(tex, lightBrightness);
        GlStateManager.popMatrix();

        // 2) Draw either the real 52-bone CS2 Sport Gloves + Forearms OR Minecraft player skin arms!
        if (renderCs2Arms) {
            KarambitArmsModel.get().renderFirstPersonArms(
                    gloveSkin,
                    fromClipName, fromTime,
                    toClipName, toTime, blendAlpha,
                    lightBrightness
            );
        } else if (scratchPoseOut.hasArms && player != null && !player.isInvisible()
                && (renderMcRightArm || renderMcLeftArm)) {
            if (renderMcRightArm) {
                renderMinecraftArm(player, true, scratchPoseOut.armRPos, scratchPoseOut.armRRot, lightBrightness);
            }
            if (renderMcLeftArm) {
                renderMinecraftArm(player, false, scratchPoseOut.armLPos, scratchPoseOut.armLRot, lightBrightness);
            }
        }

        GlStateManager.popMatrix();
    }

    private void renderMinecraftArm(AbstractClientPlayer player, boolean rightArm,
                                    float[] armPosS2, float[] armRotS2, float lightBrightness) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;
        ResourceLocation skinLoc = player.getLocationSkin();
        if (skinLoc == null) return;

        boolean slim = "slim".equals(player.getSkinType());
        ModelPlayer model = getArmModel(slim);
        ModelRenderer base = rightArm ? model.bipedRightArm : model.bipedLeftArm;
        ModelRenderer wear = rightArm ? model.bipedRightArmwear : model.bipedLeftArmwear;
        boolean showWear = player.isWearing(rightArm ? EnumPlayerModelParts.RIGHT_SLEEVE : EnumPlayerModelParts.LEFT_SLEEVE);

        boneToMinecraftMatrix(armPosS2, armRotS2, scratchArmMat);

        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(scratchArmMat).flip();
        GlStateManager.multMatrix(matBuf);

        // Seat Minecraft blocky fist dead-center on the CS2 handle without overlapping blade guard or finger ring:
        // Local +Y = elbow->fist (distal), +Z = back/top of hand, +X = across knuckles.
        GlStateManager.translate(rightArm ? -0.004f : 0f, rightArm ? -0.012f : -0.008f, rightArm ? -0.024f : -0.014f);
        // Sleek Minecraft arm proportions: ~0.070m cross-section, ~0.42m length extending cleanly past elbow off-screen
        GlStateManager.scale(0.28f, 0.56f, 0.28f);
        // Shift ModelPlayer arm box so its fist tip (y = +10 * 0.0625) sits right at local (0, 0, 0)
        float boxCenterX = slim ? (rightArm ? -0.5f : 0.5f) : (rightArm ? -1.0f : 1.0f);
        GlStateManager.translate(-boxCenterX * 0.0625f, -10.0f * 0.0625f, 0f);

        // Setup crisp Minecraft skin rendering state + directional 3D block shading
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
        GlStateManager.disableBlend();
        RenderHelper.enableStandardItemLighting();

        float br = Math.max(0.36f, Math.min(1.0f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        mc.getTextureManager().bindTexture(skinLoc);

        base.render(0.0625f);
        if (showWear && wear != null) {
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            wear.render(0.0625f);
            GlStateManager.disableBlend();
        }

        RenderHelper.disableStandardItemLighting();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.popMatrix();
    }

    private ModelPlayer getArmModel(boolean slim) {
        if (slim) {
            if (slimArmModel == null) {
                slimArmModel = createCleanArmModel(true);
            }
            return slimArmModel;
        }
        if (classicArmModel == null) {
            classicArmModel = createCleanArmModel(false);
        }
        return classicArmModel;
    }

    private static ModelPlayer createCleanArmModel(boolean slim) {
        ModelPlayer mp = new ModelPlayer(0.0f, slim);
        zeroPart(mp.bipedRightArm);
        zeroPart(mp.bipedRightArmwear);
        zeroPart(mp.bipedLeftArm);
        zeroPart(mp.bipedLeftArmwear);
        return mp;
    }

    private static void zeroPart(ModelRenderer part) {
        if (part == null) return;
        part.rotationPointX = 0f;
        part.rotationPointY = 0f;
        part.rotationPointZ = 0f;
        part.rotateAngleX = 0f;
        part.rotateAngleY = 0f;
        part.rotateAngleZ = 0f;
        part.offsetX = 0f;
        part.offsetY = 0f;
        part.offsetZ = 0f;
    }

    /**
     * Renders the CS2 Karambit in third-person held in a player's right hand (inside {@code LayerHeldItem}),
     * applying live CS2 {@code weapon_offset} finger-ring spin during {@code draw} and {@code inspect}!
     */
    public void renderThirdPerson(Skin skin, float scale, boolean blocking,
                                  String clipName, float clipTime, float lightBrightness) {
        if (!ensureGpuReady()) return;
        ResourceLocation tex = resolveSkinTexture(skin);
        if (tex == null) return;

        GlStateManager.pushMatrix();
        // In LayerHeldItem postRenderArm space: +Y is down along arm, -Z is forward out of fist, -X is outward right
        GlStateManager.translate(-0.02f, 0.14f, -0.20f);
        if (blocking) {
            GlStateManager.rotate(35f, 1f, 0f, 0f);
            GlStateManager.rotate(-25f, 0f, 1f, 0f);
        }
        // Orient Karambit cleanly forward (-Z) from Steve's right fist with curved blade gleaming outward-down
        GlStateManager.rotate(180f, 0f, 1f, 0f);
        GlStateManager.rotate(-72f, 1f, 0f, 0f);
        GlStateManager.rotate(-90f, 0f, 0f, 1f);

        // Apply authentic CS2 weapon_offset finger-ring spin in 3rd-person during draw & F-inspect!
        if ("inspect".equals(clipName) || "draw".equals(clipName)) {
            AnimClip clip = getClip(clipName);
            if (clip != null) {
                sampleClip(clip, clipTime, scratchPoseA);
                float ox = scratchPoseA.offRot[0], oy = scratchPoseA.offRot[1];
                float oz = scratchPoseA.offRot[2], ow = scratchPoseA.offRot[3];
                float xx = ox * ox, yy = oy * oy, zz = oz * oz;
                float xy = ox * oy, xz = ox * oz, yz = oy * oz;
                float wx = ow * ox, wy = ow * oy, wz = ow * oz;
                scratchArmMat[0] = 1f - 2f * (yy + zz); scratchArmMat[1] = 2f * (xy + wz);      scratchArmMat[2] = 2f * (xz - wy);      scratchArmMat[3] = 0f;
                scratchArmMat[4] = 2f * (xy - wz);      scratchArmMat[5] = 1f - 2f * (xx + zz); scratchArmMat[6] = 2f * (yz + wx);      scratchArmMat[7] = 0f;
                scratchArmMat[8] = 2f * (xz + wy);      scratchArmMat[9] = 2f * (yz - wx);      scratchArmMat[10] = 1f - 2f * (xx + yy); scratchArmMat[11] = 0f;
                scratchArmMat[12] = 0f;                 scratchArmMat[13] = 0f;                 scratchArmMat[14] = 0f;                 scratchArmMat[15] = 1f;
                matBuf.clear();
                matBuf.put(scratchArmMat).flip();
                GlStateManager.multMatrix(matBuf);
            }
        }

        float s = 2.65f * Math.max(0.5f, Math.min(2.0f, scale));
        GlStateManager.scale(s, s, s);

        drawMeshWithSkin(tex, lightBrightness);
        GlStateManager.popMatrix();
    }

    private void drawMeshWithSkin(ResourceLocation tex, float lightBrightness) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        // Disable MC lightmap unit temporarily so our static DEVICE_LOCAL buffer uses dynamic uColorMod brightness cleanly
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.disableLighting();

        float br = Math.max(0.32f, Math.min(1.05f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        mc.getTextureManager().bindTexture(tex);

        VkEngine.get().drawStaticPacked48Mesh(gpuMesh, GL11.GL_TRIANGLES, true, true);

        // Restore clean MC render state for subsequent hand/entity/HUD passes
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private boolean ensureGpuReady() {
        if (!ensureAssetsLoaded() || mesh == null) return false;
        if (gpuMesh != null) return true;
        if (!VkEngine.get().isReady()) return false;

        int triVerts = mesh.indexCount;
        ByteBuffer packed = MemoryUtil.memAlloc(triVerts * 48);
        try {
            long base = MemoryUtil.memAddress(packed);
            float[] v = mesh.vertices;
            int[] idx = mesh.indices;
            for (int i = 0; i < triVerts; i++) {
                int vi = idx[i] * 9;
                long d = base + (long) i * 48L;
                MemoryUtil.memPutFloat(d, v[vi]);
                MemoryUtil.memPutFloat(d + 4, v[vi + 1]);
                MemoryUtil.memPutFloat(d + 8, v[vi + 2]);
                MemoryUtil.memPutInt(d + 12, 0xFFFFFFFF);
                MemoryUtil.memPutFloat(d + 16, v[vi + 6]);
                MemoryUtil.memPutFloat(d + 20, v[vi + 7]);
                MemoryUtil.memPutFloat(d + 24, 1.0f);
                MemoryUtil.memPutFloat(d + 28, 1.0f);
                MemoryUtil.memPutFloat(d + 32, v[vi + 3]);
                MemoryUtil.memPutFloat(d + 36, v[vi + 4]);
                MemoryUtil.memPutFloat(d + 40, v[vi + 5]);
                // Encode PBR metallic flag (> 0.01 activates view-space Blinn-Phong metallic shader!)
                float metal = v[vi + 8];
                float flag = Math.max(0.04f, Math.min(1.0f, metal));
                MemoryUtil.memPutFloat(d + 44, flag);
            }
            gpuMesh = VkEngine.get().uploadStaticPacked48Mesh(packed, triVerts);
        } finally {
            MemoryUtil.memFree(packed);
        }
        return gpuMesh != null;
    }

    private ResourceLocation resolveSkinTexture(Skin skin) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (tm != boundTexManager) {
            skinTextures.clear();
            boundTexManager = tm;
        }
        ResourceLocation cached = skinTextures.get(skin);
        if (cached != null) return cached;

        String path = SKIN_BASE_PATH + skin.fileName;
        try (InputStream is = KarambitModel.class.getResourceAsStream(path)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            // Set smooth linear filtering so 1024x1024 CS2 skin textures look crisp up close!
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            ResourceLocation loc = tm.getDynamicTextureLocation("meow_karambit_" + skin.name().toLowerCase(), dyn);
            skinTextures.put(skin, loc);
            return loc;
        } catch (Throwable t) {
            System.err.println("[MeowClient][Karambit] Failed to load skin " + path + ": " + t.getMessage());
            return null;
        }
    }

    public static void slerp(
            float ax, float ay, float az, float aw,
            float bx, float by, float bz, float bw,
            float t, float[] out, int off) {
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0f) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
            dot = -dot;
        }
        float s0, s1;
        if (dot > 0.9995f) {
            s0 = 1f - t;
            s1 = t;
        } else {
            double omega = Math.acos(Math.min(1.0, dot));
            double sinOmega = Math.sin(omega);
            s0 = (float) (Math.sin((1.0 - t) * omega) / sinOmega);
            s1 = (float) (Math.sin(t * omega) / sinOmega);
        }
        float rx = s0 * ax + s1 * bx;
        float ry = s0 * ay + s1 * by;
        float rz = s0 * az + s1 * bz;
        float rw = s0 * aw + s1 * bw;
        float len = (float) Math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw);
        if (len > 1e-6f) {
            float inv = 1f / len;
            rx *= inv; ry *= inv; rz *= inv; rw *= inv;
        }
        out[off] = rx;
        out[off + 1] = ry;
        out[off + 2] = rz;
        out[off + 3] = rw;
    }

    private static float smoothstep(float x) {
        float t = Math.max(0f, Math.min(1f, x));
        return t * t * (3f - 2f * t);
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
