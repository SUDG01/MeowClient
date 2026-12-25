package cn.sux1ng.client.render.model;

import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java 96-bone Linear Blend Skinning (LBS) renderer for authentic locally-extracted
 * VALORANT first-person agent arms (<b>Jett / Wushu</b> and <b>Omen / Wraith</b>), plus:
 * <ul>
 *   <li>Elbow-to-Hand vector-aligned Minecraft forearm rendering (zero sideways clipping through blades)</li>
 *   <li>Framerate-independent analytic 3D weapon motion ribbon trails</li>
 *   <li>Additive camera-facing 3D VFX billboard sprites (foxfire wisps, VCT golden sparks)</li>
 * </ul>
 */
public final class ValArmsModel {

    public static final int BONE_R_WEAPON = 0;
    public static final int BONE_L_WEAPON = 1;
    public static final int BONE_R_HAND   = 2;
    public static final int BONE_L_HAND   = 3;
    public static final int BONE_R_ELBOW  = 4;
    public static final int BONE_L_ELBOW  = 5;

    public static final String JETT_MESH_RESOURCE = "/assets/meowclient/valorant/arms/jett_arms.mkm";
    public static final String OMEN_MESH_RESOURCE = "/assets/meowclient/valorant/arms/omen_arms.mkm";
    public static final String JETT_TEX_RESOURCE  = "/assets/meowclient/valorant/arms/jett_arms.png";
    public static final String OMEN_TEX_RESOURCE  = "/assets/meowclient/valorant/arms/omen_arms.png";

    public static final String VFX_YOKAI_TRAIL   = "/assets/meowclient/valorant/vfx/yokai_trail.png";
    public static final String VFX_YOKAI_FLAME   = "/assets/meowclient/valorant/vfx/yokai_flame.png";
    public static final String VFX_CHAMP24_TRAIL = "/assets/meowclient/valorant/vfx/champ24_trail.png";
    public static final String VFX_CHAMP24_SPARK = "/assets/meowclient/valorant/vfx/champ24_spark.png";

    public enum HandStyle {
        JETT_ARMS("JettArms"),
        OMEN_ARMS("OmenArms"),
        MC_BOTH("MCBoth"),
        OFF("Off");

        public final String modeName;

        HandStyle(String modeName) {
            this.modeName = modeName;
        }

        public static String[] modeNames() {
            HandStyle[] vals = values();
            String[] out = new String[vals.length];
            for (int i = 0; i < vals.length; i++) out[i] = vals[i].modeName;
            return out;
        }

        public static HandStyle fromModeName(String name) {
            if (name != null) {
                for (HandStyle s : values()) {
                    if (s.modeName.equalsIgnoreCase(name)) return s;
                }
            }
            return JETT_ARMS;
        }
    }

    public static final class SkinnedMesh {
        public final int vertexCount;
        public final int jointCount;
        /** jointCount * 16 column-major inverse bind matrices in ActorX meters. */
        public final float[] ibms;
        /** vertexCount * 8: px, py, pz, nx, ny, nz, u, v in ActorX bind pose. */
        public final float[] bindVerts;
        /** vertexCount * 4 unsigned joint indices (0..jointCount-1). */
        public final byte[] joints;
        /** vertexCount * 4 normalized float weights. */
        public final float[] weights;
        /** Primitive index arrays (uint32). */
        public final int[][] primIndices;

        SkinnedMesh(int vertexCount, int jointCount, float[] ibms, float[] bindVerts,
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

    private static final ValArmsModel INSTANCE = new ValArmsModel();

    public static ValArmsModel get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;
    private SkinnedMesh jettMesh;
    private SkinnedMesh omenMesh;

    // Zero-GC render-thread skinning & VFX staging buffers
    private float[] skinMats;
    private float[] skinnedPos;
    private float[] skinnedNorm;
    private ByteBuffer packBuf;
    private int packBufMaxVerts;

    // Scratch buffers for MC arm alignment & analytic trail sampling
    private final float[] mcMat16 = new float[16];
    private final FloatBuffer matBuf = BufferUtils.createFloatBuffer(16);
    private final float[] trailBase = new float[20 * 3];
    private final float[] trailTip  = new float[20 * 3];
    private final float[] sampleBone7 = new float[7];
    private final float[] scratchPosA = new float[3];
    private final float[] scratchPosB = new float[3];
    private ByteBuffer vfxBuf;
    private int vfxBufMaxVerts;

    // Texture & MC arm model caches
    private final Map<String, ResourceLocation> texCache = new HashMap<>();
    private TextureManager boundTexManager;
    private ModelPlayer classicArmModel;
    private ModelPlayer slimArmModel;

    private ValArmsModel() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream is = ValArmsModel.class.getResourceAsStream(JETT_MESH_RESOURCE)) {
                if (is != null) jettMesh = loadValArmsMesh(is);
            }
            try (InputStream is = ValArmsModel.class.getResourceAsStream(OMEN_MESH_RESOURCE)) {
                if (is != null) omenMesh = loadValArmsMesh(is);
            }
            int maxJc = 0;
            int maxVc = 0;
            if (jettMesh != null) {
                maxJc = Math.max(maxJc, jettMesh.jointCount);
                maxVc = Math.max(maxVc, jettMesh.vertexCount);
            }
            if (omenMesh != null) {
                maxJc = Math.max(maxJc, omenMesh.jointCount);
                maxVc = Math.max(maxVc, omenMesh.vertexCount);
            }
            if (maxVc <= 0 || maxJc <= 0) {
                loadFailed = true;
                return false;
            }
            skinMats = new float[maxJc * 12];
            skinnedPos = new float[maxVc * 3];
            skinnedNorm = new float[maxVc * 3];
            assetsLoaded = true;
            return true;
        } catch (Throwable t) {
            System.err.println("[MeowClient][ValArms] Failed to load VALORANT 1P arms: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public SkinnedMesh getJettMesh() {
        ensureAssetsLoaded();
        return jettMesh;
    }

    public SkinnedMesh getOmenMesh() {
        ensureAssetsLoaded();
        return omenMesh;
    }

    public static SkinnedMesh loadValArmsMesh(InputStream in) throws IOException {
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
            for (int k = 0; k < 8; k++) bindVerts[vo + k] = bb.getFloat();
            int jo = i * 4;
            joints[jo]     = bb.get();
            joints[jo + 1] = bb.get();
            joints[jo + 2] = bb.get();
            joints[jo + 3] = bb.get();
            float w0 = bb.getFloat();
            float w1 = bb.getFloat();
            float w2 = bb.getFloat();
            float w3 = bb.getFloat();
            float sum = w0 + w1 + w2 + w3;
            if (sum > 1e-5f) {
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
            for (int k = 0; k < cnt; k++) idx[k] = bb.getInt();
            primIndices[p] = idx;
        }
        return new SkinnedMesh(vCount, jCount, ibms, bindVerts, joints, weights, primIndices);
    }

    /**
     * Renders either authentic VALORANT 1P Agent Arms (Jett or Omen) or Elbow->Hand aligned
     * Minecraft player skin forearms using the exact pose already evaluated for the active weapon.
     */
    public void renderHands(
            AbstractClientPlayer player,
            HandStyle style,
            float[] poseOutS2,
            int poseJointCount,
            float lightBrightness) {
        if (style == null || style == HandStyle.OFF || poseOutS2 == null) return;
        if (style == HandStyle.MC_BOTH) {
            if (player != null && !player.isInvisible() && poseJointCount >= 6) {
                renderAlignedMcArm(player, true, poseOutS2, BONE_R_ELBOW, BONE_R_HAND, lightBrightness);
                renderAlignedMcArm(player, false, poseOutS2, BONE_L_ELBOW, BONE_L_HAND, lightBrightness);
            }
            return;
        }
        if (!ensureAssetsLoaded() || !VkEngine.get().isReady()) return;
        boolean omen = (style == HandStyle.OMEN_ARMS && omenMesh != null);
        SkinnedMesh mesh = omen ? omenMesh : jettMesh;
        if (mesh == null || poseJointCount < mesh.jointCount) return;

        ResourceLocation tex = resolveTexture(omen ? OMEN_TEX_RESOURCE : JETT_TEX_RESOURCE);
        if (tex == null) return;

        KarambitArmsModel.computeSkinMatricesMc(poseOutS2, mesh.ibms, mesh.jointCount, skinMats);
        skinVertices(mesh, skinMats, skinnedPos, skinnedNorm);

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

        float br = Math.max(0.42f, Math.min(1.08f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        mc.getTextureManager().bindTexture(tex);

        float shaderFlag = omen ? 0.14f : 0.06f;
        for (int p = 0; p < mesh.primIndices.length; p++) {
            submitSkinnedPrimitive(mesh, p, shaderFlag);
        }

        GlStateManager.enableCull();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private void submitSkinnedPrimitive(SkinnedMesh mesh, int primIdx, float shaderFlag) {
        int[] indices = mesh.primIndices[primIdx];
        int count = indices.length;
        if (count <= 0) return;
        if (packBuf == null || packBufMaxVerts < count) {
            if (packBuf != null) MemoryUtil.memFree(packBuf);
            packBufMaxVerts = Math.max(count, 32768);
            packBuf = MemoryUtil.memAlloc(packBufMaxVerts * 48);
        }
        long base = MemoryUtil.memAddress(packBuf);
        float[] sp = skinnedPos;
        float[] sn = skinnedNorm;
        float[] bv = mesh.bindVerts;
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

    /**
     * Draws a Minecraft player skin forearm aligned along the real Riot {@code Elbow -> Hand}
     * direction vector so the blocky MC sleeve tracks naturally from the elbow into the hilt
     * without ever stabbing sideways through blades or overlapping the other hand.
     */
    public void renderAlignedMcArm(
            AbstractClientPlayer player,
            boolean rightArm,
            float[] poseOutS2,
            int elbowBoneIdx,
            int handBoneIdx,
            float lightBrightness) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;
        ResourceLocation skinLoc = player.getLocationSkin();
        if (skinLoc == null) return;

        int eo = elbowBoneIdx * 7;
        int ho = handBoneIdx * 7;
        // Convert ActorX (+X fwd, +Y left, +Z up) -> MC view space (-Y, +Z, -X)
        float ex = -poseOutS2[eo + 1], ey = poseOutS2[eo + 2], ez = -poseOutS2[eo];
        float hx = -poseOutS2[ho + 1], hy = poseOutS2[ho + 2], hz = -poseOutS2[ho];

        float dx = hx - ex, dy = hy - ey, dz = hz - ez;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return;
        // +Y_arm = distal forearm axis (Elbow -> Hand), matching ModelPlayer bipedArm (+Y down toward fist)
        float yx = dx / len, yy = dy / len, yz = dz / len;

        // Reference up vector to stabilize roll (prefer world +Y; fall back to +Z if vertical)
        float refX = 0f, refY = 1f, refZ = 0f;
        if (Math.abs(yy) > 0.92f) {
            refX = 0f; refY = 0f; refZ = 1f;
        }
        // X_arm = normalize(cross(Y_arm, ref))
        float xx = yy * refZ - yz * refY;
        float xy = yz * refX - yx * refZ;
        float xz = yx * refY - yy * refX;
        float xl = (float) Math.sqrt(xx * xx + xy * xy + xz * xz);
        if (xl < 1e-5f) return;
        xx /= xl; xy /= xl; xz /= xl;

        // Z_arm = cross(X_arm, Y_arm)
        float zx = xy * yz - xz * yy;
        float zy = xz * yx - xx * yz;
        float zz = xx * yy - xy * yx;

        // Pull fist tip 2.8cm proximal along forearm so blocky knuckles hug the handle without piercing guards
        float tx = hx - yx * 0.028f;
        float ty = hy - yy * 0.028f;
        float tz = hz - yz * 0.028f;

        // Column-major 4x4 matrix placing ModelPlayer's +Y arm along Elbow -> Hand
        mcMat16[0] = xx;  mcMat16[1] = xy;  mcMat16[2] = xz;  mcMat16[3] = 0f;
        mcMat16[4] = yx;  mcMat16[5] = yy;  mcMat16[6] = yz;  mcMat16[7] = 0f;
        mcMat16[8] = zx;  mcMat16[9] = zy;  mcMat16[10] = zz; mcMat16[11] = 0f;
        mcMat16[12] = tx; mcMat16[13] = ty; mcMat16[14] = tz; mcMat16[15] = 1f;

        boolean slim = "slim".equals(player.getSkinType());
        ModelPlayer model = getArmModel(slim);
        ModelRenderer base = rightArm ? model.bipedRightArm : model.bipedLeftArm;
        ModelRenderer wear = rightArm ? model.bipedRightArmwear : model.bipedLeftArmwear;
        boolean showWear = player.isWearing(rightArm ? EnumPlayerModelParts.RIGHT_SLEEVE : EnumPlayerModelParts.LEFT_SLEEVE);

        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(mcMat16).flip();
        GlStateManager.multMatrix(matBuf);

        // Sleek, non-intrusive MC forearm proportions (7.2cm x 7.2cm x ~42cm)
        GlStateManager.scale(0.25f, 0.56f, 0.25f);
        float boxCenterX = slim ? (rightArm ? -0.5f : 0.5f) : (rightArm ? -1.0f : 1.0f);
        GlStateManager.translate(-boxCenterX * 0.0625f, -10.0f * 0.0625f, 0f);

        base.rotationPointX = 0f; base.rotationPointY = 0f; base.rotationPointZ = 0f;
        base.rotateAngleX = 0f;   base.rotateAngleY = 0f;   base.rotateAngleZ = 0f;
        wear.rotationPointX = 0f; wear.rotationPointY = 0f; wear.rotationPointZ = 0f;
        wear.rotateAngleX = 0f;   wear.rotateAngleY = 0f;   wear.rotateAngleZ = 0f;

        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.disableLighting();

        float br = Math.max(0.40f, Math.min(1.06f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        mc.getTextureManager().bindTexture(skinLoc);
        base.render(0.0625f);
        if (showWear) {
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
            wear.render(0.0625f);
        }
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.popMatrix();
    }

    /**
     * Renders a smooth, framerate-independent analytic 3D motion ribbon trail by evaluating the
     * blade bone's exact trajectory over the trailing {@code trailWindowSec} seconds!
     * Automatically skips during silhouette mask, shadow pass, or stationary idle frames.
     */
    public void renderAnalyticBladeTrail(
            KarambitArmsModel.ArmsClip clip,
            int weaponBoneIdx,
            float clipTime,
            float trailWindowSec,
            float localBaseZ,
            float localTipZ,
            String vfxTexResource,
            int primaryRgb,
            int coreRgb,
            float alphaBoost) {
        if (clip == null || clip.frameCount <= 2 || clipTime < 0.02f || !VkEngine.get().isReady()) return;
        if (VkEngine.get().isSilhouetteMaskActive() || VkEngine.get().isShadowPassActive()) return;

        ResourceLocation tex = resolveTexture(vfxTexResource);
        if (tex == null) return;

        final int samples = 16;
        float win = Math.min(trailWindowSec, clipTime);
        if (win < 0.025f) return;

        float totalTipTravel = 0f;
        for (int i = 0; i < samples; i++) {
            float u = (float) i / (float) (samples - 1);
            float t = Math.max(0f, clipTime - u * win);
            sampleSingleBone(clip, weaponBoneIdx, t, sampleBone7);
            transformLocalPointToMc(sampleBone7, 0f, 0f, localBaseZ, trailBase, i * 3);
            transformLocalPointToMc(sampleBone7, 0f, 0f, localTipZ, trailTip, i * 3);
            if (i > 0) {
                int p = (i - 1) * 3;
                int c = i * 3;
                float ddx = trailTip[c] - trailTip[p];
                float ddy = trailTip[c + 1] - trailTip[p + 1];
                float ddz = trailTip[c + 2] - trailTip[p + 2];
                totalTipTravel += (float) Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
            }
        }
        // Only emit ribbon when blade actually sweeps through space (smooth fade-in from 8cm..38cm arc)
        float motionFade = Math.max(0f, Math.min(1f, (totalTipTravel - 0.08f) / 0.30f));
        if (motionFade <= 0.01f) return;

        float pr = ((primaryRgb >> 16) & 255) / 255f;
        float pg = ((primaryRgb >> 8) & 255) / 255f;
        float pb = (primaryRgb & 255) / 255f;
        float cr = ((coreRgb >> 16) & 255) / 255f;
        float cg = ((coreRgb >> 8) & 255) / 255f;
        float cb = (coreRgb & 255) / 255f;

        int quadCount = samples - 1;
        int vertCount = quadCount * 6;
        ensureVfxBuf(vertCount);
        long baseAddr = MemoryUtil.memAddress(vfxBuf);
        int vi = 0;

        for (int i = 0; i < quadCount; i++) {
            float u0 = (float) i / (float) quadCount;
            float u1 = (float) (i + 1) / (float) quadCount;
            float env0 = (float) Math.pow(1.0 - u0, 1.35) * motionFade * alphaBoost;
            float env1 = (float) Math.pow(1.0 - u1, 1.35) * motionFade * alphaBoost;
            // Smooth head ramp so ribbon attaches seamlessly to the moving edge
            if (i == 0) env0 *= 0.72f;

            int o0 = i * 3;
            int o1 = (i + 1) * 3;

            int colTip0  = packAbgr(cr, cg, cb, Math.min(1f, env0));
            int colTip1  = packAbgr(cr, cg, cb, Math.min(1f, env1));
            int colBase0 = packAbgr(pr, pg, pb, Math.min(1f, env0 * 0.58f));
            int colBase1 = packAbgr(pr, pg, pb, Math.min(1f, env1 * 0.58f));

            // Tri 1: tip0, base0, tip1
            putVfxVert(baseAddr, vi++, trailTip[o0],  trailTip[o0 + 1],  trailTip[o0 + 2],  colTip0,  u0, 0.05f);
            putVfxVert(baseAddr, vi++, trailBase[o0], trailBase[o0 + 1], trailBase[o0 + 2], colBase0, u0, 0.95f);
            putVfxVert(baseAddr, vi++, trailTip[o1],  trailTip[o1 + 1],  trailTip[o1 + 2],  colTip1,  u1, 0.05f);

            // Tri 2: base0, base1, tip1
            putVfxVert(baseAddr, vi++, trailBase[o0], trailBase[o0 + 1], trailBase[o0 + 2], colBase0, u0, 0.95f);
            putVfxVert(baseAddr, vi++, trailBase[o1], trailBase[o1 + 1], trailBase[o1 + 2], colBase1, u1, 0.95f);
            putVfxVert(baseAddr, vi++, trailTip[o1],  trailTip[o1 + 1],  trailTip[o1 + 2],  colTip1,  u1, 0.05f);
        }

        drawAdditiveVfx(tex, vi);
    }

    /**
     * Renders swirling additive 3D energy wisps / diamond sparks orbiting cleanly along a blade axis
     * (used for Kogitsune foxfire inspect vortices and Champions 2024 golden aura embers!).
     */
    public void renderBladeAuraSprites(
            float[] poseOutS2,
            int weaponBoneIdx,
            float localStartZ,
            float localEndZ,
            float orbitRadius,
            int spriteCount,
            float spriteSize,
            float timeSec,
            float intensity,
            String spriteTexResource,
            int outerRgb,
            int coreRgb,
            float speedMul) {
        if (intensity <= 0.01f || spriteCount <= 0 || poseOutS2 == null || !VkEngine.get().isReady()) return;
        if (VkEngine.get().isSilhouetteMaskActive() || VkEngine.get().isShadowPassActive()) return;

        ResourceLocation tex = resolveTexture(spriteTexResource);
        if (tex == null) return;

        int bo = weaponBoneIdx * 7;
        for (int k = 0; k < 7; k++) sampleBone7[k] = poseOutS2[bo + k];

        // Evaluate blade base & tip in MC view space
        transformLocalPointToMc(sampleBone7, 0f, 0f, localStartZ, scratchPosA, 0);
        transformLocalPointToMc(sampleBone7, 0f, 0f, localEndZ, scratchPosB, 0);

        // Compute orthonormal axes perpendicular to blade for 3D helix orbit
        float ax = scratchPosB[0] - scratchPosA[0];
        float ay = scratchPosB[1] - scratchPosA[1];
        float az = scratchPosB[2] - scratchPosA[2];
        float al = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        if (al < 1e-4f) return;
        ax /= al; ay /= al; az /= al;

        float rx = Math.abs(ay) > 0.85f ? 1f : 0f;
        float ry = Math.abs(ay) > 0.85f ? 0f : 1f;
        float rz = 0f;
        float u1x = ay * rz - az * ry, u1y = az * rx - ax * rz, u1z = ax * ry - ay * rx;
        float u1l = (float) Math.sqrt(u1x * u1x + u1y * u1y + u1z * u1z);
        u1x /= u1l; u1y /= u1l; u1z /= u1l;
        float u2x = ay * u1z - az * u1y, u2y = az * u1x - ax * u1z, u2z = ax * u1y - ay * u1x;

        float or = ((outerRgb >> 16) & 255) / 255f;
        float og = ((outerRgb >> 8) & 255) / 255f;
        float ob = (outerRgb & 255) / 255f;
        float cr = ((coreRgb >> 16) & 255) / 255f;
        float cg = ((coreRgb >> 8) & 255) / 255f;
        float cb = (coreRgb & 255) / 255f;

        ensureVfxBuf(spriteCount * 6);
        long baseAddr = MemoryUtil.memAddress(vfxBuf);
        int vi = 0;

        for (int i = 0; i < spriteCount; i++) {
            float seed = i * 1.6180339f;
            float phase = (timeSec * speedMul * (0.45f + (i % 4) * 0.14f) + seed) % 1.0f;
            if (phase < 0f) phase += 1.0f;
            // Smooth life fade in & out along blade length
            float life = (float) Math.sin(phase * Math.PI);
            float alpha = Math.min(1f, life * intensity * (0.65f + 0.35f * (float) Math.sin(timeSec * 6.5f + i * 2.1f)));
            if (alpha <= 0.02f) continue;

            float along = phase;
            float ang = timeSec * (3.2f * speedMul) + i * (6.2831853f / Math.max(1, spriteCount)) + phase * 5.2f;
            float rad = orbitRadius * (0.55f + 0.65f * life) * (0.75f + 0.25f * (i % 3));
            float cosA = (float) Math.cos(ang);
            float sinA = (float) Math.sin(ang);

            float cx = scratchPosA[0] + ax * (al * along) + (u1x * cosA + u2x * sinA) * rad;
            float cy = scratchPosA[1] + ay * (al * along) + (u1y * cosA + u2y * sinA) * rad;
            float cz = scratchPosA[2] + az * (al * along) + (u1z * cosA + u2z * sinA) * rad;

            // Camera-facing billboard quad in viewmodel space (+X right, +Y up)
            float half = spriteSize * (0.62f + 0.52f * life);
            float rot = (i % 2 == 0 ? 1f : -1f) * (timeSec * 1.8f + seed * 3.1f);
            float rc = (float) Math.cos(rot) * half;
            float rs = (float) Math.sin(rot) * half;

            // Blend between outer aura color and hot core color per sprite
            float coreMix = (i % 3 == 0) ? 0.72f : 0.28f;
            float mr = or + (cr - or) * coreMix;
            float mg = og + (cg - og) * coreMix;
            float mb = ob + (cb - ob) * coreMix;
            int abgr = packAbgr(mr, mg, mb, alpha);

            float x0 = cx - rc - rs, y0 = cy - rs + rc;
            float x1 = cx + rc - rs, y1 = cy + rs + rc;
            float x2 = cx + rc + rs, y2 = cy + rs - rc;
            float x3 = cx - rc + rs, y3 = cy - rs - rc;

            putVfxVert(baseAddr, vi++, x0, y0, cz, abgr, 0f, 0f);
            putVfxVert(baseAddr, vi++, x3, y3, cz, abgr, 0f, 1f);
            putVfxVert(baseAddr, vi++, x1, y1, cz, abgr, 1f, 0f);

            putVfxVert(baseAddr, vi++, x3, y3, cz, abgr, 0f, 1f);
            putVfxVert(baseAddr, vi++, x2, y2, cz, abgr, 1f, 1f);
            putVfxVert(baseAddr, vi++, x1, y1, cz, abgr, 1f, 0f);
        }

        if (vi > 0) {
            drawAdditiveVfx(tex, vi);
        }
    }

    /**
     * Renders a luminous pulsing energy ring halo around a 3D blade pivot (e.g. VCT Spark guard
     * halo during Champions 2024 inspect, or foxfire spirit ring around Kogitsune's tsuba!).
     */
    public void renderBladeRingHalo(
            float[] poseOutS2,
            int weaponBoneIdx,
            float localZ,
            float innerRadius,
            float outerRadius,
            float timeSec,
            float intensity,
            int innerRgb,
            int outerRgb) {
        if (intensity <= 0.01f || poseOutS2 == null || !VkEngine.get().isReady()) return;
        if (VkEngine.get().isSilhouetteMaskActive() || VkEngine.get().isShadowPassActive()) return;

        int bo = weaponBoneIdx * 7;
        for (int k = 0; k < 7; k++) sampleBone7[k] = poseOutS2[bo + k];

        transformLocalPointToMc(sampleBone7, 0f, 0f, localZ, scratchPosA, 0);
        transformLocalPointToMc(sampleBone7, 0f, 0f, localZ + 0.1f, scratchPosB, 0);
        float ax = scratchPosB[0] - scratchPosA[0];
        float ay = scratchPosB[1] - scratchPosA[1];
        float az = scratchPosB[2] - scratchPosA[2];
        float al = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        if (al < 1e-5f) return;
        ax /= al; ay /= al; az /= al;

        float rx = Math.abs(ay) > 0.85f ? 1f : 0f;
        float ry = Math.abs(ay) > 0.85f ? 0f : 1f;
        float u1x = -az * ry, u1y = az * rx, u1z = ax * ry - ay * rx;
        float u1l = (float) Math.sqrt(u1x * u1x + u1y * u1y + u1z * u1z);
        u1x /= u1l; u1y /= u1l; u1z /= u1l;
        float u2x = ay * u1z - az * u1y, u2y = az * u1x - ax * u1z, u2z = ax * u1y - ay * u1x;

        final int segs = 24;
        ensureVfxBuf(segs * 6);
        long baseAddr = MemoryUtil.memAddress(vfxBuf);
        int vi = 0;

        float ir = ((innerRgb >> 16) & 255) / 255f;
        float ig = ((innerRgb >> 8) & 255) / 255f;
        float ib = (innerRgb & 255) / 255f;
        float or = ((outerRgb >> 16) & 255) / 255f;
        float og = ((outerRgb >> 8) & 255) / 255f;
        float ob = (outerRgb & 255) / 255f;

        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs) + timeSec * 2.2f;
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs) + timeSec * 2.2f;
            float wave0 = 0.55f + 0.45f * (float) Math.sin(a0 * 3.0f - timeSec * 5.0f);
            float wave1 = 0.55f + 0.45f * (float) Math.sin(a1 * 3.0f - timeSec * 5.0f);

            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            float d0x = u1x * c0 + u2x * s0, d0y = u1y * c0 + u2y * s0, d0z = u1z * c0 + u2z * s0;
            float d1x = u1x * c1 + u2x * s1, d1y = u1y * c1 + u2y * s1, d1z = u1z * c1 + u2z * s1;

            float in0x = scratchPosA[0] + d0x * innerRadius, in0y = scratchPosA[1] + d0y * innerRadius, in0z = scratchPosA[2] + d0z * innerRadius;
            float ou0x = scratchPosA[0] + d0x * outerRadius, ou0y = scratchPosA[1] + d0y * outerRadius, ou0z = scratchPosA[2] + d0z * outerRadius;
            float in1x = scratchPosA[0] + d1x * innerRadius, in1y = scratchPosA[1] + d1y * innerRadius, in1z = scratchPosA[2] + d1z * innerRadius;
            float ou1x = scratchPosA[0] + d1x * outerRadius, ou1y = scratchPosA[1] + d1y * outerRadius, ou1z = scratchPosA[2] + d1z * outerRadius;

            int colIn0 = packAbgr(ir, ig, ib, Math.min(1f, intensity * wave0));
            int colIn1 = packAbgr(ir, ig, ib, Math.min(1f, intensity * wave1));
            int colOut = packAbgr(or, og, ob, 0.0f);

            putVfxVert(baseAddr, vi++, in0x, in0y, in0z, colIn0, 0f, 0f);
            putVfxVert(baseAddr, vi++, ou0x, ou0y, ou0z, colOut, 0f, 1f);
            putVfxVert(baseAddr, vi++, in1x, in1y, in1z, colIn1, 1f, 0f);

            putVfxVert(baseAddr, vi++, ou0x, ou0y, ou0z, colOut, 0f, 1f);
            putVfxVert(baseAddr, vi++, ou1x, ou1y, ou1z, colOut, 1f, 1f);
            putVfxVert(baseAddr, vi++, in1x, in1y, in1z, colIn1, 1f, 0f);
        }

        drawAdditiveUntexturedVfx(vi);
    }

    private void drawAdditiveVfx(ResourceLocation tex, int vertCount) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;

        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GlStateManager.disableAlpha();
        GlStateManager.disableLighting();
        GlStateManager.color(1f, 1f, 1f, 1f);

        mc.getTextureManager().bindTexture(tex);
        VkEngine.get().drawPacked48Buffer(vfxBuf, GL11.GL_TRIANGLES, vertCount, true, true);

        GlStateManager.depthMask(true);
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private void drawAdditiveUntexturedVfx(int vertCount) {
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.disableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GlStateManager.disableAlpha();
        GlStateManager.disableLighting();
        GlStateManager.color(1f, 1f, 1f, 1f);

        VkEngine.get().drawPacked48Buffer(vfxBuf, GL11.GL_TRIANGLES, vertCount, false, false);

        GlStateManager.enableTexture2D();
        GlStateManager.depthMask(true);
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private void ensureVfxBuf(int vertCount) {
        if (vfxBuf == null || vfxBufMaxVerts < vertCount) {
            if (vfxBuf != null) MemoryUtil.memFree(vfxBuf);
            vfxBufMaxVerts = Math.max(vertCount, 512);
            vfxBuf = MemoryUtil.memAlloc(vfxBufMaxVerts * 48);
        }
    }

    private static void putVfxVert(long base, int idx, float x, float y, float z, int abgr, float u, float v) {
        long d = base + (long) idx * 48L;
        MemoryUtil.memPutFloat(d, x);
        MemoryUtil.memPutFloat(d + 4, y);
        MemoryUtil.memPutFloat(d + 8, z);
        MemoryUtil.memPutInt(d + 12, abgr);
        MemoryUtil.memPutFloat(d + 16, u);
        MemoryUtil.memPutFloat(d + 20, v);
        MemoryUtil.memPutFloat(d + 24, 1f);
        MemoryUtil.memPutFloat(d + 28, 1f);
        MemoryUtil.memPutFloat(d + 32, 0f);
        MemoryUtil.memPutFloat(d + 36, 0f);
        MemoryUtil.memPutFloat(d + 40, 1f);
        MemoryUtil.memPutFloat(d + 44, 0f);
    }

    private static int packAbgr(float r, float g, float b, float a) {
        int ri = Math.max(0, Math.min(255, (int) (r * 255f + 0.5f)));
        int gi = Math.max(0, Math.min(255, (int) (g * 255f + 0.5f)));
        int bi = Math.max(0, Math.min(255, (int) (b * 255f + 0.5f)));
        int ai = Math.max(0, Math.min(255, (int) (a * 255f + 0.5f)));
        return (ai << 24) | (bi << 16) | (gi << 8) | ri;
    }

    /** Samples a single bone's 7-float ActorX camera-space transform at {@code timeSec}. */
    public static void sampleSingleBone(KarambitArmsModel.ArmsClip clip, int boneIdx, float timeSec, float[] out7) {
        float t = Math.max(0f, Math.min(clip.duration, timeSec));
        float fPos = clip.duration > 1e-5f ? (t / clip.duration) * (clip.frameCount - 1) : 0f;
        int i0 = Math.max(0, Math.min(clip.frameCount - 1, (int) fPos));
        int i1 = Math.min(clip.frameCount - 1, i0 + 1);
        float f = fPos - i0;
        int stride = clip.jointCount * 7;
        int a = i0 * stride + boneIdx * 7;
        int b = i1 * stride + boneIdx * 7;
        float[] fr = clip.frames;
        out7[0] = fr[a]     + (fr[b]     - fr[a])     * f;
        out7[1] = fr[a + 1] + (fr[b + 1] - fr[a + 1]) * f;
        out7[2] = fr[a + 2] + (fr[b + 2] - fr[a + 2]) * f;
        KarambitModel.slerp(
                fr[a + 3], fr[a + 4], fr[a + 5], fr[a + 6],
                fr[b + 3], fr[b + 4], fr[b + 5], fr[b + 6],
                f, out7, 3);
    }

    /** Transforms a weapon-local ActorX point (lx, ly, lz) by a 7-float bone pose directly into MC view space. */
    public static void transformLocalPointToMc(float[] bone7, float lx, float ly, float lz, float[] out, int off) {
        float tx = bone7[0], ty = bone7[1], tz = bone7[2];
        float qx = bone7[3], qy = bone7[4], qz = bone7[5], qw = bone7[6];
        // Rotate (lx, ly, lz) by quaternion q
        float cx = 2f * (qy * lz - qz * ly);
        float cy = 2f * (qz * lx - qx * lz);
        float cz = 2f * (qx * ly - qy * lx);
        float ax = lx + qw * cx + (qy * cz - qz * cy) + tx;
        float ay = ly + qw * cy + (qz * cx - qx * cz) + ty;
        float az = lz + qw * cz + (qx * cy - qy * cx) + tz;
        // ActorX (+X fwd, +Y left, +Z up) -> MC (-y, +z, -x)
        out[off]     = -ay;
        out[off + 1] =  az;
        out[off + 2] = -ax;
    }

    private static void skinVertices(SkinnedMesh mesh, float[] m12, float[] outPos, float[] outNorm) {
        int vc = mesh.vertexCount;
        float[] bv = mesh.bindVerts;
        byte[] js = mesh.joints;
        float[] ws = mesh.weights;
        for (int i = 0; i < vc; i++) {
            int b8 = i * 8;
            int j4 = i * 4;
            float vx = bv[b8],     vy = bv[b8 + 1], vz = bv[b8 + 2];
            float nx = bv[b8 + 3], ny = bv[b8 + 4], nz = bv[b8 + 5];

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

    private ModelPlayer getArmModel(boolean slim) {
        if (slim) {
            if (slimArmModel == null) slimArmModel = new ModelPlayer(0.0f, true);
            return slimArmModel;
        }
        if (classicArmModel == null) classicArmModel = new ModelPlayer(0.0f, false);
        return classicArmModel;
    }

    public ResourceLocation resolveTexture(String resPath) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (boundTexManager != tm) {
            texCache.clear();
            boundTexManager = tm;
        }
        ResourceLocation cached = texCache.get(resPath);
        if (cached != null) return cached;
        try (InputStream is = ValArmsModel.class.getResourceAsStream(resPath)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            ResourceLocation loc = tm.getDynamicTextureLocation("meow_val_" + Math.abs(resPath.hashCode()), dyn);
            texCache.put(resPath, loc);
            return loc;
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
