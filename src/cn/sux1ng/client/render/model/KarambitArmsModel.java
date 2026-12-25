package cn.sux1ng.client.render.model;

import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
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
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java 52-bone Linear Blend Skinning (LBS) renderer for the authentic CS2 Sport Gloves &
 * Forearms viewmodel ({@code glove_sporty.viewmodel}), plus the CS2 third-person worldmodel knife
 * animation bank ({@code karambit_world_anims.mka}).
 *
 * <p>All 52 viewmodel joints (including full left/right 5-finger articulation and forearm twist
 * bones) are driven directly from the baked CS2 AnimGraph2 tracks with shortest-arc quaternion
 * SLERP and zero per-frame heap allocations.
 */
public final class KarambitArmsModel {

    public static final String ARMS_MESH_RESOURCE = "/assets/meowclient/karambit/karambit_arms.mkm";
    public static final String ARMS_ANIMS_RESOURCE = "/assets/meowclient/karambit/karambit_arms_anims.mka";
    public static final String BUTTERFLY_ARMS_ANIMS_RESOURCE = "/assets/meowclient/butterfly/butterfly_arms_anims.mka";
    public static final String WORLD_ANIMS_RESOURCE = "/assets/meowclient/karambit/karambit_world_anims.mka";
    public static final String GLOVE_BASE_PATH = "/assets/meowclient/karambit/gloves/";

    public enum GloveSkin {
        VICE("Vice", "vice.png"),
        PANDORA("Pandora", "pandora.png"),
        HEDGE_MAZE("HedgeMaze", "hedge_maze.png"),
        SLINGSHOT("Slingshot", "slingshot.png"),
        SUPERCONDUCTOR("Superconductor", "superconductor.png"),
        NOCTS("Nocts", "nocts.png");

        public final String modeName;
        public final String fileName;

        GloveSkin(String modeName, String fileName) {
            this.modeName = modeName;
            this.fileName = fileName;
        }

        public static String[] modeNames() {
            GloveSkin[] vals = values();
            String[] out = new String[vals.length];
            for (int i = 0; i < vals.length; i++) out[i] = vals[i].modeName;
            return out;
        }

        public static GloveSkin fromModeName(String name) {
            if (name != null) {
                for (GloveSkin s : values()) {
                    if (s.modeName.equalsIgnoreCase(name)) return s;
                }
            }
            return VICE;
        }
    }

    public static final class ArmsMesh {
        public final int vertexCount;
        public final int jointCount;
        /** jointCount * 16 column-major inverse bind matrices. */
        public final float[] ibms;
        /** vertexCount * 8: px, py, pz, nx, ny, nz, u, v in bind pose. */
        public final float[] bindVerts;
        /** vertexCount * 4 unsigned joint indices (0..jointCount-1). */
        public final byte[] joints;
        /** vertexCount * 4 normalized weights (0..1). */
        public final float[] weights;
        /** Primitive index buffers: [0]=left glove, [1]=right glove, [2]=bare forearms. */
        public final int[][] primIndices;

        ArmsMesh(int vertexCount, int jointCount, float[] ibms, float[] bindVerts,
                 byte[] joints, float[] weights, int[][] primIndices) {
            this.vertexCount = vertexCount;
            this.jointCount = jointCount;
            this.ibms = ibms;
            this.bindVerts = bindVerts;
            this.joints = joints;
            this.weights = weights;
            this.primIndices = primIndices;
        }
    }

    public static final class ArmsClip {
        public final String name;
        public final float duration;
        public final int frameCount;
        public final int jointCount;
        /** frameCount * jointCount * 7 floats: (tx, ty, tz, qx, qy, qz, qw) in Source 2 camera space. */
        public final float[] frames;

        ArmsClip(String name, float duration, int frameCount, int jointCount, float[] frames) {
            this.name = name;
            this.duration = duration;
            this.frameCount = frameCount;
            this.jointCount = jointCount;
            this.frames = frames;
        }
    }

    public static final class WorldClip {
        public final String name;
        public final float duration;
        public final int frameCount;
        /** frameCount * 8 floats: torsoYaw, torsoPitch, rAx, rAy, rAz, lAx, lAy, lAz (radians). */
        public final float[] frames;

        WorldClip(String name, float duration, int frameCount, float[] frames) {
            this.name = name;
            this.duration = duration;
            this.frameCount = frameCount;
            this.frames = frames;
        }
    }

    /** Evaluated CS2 3rd-person player upper-body + arm angles (radians) for Minecraft ModelBiped. */
    public static final class WorldPose {
        public float torsoYaw;
        public float torsoPitch;
        public float rightArmX, rightArmY, rightArmZ;
        public float leftArmX, leftArmY, leftArmZ;
    }

    private static final KarambitArmsModel INSTANCE = new KarambitArmsModel();

    public static KarambitArmsModel get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;
    private ArmsMesh armsMesh;
    private Map<String, ArmsClip> armsClips = Collections.emptyMap();
    private Map<String, ArmsClip> butterflyArmsClips = Collections.emptyMap();
    private Map<String, WorldClip> worldClips = Collections.emptyMap();

    // Reusable zero-GC render-thread buffers
    private float[] poseA;       // jointCount * 7
    private float[] poseB;       // jointCount * 7
    private float[] poseOut;     // jointCount * 7
    private float[] skinMats;    // jointCount * 12 (3x4 row-major MC view-space affine!)
    private float[] skinnedPos;  // vertexCount * 3
    private float[] skinnedNorm; // vertexCount * 3
    private ByteBuffer packBuf;  // off-heap 48B/vert staging for largest primitive
    private int packBufMaxVerts;

    // Texture caches (render thread)
    private final Map<GloveSkin, ResourceLocation> gloveTextures = new HashMap<>();
    private ResourceLocation bareArmTexture;
    private TextureManager boundTexManager;

    private KarambitArmsModel() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream is = KarambitArmsModel.class.getResourceAsStream(ARMS_MESH_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                this.armsMesh = loadArmsMesh(is);
            }
            try (InputStream is = KarambitArmsModel.class.getResourceAsStream(ARMS_ANIMS_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                this.armsClips = loadArmsAnims(is);
            }
            try (InputStream is = KarambitArmsModel.class.getResourceAsStream(WORLD_ANIMS_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                this.worldClips = loadWorldAnims(is);
            }
            try (InputStream is = KarambitArmsModel.class.getResourceAsStream(BUTTERFLY_ARMS_ANIMS_RESOURCE)) {
                if (is != null) {
                    this.butterflyArmsClips = loadArmsAnims(is);
                }
            }
            int jc = armsMesh.jointCount;
            int vc = armsMesh.vertexCount;
            poseA = new float[jc * 7];
            poseB = new float[jc * 7];
            poseOut = new float[jc * 7];
            skinMats = new float[jc * 12];
            skinnedPos = new float[vc * 3];
            skinnedNorm = new float[vc * 3];
            assetsLoaded = true;
            return true;
        } catch (Throwable t) {
            System.err.println("[MeowClient][KarambitArms] Failed to load CS2 arms/world assets: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public ArmsMesh getArmsMesh() {
        ensureAssetsLoaded();
        return armsMesh;
    }

    public Map<String, ArmsClip> getArmsClips() {
        ensureAssetsLoaded();
        return armsClips;
    }

    public Map<String, ArmsClip> getButterflyArmsClips() {
        ensureAssetsLoaded();
        return butterflyArmsClips;
    }

    public Map<String, WorldClip> getWorldClips() {
        ensureAssetsLoaded();
        return worldClips;
    }

    public static ArmsMesh loadArmsMesh(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 16) throw new IOException("Truncated MKAM file");
        if (bb.get() != 'M' || bb.get() != 'K' || bb.get() != 'A' || bb.get() != 'M') {
            throw new IOException("Invalid MKAM magic");
        }
        int vCount = bb.getInt();
        int jCount = bb.getInt();
        int pCount = bb.getInt();
        float[] ibms = new float[jCount * 16];
        for (int i = 0; i < ibms.length; i++) ibms[i] = bb.getFloat();

        float[] bindVerts = new float[vCount * 8];
        byte[] joints = new byte[vCount * 4];
        float[] weights = new float[vCount * 4];
        for (int i = 0; i < vCount; i++) {
            int vo = i * 8;
            bindVerts[vo]     = bb.getFloat();
            bindVerts[vo + 1] = bb.getFloat();
            bindVerts[vo + 2] = bb.getFloat();
            bindVerts[vo + 3] = bb.getFloat();
            bindVerts[vo + 4] = bb.getFloat();
            bindVerts[vo + 5] = bb.getFloat();
            bindVerts[vo + 6] = bb.getFloat();
            bindVerts[vo + 7] = bb.getFloat();
            int jo = i * 4;
            joints[jo]     = bb.get();
            joints[jo + 1] = bb.get();
            joints[jo + 2] = bb.get();
            joints[jo + 3] = bb.get();
            float w0 = (bb.get() & 0xFF) / 255f;
            float w1 = (bb.get() & 0xFF) / 255f;
            float w2 = (bb.get() & 0xFF) / 255f;
            float w3 = (bb.get() & 0xFF) / 255f;
            float sum = w0 + w1 + w2 + w3;
            if (sum > 1e-4f) {
                float inv = 1f / sum;
                w0 *= inv; w1 *= inv; w2 *= inv; w3 *= inv;
            } else {
                w0 = 1f; w1 = w2 = w3 = 0f;
            }
            weights[jo]     = w0;
            weights[jo + 1] = w1;
            weights[jo + 2] = w2;
            weights[jo + 3] = w3;
        }
        int[][] primIndices = new int[pCount][];
        for (int p = 0; p < pCount; p++) {
            int cnt = bb.getInt();
            int[] idx = new int[cnt];
            for (int k = 0; k < cnt; k++) idx[k] = bb.getShort() & 0xFFFF;
            primIndices[p] = idx;
        }
        return new ArmsMesh(vCount, jCount, ibms, bindVerts, joints, weights, primIndices);
    }

    public static Map<String, ArmsClip> loadArmsAnims(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 12) throw new IOException("Truncated MKAA file");
        if (bb.get() != 'M' || bb.get() != 'K' || bb.get() != 'A' || bb.get() != 'A') {
            throw new IOException("Invalid MKAA magic");
        }
        int jCount = bb.getInt();
        int clipCount = bb.getInt();
        Map<String, ArmsClip> map = new HashMap<>(clipCount * 2);
        for (int i = 0; i < clipCount; i++) {
            int nLen = bb.getShort() & 0xFFFF;
            byte[] nb = new byte[nLen];
            bb.get(nb);
            String name = new String(nb, StandardCharsets.UTF_8);
            float dur = bb.getFloat();
            int fCnt = bb.getInt();
            float[] frames = new float[fCnt * jCount * 7];
            for (int k = 0; k < frames.length; k++) frames[k] = bb.getFloat();
            map.put(name, new ArmsClip(name, dur, fCnt, jCount, frames));
        }
        return Collections.unmodifiableMap(map);
    }

    public static Map<String, WorldClip> loadWorldAnims(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 8) throw new IOException("Truncated MKAW file");
        if (bb.get() != 'M' || bb.get() != 'K' || bb.get() != 'A' || bb.get() != 'W') {
            throw new IOException("Invalid MKAW magic");
        }
        int clipCount = bb.getInt();
        Map<String, WorldClip> map = new HashMap<>(clipCount * 2);
        for (int i = 0; i < clipCount; i++) {
            int nLen = bb.getShort() & 0xFFFF;
            byte[] nb = new byte[nLen];
            bb.get(nb);
            String name = new String(nb, StandardCharsets.UTF_8);
            float dur = bb.getFloat();
            int fCnt = bb.getInt();
            float[] frames = new float[fCnt * 8];
            for (int k = 0; k < frames.length; k++) frames[k] = bb.getFloat();
            map.put(name, new WorldClip(name, dur, fCnt, frames));
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Renders the full 52-bone articulated CS2 Sport Gloves + Bare Forearms directly in the current
     * first-person viewmodel space (already aligned with {@code KarambitModel.renderFirstPerson}).
     */
    public void renderFirstPersonArms(
            GloveSkin gloveSkin,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float lightBrightness) {
        renderFirstPersonArmsForBank(false, gloveSkin, fromClipName, fromTime, toClipName, toTime, blendAlpha, lightBrightness);
    }

    public void renderFirstPersonArmsForBank(
            boolean butterflyBank,
            GloveSkin gloveSkin,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float lightBrightness) {
        if (!ensureAssetsLoaded() || armsMesh == null || !VkEngine.get().isReady()) return;
        ResourceLocation gloveTex = resolveGloveTexture(gloveSkin);
        ResourceLocation armTex = resolveBareArmTexture();
        if (gloveTex == null || armTex == null) return;

        Map<String, ArmsClip> bank = (butterflyBank && !butterflyArmsClips.isEmpty()) ? butterflyArmsClips : armsClips;
        ArmsClip toClip = bank.get(toClipName);
        if (toClip == null) toClip = bank.get("idle1");
        if (toClip == null) return;

        // 1) Sample & crossfade all 52 joints in Source 2 camera space
        if (blendAlpha < 0.999f && fromClipName != null) {
            ArmsClip fromClip = bank.get(fromClipName);
            if (fromClip == null) fromClip = toClip;
            sampleArmsClip(fromClip, fromTime, poseA);
            sampleArmsClip(toClip, toTime, poseB);
            blendArmsPoses(poseA, poseB, blendAlpha, armsMesh.jointCount, poseOut);
        } else {
            sampleArmsClip(toClip, toTime, poseOut);
        }

        // 2) Compute 52 combined 3x4 affine skin matrices directly into MC View Space (S2_TO_MC * W_s2 * IBM)
        computeSkinMatricesMc(poseOut, armsMesh.ibms, armsMesh.jointCount, skinMats);

        // 3) Skin all 6,794 unique vertices once via 4-bone LBS
        skinVertices(armsMesh, skinMats, skinnedPos, skinnedNorm);

        // 4) Submit the 3 primitives (prim 0 = Left Glove, prim 1 = Right Glove, prim 2 = Bare Forearms)
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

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

        float br = Math.max(0.36f, Math.min(1.05f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);

        // Prim 0 & 1: Left & Right Sport Gloves (subtle satin leather sheen flag = 0.14f)
        mc.getTextureManager().bindTexture(gloveTex);
        submitPrimitive(0, 0.14f);
        submitPrimitive(1, 0.14f);

        // Prim 2: Bare Forearms (matte organic skin shading flag = 0.03f, zero specular glare)
        if (armsMesh.primIndices.length > 2) {
            mc.getTextureManager().bindTexture(armTex);
            submitPrimitive(2, 0.03f);
        }

        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private void submitPrimitive(int primIdx, float shaderFlag) {
        int[] indices = armsMesh.primIndices[primIdx];
        int count = indices.length;
        if (count <= 0) return;
        if (packBuf == null || packBufMaxVerts < count) {
            if (packBuf != null) MemoryUtil.memFree(packBuf);
            packBufMaxVerts = Math.max(count, 16384);
            packBuf = MemoryUtil.memAlloc(packBufMaxVerts * 48);
        }
        long base = MemoryUtil.memAddress(packBuf);
        float[] sp = skinnedPos;
        float[] sn = skinnedNorm;
        float[] bv = armsMesh.bindVerts;
        for (int i = 0; i < count; i++) {
            int vi = indices[i];
            int p3 = vi * 3;
            int b8 = vi * 8;
            long d = base + (long) i * 48L;
            MemoryUtil.memPutFloat(d, sp[p3]);
            MemoryUtil.memPutFloat(d + 4, sp[p3 + 1]);
            MemoryUtil.memPutFloat(d + 8, sp[p3 + 2]);
            MemoryUtil.memPutInt(d + 12, 0xFFFFFFFF);
            MemoryUtil.memPutFloat(d + 16, bv[b8 + 6]);
            MemoryUtil.memPutFloat(d + 20, bv[b8 + 7]);
            MemoryUtil.memPutFloat(d + 24, 1.0f);
            MemoryUtil.memPutFloat(d + 28, 1.0f);
            MemoryUtil.memPutFloat(d + 32, sn[p3]);
            MemoryUtil.memPutFloat(d + 36, sn[p3 + 1]);
            MemoryUtil.memPutFloat(d + 40, sn[p3 + 2]);
            MemoryUtil.memPutFloat(d + 44, shaderFlag);
        }
        VkEngine.get().drawPacked48Buffer(packBuf, GL11.GL_TRIANGLES, count, true, true);
    }

    /** Evaluates a 3rd-person CS2 worldmodel pose mapped from the active Karambit clip & sneak/block state. */
    public void evaluateWorldPose(
            String clipName, float clipTime, boolean sneaking, float blockBlend, WorldPose out) {
        if (!ensureAssetsLoaded() || worldClips.isEmpty()) return;

        // Special expressive 3rd-person F-Inspect pose (raises hand across chest to show off spinning Karambit!)
        if ("inspect".equals(clipName)) {
            sampleWorldClip(worldClips.get(sneaking ? "w_crouch" : "w_idle"), clipTime, out);
            // Smooth ease-in / ease-out envelope over the 4.87s inspect duration
            float dur = 4.867f;
            float envIn = Math.min(1f, clipTime / 0.28f);
            float envOut = Math.min(1f, Math.max(0f, (dur - clipTime) / 0.35f));
            float env = smoothstep(Math.min(envIn, envOut));
            float sway = (float) Math.sin(clipTime * 2.4f) * 0.08f;
            out.torsoYaw   = lerp(out.torsoYaw,   0.18f + sway * 0.5f, env);
            out.rightArmX  = lerp(out.rightArmX, -1.32f + sway, env);
            out.rightArmY  = lerp(out.rightArmY,  0.42f - sway * 0.6f, env);
            out.rightArmZ  = lerp(out.rightArmZ, -0.14f, env);
            out.leftArmX   = lerp(out.leftArmX,  -0.55f, env);
            out.leftArmY   = lerp(out.leftArmY,  -0.25f, env);
            out.leftArmZ   = lerp(out.leftArmZ,  -0.18f, env);
        } else {
            String wName = mapToWorldClip(clipName, sneaking);
            WorldClip wc = worldClips.get(wName);
            if (wc == null) wc = worldClips.get("w_idle");
            sampleWorldClip(wc, clipTime, out);
            if (sneaking && !"w_crouch".equals(wName)) {
                out.torsoPitch += 0.28f;
            }
        }

        // Smooth defensive block guard blend in third-person
        if (blockBlend > 0.001f) {
            float b = smoothstep(blockBlend);
            out.torsoYaw  = lerp(out.torsoYaw,  0.22f, b);
            out.rightArmX = lerp(out.rightArmX, -1.20f, b);
            out.rightArmY = lerp(out.rightArmY,  0.58f, b);
            out.rightArmZ = lerp(out.rightArmZ, -0.10f, b);
            out.leftArmX  = lerp(out.leftArmX,  -0.85f, b);
            out.leftArmY  = lerp(out.leftArmY,  -0.30f, b);
        }
    }

    private static String mapToWorldClip(String clipName, boolean sneaking) {
        if ("draw".equals(clipName)) return "w_draw";
        if ("light_miss1".equals(clipName) || "light_hit1".equals(clipName)) return "w_swing1";
        if ("light_miss2".equals(clipName) || "light_hit2".equals(clipName)) return "w_swing2";
        if ("heavy_hit1".equals(clipName)) return "w_overhead";
        return sneaking ? "w_crouch" : "w_idle";
    }

    public static void sampleWorldClip(WorldClip clip, float timeSec, WorldPose out) {
        if (clip == null || clip.frameCount <= 0) return;
        float t = clip.duration > 1e-4f ? (timeSec % clip.duration) : 0f;
        if (t < 0f) t = 0f;
        if (!"w_idle".equals(clip.name) && !"w_crouch".equals(clip.name)) {
            t = Math.max(0f, Math.min(clip.duration, timeSec));
        }
        float fPos = clip.duration > 1e-5f ? (t / clip.duration) * (clip.frameCount - 1) : 0f;
        int i0 = Math.max(0, Math.min(clip.frameCount - 1, (int) fPos));
        int i1 = Math.min(clip.frameCount - 1, i0 + 1);
        float f = fPos - i0;
        int a = i0 * 8, b = i1 * 8;
        float[] d = clip.frames;
        out.torsoYaw   = d[a]     + (d[b]     - d[a])     * f;
        out.torsoPitch = d[a + 1] + (d[b + 1] - d[a + 1]) * f;
        out.rightArmX  = d[a + 2] + (d[b + 2] - d[a + 2]) * f;
        out.rightArmY  = d[a + 3] + (d[b + 3] - d[a + 3]) * f;
        out.rightArmZ  = d[a + 4] + (d[b + 4] - d[a + 4]) * f;
        out.leftArmX   = d[a + 5] + (d[b + 5] - d[a + 5]) * f;
        out.leftArmY   = d[a + 6] + (d[b + 6] - d[a + 6]) * f;
        out.leftArmZ   = d[a + 7] + (d[b + 7] - d[a + 7]) * f;
    }

    public static void sampleArmsClip(ArmsClip clip, float timeSec, float[] outPose) {
        int jc = clip.jointCount;
        float t = Math.max(0f, Math.min(clip.duration, timeSec));
        float fPos = clip.duration > 1e-5f ? (t / clip.duration) * (clip.frameCount - 1) : 0f;
        int i0 = Math.max(0, Math.min(clip.frameCount - 1, (int) fPos));
        int i1 = Math.min(clip.frameCount - 1, i0 + 1);
        float f = fPos - i0;
        int stride = jc * 7;
        int base0 = i0 * stride;
        int base1 = i1 * stride;
        float[] fr = clip.frames;
        for (int j = 0; j < jc; j++) {
            int o = j * 7;
            int a = base0 + o;
            int b = base1 + o;
            outPose[o]     = fr[a]     + (fr[b]     - fr[a])     * f;
            outPose[o + 1] = fr[a + 1] + (fr[b + 1] - fr[a + 1]) * f;
            outPose[o + 2] = fr[a + 2] + (fr[b + 2] - fr[a + 2]) * f;
            KarambitModel.slerp(
                    fr[a + 3], fr[a + 4], fr[a + 5], fr[a + 6],
                    fr[b + 3], fr[b + 4], fr[b + 5], fr[b + 6],
                    f, outPose, o + 3);
        }
    }

    public static void blendArmsPoses(float[] poseA, float[] poseB, float alpha, int jointCount, float[] out) {
        float f = Math.max(0f, Math.min(1f, alpha));
        float inv = 1f - f;
        for (int j = 0; j < jointCount; j++) {
            int o = j * 7;
            out[o]     = poseA[o]     * inv + poseB[o]     * f;
            out[o + 1] = poseA[o + 1] * inv + poseB[o + 1] * f;
            out[o + 2] = poseA[o + 2] * inv + poseB[o + 2] * f;
            KarambitModel.slerp(
                    poseA[o + 3], poseA[o + 4], poseA[o + 5], poseA[o + 6],
                    poseB[o + 3], poseB[o + 4], poseB[o + 5], poseB[o + 6],
                    f, out, o + 3);
        }
    }

    /**
     * Computes 3x4 row-major MC view-space affine skinning matrices:
     * {@code M_mc[j] = R_s2_to_mc * W_s2[j] * IBM[j]}.
     */
    public static void computeSkinMatricesMc(float[] poseS2, float[] ibms, int jointCount, float[] out12) {
        for (int j = 0; j < jointCount; j++) {
            int po = j * 7;
            float tx = poseS2[po], ty = poseS2[po + 1], tz = poseS2[po + 2];
            float qx = poseS2[po + 3], qy = poseS2[po + 4], qz = poseS2[po + 5], qw = poseS2[po + 6];

            // W_s2 rotation rows
            float xx = qx * qx, yy = qy * qy, zz = qz * qz;
            float xy = qx * qy, xz = qx * qz, yz = qy * qz;
            float wx = qw * qx, wy = qw * qy, wz = qw * qz;

            // Apply S2 -> MC immediately to W_s2 rows:
            // Row0_mc = -Row1_s2, Row1_mc = +Row2_s2, Row2_mc = -Row0_s2
            float w00 = -(2f * (xy + wz)),     w01 = -(1f - 2f * (xx + zz)), w02 = -(2f * (yz - wx)),     w03 = -ty;
            float w10 =  (2f * (xz - wy)),     w11 =  (2f * (yz + wx)),      w12 =  (1f - 2f * (xx + yy)), w13 =  tz;
            float w20 = -(1f - 2f * (yy + zz)), w21 = -(2f * (xy - wz)),     w22 = -(2f * (xz + wy)),     w23 = -tx;

            // Multiply 3x4 (W_mc) * 4x4 column-major (IBM[j])
            int ib = j * 16;
            float b00 = ibms[ib],      b10 = ibms[ib + 1],  b20 = ibms[ib + 2];
            float b01 = ibms[ib + 4],  b11 = ibms[ib + 5],  b21 = ibms[ib + 6];
            float b02 = ibms[ib + 8],  b12 = ibms[ib + 9],  b22 = ibms[ib + 10];
            float b03 = ibms[ib + 12], b13 = ibms[ib + 13], b23 = ibms[ib + 14];

            int mo = j * 12;
            // Row 0
            out12[mo]     = w00 * b00 + w01 * b10 + w02 * b20;
            out12[mo + 1] = w00 * b01 + w01 * b11 + w02 * b21;
            out12[mo + 2] = w00 * b02 + w01 * b12 + w02 * b22;
            out12[mo + 3] = w00 * b03 + w01 * b13 + w02 * b23 + w03;
            // Row 1
            out12[mo + 4] = w10 * b00 + w11 * b10 + w12 * b20;
            out12[mo + 5] = w10 * b01 + w11 * b11 + w12 * b21;
            out12[mo + 6] = w10 * b02 + w11 * b12 + w12 * b22;
            out12[mo + 7] = w10 * b03 + w11 * b13 + w12 * b23 + w13;
            // Row 2
            out12[mo + 8]  = w20 * b00 + w21 * b10 + w22 * b20;
            out12[mo + 9]  = w20 * b01 + w21 * b11 + w22 * b21;
            out12[mo + 10] = w20 * b02 + w21 * b12 + w22 * b22;
            out12[mo + 11] = w20 * b03 + w21 * b13 + w22 * b23 + w23;
        }
    }

    public static void skinVertices(ArmsMesh mesh, float[] m12, float[] outPos, float[] outNorm) {
        int vc = mesh.vertexCount;
        float[] bv = mesh.bindVerts;
        byte[] js = mesh.joints;
        float[] ws = mesh.weights;
        for (int i = 0; i < vc; i++) {
            int b8 = i * 8;
            int j4 = i * 4;
            float vx = bv[b8],     vy = bv[b8 + 1], vz = bv[b8 + 2];
            float nx = bv[b8 + 3], ny = bv[b8 + 4], nz = bv[b8 + 5];

            // Blend 3x4 affine matrix across active bone weights (typically 1-2 active weights)
            float w0 = ws[j4];
            int m0 = (js[j4] & 0xFF) * 12;
            float px = (m12[m0] * vx + m12[m0 + 1] * vy + m12[m0 + 2] * vz + m12[m0 + 3]) * w0;
            float py = (m12[m0 + 4] * vx + m12[m0 + 5] * vy + m12[m0 + 6] * vz + m12[m0 + 7]) * w0;
            float pz = (m12[m0 + 8] * vx + m12[m0 + 9] * vy + m12[m0 + 10] * vz + m12[m0 + 11]) * w0;
            float rnx = (m12[m0] * nx + m12[m0 + 1] * ny + m12[m0 + 2] * nz) * w0;
            float rny = (m12[m0 + 4] * nx + m12[m0 + 5] * ny + m12[m0 + 6] * nz) * w0;
            float rnz = (m12[m0 + 8] * nx + m12[m0 + 9] * ny + m12[m0 + 10] * nz) * w0;

            float w1 = ws[j4 + 1];
            if (w1 > 1e-4f) {
                int m1 = (js[j4 + 1] & 0xFF) * 12;
                px += (m12[m1] * vx + m12[m1 + 1] * vy + m12[m1 + 2] * vz + m12[m1 + 3]) * w1;
                py += (m12[m1 + 4] * vx + m12[m1 + 5] * vy + m12[m1 + 6] * vz + m12[m1 + 7]) * w1;
                pz += (m12[m1 + 8] * vx + m12[m1 + 9] * vy + m12[m1 + 10] * vz + m12[m1 + 11]) * w1;
                rnx += (m12[m1] * nx + m12[m1 + 1] * ny + m12[m1 + 2] * nz) * w1;
                rny += (m12[m1 + 4] * nx + m12[m1 + 5] * ny + m12[m1 + 6] * nz) * w1;
                rnz += (m12[m1 + 8] * nx + m12[m1 + 9] * ny + m12[m1 + 10] * nz) * w1;

                float w2 = ws[j4 + 2];
                if (w2 > 1e-4f) {
                    int m2 = (js[j4 + 2] & 0xFF) * 12;
                    px += (m12[m2] * vx + m12[m2 + 1] * vy + m12[m2 + 2] * vz + m12[m2 + 3]) * w2;
                    py += (m12[m2 + 4] * vx + m12[m2 + 5] * vy + m12[m2 + 6] * vz + m12[m2 + 7]) * w2;
                    pz += (m12[m2 + 8] * vx + m12[m2 + 9] * vy + m12[m2 + 10] * vz + m12[m2 + 11]) * w2;
                    rnx += (m12[m2] * nx + m12[m2 + 1] * ny + m12[m2 + 2] * nz) * w2;
                    rny += (m12[m2 + 4] * nx + m12[m2 + 5] * ny + m12[m2 + 6] * nz) * w2;
                    rnz += (m12[m2 + 8] * nx + m12[m2 + 9] * ny + m12[m2 + 10] * nz) * w2;

                    float w3 = ws[j4 + 3];
                    if (w3 > 1e-4f) {
                        int m3 = (js[j4 + 3] & 0xFF) * 12;
                        px += (m12[m3] * vx + m12[m3 + 1] * vy + m12[m3 + 2] * vz + m12[m3 + 3]) * w3;
                        py += (m12[m3 + 4] * vx + m12[m3 + 5] * vy + m12[m3 + 6] * vz + m12[m3 + 7]) * w3;
                        pz += (m12[m3 + 8] * vx + m12[m3 + 9] * vy + m12[m3 + 10] * vz + m12[m3 + 11]) * w3;
                        rnx += (m12[m3] * nx + m12[m3 + 1] * ny + m12[m3 + 2] * nz) * w3;
                        rny += (m12[m3 + 4] * nx + m12[m3 + 5] * ny + m12[m3 + 6] * nz) * w3;
                        rnz += (m12[m3 + 8] * nx + m12[m3 + 9] * ny + m12[m3 + 10] * nz) * w3;
                    }
                }
            }

            float nl = (float) Math.sqrt(rnx * rnx + rny * rny + rnz * rnz);
            if (nl > 1e-5f) {
                float inv = 1f / nl;
                rnx *= inv; rny *= inv; rnz *= inv;
            }
            int p3 = i * 3;
            outPos[p3] = px; outPos[p3 + 1] = py; outPos[p3 + 2] = pz;
            outNorm[p3] = rnx; outNorm[p3 + 1] = rny; outNorm[p3 + 2] = rnz;
        }
    }

    private ResourceLocation resolveGloveTexture(GloveSkin skin) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (tm != boundTexManager) {
            gloveTextures.clear();
            bareArmTexture = null;
            boundTexManager = tm;
        }
        ResourceLocation cached = gloveTextures.get(skin);
        if (cached != null) return cached;
        ResourceLocation loaded = loadLinearTexture(tm, GLOVE_BASE_PATH + skin.fileName, "meow_glove_" + skin.name().toLowerCase());
        if (loaded != null) gloveTextures.put(skin, loaded);
        return loaded;
    }

    private ResourceLocation resolveBareArmTexture() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (tm != boundTexManager) {
            gloveTextures.clear();
            bareArmTexture = null;
            boundTexManager = tm;
        }
        if (bareArmTexture != null) return bareArmTexture;
        bareArmTexture = loadLinearTexture(tm, GLOVE_BASE_PATH + "bare_arm.png", "meow_cs2_bare_arm");
        return bareArmTexture;
    }

    private static ResourceLocation loadLinearTexture(TextureManager tm, String resourcePath, String id) {
        try (InputStream is = KarambitArmsModel.class.getResourceAsStream(resourcePath)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            return tm.getDynamicTextureLocation(id, dyn);
        } catch (Throwable t) {
            System.err.println("[MeowClient][KarambitArms] Failed to load texture " + resourcePath + ": " + t.getMessage());
            return null;
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smoothstep(float x) {
        float t = Math.max(0f, Math.min(1f, x));
        return t * t * (3f - 2f * t);
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
