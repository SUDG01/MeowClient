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
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java 7-bone articulated 3D CS2 Butterfly Knife ({@code weapon_knife_butterfly}) renderer.
 *
 * <p>Drives all 7 real Source 2 joints ({@code weapon}, {@code weapon_offset}, {@code front},
 * {@code blade}, {@code rear}, {@code lock}, {@code ag1_hand_r}) via 4-bone LBS so both handles,
 * blade, and latch genuinely flip, spin, and lock in sync with the 52-bone CS2 Sport Gloves hands.
 */
public final class ButterflyModel {

    public static final String MESH_RESOURCE = "/assets/meowclient/butterfly/butterfly.mkm";
    public static final String ANIMS_RESOURCE = "/assets/meowclient/butterfly/butterfly_anims.mka";
    public static final String MC_ARMS_RESOURCE = "/assets/meowclient/butterfly/butterfly_mc_arms.mka";
    public static final String SKIN_BASE_PATH = "/assets/meowclient/butterfly/skins/";

    private static final ButterflyModel INSTANCE = new ButterflyModel();

    public static ButterflyModel get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;
    private KarambitArmsModel.ArmsMesh mesh;
    private Map<String, KarambitArmsModel.ArmsClip> clips = Collections.emptyMap();
    private Map<String, KarambitModel.AnimClip> mcArmClips = Collections.emptyMap();

    // Zero-GC render-thread scratch buffers
    private float[] poseA;
    private float[] poseB;
    private float[] poseOut;
    private float[] skinMats;
    private float[] skinnedPos;
    private float[] skinnedNorm;
    private ByteBuffer packBuf;
    private int packBufMaxVerts;

    private final KarambitModel.Pose mcPoseA = new KarambitModel.Pose();
    private final KarambitModel.Pose mcPoseB = new KarambitModel.Pose();
    private final KarambitModel.Pose mcPoseOut = new KarambitModel.Pose();
    private final float[] scratchArmMat = new float[16];
    private final FloatBuffer matBuf = BufferUtils.createFloatBuffer(16);

    // Texture & MC arm caches
    private final Map<KarambitModel.Skin, ResourceLocation> skinTextures = new HashMap<>();
    private TextureManager boundTexManager;
    private ModelPlayer classicArmModel;
    private ModelPlayer slimArmModel;

    private ButterflyModel() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream is = ButterflyModel.class.getResourceAsStream(MESH_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                mesh = KarambitArmsModel.loadArmsMesh(is);
            }
            try (InputStream is = ButterflyModel.class.getResourceAsStream(ANIMS_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                clips = KarambitArmsModel.loadArmsAnims(is);
            }
            try (InputStream is = ButterflyModel.class.getResourceAsStream(MC_ARMS_RESOURCE)) {
                if (is != null) {
                    mcArmClips = KarambitModel.loadAnimations(is);
                }
            }
            int jc = mesh.jointCount;
            int vc = mesh.vertexCount;
            poseA = new float[jc * 7];
            poseB = new float[jc * 7];
            poseOut = new float[jc * 7];
            skinMats = new float[jc * 12];
            skinnedPos = new float[vc * 3];
            skinnedNorm = new float[vc * 3];
            assetsLoaded = true;
            return true;
        } catch (Throwable t) {
            System.err.println("[MeowClient][Butterfly] Failed to load Butterfly Knife assets: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public KarambitArmsModel.ArmsMesh getMesh() {
        ensureAssetsLoaded();
        return mesh;
    }

    public Map<String, KarambitArmsModel.ArmsClip> getClips() {
        ensureAssetsLoaded();
        return clips;
    }

    public KarambitArmsModel.ArmsClip getClip(String name) {
        ensureAssetsLoaded();
        KarambitArmsModel.ArmsClip c = clips.get(name);
        return c != null ? c : clips.get("idle1");
    }

    public void renderFirstPerson(
            AbstractClientPlayer player,
            KarambitModel.Skin skin,
            KarambitArmsModel.GloveSkin gloveSkin,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float scale, float offX, float offY, float offZ,
            float swayYaw, float swayPitch,
            float lightBrightness,
            boolean renderCs2Arms, boolean renderMcRightArm, boolean renderMcLeftArm) {
        if (!ensureAssetsLoaded() || mesh == null || !VkEngine.get().isReady()) return;
        ResourceLocation tex = resolveSkinTexture(skin);
        if (tex == null) return;

        KarambitArmsModel.ArmsClip toClip = getClip(toClipName);
        if (toClip == null) return;

        // 1) Sample & crossfade all 7 Butterfly Knife joints in Source 2 camera space
        if (blendAlpha < 0.999f && fromClipName != null) {
            KarambitArmsModel.ArmsClip fromClip = getClip(fromClipName);
            if (fromClip == null) fromClip = toClip;
            KarambitArmsModel.sampleArmsClip(fromClip, fromTime, poseA);
            KarambitArmsModel.sampleArmsClip(toClip, toTime, poseB);
            KarambitArmsModel.blendArmsPoses(poseA, poseB, blendAlpha, mesh.jointCount, poseOut);
        } else {
            KarambitArmsModel.sampleArmsClip(toClip, toTime, poseOut);
        }

        // Compute 7 combined 3x4 MC view-space affine skinning matrices and skin all vertices
        KarambitArmsModel.computeSkinMatricesMc(poseOut, mesh.ibms, mesh.jointCount, skinMats);
        KarambitArmsModel.skinVertices(mesh, skinMats, skinnedPos, skinnedNorm);

        // Blade joint (index 3) position in MC view space for uniform scaling pivot
        int bladeIdx = Math.min(3, mesh.jointCount - 1) * 7;
        float pivX = -poseOut[bladeIdx + 1];
        float pivY =  poseOut[bladeIdx + 2];
        float pivZ = -poseOut[bladeIdx];

        GlStateManager.pushMatrix();
        float baseX = renderCs2Arms ? 0.020f : 0.070f;
        float baseY = renderCs2Arms ? -0.020f : -0.045f;
        float baseZ = renderCs2Arms ? 0.025f : 0.040f;
        GlStateManager.translate(baseX + offX, baseY + offY, baseZ + offZ);
        if (Math.abs(swayYaw) > 0.001f || Math.abs(swayPitch) > 0.001f) {
            GlStateManager.rotate(swayPitch, 1f, 0f, 0f);
            GlStateManager.rotate(swayYaw, 0f, 1f, 0f);
        }
        float effectiveScale = scale * (renderCs2Arms ? 1.04f : 1.08f);
        if (Math.abs(effectiveScale - 1.0f) > 0.001f) {
            GlStateManager.translate(pivX, pivY, pivZ);
            GlStateManager.scale(effectiveScale, effectiveScale, effectiveScale);
            GlStateManager.translate(-pivX, -pivY, -pivZ);
        }

        // 1) Draw the 7-bone articulated 3D CS2 Butterfly Knife mesh
        drawSkinnedMesh(tex, lightBrightness);

        // 2) Draw either the real 52-bone CS2 Sport Gloves + Forearms (Butterfly anim bank!) or MC player arms
        if (renderCs2Arms) {
            KarambitArmsModel.get().renderFirstPersonArmsForBank(
                    true, gloveSkin,
                    fromClipName, fromTime,
                    toClipName, toTime, blendAlpha,
                    lightBrightness
            );
        } else if (player != null && !player.isInvisible() && (renderMcRightArm || renderMcLeftArm) && !mcArmClips.isEmpty()) {
            KarambitModel.AnimClip mcTo = mcArmClips.getOrDefault(toClipName, mcArmClips.get("idle1"));
            if (blendAlpha < 0.999f && fromClipName != null) {
                KarambitModel.AnimClip mcFrom = mcArmClips.getOrDefault(fromClipName, mcTo);
                KarambitModel.sampleClip(mcFrom, fromTime, mcPoseA);
                KarambitModel.sampleClip(mcTo, toTime, mcPoseB);
                KarambitModel.blendPoses(mcPoseA, mcPoseB, blendAlpha, mcPoseOut);
            } else {
                KarambitModel.sampleClip(mcTo, toTime, mcPoseOut);
            }
            if (mcPoseOut.hasArms) {
                if (renderMcRightArm) {
                    renderMinecraftArm(player, true, mcPoseOut.armRPos, mcPoseOut.armRRot, lightBrightness);
                }
                if (renderMcLeftArm) {
                    renderMinecraftArm(player, false, mcPoseOut.armLPos, mcPoseOut.armLRot, lightBrightness);
                }
            }
        }

        GlStateManager.popMatrix();
    }

    /** Renders the open CS2 Butterfly Knife cleanly in the player's third-person hand. */
    public void renderThirdPerson(KarambitModel.Skin skin, float scale, String clipName, float clipTime, float lightBrightness) {
        if (!ensureAssetsLoaded() || mesh == null || !VkEngine.get().isReady()) return;
        ResourceLocation tex = resolveSkinTexture(skin);
        if (tex == null) return;

        // Evaluate the active clip (or open idle1 pose) in local knife space relative to front handle pivot!
        KarambitArmsModel.ArmsClip clip = getClip(clipName);
        if (clip == null) return;
        KarambitArmsModel.sampleArmsClip(clip, clipTime, poseOut);
        KarambitArmsModel.computeSkinMatricesMc(poseOut, mesh.ibms, mesh.jointCount, skinMats);
        KarambitArmsModel.skinVertices(mesh, skinMats, skinnedPos, skinnedNorm);

        // Compute current handle grip center (front handle joint index 2 in MC space) so we seat it in the 3P hand
        int frontIdx = Math.min(2, mesh.jointCount - 1) * 7;
        float fx = -poseOut[frontIdx + 1];
        float fy =  poseOut[frontIdx + 2];
        float fz = -poseOut[frontIdx];

        GlStateManager.pushMatrix();
        GlStateManager.translate(0.02f, 0.04f, -0.04f);
        GlStateManager.rotate(18f, 1f, 0f, 0f);
        GlStateManager.rotate(10f, 0f, 1f, 0f);
        float s = scale * 1.15f;
        GlStateManager.scale(s, s, s);
        GlStateManager.translate(-fx, -fy, -fz);
        drawSkinnedMesh(tex, lightBrightness);
        GlStateManager.popMatrix();
    }

    private void drawSkinnedMesh(ResourceLocation tex, float lightBrightness) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;
        int[] indices = mesh.primIndices[0];
        int count = indices.length;
        if (count <= 0) return;

        if (packBuf == null || packBufMaxVerts < count) {
            if (packBuf != null) MemoryUtil.memFree(packBuf);
            packBufMaxVerts = Math.max(count, 40960);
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
            MemoryUtil.memPutFloat(d + 44, 0.72f); // metallic specular sheen matching CS2 Karambit
        }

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

        float br = Math.max(0.38f, Math.min(1.08f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        mc.getTextureManager().bindTexture(tex);
        VkEngine.get().drawPacked48Buffer(packBuf, GL11.GL_TRIANGLES, count, true, true);

        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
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

        KarambitModel.boneToMinecraftMatrix(armPosS2, armRotS2, scratchArmMat);

        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(scratchArmMat).flip();
        GlStateManager.multMatrix(matBuf);

        GlStateManager.translate(rightArm ? -0.004f : 0f, rightArm ? -0.012f : -0.008f, rightArm ? -0.024f : -0.014f);
        GlStateManager.scale(0.28f, 0.56f, 0.28f);
        float boxCenterX = slim ? (rightArm ? -0.5f : 0.5f) : (rightArm ? -1.0f : 1.0f);
        GlStateManager.translate(-boxCenterX * 0.0625f, -10.0f * 0.0625f, 0f);

        base.rotationPointX = 0f; base.rotationPointY = 0f; base.rotationPointZ = 0f;
        base.rotateAngleX = 0f;   base.rotateAngleY = 0f;   base.rotateAngleZ = 0f;
        wear.rotationPointX = 0f; wear.rotationPointY = 0f; wear.rotationPointZ = 0f;
        wear.rotateAngleX = 0f;   wear.rotateAngleY = 0f;   wear.rotateAngleZ = 0f;

        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.disableLighting();
        float br = Math.max(0.38f, Math.min(1.05f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        mc.getTextureManager().bindTexture(skinLoc);
        base.render(0.0625f);
        if (showWear) {
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
            wear.render(0.0625f);
        }
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.popMatrix();
    }

    private ModelPlayer getArmModel(boolean slim) {
        if (slim) {
            if (slimArmModel == null) slimArmModel = new ModelPlayer(0.0f, true);
            return slimArmModel;
        }
        if (classicArmModel == null) classicArmModel = new ModelPlayer(0.0f, false);
        return classicArmModel;
    }

    private ResourceLocation resolveSkinTexture(KarambitModel.Skin skin) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (boundTexManager != tm) {
            skinTextures.clear();
            boundTexManager = tm;
        }
        ResourceLocation cached = skinTextures.get(skin);
        if (cached != null) return cached;

        String path = SKIN_BASE_PATH + skin.fileName;
        try (InputStream is = ButterflyModel.class.getResourceAsStream(path)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            ResourceLocation loc = tm.getDynamicTextureLocation("meow_butterfly_" + skin.name().toLowerCase(), dyn);
            skinTextures.put(skin, loc);
            return loc;
        } catch (Throwable t) {
            System.err.println("[MeowClient][Butterfly] Failed to load skin " + path + ": " + t.getMessage());
            return null;
        }
    }
}
