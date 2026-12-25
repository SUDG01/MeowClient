package cn.sux1ng.client.render.model;

import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java 3D Vulkan renderer for authentic locally-extracted VALORANT Finishers:
 * <ul>
 *   <li><b>Mystbloom (Spirit)</b>: 79-bone skeletally animated Giant Blooming Lotus
 *       ({@code Spirit_Finisher_Flower_Skelmesh} + {@code Finisher_Spitr_Flower_Anim}),
 *       32 real 3D garden flower instances ({@code Spirit_Finisher_Flowers}),
 *       expanding lotus mandala &amp; petal carpet decal, luminous energy dome/ring/ribbons,
 *       and drifting Riot lotus petal sprites — across all 4 official chromas.</li>
 *   <li><b>DarkRose (Rose)</b>: 10,279-triangle black marble &amp; crimson rose monument
 *       ({@code Finisher_Rose_StaticMesh}), swirling gothic tower ribbons &amp; impact wave,
 *       fissure ground decal, and cascading crimson rose petals.</li>
 * </ul>
 *
 * <p>All static 3D meshes are uploaded once into {@code DEVICE_LOCAL} Vulkan VRAM; the 79-bone
 * blooming lotus skins with zero per-frame heap allocations and caches its pose once fully bloomed.</p>
 */
public final class ValorantFinisherModel {

    public static final String BASE_PATH = "/assets/meowclient/killeffects/finisher/";
    public static final String TEX_PATH = BASE_PATH + "tex/";
    public static final String COMMON_PETAL_PATH = "/assets/meowclient/killeffects/valorant_real/common/petal_particle.png";

    public static final String MESH_SPIRIT_LOTUS = BASE_PATH + "spirit_lotus.vmks";
    public static final String ANIM_SPIRIT_BLOOM = BASE_PATH + "spirit_lotus_bloom.vmka";
    public static final String MESH_SPIRIT_FLOWER = BASE_PATH + "spirit_garden_flower.vmk";
    public static final String MESH_SPIRIT_DOME = BASE_PATH + "spirit_dome.vmk";
    public static final String MESH_SPIRIT_RING = BASE_PATH + "spirit_ring.vmk";
    public static final String MESH_SPIRIT_RIBBONS = BASE_PATH + "spirit_ribbons.vmk";
    public static final String MESH_ROSE_MONUMENT = BASE_PATH + "rose_monument.vmk";
    public static final String MESH_ROSE_SWIRL = BASE_PATH + "rose_swirl.vmk";
    public static final String MESH_ROSE_WAVE = BASE_PATH + "rose_wave.vmk";
    public static final String MESH_YOKAI_MASK = BASE_PATH + "yokai_mask.vmk";
    public static final String MESH_KURONAMI_SPHERE = BASE_PATH + "kuronami_sphere.vmk";
    public static final String MESH_KURONAMI_CIRCLE = BASE_PATH + "kuronami_circle.vmk";
    public static final String MESH_KURONAMI_BOLT1 = BASE_PATH + "kuronami_bolt1.vmk";
    public static final String MESH_KURONAMI_BOLT2 = BASE_PATH + "kuronami_bolt2.vmk";
    public static final String MESH_KURONAMI_SPLASH = BASE_PATH + "kuronami_splash.vmk";
    public static final String MESH_REAVER_ARM = BASE_PATH + "reaver_arm.vmks";
    public static final String ANIM_REAVER_ARM = BASE_PATH + "reaver_arm.vmka";
    public static final String MESH_REAVER_RING = BASE_PATH + "reaver_ring.vmk";
    public static final String MESH_REAVER_CYLINDER = BASE_PATH + "reaver_cylinder.vmk";
    public static final String MESH_REAVER_PILLAR = BASE_PATH + "reaver_pillar.vmk";
    public static final String MESH_SINGULARITY_CORE = BASE_PATH + "singularity_core.vmks";
    public static final String ANIM_SINGULARITY_CORE = BASE_PATH + "singularity_core.vmka";
    public static final String MESH_SINGULARITY_ORB = BASE_PATH + "singularity_orb.vmk";
    public static final String MESH_SINGULARITY_FLASH = BASE_PATH + "singularity_flash.vmk";
    public static final String MESH_DRAGON_HEAD = BASE_PATH + "dragon_head.vmks";
    public static final String ANIM_DRAGON_HEAD = BASE_PATH + "dragon_head.vmka";
    public static final String MESH_DRAGON_JAW = BASE_PATH + "dragon_jaw.vmk";

    public static final class SkinnedRig {
        public final SkinnedLotusData mesh;
        public final BakedSkinAnim anim;
        final float[] interpMats;
        final float[] skinnedPos;
        final float[] skinnedNorm;
        float lastTime = -1f;

        SkinnedRig(SkinnedLotusData mesh, BakedSkinAnim anim) {
            this.mesh = mesh;
            this.anim = anim;
            this.interpMats = new float[mesh.jointCount * 12];
            this.skinnedPos = new float[mesh.vertexCount * 3];
            this.skinnedNorm = new float[mesh.vertexCount * 3];
        }

        public float[] getSkinnedPositions() {
            return skinnedPos;
        }
    }

    public static final class StaticMeshData {
        public final int vertexCount;
        public final int indexCount;
        /** vertexCount * 8 floats: px, py, pz, nx, ny, nz, u, v. */
        public final float[] vertices;
        public final int[] indices;

        StaticMeshData(int vertexCount, int indexCount, float[] vertices, int[] indices) {
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
            this.vertices = vertices;
            this.indices = indices;
        }
    }

    public static final class SkinnedLotusData {
        public final int vertexCount;
        public final int jointCount;
        /** vertexCount * 8 floats: px, py, pz, nx, ny, nz, u, v. */
        public final float[] bindVerts;
        /** vertexCount * 4 unsigned joint indices. */
        public final byte[] joints;
        /** vertexCount * 4 normalized weights. */
        public final float[] weights;
        /** Primitive triangle index arrays: [0]=petals, [1]=petal rims, [2]=energy core. */
        public final int[][] primIndices;

        SkinnedLotusData(int vertexCount, int jointCount, float[] bindVerts,
                         byte[] joints, float[] weights, int[][] primIndices) {
            this.vertexCount = vertexCount;
            this.jointCount = jointCount;
            this.bindVerts = bindVerts;
            this.joints = joints;
            this.weights = weights;
            this.primIndices = primIndices;
        }
    }

    public static final class BakedSkinAnim {
        public final int frameCount;
        public final int jointCount;
        public final float duration;
        /** frameCount * jointCount * 12 floats: pre-baked 3x4 affine skin matrices in Y-up meters. */
        public final float[] skinMats;

        BakedSkinAnim(int frameCount, int jointCount, float duration, float[] skinMats) {
            this.frameCount = frameCount;
            this.jointCount = jointCount;
            this.duration = duration;
            this.skinMats = skinMats;
        }
    }

    private static final ValorantFinisherModel INSTANCE = new ValorantFinisherModel();

    public static ValorantFinisherModel get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;

    private SkinnedLotusData lotusMesh;
    private BakedSkinAnim lotusAnim;
    private final Map<String, SkinnedRig> extraRigs = new HashMap<>();
    private final Map<String, StaticMeshData> staticMeshes = new HashMap<>();
    private final Map<String, VkEngine.StaticMeshHandle> gpuMeshes = new HashMap<>();

    // Zero-GC skinning scratch buffers for the 79-bone Mystbloom Lotus
    private float[] interpMats;
    private float[] skinnedPos;
    private float[] skinnedNorm;
    private float lastSkinnedTime = -1f;
    private ByteBuffer packBuf;
    private int packBufMaxVerts;

    // Texture cache
    private final Map<String, ResourceLocation> textures = new HashMap<>();
    private TextureManager boundTexManager;

    private ValorantFinisherModel() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream is = ValorantFinisherModel.class.getResourceAsStream(MESH_SPIRIT_LOTUS)) {
                if (is == null) { loadFailed = true; return false; }
                lotusMesh = loadSkinnedMesh(is);
            }
            try (InputStream is = ValorantFinisherModel.class.getResourceAsStream(ANIM_SPIRIT_BLOOM)) {
                if (is == null) { loadFailed = true; return false; }
                lotusAnim = loadBakedAnim(is);
            }
            String[] statics = {
                    MESH_SPIRIT_FLOWER, MESH_SPIRIT_DOME, MESH_SPIRIT_RING, MESH_SPIRIT_RIBBONS,
                    MESH_ROSE_MONUMENT, MESH_ROSE_SWIRL, MESH_ROSE_WAVE,
                    MESH_YOKAI_MASK,
                    MESH_KURONAMI_SPHERE, MESH_KURONAMI_CIRCLE, MESH_KURONAMI_BOLT1, MESH_KURONAMI_BOLT2, MESH_KURONAMI_SPLASH,
                    MESH_REAVER_RING, MESH_REAVER_CYLINDER, MESH_REAVER_PILLAR,
                    MESH_SINGULARITY_ORB, MESH_SINGULARITY_FLASH,
                    MESH_DRAGON_JAW
            };
            for (String res : statics) {
                try (InputStream is = ValorantFinisherModel.class.getResourceAsStream(res)) {
                    if (is == null) { loadFailed = true; return false; }
                    staticMeshes.put(res, loadStaticMesh(is));
                }
            }
            loadExtraRig("reaver", MESH_REAVER_ARM, ANIM_REAVER_ARM);
            loadExtraRig("singularity", MESH_SINGULARITY_CORE, ANIM_SINGULARITY_CORE);
            loadExtraRig("dragon", MESH_DRAGON_HEAD, ANIM_DRAGON_HEAD);
            interpMats = new float[lotusMesh.jointCount * 12];
            skinnedPos = new float[lotusMesh.vertexCount * 3];
            skinnedNorm = new float[lotusMesh.vertexCount * 3];
            assetsLoaded = true;
            return true;
        } catch (Throwable t) {
            System.err.println("[MeowClient][ValorantFinisher] Failed to load 3D finisher assets: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public SkinnedLotusData getLotusMesh() {
        ensureAssetsLoaded();
        return lotusMesh;
    }

    public BakedSkinAnim getLotusAnim() {
        ensureAssetsLoaded();
        return lotusAnim;
    }

    public StaticMeshData getStaticMesh(String resourcePath) {
        ensureAssetsLoaded();
        return staticMeshes.get(resourcePath);
    }

    public SkinnedRig getExtraRig(String key) {
        ensureAssetsLoaded();
        return extraRigs.get(key);
    }

    private void loadExtraRig(String key, String meshRes, String animRes) throws IOException {
        try (InputStream ms = ValorantFinisherModel.class.getResourceAsStream(meshRes);
             InputStream as = ValorantFinisherModel.class.getResourceAsStream(animRes)) {
            if (ms != null && as != null) {
                extraRigs.put(key, new SkinnedRig(loadSkinnedMesh(ms), loadBakedAnim(as)));
            }
        }
    }

    // ==================== Binary Parsers ====================

    public static StaticMeshData loadStaticMesh(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 12) throw new IOException("Truncated VMKM");
        if (bb.get() != 'V' || bb.get() != 'M' || bb.get() != 'K' || bb.get() != 'M') {
            throw new IOException("Invalid VMKM magic");
        }
        int vCount = bb.getInt();
        int iCount = bb.getInt();
        float[] verts = new float[vCount * 8];
        for (int i = 0; i < verts.length; i++) verts[i] = bb.getFloat();
        int[] indices = new int[iCount];
        for (int i = 0; i < iCount; i++) indices[i] = bb.getInt();
        return new StaticMeshData(vCount, iCount, verts, indices);
    }

    public static SkinnedLotusData loadSkinnedMesh(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 16) throw new IOException("Truncated VMKS");
        if (bb.get() != 'V' || bb.get() != 'M' || bb.get() != 'K' || bb.get() != 'S') {
            throw new IOException("Invalid VMKS magic");
        }
        int vCount = bb.getInt();
        int jCount = bb.getInt();
        int pCount = bb.getInt();
        float[] bindVerts = new float[vCount * 8];
        byte[] joints = new byte[vCount * 4];
        float[] weights = new float[vCount * 4];
        for (int i = 0; i < vCount; i++) {
            int vo = i * 8;
            for (int k = 0; k < 8; k++) bindVerts[vo + k] = bb.getFloat();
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
            weights[jo] = w0; weights[jo + 1] = w1; weights[jo + 2] = w2; weights[jo + 3] = w3;
        }
        int[][] primIndices = new int[pCount][];
        for (int p = 0; p < pCount; p++) {
            int ic = bb.getInt();
            int[] idx = new int[ic];
            for (int i = 0; i < ic; i++) idx[i] = bb.getInt();
            primIndices[p] = idx;
        }
        return new SkinnedLotusData(vCount, jCount, bindVerts, joints, weights, primIndices);
    }

    public static BakedSkinAnim loadBakedAnim(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 16) throw new IOException("Truncated VMKA");
        if (bb.get() != 'V' || bb.get() != 'M' || bb.get() != 'K' || bb.get() != 'A') {
            throw new IOException("Invalid VMKA magic");
        }
        int frames = bb.getInt();
        int joints = bb.getInt();
        float dur = bb.getFloat();
        float[] mats = new float[frames * joints * 12];
        for (int i = 0; i < mats.length; i++) mats[i] = bb.getFloat();
        return new BakedSkinAnim(frames, joints, dur, mats);
    }

    // ==================== 3D World Finisher Rendering ====================

    /**
     * Renders the authentic locally-extracted VALORANT 3D Mystbloom (千灵华绽) Finisher:
     * <ul>
     *   <li>Official Riot floral petal carpet &amp; rotating lotus mandala ground decal</li>
     *   <li>28 real 3D blooming garden flowers ({@code Spirit_Finisher_Flowers})</li>
     *   <li>79-bone skeletally animated Giant Mystbloom Lotus ({@code Spirit_Finisher_Flower_Skelmesh})</li>
     *   <li>Real 3D shockwave ring, energy dome, and towering ascending Mystbloom energy ribbons</li>
     *   <li>48 drifting Riot textured lotus petals</li>
     * </ul>
     */
    public void renderMystbloom(double cx, double cy, double cz, float ageSec, float durationSec,
                                String chromaKey, boolean tintToPrimary,
                                int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.06f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            // 1. Enchanted Ground Petal Carpet & Rotating Lotus Mandala Decal
            float waveT = Math.min(1f, p / 0.24f);
            float waveEase = 1f - (1f - waveT) * (1f - waveT);
            float carpetRad = 1.2f + waveEase * 6.8f;
            ResourceLocation carpetTex = resolveTexture(TEX_PATH + "spirit_carpet_" + chromaKey + ".png");
            if (carpetTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(false);
                if (tintToPrimary) {
                    setRgbColor(cPrimary, env * 0.90f);
                } else {
                    GlStateManager.color(1f, 1f, 1f, env * 0.94f);
                }
                tm.bindTexture(carpetTex);
                drawGroundQuad(cx, cy + 0.025, cz, carpetRad, p * 0.12f);
            }

            ResourceLocation mandalaTex = resolveTexture(TEX_PATH + "spirit_mandala.png");
            if (mandalaTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(false);
                float mandalaRad = 0.8f + waveEase * 5.8f;
                float pulse = 0.82f + 0.18f * (float) Math.sin(ageSec * 3.8f);
                setRgbColor(cPrimary, env * 0.78f * pulse);
                tm.bindTexture(mandalaTex);
                drawGroundQuad(cx, cy + 0.045, cz, mandalaRad, -p * 0.45f);
            }

            // 2. 28 Real 3D Mystbloom Garden Flowers (DEVICE_LOCAL static GPU mesh!)
            VkEngine.StaticMeshHandle flowerGpu = ensureGpuMesh(MESH_SPIRIT_FLOWER, 0.04f);
            ResourceLocation flowerTex = resolveTexture(TEX_PATH + "spirit_garden_" + chromaKey + ".png");
            if (flowerGpu != null && flowerTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                if (tintToPrimary) {
                    setRgbColor(mixWhite(cPrimary, 0.45f), env);
                } else {
                    GlStateManager.color(1.0f, 1.0f, 1.0f, env);
                }
                tm.bindTexture(flowerTex);
                for (int i = 0; i < 28; i++) {
                    double ang = i * 2.399963229728653;
                    double dist = 2.15 + Math.sqrt((i + 0.5) / 28.0) * 4.65;
                    if (dist > carpetRad) continue;
                    float pop = clamp01((float) ((carpetRad - dist) / 1.15));
                    float easePop = 1f - (1f - pop) * (1f - pop);
                    float fScale = (1.55f + (i % 4) * 0.32f) * easePop * (0.4f + 0.6f * envOut);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(cx + Math.cos(ang) * dist, cy + 0.01, cz + Math.sin(ang) * dist);
                    GlStateManager.rotate((float) Math.toDegrees(ang) + i * 37f, 0f, 1f, 0f);
                    GlStateManager.scale(fScale, fScale, fScale);
                    VkEngine.get().drawStaticPacked48Mesh(flowerGpu, GL11.GL_TRIANGLES, false, true);
                    GlStateManager.popMatrix();
                }
            }

            // 3. 79-Bone Skeletally Animated Giant Mystbloom Lotus (real Riot Finisher_Spitr_Flower_Anim!)
            float lotusScale = 0.88f * (0.65f + 0.35f * Math.min(1f, p / 0.08f)) * (0.45f + 0.55f * envOut);
            float slowSpinDeg = ageSec * 11.5f;
            float floatY = ageSec > 1.8f ? (float) Math.sin((ageSec - 1.8f) * 2.2f) * 0.06f : 0f;
            skinLotusAtTime(Math.min(lotusAnim.duration, ageSec));

            GlStateManager.pushMatrix();
            GlStateManager.translate(cx, cy + 0.03 + floatY, cz);
            GlStateManager.rotate(slowSpinDeg, 0f, 1f, 0f);
            GlStateManager.scale(lotusScale, lotusScale, lotusScale);

            // Prim 0: Main hand-painted Mystbloom petals (rich painted shading, never blown out by PostProcess bloom!)
            ResourceLocation lotusTex = resolveTexture(TEX_PATH + "spirit_lotus_" + chromaKey + ".png");
            if (lotusTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                if (tintToPrimary) {
                    setRgbColor(mixWhite(cPrimary, 0.28f), env);
                } else {
                    GlStateManager.color(0.90f, 0.90f, 0.92f, env);
                }
                tm.bindTexture(lotusTex);
                submitSkinnedLotusPrim(0, 0.04f);
            }

            // Prim 1: Golden luminous petal edge filigree (subtle translucent gold rim, preserves painted petals!)
            ResourceLocation ribbonTex = resolveTexture(TEX_PATH + "spirit_ribbon_vfx.png");
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.depthMask(false);
            if (ribbonTex != null) tm.bindTexture(ribbonTex);
            setRgbColor(cGold, env * 0.18f);
            submitSkinnedLotusPrim(1, 0.0f);

            // Prim 2: Soft inner lotus energy core glow
            float corePulse = 0.80f + 0.20f * (float) Math.sin(ageSec * 5.2f);
            setRgbColor(cPrimary, env * 0.28f * corePulse);
            submitSkinnedLotusPrim(2, 0.0f);
            GlStateManager.popMatrix();

            // 4. Real 3D Mystbloom VFX Meshes (Translucent Pastel Ribbons & Shockwave — crisp even in daylight!)
            if (ribbonTex != null) {
                tm.bindTexture(ribbonTex);
            }
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.depthMask(false);

            // 4a. Expanding Shockwave Ring (0..2.1s)
            if (ageSec < 2.1f) {
                VkEngine.StaticMeshHandle ringGpu = ensureGpuMesh(MESH_SPIRIT_RING, 0.0f);
                if (ringGpu != null) {
                    float rt = ageSec / 2.1f;
                    float re = 1f - (1f - rt) * (1f - rt) * (1f - rt);
                    float rScale = 0.25f + re * 1.35f;
                    setRgbColor(cPrimary, (1f - rt) * (1f - rt) * 0.45f);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(cx, cy + 0.08, cz);
                    GlStateManager.rotate(ageSec * 42f, 0f, 1f, 0f);
                    GlStateManager.scale(rScale, 0.75f + rt * 0.4f, rScale);
                    VkEngine.get().drawStaticPacked48Mesh(ringGpu, GL11.GL_TRIANGLES, false, true);
                    GlStateManager.popMatrix();
                }
            }

            // 4b. Initial Blooming Energy Dome (0..1.4s)
            if (ageSec < 1.4f) {
                VkEngine.StaticMeshHandle domeGpu = ensureGpuMesh(MESH_SPIRIT_DOME, 0.0f);
                if (domeGpu != null) {
                    float dt = ageSec / 1.4f;
                    float de = 1f - (1f - dt) * (1f - dt);
                    float dScale = 0.35f + de * 1.15f;
                    setRgbColor(cSoft, (1f - dt) * (1f - dt) * 0.28f);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(cx, cy + 0.05, cz);
                    GlStateManager.rotate(-ageSec * 36f, 0f, 1f, 0f);
                    GlStateManager.scale(dScale, dScale, dScale);
                    VkEngine.get().drawStaticPacked48Mesh(domeGpu, GL11.GL_TRIANGLES, false, true);
                    GlStateManager.popMatrix();
                }
            }

            // 4c. Towering Silky Pastel Energy Ribbons (SM_Finisher_Spirit_Line_C_1..4)
            VkEngine.StaticMeshHandle ribGpu = ensureGpuMesh(MESH_SPIRIT_RIBBONS, 0.0f);
            if (ribGpu != null) {
                float ribGrow = Math.min(1f, p / 0.16f);
                setRgbColor(cPrimary, env * 0.28f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.1, cz);
                GlStateManager.rotate(ageSec * 28f, 0f, 1f, 0f);
                GlStateManager.scale(0.95f, 0.35f + 0.65f * ribGrow, 0.95f);
                VkEngine.get().drawStaticPacked48Mesh(ribGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();

                setRgbColor(cGold, env * 0.16f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.1, cz);
                GlStateManager.rotate(-ageSec * 20f + 90f, 0f, 1f, 0f);
                GlStateManager.scale(0.68f, 0.35f + 0.55f * ribGrow, 0.68f);
                VkEngine.get().drawStaticPacked48Mesh(ribGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 5. 48 Drifting Riot Textured Lotus Petals
            ResourceLocation petalTex = resolveTexture(COMMON_PETAL_PATH);
            if (petalTex != null) {
                tm.bindTexture(petalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cSoft, cGold, env * 0.88f, true);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    /**
     * Renders the authentic locally-extracted VALORANT 3D DarkRose (暗夜玫瑰) Finisher:
     * <ul>
     *   <li>10,279-tri Black Marble Obelisk &amp; Giant Crimson Velvet Rose ({@code Finisher_Rose_StaticMesh})</li>
     *   <li>Expanding jagged fissure decal ({@code Rose_Finisher_DecalAlpha_1_TFX})</li>
     *   <li>Swirling gothic rose tower ribbons ({@code Rose_Finisher_TowerSwirl1_SM}) &amp; impact wave</li>
     *   <li>48 swirling crimson rose petals ({@code rosepetal_basecolor})</li>
     * </ul>
     */
    public void renderDarkRose(double cx, double cy, double cz, float ageSec, float durationSec,
                               boolean tintToChroma, int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.05f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            // 1. Expanding Jagged Rose Fissure Ground Decal (rich crimson/gold contrast, never white-out!)
            ResourceLocation decalTex = resolveTexture(TEX_PATH + "rose_decal.png");
            if (decalTex != null) {
                float decT = Math.min(1f, p / 0.14f);
                float decE = 1f - (1f - decT) * (1f - decT) * (1f - decT);
                float decRad = 0.8f + decE * 5.0f;
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(false);
                if (tintToChroma) {
                    setRgbColor(cPrimary, env * 0.78f);
                } else {
                    GlStateManager.color(0.92f, 0.24f, 0.26f, env * 0.80f);
                }
                tm.bindTexture(decalTex);
                drawGroundQuad(cx, cy + 0.03, cz, decRad, p * 0.18f);
            }

            // 2. Real 3D Black Marble & Crimson Rose Monument firmly planted into the ground!
            VkEngine.StaticMeshHandle monGpu = ensureGpuMesh(MESH_ROSE_MONUMENT, 0.04f);
            ResourceLocation monTex = resolveTexture(TEX_PATH + "rose_monument.png");
            if (monGpu != null && monTex != null) {
                float riseT = Math.min(1f, ageSec / 0.65f);
                float riseEase = 1f - (1f - riseT) * (1f - riseT) * (1f - riseT);
                float sinkY = -0.68f - 3.6f * (1f - riseEase) - 1.2f * (1f - envOut);
                float sc = 0.84f * (0.72f + 0.28f * riseEase);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                if (tintToChroma) {
                    setRgbColor(mixWhite(cPrimary, 0.38f), env);
                } else {
                    GlStateManager.color(0.94f, 0.94f, 0.94f, env);
                }
                tm.bindTexture(monTex);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + sinkY, cz);
                GlStateManager.rotate(ageSec * 9.0f, 0f, 1f, 0f);
                GlStateManager.scale(sc, sc, sc);
                VkEngine.get().drawStaticPacked48Mesh(monGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 3. Real 3D Gothic Impact Cylinder Wave & Swirling Tower Ribbons (subtle translucent crimson!)
            ResourceLocation vfxTex = resolveTexture(TEX_PATH + "spirit_ribbon_vfx.png");
            if (vfxTex != null) tm.bindTexture(vfxTex);
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.depthMask(false);

            if (ageSec < 1.8f) {
                VkEngine.StaticMeshHandle waveGpu = ensureGpuMesh(MESH_ROSE_WAVE, 0.0f);
                if (waveGpu != null) {
                    float wt = ageSec / 1.8f;
                    float we = 1f - (1f - wt) * (1f - wt) * (1f - wt);
                    float wScale = 0.4f + we * 1.9f;
                    setRgbColor(cPrimary, (1f - wt) * (1f - wt) * 0.35f);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(cx, cy + 0.08, cz);
                    GlStateManager.rotate(ageSec * 55f, 0f, 1f, 0f);
                    GlStateManager.scale(wScale, 0.85f + wt * 0.6f, wScale);
                    VkEngine.get().drawStaticPacked48Mesh(waveGpu, GL11.GL_TRIANGLES, false, true);
                    GlStateManager.popMatrix();
                }
            }

            VkEngine.StaticMeshHandle swirlGpu = ensureGpuMesh(MESH_ROSE_SWIRL, 0.0f);
            if (swirlGpu != null) {
                float swGrow = Math.min(1f, ageSec / 0.55f);
                setRgbColor(cPrimary, env * 0.22f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy - 0.15, cz);
                GlStateManager.rotate(ageSec * 34f, 0f, 1f, 0f);
                GlStateManager.scale(1.16f, 0.35f + 0.65f * swGrow, 1.16f);
                VkEngine.get().drawStaticPacked48Mesh(swirlGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 4. 48 Swirling Crimson Rose Petals
            ResourceLocation rosePetalTex = resolveTexture(TEX_PATH + "rose_petal.png");
            if (rosePetalTex != null) {
                tm.bindTexture(rosePetalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cSoft, cGold, env * 0.94f, true);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    /**
     * Renders the authentic locally-extracted VALORANT 3D <b>Ayakashi (胧夜月华 / Yokai)</b> Finisher:
     * Giant Nine-Tailed Kitsune Mask + Glowing Spirit Moon + Ground Sigil + Swirling Foxfire Spirits.
     */
    public void renderAyakashi(double cx, double cy, double cz, float ageSec, float durationSec,
                               String chromaKey, boolean tintToPrimary,
                               int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.06f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            // 1. Expanding Yokai Ground Sigil Circle
            float waveT = Math.min(1f, p / 0.18f);
            float waveEase = 1f - (1f - waveT) * (1f - waveT) * (1f - waveT);
            ResourceLocation groundTex = resolveTexture(TEX_PATH + "yokai_ground.png");
            if (groundTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cPrimary, env * 0.85f);
                tm.bindTexture(groundTex);
                drawGroundQuad(cx, cy + 0.035, cz, 1.0f + waveEase * 5.6f, -ageSec * 0.35f);
            }

            // 2. Luminous Spirit Moon Billboard rising behind the Kitsune Mask
            ResourceLocation moonTex = resolveTexture(TEX_PATH + "yokai_moon.png");
            if (moonTex != null) {
                float moonRise = Math.min(1f, ageSec / 0.9f);
                float moonEase = 1f - (1f - moonRise) * (1f - moonRise);
                float moonRad = (1.2f + moonEase * 3.1f) * (0.5f + 0.5f * envOut);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(mixWhite(cPrimary, 0.45f), env * 0.78f);
                tm.bindTexture(moonTex);
                drawVerticalBillboard(cx, cy + 4.4 + moonEase * 0.6, cz, moonRad);
            }

            // 3. Giant 3D Nine-Tailed Kitsune Mask hovering majestically (all 4 official Riot chromas!)
            VkEngine.StaticMeshHandle maskGpu = ensureGpuMesh(MESH_YOKAI_MASK, 0.14f);
            ResourceLocation maskTex = resolveTexture(TEX_PATH + "yokai_mask_" + chromaKey + ".png");
            if (maskGpu != null && maskTex != null) {
                float popT = Math.min(1f, ageSec / 0.70f);
                float popEase = 1f - (1f - popT) * (1f - popT) * (1f - popT);
                float bob = (float) Math.sin(ageSec * 2.4f) * 0.14f;
                float sc = (0.35f + 0.68f * popEase) * (0.45f + 0.55f * envOut);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                setRgbColor(tintToPrimary ? mixWhite(cPrimary, 0.54f) : mixWhite(cSoft, 0.62f), env);
                tm.bindTexture(maskTex);
                float maskYaw = -90.0f + (float) Math.sin(ageSec * 1.15f) * 22.0f;
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.35 + bob, cz);
                GlStateManager.rotate(maskYaw, 0f, 1f, 0f);
                GlStateManager.scale(sc * 1.12f, sc * 1.12f, sc * 1.12f);
                VkEngine.get().drawStaticPacked48Mesh(maskGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();

                // Luminous spirit foxfire sheen pass on the Nine-Tailed Kitsune Mask
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cPrimary, env * 0.38f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.35 + bob, cz);
                GlStateManager.rotate(maskYaw, 0f, 1f, 0f);
                GlStateManager.scale(sc * 1.15f, sc * 1.15f, sc * 1.15f);
                VkEngine.get().drawStaticPacked48Mesh(maskGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 4. Swirling Spirit Foxfire Ribbons & Floating Spirit Embers
            VkEngine.StaticMeshHandle ribGpu = ensureGpuMesh(MESH_SPIRIT_RIBBONS, 0.0f);
            ResourceLocation ribTex = resolveTexture(TEX_PATH + "spirit_ribbon_vfx.png");
            if (ribGpu != null && ribTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                tm.bindTexture(ribTex);
                setRgbColor(cPrimary, env * 0.36f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.15, cz);
                GlStateManager.rotate(-ageSec * 36f, 0f, 1f, 0f);
                GlStateManager.scale(1.05f, 0.45f + 0.65f * waveEase, 1.05f);
                VkEngine.get().drawStaticPacked48Mesh(ribGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            ResourceLocation petalTex = resolveTexture(COMMON_PETAL_PATH);
            if (petalTex != null) {
                tm.bindTexture(petalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cSoft, cGold, env * 0.90f, false);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    /**
     * Renders the authentic locally-extracted VALORANT 3D <b>Kuronami (塑水宗 / Ninja)</b> Finisher:
     * Hovering Storm Water Orb + 3D Lightning Bolts + Water Crest Circle + Splash Waves.
     */
    public void renderKuronami(double cx, double cy, double cz, float ageSec, float durationSec,
                               int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.05f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            float waveT = Math.min(1f, p / 0.18f);
            float waveEase = 1f - (1f - waveT) * (1f - waveT) * (1f - waveT);

            // 1. Kuronami Water Crest Ground Decal + Ripple Ring
            ResourceLocation logoTex = resolveTexture(TEX_PATH + "kuronami_logo.png");
            if (logoTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cPrimary, env * 0.85f);
                tm.bindTexture(logoTex);
                drawGroundQuad(cx, cy + 0.03, cz, 1.1f + waveEase * 5.2f, ageSec * 0.22f);
            }
            ResourceLocation ripTex = resolveTexture(TEX_PATH + "kuronami_ripple.png");
            if (ripTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                float ripCycle = (ageSec * 0.9f) % 1.0f;
                setRgbColor(cSoft, env * (1f - ripCycle) * 0.75f);
                tm.bindTexture(ripTex);
                drawGroundQuad(cx, cy + 0.05, cz, 1.0f + ripCycle * 6.4f, -ageSec * 0.4f);
            }

            // 2. Giant Hovering Storm Water Orb (Finisher_Ninja_FlippedSphere_SM)
            VkEngine.StaticMeshHandle sphereGpu = ensureGpuMesh(MESH_KURONAMI_SPHERE, 0.20f);
            ResourceLocation waterTex = resolveTexture(TEX_PATH + "kuronami_water.png");
            if (sphereGpu != null && waterTex != null) {
                float orbRise = Math.min(1f, ageSec / 0.65f);
                float orbEase = 1f - (1f - orbRise) * (1f - orbRise) * (1f - orbRise);
                float pulse = 1.0f + 0.06f * (float) Math.sin(ageSec * 6.5f);
                float orbSc = (0.30f + 0.85f * orbEase) * pulse * (0.45f + 0.55f * envOut);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                setRgbColor(mixWhite(cPrimary, 0.48f), env * 0.90f);
                tm.bindTexture(waterTex);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 2.85 + (float) Math.sin(ageSec * 2.5f) * 0.16f, cz);
                GlStateManager.rotate(ageSec * 42f, 0f, 1f, 0f);
                GlStateManager.rotate(ageSec * 18f, 1f, 0f, 0f);
                GlStateManager.scale(orbSc, orbSc, orbSc);
                VkEngine.get().drawStaticPacked48Mesh(sphereGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();

                // Outer luminous water halo shell
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cSoft, env * 0.32f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 2.85, cz);
                GlStateManager.rotate(-ageSec * 58f, 0f, 1f, 0f);
                GlStateManager.scale(orbSc * 1.18f, orbSc * 1.18f, orbSc * 1.18f);
                VkEngine.get().drawStaticPacked48Mesh(sphereGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 3. Real 3D Storm Lightning Bolts (Finisher_Ninja_Lighting_D & E)
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GlStateManager.depthMask(false);
            if (waterTex != null) tm.bindTexture(waterTex);
            float flash1 = (float) Math.pow(Math.max(0.0, Math.sin(ageSec * 9.5)), 4.0);
            float flash2 = (float) Math.pow(Math.max(0.0, Math.sin(ageSec * 11.2 + 1.9)), 4.0);
            VkEngine.StaticMeshHandle bolt1 = ensureGpuMesh(MESH_KURONAMI_BOLT1, 0.0f);
            if (bolt1 != null && (flash1 > 0.08f || ageSec < 0.75f)) {
                float a = Math.max(flash1, ageSec < 0.75f ? (1f - ageSec / 0.75f) : 0f) * env * 0.92f;
                setRgbColor(mixWhite(cSoft, 0.55f), a);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.1, cz);
                GlStateManager.rotate(ageSec * 25f, 0f, 1f, 0f);
                GlStateManager.scale(1.05f, 1.35f, 1.05f);
                VkEngine.get().drawStaticPacked48Mesh(bolt1, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }
            VkEngine.StaticMeshHandle bolt2 = ensureGpuMesh(MESH_KURONAMI_BOLT2, 0.0f);
            if (bolt2 != null && (flash2 > 0.08f || (ageSec > 0.2f && ageSec < 1.1f))) {
                float a = Math.max(flash2, ageSec < 1.1f ? 0.65f : 0f) * env * 0.85f;
                setRgbColor(cPrimary, a);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.1, cz);
                GlStateManager.rotate(-ageSec * 32f + 135f, 0f, 1f, 0f);
                GlStateManager.scale(1.1f, 1.45f, 1.1f);
                VkEngine.get().drawStaticPacked48Mesh(bolt2, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 4. Water Splash Ring + Falling Rain Drops
            VkEngine.StaticMeshHandle splashGpu = ensureGpuMesh(MESH_KURONAMI_SPLASH, 0.0f);
            if (splashGpu != null && ageSec < 2.4f) {
                float st = ageSec / 2.4f;
                setRgbColor(cSoft, (1f - st) * (1f - st) * 0.65f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.08, cz);
                GlStateManager.rotate(ageSec * 65f, 0f, 1f, 0f);
                GlStateManager.scale(0.8f + st * 1.8f, 1.0f, 0.8f + st * 1.8f);
                VkEngine.get().drawStaticPacked48Mesh(splashGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            ResourceLocation petalTex = resolveTexture(COMMON_PETAL_PATH);
            if (petalTex != null) {
                tm.bindTexture(petalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cSoft, cGold, env * 0.82f, false);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    /**
     * Renders the authentic locally-extracted VALORANT 3D <b>Reaver (掠夺印象 / Soulstealer)</b> Finisher:
     * 28-bone Skeletally Animated Abyssal Claw + Gothic Rune Ring + Soul Cylinder + Smoke Pillar.
     */
    public void renderReaver(double cx, double cy, double cz, float ageSec, float durationSec,
                             int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.06f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            float grow = Math.min(1f, ageSec / 0.55f);
            float growEase = 1f - (1f - grow) * (1f - grow) * (1f - grow);

            // 1. Gothic Abyssal Outer Ring & Ground Runes
            ResourceLocation runesTex = resolveTexture(TEX_PATH + "reaver_runes.png");
            VkEngine.StaticMeshHandle ringGpu = ensureGpuMesh(MESH_REAVER_RING, 0.0f);
            if (ringGpu != null && runesTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cPrimary, env * 0.80f);
                tm.bindTexture(runesTex);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.05, cz);
                GlStateManager.rotate(ageSec * 22f, 0f, 1f, 0f);
                float rSc = 0.45f + 0.95f * growEase;
                GlStateManager.scale(rSc, 1.0f, rSc);
                VkEngine.get().drawStaticPacked48Mesh(ringGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            // 2. 28-Bone Skeletally Animated Giant Abyssal Claw (SK_Soulstealer_BigArm + Anim_Soulstealer_Arm_Grab!)
            SkinnedRig armRig = extraRigs.get("reaver");
            ResourceLocation handTex = resolveTexture(TEX_PATH + "reaver_hand.png");
            if (armRig != null && handTex != null) {
                skinRigAtTime(armRig, Math.min(armRig.anim.duration, ageSec));
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                setRgbColor(mixWhite(cPrimary, 0.30f), env);
                tm.bindTexture(handTex);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 3.45 - 1.2 * (1f - envOut), cz);
                GlStateManager.rotate(ageSec * 14f, 0f, 1f, 0f);
                GlStateManager.scale(2.25f, 2.25f, 2.25f);
                submitSkinnedRigPrim(armRig, 0, 0.14f);
                GlStateManager.popMatrix();

                // Ghostly abyssal rim highlight pass on the giant claw
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cSoft, env * 0.26f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 3.45 - 1.2 * (1f - envOut), cz);
                GlStateManager.rotate(ageSec * 14f, 0f, 1f, 0f);
                GlStateManager.scale(2.30f, 2.30f, 2.30f);
                submitSkinnedRigPrim(armRig, 0, 0.0f);
                GlStateManager.popMatrix();
            }

            // 3. Swirling Soul Energy Cylinder & Abyssal Smoke Pillar (subtle mist so the giant claw dominates!)
            ResourceLocation ribTex = resolveTexture(TEX_PATH + "spirit_ribbon_vfx.png");
            if (ribTex != null) tm.bindTexture(ribTex);
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GlStateManager.depthMask(false);

            VkEngine.StaticMeshHandle cylGpu = ensureGpuMesh(MESH_REAVER_CYLINDER, 0.0f);
            if (cylGpu != null) {
                setRgbColor(cPrimary, env * 0.18f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.04, cz);
                GlStateManager.rotate(-ageSec * 45f, 0f, 1f, 0f);
                GlStateManager.scale(1.12f, 0.35f + 0.85f * growEase, 1.12f);
                VkEngine.get().drawStaticPacked48Mesh(cylGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            VkEngine.StaticMeshHandle pilGpu = ensureGpuMesh(MESH_REAVER_PILLAR, 0.0f);
            if (pilGpu != null) {
                setRgbColor(cSoft, env * 0.12f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.04, cz);
                GlStateManager.rotate(ageSec * 28f, 0f, 1f, 0f);
                GlStateManager.scale(1.25f, 0.35f + 0.75f * growEase, 1.25f);
                VkEngine.get().drawStaticPacked48Mesh(pilGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            ResourceLocation petalTex = resolveTexture(COMMON_PETAL_PATH);
            if (petalTex != null) {
                tm.bindTexture(petalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cSoft, cGold, env * 0.85f, false);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    /**
     * Renders the authentic locally-extracted VALORANT 3D <b>Singularity (奇点 / Afterglow)</b> Finisher:
     * 27-bone Skeletally Animated Collapsing Black-Hole Monolith + Event Horizon Sphere + Gravity Flash.
     */
    public void renderSingularity(double cx, double cy, double cz, float ageSec, float durationSec,
                                  int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.06f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            // 1. 27-Bone Skeletally Animated Singularity Monolith Pillars (Afterglow_Finisher_Skelmesh + Props_Anim)
            SkinnedRig coreRig = extraRigs.get("singularity");
            ResourceLocation coreTex = resolveTexture(TEX_PATH + "singularity_core.png");
            if (coreRig != null && coreTex != null) {
                skinRigAtTime(coreRig, Math.min(coreRig.anim.duration, ageSec));
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.15, cz);
                GlStateManager.rotate(ageSec * 24f, 0f, 1f, 0f);
                float sc = 1.18f * (0.45f + 0.55f * envOut);
                GlStateManager.scale(sc, sc, sc);

                // Prim 1 (opaque shards) + Prim 0 (translucent energy)
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                setRgbColor(mixWhite(cPrimary, 0.35f), env);
                tm.bindTexture(coreTex);
                if (coreRig.mesh.primIndices.length > 1) {
                    submitSkinnedRigPrim(coreRig, 1, 0.25f);
                }
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cSoft, env * 0.78f);
                submitSkinnedRigPrim(coreRig, 0, 0.0f);
                GlStateManager.popMatrix();
            }

            // 2. Event Horizon Black Hole Core + Blazing Accretion Corona + Gravitational Flash
            VkEngine.StaticMeshHandle orbGpu = ensureGpuMesh(MESH_SINGULARITY_ORB, 0.0f);
            if (orbGpu != null) {
                float pulse = 1.0f + 0.14f * (float) Math.sin(ageSec * 8.0f);
                float orbSc = 0.22f * pulse * (0.4f + 0.6f * envOut);
                GlStateManager.disableTexture2D();
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                GlStateManager.color(0.02f, 0.01f, 0.06f, env * 0.98f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 2.75, cz);
                GlStateManager.rotate(ageSec * 70f, 0f, 1f, 0f);
                GlStateManager.scale(orbSc, orbSc, orbSc);
                VkEngine.get().drawStaticPacked48Mesh(orbGpu, GL11.GL_TRIANGLES, false, false);
                GlStateManager.popMatrix();

                // Accretion corona glow (violet + cyan outer halo)
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cPrimary, env * 0.55f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 2.75, cz);
                GlStateManager.rotate(-ageSec * 90f, 1f, 1f, 0f);
                GlStateManager.scale(orbSc * 1.38f, orbSc * 1.38f, orbSc * 1.38f);
                VkEngine.get().drawStaticPacked48Mesh(orbGpu, GL11.GL_TRIANGLES, false, false);
                GlStateManager.popMatrix();

                setRgbColor(cGold, env * 0.34f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 2.75, cz);
                GlStateManager.rotate(ageSec * 65f, 0f, 1f, 1f);
                GlStateManager.scale(orbSc * 1.72f, orbSc * 0.42f, orbSc * 1.72f);
                VkEngine.get().drawStaticPacked48Mesh(orbGpu, GL11.GL_TRIANGLES, false, false);
                GlStateManager.popMatrix();
                GlStateManager.enableTexture2D();
            }

            VkEngine.StaticMeshHandle flashGpu = ensureGpuMesh(MESH_SINGULARITY_FLASH, 0.0f);
            ResourceLocation ribTex = resolveTexture(TEX_PATH + "spirit_ribbon_vfx.png");
            if (flashGpu != null && ribTex != null && ageSec < 2.2f) {
                float ft = ageSec / 2.2f;
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                tm.bindTexture(ribTex);
                setRgbColor(cSoft, (1f - ft) * (1f - ft) * 0.65f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 2.75, cz);
                GlStateManager.rotate(ageSec * 120f, 0f, 1f, 0f);
                float fs = 0.4f + ft * 1.6f;
                GlStateManager.scale(fs, fs, fs);
                VkEngine.get().drawStaticPacked48Mesh(flashGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            ResourceLocation petalTex = resolveTexture(COMMON_PETAL_PATH);
            if (petalTex != null) {
                tm.bindTexture(petalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cSoft, cGold, env * 0.85f, false);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    /**
     * Renders the authentic locally-extracted VALORANT 3D <b>Elderflame (至尊龙炎 / Dragon)</b> Finisher:
     * 7-bone Skeletally Animated Roaring Fire Dragon Head + Flame Vortex + Volcanic Cinders.
     */
    public void renderElderflame(double cx, double cy, double cz, float ageSec, float durationSec,
                                 int cPrimary, int cSoft, int cGold) {
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        float p = clamp01(ageSec / Math.max(0.01f, durationSec));
        float envIn = Math.min(1f, p / 0.06f);
        float envOut = p > 0.78f ? clamp01(1f - (p - 0.78f) / 0.22f) : 1f;
        float env = envIn * envOut * envOut;
        if (env <= 0.005f) return;

        TextureManager tm = mc.getTextureManager();
        beginWorldMeshPass();
        try {
            // 1. Scorched Circular Flame Ground Portal (radial alpha feathered, zero rectangular edges!)
            ResourceLocation portalTex = resolveTexture(TEX_PATH + "dragon_portal.png");
            ResourceLocation fireTex = resolveTexture(TEX_PATH + "dragon_fire.png");
            if (portalTex != null) {
                float wt = Math.min(1f, p / 0.16f);
                float we = 1f - (1f - wt) * (1f - wt);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                setRgbColor(cPrimary, env * 0.92f);
                tm.bindTexture(portalTex);
                drawGroundQuad(cx, cy + 0.04, cz, 1.4f + we * 5.2f, ageSec * 0.55f);
            }

            // 2. 7-Bone Skeletally Animated Towering Elderflame Dragon Head!
            SkinnedRig dragonRig = extraRigs.get("dragon");
            ResourceLocation headTex = resolveTexture(TEX_PATH + "dragon_head.png");
            if (dragonRig != null && headTex != null) {
                skinRigAtTime(dragonRig, Math.min(dragonRig.anim.duration, ageSec));
                float swoopT = Math.min(1f, ageSec / 0.60f);
                float swoopEase = 1f - (1f - swoopT) * (1f - swoopT) * (1f - swoopT);
                float dScale = 11.5f * (0.55f + 0.45f * swoopEase) * (0.45f + 0.55f * envOut);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager.depthMask(true);
                setRgbColor(mixWhite(cPrimary, 0.52f), env);
                tm.bindTexture(headTex);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.25 + (1f - swoopEase) * 2.5, cz);
                GlStateManager.rotate(ageSec * 20f, 0f, 1f, 0f);
                GlStateManager.scale(dScale, dScale, dScale);
                submitSkinnedRigPrim(dragonRig, 0, 0.18f);
                GlStateManager.popMatrix();
            }

            // 3. Swirling Dragonfire Vortex Column & Embers
            VkEngine.StaticMeshHandle swirlGpu = ensureGpuMesh(MESH_ROSE_SWIRL, 0.0f);
            if (swirlGpu != null && fireTex != null) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.depthMask(false);
                tm.bindTexture(fireTex);
                setRgbColor(cPrimary, env * 0.48f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.05, cz);
                GlStateManager.rotate(ageSec * 72f, 0f, 1f, 0f);
                GlStateManager.scale(1.25f, 1.15f, 1.25f);
                VkEngine.get().drawStaticPacked48Mesh(swirlGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();

                setRgbColor(cGold, env * 0.34f);
                GlStateManager.pushMatrix();
                GlStateManager.translate(cx, cy + 0.05, cz);
                GlStateManager.rotate(-ageSec * 52f + 90f, 0f, 1f, 0f);
                GlStateManager.scale(0.88f, 1.35f, 0.88f);
                VkEngine.get().drawStaticPacked48Mesh(swirlGpu, GL11.GL_TRIANGLES, false, true);
                GlStateManager.popMatrix();
            }

            ResourceLocation petalTex = resolveTexture(COMMON_PETAL_PATH);
            if (petalTex != null) {
                tm.bindTexture(petalTex);
                drawFloatingTexturedPetals(cx, cy, cz, ageSec, cPrimary, cGold, cSoft, env * 0.92f, false);
            }
        } finally {
            endWorldMeshPass();
        }
    }

    public void skinRigAtTime(SkinnedRig rig, float timeSec) {
        if (rig == null) return;
        float clamped = Math.max(0f, Math.min(rig.anim.duration, timeSec));
        if (Math.abs(clamped - rig.lastTime) < 0.002f) return;
        rig.lastTime = clamped;
        skinGeneric(rig.mesh, rig.anim, clamped, rig.interpMats, rig.skinnedPos, rig.skinnedNorm);
    }

    private static void skinGeneric(SkinnedLotusData mesh, BakedSkinAnim anim, float clamped,
                                    float[] dst, float[] outP, float[] outN) {
        int fc = anim.frameCount;
        int jc = anim.jointCount;
        float fPos = anim.duration > 1e-5f ? (clamped / anim.duration) * (fc - 1) : 0f;
        int i0 = Math.max(0, Math.min(fc - 1, (int) fPos));
        int i1 = Math.min(fc - 1, i0 + 1);
        float alpha = fPos - i0;
        float invA = 1f - alpha;
        int stride = jc * 12;
        int b0 = i0 * stride;
        int b1 = i1 * stride;
        float[] src = anim.skinMats;
        if (i0 == i1 || alpha < 1e-4f) {
            System.arraycopy(src, b0, dst, 0, stride);
        } else {
            for (int k = 0; k < stride; k++) dst[k] = src[b0 + k] * invA + src[b1 + k] * alpha;
        }
        int vc = mesh.vertexCount;
        float[] bv = mesh.bindVerts;
        byte[] js = mesh.joints;
        float[] ws = mesh.weights;
        for (int i = 0; i < vc; i++) {
            int b8 = i * 8, j4 = i * 4;
            float vx = bv[b8], vy = bv[b8 + 1], vz = bv[b8 + 2];
            float nx = bv[b8 + 3], ny = bv[b8 + 4], nz = bv[b8 + 5];
            float px = 0f, py = 0f, pz = 0f, rnx = 0f, rny = 0f, rnz = 0f;
            for (int k = 0; k < 4; k++) {
                float w = ws[j4 + k];
                if (w <= 1e-4f) break;
                int m = (js[j4 + k] & 0xFF) * 12;
                px  += (dst[m] * vx + dst[m + 1] * vy + dst[m + 2] * vz + dst[m + 3]) * w;
                py  += (dst[m + 4] * vx + dst[m + 5] * vy + dst[m + 6] * vz + dst[m + 7]) * w;
                pz  += (dst[m + 8] * vx + dst[m + 9] * vy + dst[m + 10] * vz + dst[m + 11]) * w;
                rnx += (dst[m] * nx + dst[m + 1] * ny + dst[m + 2] * nz) * w;
                rny += (dst[m + 4] * nx + dst[m + 5] * ny + dst[m + 6] * nz) * w;
                rnz += (dst[m + 8] * nx + dst[m + 9] * ny + dst[m + 10] * nz) * w;
            }
            float nl = (float) Math.sqrt(rnx * rnx + rny * rny + rnz * rnz);
            if (nl > 1e-5f) { float inv = 1f / nl; rnx *= inv; rny *= inv; rnz *= inv; }
            int p3 = i * 3;
            outP[p3] = px; outP[p3 + 1] = py; outP[p3 + 2] = pz;
            outN[p3] = rnx; outN[p3 + 1] = rny; outN[p3 + 2] = rnz;
        }
    }

    private void submitSkinnedRigPrim(SkinnedRig rig, int primIdx, float shaderFlag) {
        if (rig == null || primIdx >= rig.mesh.primIndices.length) return;
        int[] indices = rig.mesh.primIndices[primIdx];
        int count = indices.length;
        if (count <= 0) return;
        if (packBuf == null || packBufMaxVerts < count) {
            if (packBuf != null) MemoryUtil.memFree(packBuf);
            packBufMaxVerts = Math.max(count, 20000);
            packBuf = MemoryUtil.memAlloc(packBufMaxVerts * 48);
        }
        long base = MemoryUtil.memAddress(packBuf);
        float[] sp = rig.skinnedPos;
        float[] sn = rig.skinnedNorm;
        float[] bv = rig.mesh.bindVerts;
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
        VkEngine.get().drawPacked48Buffer(packBuf, GL11.GL_TRIANGLES, count, false, true);
    }

    private static void drawVerticalBillboard(double cx, double cy, double cz, float radius) {
        Minecraft mc = Minecraft.getMinecraft();
        float yaw = mc != null && mc.getRenderManager() != null ? mc.getRenderManager().playerViewY : 0f;
        double rad = Math.toRadians(yaw);
        double rx = Math.cos(rad) * radius;
        double rz = Math.sin(rad) * radius;
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        wr.pos(cx - rx, cy - radius, cz - rz).tex(0.0, 1.0).endVertex();
        wr.pos(cx + rx, cy - radius, cz + rz).tex(1.0, 1.0).endVertex();
        wr.pos(cx + rx, cy + radius, cz + rz).tex(1.0, 0.0).endVertex();
        wr.pos(cx - rx, cy + radius, cz - rz).tex(0.0, 0.0).endVertex();
        Tessellator.getInstance().draw();
    }

    // ==================== 79-Bone Lotus LBS Skinning ====================

    public void skinLotusAtTime(float timeSec) {
        if (lotusMesh == null || lotusAnim == null) return;
        float clamped = Math.max(0f, Math.min(lotusAnim.duration, timeSec));
        if (Math.abs(clamped - lastSkinnedTime) < 0.002f) return;
        lastSkinnedTime = clamped;

        int fc = lotusAnim.frameCount;
        int jc = lotusAnim.jointCount;
        float fPos = lotusAnim.duration > 1e-5f ? (clamped / lotusAnim.duration) * (fc - 1) : 0f;
        int i0 = Math.max(0, Math.min(fc - 1, (int) fPos));
        int i1 = Math.min(fc - 1, i0 + 1);
        float alpha = fPos - i0;
        float invA = 1f - alpha;

        int stride = jc * 12;
        int b0 = i0 * stride;
        int b1 = i1 * stride;
        float[] src = lotusAnim.skinMats;
        float[] dst = interpMats;
        if (i0 == i1 || alpha < 1e-4f) {
            System.arraycopy(src, b0, dst, 0, stride);
        } else {
            for (int k = 0; k < stride; k++) {
                dst[k] = src[b0 + k] * invA + src[b1 + k] * alpha;
            }
        }

        int vc = lotusMesh.vertexCount;
        float[] bv = lotusMesh.bindVerts;
        byte[] js = lotusMesh.joints;
        float[] ws = lotusMesh.weights;
        float[] outP = skinnedPos;
        float[] outN = skinnedNorm;
        for (int i = 0; i < vc; i++) {
            int b8 = i * 8;
            int j4 = i * 4;
            float vx = bv[b8],     vy = bv[b8 + 1], vz = bv[b8 + 2];
            float nx = bv[b8 + 3], ny = bv[b8 + 4], nz = bv[b8 + 5];

            float w0 = ws[j4];
            int m0 = (js[j4] & 0xFF) * 12;
            float px = (dst[m0] * vx + dst[m0 + 1] * vy + dst[m0 + 2] * vz + dst[m0 + 3]) * w0;
            float py = (dst[m0 + 4] * vx + dst[m0 + 5] * vy + dst[m0 + 6] * vz + dst[m0 + 7]) * w0;
            float pz = (dst[m0 + 8] * vx + dst[m0 + 9] * vy + dst[m0 + 10] * vz + dst[m0 + 11]) * w0;
            float rnx = (dst[m0] * nx + dst[m0 + 1] * ny + dst[m0 + 2] * nz) * w0;
            float rny = (dst[m0 + 4] * nx + dst[m0 + 5] * ny + dst[m0 + 6] * nz) * w0;
            float rnz = (dst[m0 + 8] * nx + dst[m0 + 9] * ny + dst[m0 + 10] * nz) * w0;

            float w1 = ws[j4 + 1];
            if (w1 > 1e-4f) {
                int m1 = (js[j4 + 1] & 0xFF) * 12;
                px += (dst[m1] * vx + dst[m1 + 1] * vy + dst[m1 + 2] * vz + dst[m1 + 3]) * w1;
                py += (dst[m1 + 4] * vx + dst[m1 + 5] * vy + dst[m1 + 6] * vz + dst[m1 + 7]) * w1;
                pz += (dst[m1 + 8] * vx + dst[m1 + 9] * vy + dst[m1 + 10] * vz + dst[m1 + 11]) * w1;
                rnx += (dst[m1] * nx + dst[m1 + 1] * ny + dst[m1 + 2] * nz) * w1;
                rny += (dst[m1 + 4] * nx + dst[m1 + 5] * ny + dst[m1 + 6] * nz) * w1;
                rnz += (dst[m1 + 8] * nx + dst[m1 + 9] * ny + dst[m1 + 10] * nz) * w1;

                float w2 = ws[j4 + 2];
                if (w2 > 1e-4f) {
                    int m2 = (js[j4 + 2] & 0xFF) * 12;
                    px += (dst[m2] * vx + dst[m2 + 1] * vy + dst[m2 + 2] * vz + dst[m2 + 3]) * w2;
                    py += (dst[m2 + 4] * vx + dst[m2 + 5] * vy + dst[m2 + 6] * vz + dst[m2 + 7]) * w2;
                    pz += (dst[m2 + 8] * vx + dst[m2 + 9] * vy + dst[m2 + 10] * vz + dst[m2 + 11]) * w2;
                    rnx += (dst[m2] * nx + dst[m2 + 1] * ny + dst[m2 + 2] * nz) * w2;
                    rny += (dst[m2 + 4] * nx + dst[m2 + 5] * ny + dst[m2 + 6] * nz) * w2;
                    rnz += (dst[m2 + 8] * nx + dst[m2 + 9] * ny + dst[m2 + 10] * nz) * w2;

                    float w3 = ws[j4 + 3];
                    if (w3 > 1e-4f) {
                        int m3 = (js[j4 + 3] & 0xFF) * 12;
                        px += (dst[m3] * vx + dst[m3 + 1] * vy + dst[m3 + 2] * vz + dst[m3 + 3]) * w3;
                        py += (dst[m3 + 4] * vx + dst[m3 + 5] * vy + dst[m3 + 6] * vz + dst[m3 + 7]) * w3;
                        pz += (dst[m3 + 8] * vx + dst[m3 + 9] * vy + dst[m3 + 10] * vz + dst[m3 + 11]) * w3;
                        rnx += (dst[m3] * nx + dst[m3 + 1] * ny + dst[m3 + 2] * nz) * w3;
                        rny += (dst[m3 + 4] * nx + dst[m3 + 5] * ny + dst[m3 + 6] * nz) * w3;
                        rnz += (dst[m3 + 8] * nx + dst[m3 + 9] * ny + dst[m3 + 10] * nz) * w3;
                    }
                }
            }

            float nl = (float) Math.sqrt(rnx * rnx + rny * rny + rnz * rnz);
            if (nl > 1e-5f) {
                float inv = 1f / nl;
                rnx *= inv; rny *= inv; rnz *= inv;
            }
            int p3 = i * 3;
            outP[p3] = px; outP[p3 + 1] = py; outP[p3 + 2] = pz;
            outN[p3] = rnx; outN[p3 + 1] = rny; outN[p3 + 2] = rnz;
        }
    }

    /** Returns live skinned vertex positions for test verification. */
    public float[] getSkinnedPositions() {
        return skinnedPos;
    }

    private void submitSkinnedLotusPrim(int primIdx, float shaderFlag) {
        if (lotusMesh == null || primIdx >= lotusMesh.primIndices.length) return;
        int[] indices = lotusMesh.primIndices[primIdx];
        int count = indices.length;
        if (count <= 0) return;
        if (packBuf == null || packBufMaxVerts < count) {
            if (packBuf != null) MemoryUtil.memFree(packBuf);
            packBufMaxVerts = Math.max(count, 20000);
            packBuf = MemoryUtil.memAlloc(packBufMaxVerts * 48);
        }
        long base = MemoryUtil.memAddress(packBuf);
        float[] sp = skinnedPos;
        float[] sn = skinnedNorm;
        float[] bv = lotusMesh.bindVerts;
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
        VkEngine.get().drawPacked48Buffer(packBuf, GL11.GL_TRIANGLES, count, false, true);
    }

    // ==================== Static GPU Upload & Helpers ====================

    private VkEngine.StaticMeshHandle ensureGpuMesh(String resPath, float shaderFlag) {
        VkEngine.StaticMeshHandle cached = gpuMeshes.get(resPath);
        if (cached != null) return cached;
        StaticMeshData data = staticMeshes.get(resPath);
        if (data == null || !VkEngine.get().isReady()) return null;

        int triVerts = data.indexCount;
        ByteBuffer packed = MemoryUtil.memAlloc(triVerts * 48);
        try {
            long base = MemoryUtil.memAddress(packed);
            float[] v = data.vertices;
            int[] idx = data.indices;
            for (int i = 0; i < triVerts; i++) {
                int vi = idx[i] * 8;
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
                MemoryUtil.memPutFloat(d + 44, shaderFlag);
            }
            VkEngine.StaticMeshHandle handle = VkEngine.get().uploadStaticPacked48Mesh(packed, triVerts);
            if (handle != null) gpuMeshes.put(resPath, handle);
            return handle;
        } finally {
            MemoryUtil.memFree(packed);
        }
    }

    private static void drawGroundQuad(double cx, double cy, double cz, float radius, float rotRad) {
        double c = Math.cos(rotRad) * radius;
        double s = Math.sin(rotRad) * radius;
        // 4 rotated square corners
        double x0 = cx - c - s, z0 = cz - c + s;
        double x1 = cx + c - s, z1 = cz - c - s;
        double x2 = cx + c + s, z2 = cz + c - s;
        double x3 = cx - c + s, z3 = cz + c + s;
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        wr.pos(x0, cy, z0).tex(0.0, 0.0).endVertex();
        wr.pos(x1, cy, z1).tex(1.0, 0.0).endVertex();
        wr.pos(x2, cy, z2).tex(1.0, 1.0).endVertex();
        wr.pos(x3, cy, z3).tex(0.0, 1.0).endVertex();
        Tessellator.getInstance().draw();
    }

    private static void drawFloatingTexturedPetals(double cx, double cy, double cz, float ageSec,
                                                   int cPrimary, int cSoft, int cGold, float alpha, boolean roseStyle) {
        if (alpha <= 0.01f) return;
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, roseStyle ? GL11.GL_ONE_MINUS_SRC_ALPHA : GL11.GL_ONE);
        GlStateManager.depthMask(false);
        GlStateManager.color(1f, 1f, 1f, 1f);

        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
        float p = ageSec / 6.2f;
        for (int i = 0; i < 48; i++) {
            boolean rising = (i % 2 == 0);
            double phase = (i * 0.6180339887) % 1.0;
            double ang = i * 2.17 + ageSec * (rising ? 0.55 : 0.28) + Math.sin(ageSec * 1.4 + i) * 0.35;
            double rad = rising
                    ? (0.75 + (i % 7) * 0.42 + p * 1.8)
                    : (1.4 + (i % 9) * 0.64);
            double py = rising
                    ? (cy + 0.35 + ((p * 1.35 + phase) % 1.0) * 7.8)
                    : (cy + 0.25 + (1.0 - ((p * 0.85 + phase) % 1.0)) * 7.2);
            double px = cx + Math.cos(ang) * rad;
            double pz = cz + Math.sin(ang) * rad;
            double w = roseStyle ? (0.16 + (i % 3) * 0.05) : (0.12 + (i % 3) * 0.045);
            double h = roseStyle ? w : (w * 1.75);
            double tumble = ageSec * 2.2 + i * 1.37;
            double ux = Math.cos(tumble) * w, uy = Math.sin(tumble) * w * 0.55, uz = Math.sin(ang) * w * 0.7;
            double vx = -Math.sin(tumble) * h * 0.45, vy = Math.cos(tumble * 0.7) * h, vz = Math.cos(ang) * h * 0.5;

            int col = (i % 5 == 0) ? cGold : ((i % 2 == 0) ? cSoft : cPrimary);
            float r = ((col >> 16) & 255) / 255f;
            float g = ((col >> 8) & 255) / 255f;
            float b = (col & 255) / 255f;

            wr.pos(px - ux - vx, py - uy - vy, pz - uz - vz).tex(0.0, 1.0).color(r, g, b, alpha).endVertex();
            wr.pos(px + ux - vx, py + uy - vy, pz + uz - vz).tex(1.0, 1.0).color(r, g, b, alpha).endVertex();
            wr.pos(px + ux + vx, py + uy + vy, pz + uz + vz).tex(1.0, 0.0).color(r, g, b, alpha).endVertex();
            wr.pos(px - ux + vx, py - uy + vy, pz - uz + vz).tex(0.0, 0.0).color(r, g, b, alpha).endVertex();
        }
        Tessellator.getInstance().draw();
    }

    private void beginWorldMeshPass() {
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.disableCull();
        GlStateManager.disableLighting();
        GlStateManager.disableAlpha();
    }

    private void endWorldMeshPass() {
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private ResourceLocation resolveTexture(String resourcePath) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (tm != boundTexManager) {
            textures.clear();
            boundTexManager = tm;
        }
        ResourceLocation cached = textures.get(resourcePath);
        if (cached != null) return cached;
        try (InputStream is = ValorantFinisherModel.class.getResourceAsStream(resourcePath)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            String key = "meow_valfin_" + Integer.toHexString(resourcePath.hashCode());
            ResourceLocation loc = tm.getDynamicTextureLocation(key, dyn);
            textures.put(resourcePath, loc);
            return loc;
        } catch (Throwable t) {
            System.err.println("[MeowClient][ValorantFinisher] Failed to load texture " + resourcePath + ": " + t.getMessage());
            return null;
        }
    }

    private static void setRgbColor(int argb, float alpha) {
        float r = ((argb >> 16) & 255) / 255f;
        float g = ((argb >> 8) & 255) / 255f;
        float b = (argb & 255) / 255f;
        GlStateManager.color(r, g, b, clamp01(alpha));
    }

    private static int mixWhite(int argb, float whiteFactor) {
        int r = (argb >> 16) & 255;
        int g = (argb >> 8) & 255;
        int b = argb & 255;
        r = Math.min(255, Math.round(r + (255 - r) * whiteFactor));
        g = Math.min(255, Math.round(g + (255 - g) * whiteFactor));
        b = Math.min(255, Math.round(b + (255 - b) * whiteFactor));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
