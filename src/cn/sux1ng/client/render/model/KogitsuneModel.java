package cn.sux1ng.client.render.model;

import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java 3D Vulkan renderer for VALORANT's <b>Kogitsune (稚狐夜刃 / Ayakashi Dual Wakizashi)</b>.
 *
 * <p>Upgraded with full 96-bone authentic VALORANT 1P Agent Arms (Jett / Omen) or Elbow-&gt;Hand
 * aligned Minecraft arms (eliminating all arm/blade clipping), native 70° VFOV framing (eliminating
 * camera near-plane clipping), framerate-independent analytic dual foxfire motion trails, swirling
 * 3D inspect foxfire wisps &amp; tsuba spirit rings, and corrected forward-up third-person grip.</p>
 */
public final class KogitsuneModel {

    public static final String MESH_RESOURCE = "/assets/meowclient/kogitsune/kogitsune.vmk";
    public static final String ANIMS_RESOURCE = "/assets/meowclient/kogitsune/kogitsune_anims.kka";
    public static final String SKIN_BASE_PATH = "/assets/meowclient/kogitsune/skins/";

    public enum Chroma {
        STANDARD("Standard", "standard", 0xB86BFF, 0xE6CCFF),
        RED("Red", "red", 0xFF3E38, 0xFFB09E),
        PINK("Pink", "pink", 0xFF70CC, 0xFFD4F2),
        BLUE("Blue", "blue", 0x48B8FF, 0xC4ECFF);

        public final String modeName;
        public final String fileKey;
        public final int glowRgb;
        public final int coreRgb;

        Chroma(String modeName, String fileKey, int glowRgb, int coreRgb) {
            this.modeName = modeName;
            this.fileKey = fileKey;
            this.glowRgb = glowRgb;
            this.coreRgb = coreRgb;
        }

        public static String[] modeNames() {
            Chroma[] vals = values();
            String[] out = new String[vals.length];
            for (int i = 0; i < vals.length; i++) out[i] = vals[i].modeName;
            return out;
        }

        public static Chroma fromModeName(String name) {
            if (name != null) {
                for (Chroma c : values()) {
                    if (c.modeName.equalsIgnoreCase(name)) return c;
                }
            }
            return STANDARD;
        }
    }

    public static final class SubMesh {
        public final int vertexCount;
        public final int indexCount;
        /** vertexCount * 8 floats: px, py, pz, nx, ny, nz, u, v (ActorX local meters). */
        public final float[] vertices;
        public final int[] indices;

        SubMesh(int vertexCount, int indexCount, float[] vertices, int[] indices) {
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
            this.vertices = vertices;
            this.indices = indices;
        }
    }

    private static final KogitsuneModel INSTANCE = new KogitsuneModel();

    public static KogitsuneModel get() {
        return INSTANCE;
    }

    private volatile boolean assetsLoaded;
    private volatile boolean loadFailed;
    private SubMesh[] subMeshes;
    private Map<String, KarambitArmsModel.ArmsClip> clips = Collections.emptyMap();
    private int clipJointCount = 96;

    // GPU static mesh handles (render thread)
    private VkEngine.StaticMeshHandle[] gpuOpaque;
    private VkEngine.StaticMeshHandle[] gpuEmissive;

    // Texture cache
    private final Map<String, ResourceLocation> texCache = new HashMap<>();
    private TextureManager boundTexManager;

    // Reusable scratch buffers (dynamically sized to clipJointCount = 96)
    private float[] poseA;
    private float[] poseB;
    private float[] poseOut;
    private final float[] bonePos = new float[3];
    private final float[] boneRot = new float[4];
    private final float[] mat16 = new float[16];
    private final FloatBuffer matBuf = BufferUtils.createFloatBuffer(16);

    private KogitsuneModel() {
    }

    public synchronized boolean ensureAssetsLoaded() {
        if (assetsLoaded) return true;
        if (loadFailed) return false;
        try {
            try (InputStream is = KogitsuneModel.class.getResourceAsStream(MESH_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                subMeshes = loadKogMesh(is);
            }
            try (InputStream is = KogitsuneModel.class.getResourceAsStream(ANIMS_RESOURCE)) {
                if (is == null) { loadFailed = true; return false; }
                clips = KarambitArmsModel.loadArmsAnims(is);
            }
            if (subMeshes == null || subMeshes.length == 0 || clips.isEmpty()) {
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
            System.err.println("[MeowClient][Kogitsune] Failed to load assets: " + t.getMessage());
            loadFailed = true;
            return false;
        }
    }

    public SubMesh[] getSubMeshes() {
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

    public static SubMesh[] loadKogMesh(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if (raw.length < 8) throw new IOException("Truncated KOGM");
        if (bb.get() != 'K' || bb.get() != 'O' || bb.get() != 'G' || bb.get() != 'M') {
            throw new IOException("Invalid KOGM magic");
        }
        int pCount = bb.getInt();
        SubMesh[] out = new SubMesh[pCount];
        for (int p = 0; p < pCount; p++) {
            int vc = bb.getInt();
            int ic = bb.getInt();
            float[] verts = new float[vc * 8];
            for (int i = 0; i < verts.length; i++) verts[i] = bb.getFloat();
            int[] idx = new int[ic];
            for (int i = 0; i < ic; i++) idx[i] = bb.getInt();
            out[p] = new SubMesh(vc, ic, verts, idx);
        }
        return out;
    }

    /** Backwards-compatible overload delegating to the full {@link ValArmsModel.HandStyle} renderer. */
    public void renderFirstPerson(
            AbstractClientPlayer player,
            Chroma chroma,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float scale, float offX, float offY, float offZ,
            float swayYaw, float swayPitch,
            float lightBrightness, boolean foxfireGlow, boolean renderMcHands, float pulseTimeSec) {
        renderFirstPerson(
                player, chroma,
                renderMcHands ? ValArmsModel.HandStyle.MC_BOTH : ValArmsModel.HandStyle.JETT_ARMS,
                fromClipName, fromTime, toClipName, toTime, blendAlpha,
                scale, offX, offY, offZ, swayYaw, swayPitch,
                lightBrightness, foxfireGlow, pulseTimeSec
        );
    }

    public void renderFirstPerson(
            AbstractClientPlayer player,
            Chroma chroma,
            ValArmsModel.HandStyle handStyle,
            String fromClipName, float fromTime,
            String toClipName, float toTime, float blendAlpha,
            float scale, float offX, float offY, float offZ,
            float swayYaw, float swayPitch,
            float lightBrightness, boolean weaponVfx, float pulseTimeSec) {
        if (!ensureGpuReady()) return;
        ResourceLocation baseTex = resolveTexture(SKIN_BASE_PATH + chroma.fileKey + ".png");
        if (baseTex == null) return;
        ResourceLocation emTex = weaponVfx ? resolveTexture(SKIN_BASE_PATH + "emissive_" + chroma.fileKey + ".png") : null;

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

        boolean isInspect = "inspect".equals(toClipName);
        boolean isAttack = toClipName != null && toClipName.startsWith("attack");
        boolean isEquip = toClipName != null && toClipName.startsWith("equip");

        GlStateManager.pushMatrix();
        // VALORANT 103° HFOV @ 16:9 == 70.5° VFOV, matching Minecraft's 70.0° hand VFOV!
        // Removing the old +0.25f Z push completely eliminates near-plane slicing and blade entanglement!
        GlStateManager.translate(offX, 0.01f + offY, 0.04f + offZ);
        if (Math.abs(swayYaw) > 0.001f || Math.abs(swayPitch) > 0.001f) {
            GlStateManager.rotate(swayPitch, 1f, 0f, 0f);
            GlStateManager.rotate(swayYaw, 0f, 1f, 0f);
        }
        if (Math.abs(scale - 1.0f) > 0.001f) {
            GlStateManager.translate(0f, -0.14f, -0.75f);
            GlStateManager.scale(scale, scale, scale);
            GlStateManager.translate(0f, 0.14f, 0.75f);
        }

        float pulse = 0.80f + 0.20f * (float) Math.sin(pulseTimeSec * 4.4f);
        if (isInspect || isAttack) pulse = Math.min(1.30f, pulse + 0.26f);

        // 1) Render authentic VALORANT 1P Agent Arms (Jett / Omen) or Elbow->Hand aligned MC arms
        ValArmsModel.get().renderHands(player, handStyle, poseOut, clipJointCount, lightBrightness);

        // 2) Render BOTH Right-hand blade (bone 0) AND Left-hand blade (bone 1)
        drawBladeAtBone(ValArmsModel.BONE_R_WEAPON, baseTex, emTex, chroma, lightBrightness, weaponVfx, pulse);
        drawBladeAtBone(ValArmsModel.BONE_L_WEAPON, baseTex, emTex, chroma, lightBrightness, weaponVfx, pulse);

        // 3) Rich 3D Kogitsune Foxfire Inspect & Slash VFX!
        if (weaponVfx && !VkEngine.get().isSilhouetteMaskActive() && !VkEngine.get().isShadowPassActive()) {
            // Analytic Foxfire Motion Ribbon Trails on BOTH spinning/slashing blades
            if (!"idle".equals(toClipName)) {
                float trailAlpha = isAttack ? 0.88f : (isInspect ? 0.75f : 0.58f);
                float trailWin = isAttack ? 0.15f : 0.20f;
                ValArmsModel.get().renderAnalyticBladeTrail(
                        toClip, ValArmsModel.BONE_R_WEAPON, toTime, trailWin,
                        0.16f, 0.66f, ValArmsModel.VFX_YOKAI_TRAIL,
                        chroma.glowRgb, chroma.coreRgb, trailAlpha
                );
                ValArmsModel.get().renderAnalyticBladeTrail(
                        toClip, ValArmsModel.BONE_L_WEAPON, toTime, trailWin,
                        0.16f, 0.66f, ValArmsModel.VFX_YOKAI_TRAIL,
                        chroma.glowRgb, chroma.coreRgb, trailAlpha
                );
            }

            // Swirling Foxfire Spirit Flames & Luminous Tsuba Halos around BOTH blades (dramatic during Inspect!)
            float inspectEnv = 0f;
            if (isInspect) {
                float dur = Math.max(1f, toClip.duration);
                float fadeIn = Math.min(1f, toTime / 0.30f);
                float fadeOut = Math.min(1f, Math.max(0f, (dur - toTime) / 0.40f));
                inspectEnv = Math.min(fadeIn, fadeOut);
            }

            int wispCount = isInspect ? 14 : (isAttack ? 8 : 4);
            float wispIntensity = isInspect ? (0.88f * inspectEnv + 0.18f) : (isAttack ? 0.68f : 0.28f);
            float wispRadius = isInspect ? 0.064f : 0.036f;
            float wispSize = isInspect ? 0.056f : 0.034f;
            float wispSpeed = isInspect ? 1.35f : 0.85f;

            ValArmsModel.get().renderBladeAuraSprites(
                    poseOut, ValArmsModel.BONE_R_WEAPON, 0.08f, 0.65f, wispRadius,
                    wispCount, wispSize, pulseTimeSec, wispIntensity,
                    ValArmsModel.VFX_YOKAI_FLAME, chroma.glowRgb, chroma.coreRgb, wispSpeed
            );
            ValArmsModel.get().renderBladeAuraSprites(
                    poseOut, ValArmsModel.BONE_L_WEAPON, 0.08f, 0.65f, wispRadius,
                    wispCount, wispSize, pulseTimeSec + 1.37f, wispIntensity,
                    ValArmsModel.VFX_YOKAI_FLAME, chroma.glowRgb, chroma.coreRgb, wispSpeed
            );

            if (isInspect || isEquip || isAttack) {
                float ringStr = isInspect ? (0.52f * inspectEnv + 0.16f) : 0.42f;
                float ringOut = isInspect ? 0.092f : 0.068f;
                ValArmsModel.get().renderBladeRingHalo(
                        poseOut, ValArmsModel.BONE_R_WEAPON, 0.06f,
                        0.024f, ringOut, pulseTimeSec, ringStr * pulse,
                        chroma.coreRgb, chroma.glowRgb
                );
                ValArmsModel.get().renderBladeRingHalo(
                        poseOut, ValArmsModel.BONE_L_WEAPON, 0.06f,
                        0.024f, ringOut, -pulseTimeSec * 1.1f, ringStr * pulse,
                        chroma.coreRgb, chroma.glowRgb
                );
            }
        }

        GlStateManager.popMatrix();
    }

    /** Renders the 3D Kogitsune fox-blade cleanly forward-up out of the player's third-person right fist. */
    public void renderThirdPerson(Chroma chroma, float scale, boolean foxfireGlow, float lightBrightness, float pulseTimeSec) {
        if (!ensureGpuReady()) return;
        ResourceLocation baseTex = resolveTexture(SKIN_BASE_PATH + chroma.fileKey + ".png");
        if (baseTex == null) return;
        ResourceLocation emTex = foxfireGlow ? resolveTexture(SKIN_BASE_PATH + "emissive_" + chroma.fileKey + ".png") : null;
        float pulse = 0.80f + 0.20f * (float) Math.sin(pulseTimeSec * 4.0f);

        GlStateManager.pushMatrix();
        // Fixed 3P orientation: in LayerHeldItem postRenderArm space, -Z is forward out of fist & -Y is up.
        // Blade local +Z runs -0.22..+0.665m -> rotate(180,Y) points forward (-Z), rotate(-18,X) tilts tip cleanly up!
        GlStateManager.translate(-0.02f, 0.10f, -0.05f);
        GlStateManager.rotate(-18f, 1f, 0f, 0f);
        GlStateManager.rotate(180f, 0f, 1f, 0f);
        float s = scale * 0.94f;
        GlStateManager.scale(s, s, s);
        drawDualPrimitives(baseTex, emTex, chroma, lightBrightness, foxfireGlow, pulse);
        GlStateManager.popMatrix();
    }

    private void drawBladeAtBone(int boneIndex, ResourceLocation baseTex, ResourceLocation emTex,
                                 Chroma chroma, float lightBrightness, boolean foxfireGlow, float pulse) {
        int o = boneIndex * 7;
        bonePos[0] = poseOut[o];     bonePos[1] = poseOut[o + 1]; bonePos[2] = poseOut[o + 2];
        boneRot[0] = poseOut[o + 3]; boneRot[1] = poseOut[o + 4]; boneRot[2] = poseOut[o + 5]; boneRot[3] = poseOut[o + 6];
        KarambitModel.boneToMinecraftMatrix(bonePos, boneRot, mat16);

        GlStateManager.pushMatrix();
        matBuf.clear();
        matBuf.put(mat16).flip();
        GlStateManager.multMatrix(matBuf);
        drawDualPrimitives(baseTex, emTex, chroma, lightBrightness, foxfireGlow, pulse);
        GlStateManager.popMatrix();
    }

    private void drawDualPrimitives(ResourceLocation baseTex, ResourceLocation emTex,
                                    Chroma chroma, float lightBrightness, boolean foxfireGlow, float pulse) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return;
        TextureManager tm = mc.getTextureManager();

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

        float br = Math.max(0.42f, Math.min(1.08f, lightBrightness));
        GlStateManager.color(br, br, br, 1.0f);
        tm.bindTexture(baseTex);
        VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[0], GL11.GL_TRIANGLES, true, true);

        if (foxfireGlow && !VkEngine.get().isSilhouetteMaskActive() && !VkEngine.get().isShadowPassActive()) {
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GlStateManager.depthMask(false);

            if (emTex != null) {
                GlStateManager.color(1.0f, 1.0f, 1.0f, Math.min(1.0f, 0.72f * pulse));
                tm.bindTexture(emTex);
                VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[0], GL11.GL_TRIANGLES, true, true);
            }

            if (gpuEmissive.length > 1 && gpuEmissive[1] != null) {
                int c = chroma.coreRgb;
                float r = ((c >> 16) & 0xFF) / 255f;
                float g = ((c >> 8) & 0xFF) / 255f;
                float b = (c & 0xFF) / 255f;
                GlStateManager.color(r, g, b, Math.min(1.0f, 0.85f * pulse));
                GlStateManager.disableTexture2D();
                VkEngine.get().drawStaticPacked48Mesh(gpuEmissive[1], GL11.GL_TRIANGLES, false, false);
                GlStateManager.enableTexture2D();
            }

            GlStateManager.depthMask(true);
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.disableBlend();
        } else if (gpuOpaque.length > 1 && gpuOpaque[1] != null) {
            tm.bindTexture(baseTex);
            VkEngine.get().drawStaticPacked48Mesh(gpuOpaque[1], GL11.GL_TRIANGLES, true, true);
        }

        GlStateManager.enableCull();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableAlpha();
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.enableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    private boolean ensureGpuReady() {
        if (!ensureAssetsLoaded() || subMeshes == null || !VkEngine.get().isReady()) return false;
        if (gpuOpaque != null && gpuOpaque.length == subMeshes.length && gpuOpaque[0] != null) return true;
        gpuOpaque = new VkEngine.StaticMeshHandle[subMeshes.length];
        gpuEmissive = new VkEngine.StaticMeshHandle[subMeshes.length];
        for (int p = 0; p < subMeshes.length; p++) {
            gpuOpaque[p] = uploadStatic(subMeshes[p], 0.64f);
            gpuEmissive[p] = uploadStatic(subMeshes[p], 0.0f);
        }
        return gpuOpaque[0] != null;
    }

    private static VkEngine.StaticMeshHandle uploadStatic(SubMesh sm, float shaderFlag) {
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

    private ResourceLocation resolveTexture(String resPath) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (boundTexManager != tm) {
            texCache.clear();
            boundTexManager = tm;
        }
        ResourceLocation cached = texCache.get(resPath);
        if (cached != null) return cached;
        try (InputStream is = KogitsuneModel.class.getResourceAsStream(resPath)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            ResourceLocation loc = tm.getDynamicTextureLocation("meow_kog_" + Math.abs(resPath.hashCode()), dyn);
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
