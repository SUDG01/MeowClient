package cn.sux1ng.client.render.model;

import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.Map;

/**
 * Pure-Java 3D Vulkan renderer for VALORANT's <b>Champions 2024 Blade (2024全球冠军赛 战刀 / 24冠军直刀)</b>.
 *
 * <p>Features the locally-extracted Riot Lv3 articulated straight blade ({@code EQ_Melee_Champions2024_Lv3_Skelmesh}):
 * obsidian carbon-fiber &amp; gold tritium hilt, spinning {@code Turbine}/{@code TurbineBase} VCT Spark core driven
 * by real Riot {@code Cosmetic_Lv3} animations, cosmic crystal &amp; molten gold-crack Champion's Aura blade shaders,
 * authentic Jett/Omen 96-bone VALORANT 1P arms (or aligned Minecraft arms), analytic holographic slash/inspect light
 * ribbons, and orbiting golden VCT inspect sparks.</p>
 */
public final class Champions2024Model {

    public static final String MESH_RESOURCE = "/assets/meowclient/valorant/champ2024/champ2024.vmk";
    public static final String ANIMS_RESOURCE = "/assets/meowclient/valorant/champ2024/champ2024_anims.kka";
    public static final String COSMETIC_RESOURCE = "/assets/meowclient/valorant/champ2024/champ2024_cosmetic.kka";

    public static final String TEX_BODY_DF = "/assets/meowclient/valorant/champ2024/body_df.png";
    public static final String TEX_BODY_EM = "/assets/meowclient/valorant/champ2024/body_emissive.png";
    public static final String TEX_BLADE_CRYSTAL = "/assets/meowclient/valorant/champ2024/blade_crystal.png";
    public static final String TEX_BLADE_CRYSTAL_EM = "/assets/meowclient/valorant/champ2024/blade_crystal_emissive.png";
    public static final String TEX_BLADE_GOLD = "/assets/meowclient/valorant/champ2024/blade_gold.png";
    public static final String TEX_BLADE_GOLD_EM = "/assets/meowclient/valorant/champ2024/blade_gold_emissive.png";
    public static final String TEX_SPARK_CORE = "/assets/meowclient/valorant/champ2024/spark_core.png";

    public enum AuraStyle {
        GOLD_AURA("GoldAura"),
        CRYSTAL("Crystal"),
        DYNAMIC("Dynamic");

        public final String modeName;

        AuraStyle(String modeName) {
            this.modeName = modeName;
        }

        public static String[] modeNames() {
            AuraStyle[] vals = values();
            String[] out = new String[vals.length];
            for (int i = 0; i < vals.length; i++) out[i] = vals[i].modeName;
            return out;
        }

        public static AuraStyle fromModeName(String name) {
            if (name != null) {
                for (AuraStyle a : values()) {
                    if (a.modeName.equalsIgnoreCase(name)) return a;
                }
            }
            return GOLD_AURA;
        }
    }

    // Primitive indices baked into champ2024.vmk
    private static final int PRIM_BODY_ROOT     = 0;
    private static final int PRIM_BODY_TURBBASE = 1;
    private static final int PRIM_BODY_TURBINE  = 2;
    private static final int PRIM_CRYSTAL_BLADE = 3;
    private static final int PRIM_VCT_SPARK     = 4;

    private static final Champions2024Model INSTANCE = new Champions2024Model();

    public static Champions2024Model get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;
    private KogitsuneModel.SubMesh[] subMeshes;
    private Map<String, KarambitArmsModel.ArmsClip> clips = Collections.emptyMap();
    private Map<String, KarambitArmsModel.ArmsClip> cosmeticClips = Collections.emptyMap();
    private int clipJointCount = 96;

    // Static GPU meshes
    private VkEngine.StaticMeshHandle[] gpuOpaque;
    private VkEngine.StaticMeshHandle[] gpuEmissive;

    // Reusable zero-GC scratch arrays
    private float[] poseA;
    private float[] poseB;
    private float[] poseOut;
    private final float[] cosPose = new float[2 * 7];
    private final float[] bonePos = new float[3];
    private final float[] boneRot = new float[4];
    private final float[] mat16 = new float[16];
    private final float[] deltaMat16 = new float[16];
    private final FloatBuffer matBuf = BufferUtils.createFloatBuffer(16);

    private Champions2024Model() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream is = Champions2024Model.class.getResourceAsStream(MESH_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                subMeshes = KogitsuneModel.loadKogMesh(is);
            }
            try (InputStream is = Champions2024Model.class.getResourceAsStream(ANIMS_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                clips = KarambitArmsModel.loadArmsAnims(is);
            }
            try (InputStream is = Champions2024Model.class.getResourceAsStream(COSMETIC_RESOURCE)) {
                if (is != null) {
                    cosmeticClips = KarambitArmsModel.loadArmsAnims(is);
                }
            }
            if (subMeshes == null || subMeshes.length < 5 || clips.isEmpty()) {
                loadFailed = true;
                return false;
            }
            KarambitArmsModel.ArmsClip any = clips.values().iterator().next();
            clipJointCount = any.jointCount;
            poseA = new float[clipJointCount * 7];
            poseB = new float[clipJointCount * 7];
            poseOut = new float[clipJointCount * 7];
            assetsLoaded = true;
            return true;
        } catch (Throwable t) {
            System.err.println("[MeowClient][Champions2024] Failed to load assets: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public KogitsuneModel.SubMesh[] getSubMeshes() {
        ensureAssetsLoaded();
        return subMeshes;
    }

    public Map<String, KarambitArmsModel.ArmsClip> getClips() {
        ensureAssetsLoaded();
        return clips;
    }

    public KarambitArmsModel.ArmsClip getClip(String name) {
        ensureAssetsLoaded();
        KarambitArmsModel.ArmsClip c = clips.get(name);
        return c != null ? c : clips.get("idle");
    }

    public void renderFirstPerson(
            AbstractClientPlayer player,
            AuraStyle auraStyle,
            ValArmsModel.HandStyle handStyle,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float scale, float offX, float offY, float offZ,
            float swayYaw, float swayPitch,
            float lightBrightness, boolean weaponVfx,
            float dynamicAuraCharge, float pulseTimeSec) {
        if (!ensureGpuReady()) return;

        KarambitArmsModel.ArmsClip toClip = getClip(toClipName);
        if (toClip == null) return;
        if (blendAlpha < 0.999f && fromClipName != null) {
            KarambitArmsModel.ArmsClip fromClip = getClip(fromClipName);
            if (fromClip == null) fromClip = toClip;
            KarambitArmsModel.sampleArmsClip(fromClip, fromTime, poseA);
            KarambitArmsModel.sampleArmsClip(toClip, toTime, poseB);
            KarambitArmsModel.blendArmsPoses(poseA, poseB, blendAlpha, clipJointCount, poseOut);
        } else {
            KarambitArmsModel.sampleArmsClip(toClip, toTime, poseOut);
        }

        // Sample Lv3 Turbine & TurbineBase cosmetic spin animation (continuous in idle, synced in action clips)
        KarambitArmsModel.ArmsClip cosClip = cosmeticClips.get(toClipName);
        if (cosClip == null) cosClip = cosmeticClips.get("idle");
        boolean hasCosmetic = false;
        if (cosClip != null && cosClip.jointCount >= 2) {
            float ct = "idle".equals(toClipName)
                    ? (cosClip.duration > 1e-4f ? (pulseTimeSec % cosClip.duration) : 0f)
                    : toTime;
            KarambitArmsModel.sampleArmsClip(cosClip, ct, cosPose);
            hasCosmetic = true;
        }

        boolean isInspect = "inspect".equals(toClipName);
        boolean isAttack = toClipName != null && toClipName.startsWith("attack");
        boolean isEquip = toClipName != null && toClipName.startsWith("equip");

        float goldBlend;
        if (auraStyle == AuraStyle.GOLD_AURA) {
            goldBlend = 1.0f;
        } else if (auraStyle == AuraStyle.CRYSTAL) {
            goldBlend = 0.0f;
        } else {
            // Dynamic mode: surges into molten Champion's Aura gold on inspect, attacks, or combat hits
            float actionSurge = isInspect ? Math.min(1f, 0.35f + 0.65f * (float) Math.sin(Math.min(1f, toTime / 5.3f) * Math.PI))
                    : (isAttack ? 0.95f : (isEquip ? 0.55f : 0.0f));
            goldBlend = Math.max(actionSurge, Math.max(0f, Math.min(1f, dynamicAuraCharge)));
        }

        float pulse = 0.82f + 0.18f * (float) Math.sin(pulseTimeSec * 4.5f);
        if (isInspect || isAttack) pulse = Math.min(1.30f, pulse + 0.25f);

        GlStateManager.pushMatrix();
        // VALORANT 103° HFOV @ 16:9 == 70.5° VFOV, matching Minecraft's 70.0° hand VFOV almost 1:1.
        // Slight +X/+Z framing keeps the right upper-arm cap cleanly off-screen during Inspect while centering the blade.
        GlStateManager.translate(offX + 0.05f, offY - 0.035f, offZ + 0.10f);
        if (Math.abs(swayYaw) > 0.001f || Math.abs(swayPitch) > 0.001f) {
            GlStateManager.rotate(swayPitch, 1f, 0f, 0f);
            GlStateManager.rotate(swayYaw, 0f, 1f, 0f);
        }
        if (Math.abs(scale - 1.0f) > 0.001f) {
            GlStateManager.translate(0f, -0.14f, -0.78f);
            GlStateManager.scale(scale, scale, scale);
            GlStateManager.translate(0f, 0.14f, 0.78f);
        }

        // 1) Render authentic VALORANT 1P Agent Arms (Jett / Omen) or Elbow->Hand aligned MC arms
        ValArmsModel.get().renderHands(player, handStyle, poseOut, clipJointCount, lightBrightness);

        // 2) Render Champions 2024 Blade attached cleanly to R_WeaponPoint (bone 0)
        int o = ValArmsModel.BONE_R_WEAPON * 7;
        bonePos[0] = poseOut[o];     bonePos[1] = poseOut[o + 1]; bonePos[2] = poseOut[o + 2];
        boneRot[0] = poseOut[o + 3]; boneRot[1] = poseOut[o + 4]; boneRot[2] = poseOut[o + 5]; boneRot[3] = poseOut[o + 6];
        KarambitModel.boneToMinecraftMatrix(bonePos, boneRot, mat16);

        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(mat16).flip();
        GlStateManager.multMatrix(matBuf);
        drawBladeGeometry(goldBlend, lightBrightness, weaponVfx, pulse, hasCosmetic);
        GlStateManager.popMatrix();

        // 3) Rich 3D Champions 2024 VFX (analytic golden/violet holographic blade ribbons, VCT guard halo, orbiting diamond sparks!)
        if (weaponVfx && !VkEngine.get().isSilhouetteMaskActive() && !VkEngine.get().isShadowPassActive()) {
            int primaryCol = goldBlend > 0.45f ? 0xFFB82E : 0xA84BFF;
            int coreCol    = goldBlend > 0.45f ? 0xFFF3B8 : 0xFFE2FF;

            // Analytic motion ribbon trail during equip, inspect flourishes, and all 4 attacks
            if (!"idle".equals(toClipName)) {
                float trailAlpha = isAttack ? 0.90f : (isInspect ? 0.72f : 0.56f);
                float trailWin = isAttack ? 0.15f : 0.20f;
                ValArmsModel.get().renderAnalyticBladeTrail(
                        toClip, ValArmsModel.BONE_R_WEAPON, toTime, trailWin,
                        0.26f, 0.93f,
                        ValArmsModel.VFX_CHAMP24_TRAIL,
                        primaryCol, coreCol, trailAlpha
                );
            }

            // VCT Spark core aura ring + orbiting golden/violet diamond sparks!
            float inspectEnv = 0f;
            if (isInspect) {
                float dur = Math.max(1f, toClip.duration);
                float fadeIn = Math.min(1f, toTime / 0.35f);
                float fadeOut = Math.min(1f, Math.max(0f, (dur - toTime) / 0.45f));
                inspectEnv = Math.min(fadeIn, fadeOut);
            }

            // Subtle constant shimmer at VCT guard core; erupts dramatically during Inspect & Attacks
            float haloStrength = isInspect ? (0.48f + 0.32f * inspectEnv) : (isAttack ? 0.55f : 0.22f);
            ValArmsModel.get().renderBladeRingHalo(
                    poseOut, ValArmsModel.BONE_R_WEAPON, 0.148f,
                    0.020f, isInspect ? 0.088f : 0.056f,
                    pulseTimeSec, haloStrength * pulse,
                    0xFFE580, primaryCol
            );

            int sparkCount = isInspect ? 20 : (isAttack ? 12 : 6);
            float sparkIntensity = isInspect ? (0.85f * inspectEnv + 0.20f) : (isAttack ? 0.72f : 0.32f);
            ValArmsModel.get().renderBladeAuraSprites(
                    poseOut, ValArmsModel.BONE_R_WEAPON,
                    0.16f, 0.92f,
                    isInspect ? 0.068f : 0.040f,
                    sparkCount,
                    isInspect ? 0.042f : 0.028f,
                    pulseTimeSec, sparkIntensity,
                    ValArmsModel.VFX_CHAMP24_SPARK,
                    primaryCol, 0xFFF8D6,
                    isInspect ? 1.25f : 0.80f
            );
        }

        GlStateManager.popMatrix();
    }

    /** Renders Champions 2024 Blade cleanly forward-up from the player's right fist in third person. */
    public void renderThirdPerson(AuraStyle auraStyle, float scale, boolean weaponVfx, float lightBrightness, float pulseTimeSec) {
        if (!ensureGpuReady()) return;
        float goldBlend = (auraStyle == AuraStyle.CRYSTAL) ? 0.0f : 1.0f;
        float pulse = 0.85f + 0.15f * (float) Math.sin(pulseTimeSec * 4.2f);

        // Animate idle Turbine spin in 3rd person too
        KarambitArmsModel.ArmsClip cosClip = cosmeticClips.get("idle");
        boolean hasCos = false;
        if (cosClip != null && cosClip.jointCount >= 2 && cosClip.duration > 1e-4f) {
            KarambitArmsModel.sampleArmsClip(cosClip, pulseTimeSec % cosClip.duration, cosPose);
            hasCos = true;
        }

        GlStateManager.pushMatrix();
        // In MC LayerHeldItem postRenderArm space: +Y is down along arm, -Z is forward out of fist, -X is right
        // Blade extends along +Z (z = -0.23..+0.93m); rotate(180,Y) points it forward (-Z), rotate(-18,X) tilts tip slightly up (-Y)
        GlStateManager.translate(-0.02f, 0.11f, -0.05f);
        GlStateManager.rotate(-18f, 1f, 0f, 0f);
        GlStateManager.rotate(180f, 0f, 1f, 0f);
        float s = scale * 0.88f;
        GlStateManager.scale(s, s, s);
        drawBladeGeometry(goldBlend, lightBrightness, weaponVfx, pulse, hasCos);
        GlStateManager.popMatrix();
    }

    private void drawBladeGeometry(float goldBlend, float lightBrightness, boolean weaponVfx, float pulse, boolean hasCosmetic) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;
        TextureManager tm = mc.getTextureManager();
        ValArmsModel arms = ValArmsModel.get();

        ResourceLocation bodyTex = arms.resolveTexture(TEX_BODY_DF);
        ResourceLocation bodyEm  = weaponVfx ? arms.resolveTexture(TEX_BODY_EM) : null;
        boolean useGold = goldBlend >= 0.45f;
        ResourceLocation bladeTex = arms.resolveTexture(useGold ? TEX_BLADE_GOLD : TEX_BLADE_CRYSTAL);
        ResourceLocation bladeEm  = weaponVfx ? arms.resolveTexture(useGold ? TEX_BLADE_GOLD_EM : TEX_BLADE_CRYSTAL_EM) : null;
        ResourceLocation sparkTex = arms.resolveTexture(TEX_SPARK_CORE);
        if (bodyTex == null || bladeTex == null) return;

        boolean allowAdditive = weaponVfx && !VkEngine.get().isSilhouetteMaskActive() && !VkEngine.get().isShadowPassActive();

        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.disableCull();
        GlStateManager.disableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.disableLighting();

        float br = Math.max(0.45f, Math.min(1.08f, lightBrightness));

        // 1) Body Root + animated TurbineBase + animated Turbine housing
        GlStateManager.color(br, br, br, 1.0f);
        tm.bindTexture(bodyTex);
        VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[PRIM_BODY_ROOT], GL11.GL_TRIANGLES, true, true);

        if (hasCosmetic) {
            pushLocalDelta(1); // TurbineBase
            VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[PRIM_BODY_TURBBASE], GL11.GL_TRIANGLES, true, true);
            GlStateManager.popMatrix();

            pushLocalDelta(0); // Turbine
            VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[PRIM_BODY_TURBINE], GL11.GL_TRIANGLES, true, true);
            GlStateManager.popMatrix();
        } else {
            VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[PRIM_BODY_TURBBASE], GL11.GL_TRIANGLES, true, true);
            VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[PRIM_BODY_TURBINE], GL11.GL_TRIANGLES, true, true);
        }

        // 2) Crystalline Straight Blade (always bright & radiant)
        float bladeBr = Math.max(0.76f, Math.min(1.12f, br * 1.15f));
        GlStateManager.color(bladeBr, bladeBr, bladeBr, 1.0f);
        tm.bindTexture(bladeTex);
        VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[PRIM_CRYSTAL_BLADE], GL11.GL_TRIANGLES, true, true);

        // 3) VCT Spark Core (bright molten gold diamond spinning on Turbine)
        if (sparkTex != null) {
            GlStateManager.color(1.0f, 0.96f, 0.84f, 1.0f);
            tm.bindTexture(sparkTex);
            if (hasCosmetic) {
                pushLocalDelta(0);
                VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[PRIM_VCT_SPARK], GL11.GL_TRIANGLES, true, true);
                GlStateManager.popMatrix();
            } else {
                VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[PRIM_VCT_SPARK], GL11.GL_TRIANGLES, true, true);
            }
        }

        // 4) Additive emissive glow overlays (VCT emblems, molten golden cracks / violet crystal sheen, glowing spark!)
        if (allowAdditive) {
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GlStateManager.depthMask(false);

            if (bodyEm != null) {
                GlStateManager.color(1.0f, 0.96f, 0.85f, Math.min(1.0f, 0.62f * pulse));
                tm.bindTexture(bodyEm);
                VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[PRIM_BODY_ROOT], GL11.GL_TRIANGLES, true, true);
            }

            if (bladeEm != null) {
                float auraAlpha = useGold ? Math.min(1.0f, (0.58f + 0.30f * goldBlend) * pulse) : Math.min(1.0f, 0.65f * pulse);
                GlStateManager.color(1.0f, 1.0f, 1.0f, auraAlpha);
                tm.bindTexture(bladeEm);
                VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[PRIM_CRYSTAL_BLADE], GL11.GL_TRIANGLES, true, true);
            }

            if (sparkTex != null) {
                GlStateManager.color(1.0f, 0.86f, 0.42f, Math.min(1.0f, 0.82f * pulse));
                tm.bindTexture(sparkTex);
                if (hasCosmetic) {
                    pushLocalDelta(0);
                    VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[PRIM_VCT_SPARK], GL11.GL_TRIANGLES, true, true);
                    GlStateManager.popMatrix();
                } else {
                    VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[PRIM_VCT_SPARK], GL11.GL_TRIANGLES, true, true);
                }
            }

            GlStateManager.depthMask(true);
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.disableBlend();
        }

        GlStateManager.enableCull();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    /** Multiplies a weapon-local ActorX delta transform (tx,ty,tz, qx,qy,qz,qw) onto current GL matrix. */
    private void pushLocalDelta(int cosBoneIdx) {
        int o = cosBoneIdx * 7;
        float tx = cosPose[o], ty = cosPose[o + 1], tz = cosPose[o + 2];
        float qx = cosPose[o + 3], qy = cosPose[o + 4], qz = cosPose[o + 5], qw = cosPose[o + 6];
        float xx = qx * qx, yy = qy * qy, zz = qz * qz;
        float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        float wx = qw * qx, wy = qw * qy, wz = qw * qz;

        // Column-major local rigid matrix in weapon ActorX space
        deltaMat16[0]  = 1f - 2f * (yy + zz);
        deltaMat16[1]  = 2f * (xy + wz);
        deltaMat16[2]  = 2f * (xz - wy);
        deltaMat16[3]  = 0f;

        deltaMat16[4]  = 2f * (xy - wz);
        deltaMat16[5]  = 1f - 2f * (xx + zz);
        deltaMat16[6]  = 2f * (yz + wx);
        deltaMat16[7]  = 0f;

        deltaMat16[8]  = 2f * (xz + wy);
        deltaMat16[9]  = 2f * (yz - wx);
        deltaMat16[10] = 1f - 2f * (xx + yy);
        deltaMat16[11] = 0f;

        deltaMat16[12] = tx;
        deltaMat16[13] = ty;
        deltaMat16[14] = tz;
        deltaMat16[15] = 1f;

        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(deltaMat16).flip();
        GlStateManager.multMatrix(matBuf);
    }

    private boolean ensureGpuReady() {
        if (!ensureAssetsLoaded() || subMeshes == null || !VkEngine.get().isReady()) return false;
        if (gpuOpaque != null && gpuOpaque.length == subMeshes.length && gpuOpaque[0] != null) return true;
        gpuOpaque = new VkEngine.StaticMeshHandle[subMeshes.length];
        gpuEmissive = new VkEngine.StaticMeshHandle[subMeshes.length];
        for (int p = 0; p < subMeshes.length; p++) {
            float flag = (p == PRIM_CRYSTAL_BLADE) ? 0.72f : (p == PRIM_VCT_SPARK ? 0.0f : 0.48f);
            gpuOpaque[p] = uploadStatic(subMeshes[p], flag);
            gpuEmissive[p] = uploadStatic(subMeshes[p], 0.0f);
        }
        return gpuOpaque[0] != null;
    }

    private static VkEngine.StaticMeshHandle uploadStatic(KogitsuneModel.SubMesh sm, float shaderFlag) {
        int count = sm.indexCount;
        ByteBuffer buf = MemoryUtil.memAlloc(count * 48);
        try {
            long base = MemoryUtil.memAddress(buf);
            float[] v = sm.vertices;
            int[] idx = sm.indices;
            for (int i = 0; i < count; i++) {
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
            return VkEngine.get().uploadStaticPacked48Mesh(buf, count);
        } finally {
            MemoryUtil.memFree(buf);
        }
    }
}
