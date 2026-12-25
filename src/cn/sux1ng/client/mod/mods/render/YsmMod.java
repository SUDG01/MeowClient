package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.mmd.MmdAnimator;
import cn.sux1ng.client.render.mmd.PmxModel;
import cn.sux1ng.client.render.mmd.VmdMotion;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.ysm.BedrockAnimSet;
import cn.sux1ng.client.render.ysm.BedrockGeoModel;
import cn.sux1ng.client.render.ysm.YsmPackManager;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Unified native Yes Steve Model (YSM Spec 1 &amp; Spec 2 / Bedrock 1.12.0) AND MikuMikuDance
 * ({@code .pmx} + {@code .tga}/{@code .png} + {@code .vmd}) character renderer for pure Vulkan.
 * Supports built-in {@code MeowNeko}, open YSM packs in {@code MeowClient/ysm/}, and MMD model folders
 * in {@code MeowClient/mmd/} (or {@code MeowClient/ysm/}), with full skeletal animation, multi-layer
 * YSM parallel controllers, recursive first-person arm (bare-handed and while holding items),
 * held item attachment, and optional native Vulkan 3D silhouette OutlineGlow.
 */
public final class YsmMod extends Mod {
    private static final long START_NANOS = System.nanoTime();
    private static final float PIXEL = 1.0f / 16.0f;

    public final ModeValue model;
    public final NumberValue textureIndex = new NumberValue("TextureIndex", 0.0, 0.0, 15.0, 1.0);
    public final NumberValue scale = new NumberValue("Scale", 1.0, 0.5, 2.0, 0.05);
    public final ModeValue emoteKey = new ModeValue("EmoteKey", "B", new String[]{"B", "G", "H", "V", "Z"});
    public final BooleanValue autoThirdPerson = new BooleanValue("AutoThirdPerson", true);
    public final BooleanValue firstPersonArm = new BooleanValue("FirstPersonArm", true);
    public final BooleanValue showHeldItem = new BooleanValue("ShowHeld", true);
    public final BooleanValue shadowModel = new BooleanValue("YsmShadow", false);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.1, 0.3, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());

    private final BedrockAnimSet.MolangContext molang = new BedrockAnimSet.MolangContext();
    private final BedrockAnimSet.BonePose scratchPose = new BedrockAnimSet.BonePose();
    private final float[] scratchVec3 = new float[3];

    private String activeEmoteName;
    private long emoteStartNanos;
    private int savedThirdPersonView = -1;
    private long lastMolangNanos = 0L;
    private float lastBodyYaw = 0f;
    private String lastVarPackId = null;

    public YsmMod() {
        super("YSM", Category.RENDER);
        YsmPackManager.get().ensureLoaded();
        this.model = new ModeValue("Model", YsmPackManager.BUILTIN_ID, YsmPackManager.get().packNames());
        addValues(model, textureIndex, scale, emoteKey, autoThirdPerson, firstPersonArm, showHeldItem,
                shadowModel, outlineGlow, glowStrength);
    }

    @Override
    public void disable() {
        stopEmote();
    }

    public void reloadPacks() {
        YsmPackManager.get().reload();
        model.setModes(YsmPackManager.get().packNames());
    }

    public int resolveEmoteKeyCode() {
        String k = emoteKey.getValue();
        if ("G".equalsIgnoreCase(k)) return Keyboard.KEY_G;
        if ("H".equalsIgnoreCase(k)) return Keyboard.KEY_H;
        if ("V".equalsIgnoreCase(k)) return Keyboard.KEY_V;
        if ("Z".equalsIgnoreCase(k)) return Keyboard.KEY_Z;
        return Keyboard.KEY_B;
    }

    public static boolean handleHotkey(int keyCode) {
        YsmMod mod = getInstance();
        if (mod == null || !mod.isEnable() || keyCode <= 0) return false;
        if (keyCode != mod.resolveEmoteKeyCode()) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.currentScreen != null) return false;
        mc.displayGuiScreen(new cn.sux1ng.client.gui.YsmEmoteWheelScreen(keyCode));
        return true;
    }

    public void playEmote(String clipName) {
        if (clipName == null || clipName.isEmpty()) {
            stopEmote();
            return;
        }
        YsmPackManager.YsmPack pack = resolveActivePack();
        if (pack == null) return;
        boolean exists = pack.isMmd() ? (pack.findVmdMotion(clipName) != null) : (pack.findEmoteClip(clipName) != null);
        if (!exists) return;
        this.activeEmoteName = clipName;
        this.emoteStartNanos = System.nanoTime();
        if (autoThirdPerson.getValue() && mc != null && mc.gameSettings != null && mc.gameSettings.thirdPersonView == 0) {
            savedThirdPersonView = 0;
            mc.gameSettings.thirdPersonView = 2;
        }
    }

    public void stopEmote() {
        this.activeEmoteName = null;
        this.emoteStartNanos = 0L;
        if (savedThirdPersonView >= 0 && mc != null && mc.gameSettings != null) {
            mc.gameSettings.thirdPersonView = savedThirdPersonView;
        }
        savedThirdPersonView = -1;
    }

    public boolean isEmotePlaying() {
        return activeEmoteName != null;
    }

    public String getActiveEmoteName() {
        return activeEmoteName;
    }

    public List<String> listEmotes(YsmPackManager.YsmPack pack) {
        if (pack == null) return Collections.emptyList();
        return pack.listEmoteNames();
    }

    public static String emoteDisplayName(YsmPackManager.YsmPack pack, String clipName) {
        if (clipName == null || clipName.isEmpty()) return "";
        boolean zh = ClientLanguage.isChinese();
        if (pack != null) {
            String custom = pack.emoteLabel(clipName, zh);
            if (custom != null && !custom.isEmpty()) return custom;
        }
        return emoteDisplayName(clipName);
    }

    public static String emoteDisplayName(String clipName) {
        if (clipName == null || clipName.isEmpty()) return "";
        String k = clipName.toLowerCase(Locale.ROOT);
        int dot = k.lastIndexOf('.');
        String leaf = dot >= 0 ? k.substring(dot + 1) : k;
        boolean zh = ClientLanguage.isChinese();
        if ("wave".equals(leaf)) return zh ? "挥手打招呼" : "Wave";
        if ("heart".equals(leaf)) return zh ? "比心" : "Heart";
        if ("sit".equals(leaf)) return zh ? "坐下休息" : "Sit";
        if ("dance".equals(leaf)) return zh ? "元气热舞" : "Dance";
        if ("cheer".equals(leaf)) return zh ? "欢呼庆祝" : "Cheer";
        if ("spin".equals(leaf)) return zh ? "优雅转圈" : "Spin";
        if (leaf.length() > 1) {
            return Character.toUpperCase(leaf.charAt(0)) + leaf.substring(1).replace('_', ' ');
        }
        return leaf.toUpperCase(Locale.ROOT);
    }

    public static YsmMod getInstance() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(YsmMod.class);
    }

    public YsmPackManager.YsmPack resolveActivePack() {
        return YsmPackManager.get().getPack(model.getValue());
    }

    private void syncPackVars(YsmPackManager.YsmPack pack) {
        if (pack == null) return;
        if (!pack.id.equals(lastVarPackId)) {
            molang.variables.clear();
            molang.setDefaultVars(pack.defaultVars);
            lastVarPackId = pack.id;
        }
    }

    /**
     * Hooked from {@code RenderPlayer.doRender}. Replaces the local player's 3rd-person vanilla model
     * with the selected YSM Bedrock or MMD PMX skeletal model.
     */
    public static boolean renderThirdPersonPlayer(
            AbstractClientPlayer player, double x, double y, double z, float partialTicks) {
        YsmMod mod = getInstance();
        if (mod == null || !mod.isEnable() || player == null || player.isSpectator() || player.isInvisible()) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || player != mc.thePlayer) {
            return false;
        }
        VkEngine vk = VkEngine.get();
        if (vk.isShadowPassActive() && !mod.shadowModel.getValue()) {
            return false;
        }
        YsmPackManager.YsmPack pack = mod.resolveActivePack();
        if (pack == null || (!pack.isMmd() && pack.mainModel == null)) {
            return false;
        }

        mod.syncPackVars(pack);
        mod.fillMolang(player, partialTicks);
        float bodyYaw = interpolateAngle(player.prevRenderYawOffset, player.renderYawOffset, partialTicks);
        float totalScale = mod.scale.getValue().floatValue() * pack.heightScale;

        // Pre-skin MMD once so both main pass and optional OutlineGlow share the exact skinned pose
        if (pack.isMmd()) {
            VmdMotion vmd = mod.selectVmd(pack);
            float vmdTime = vmd != null ? Math.max(0f, (System.nanoTime() - mod.emoteStartNanos) * 1.0e-9f) : 0f;
            pack.mmdAnimator.updatePose(mod.molang, vmd, vmdTime);
        }

        try (RenderState saved = RenderState.capture()) {
            mod.drawThirdPersonInternal(pack, player, x, y, z, bodyYaw, totalScale, true);
        }

        if (mod.outlineGlow.getValue() && vk.isReady() && !vk.isSilhouetteMaskActive() && !vk.isShadowPassActive()) {
            TonalScheme s = MeowTheme.scheme();
            float r1 = ((s.primary >> 16) & 255) / 255f;
            float g1 = ((s.primary >> 8) & 255) / 255f;
            float b1 = (s.primary & 255) / 255f;
            float r2 = ((s.secondary >> 16) & 255) / 255f;
            float g2 = ((s.secondary >> 8) & 255) / 255f;
            float b2 = (s.secondary & 255) / 255f;
            float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);
            try (RenderState saved = RenderState.capture()) {
                if (vk.beginSilhouetteMask(r1, g1, b1, true)) {
                    try {
                        mod.drawThirdPersonInternal(pack, player, x, y, z, bodyYaw, totalScale, false);
                    } finally {
                        vk.endSilhouetteMask();
                    }
                    vk.compositeSilhouetteGlow(2.1f, 1.55f, mod.glowStrength.getValue().floatValue(),
                            0f, true, r2, g2, b2, timeSec);
                }
            }
        }
        return true;
    }

    /** Pre-uploads active YSM / MMD textures before entering the Vulkan shadow render pass. */
    public static void prewarmShadowTextures() {
        YsmMod mod = getInstance();
        if (mod == null || !mod.isEnable() || !mod.shadowModel.getValue()) return;
        YsmPackManager.YsmPack pack = mod.resolveActivePack();
        if (pack == null) return;
        if (pack.isMmd()) {
            for (int i = 0; i < pack.textures.size(); i++) {
                YsmPackManager.get().bindTexture(pack, i);
            }
        } else {
            YsmPackManager.get().bindTexture(pack, mod.textureIndex.getValue().intValue());
        }
    }

    /**
     * Renders the local player's animated YSM or MMD character directly into the active 2048x2048
     * Vulkan shadow pass (including 1st-person self-shadow so the player sees their own moving shadow!).
     */
    public static boolean renderThirdPersonShadow(
            AbstractClientPlayer player, double x, double y, double z, float partialTicks) {
        YsmMod mod = getInstance();
        if (mod == null || !mod.isEnable() || player == null || player.isSpectator() || player.isInvisible()) {
            return false;
        }
        if (!mod.shadowModel.getValue()) return false;
        YsmPackManager.YsmPack pack = mod.resolveActivePack();
        if (pack == null || (!pack.isMmd() && pack.mainModel == null)) {
            return false;
        }
        mod.syncPackVars(pack);
        mod.fillMolang(player, partialTicks);
        float bodyYaw = interpolateAngle(player.prevRenderYawOffset, player.renderYawOffset, partialTicks);
        float totalScale = mod.scale.getValue().floatValue() * pack.heightScale;

        if (pack.isMmd()) {
            VmdMotion vmd = mod.selectVmd(pack);
            float vmdTime = vmd != null ? Math.max(0f, (System.nanoTime() - mod.emoteStartNanos) * 1.0e-9f) : 0f;
            pack.mmdAnimator.updatePose(mod.molang, vmd, vmdTime);
        }
        try (RenderState saved = RenderState.capture()) {
            mod.drawThirdPersonInternal(pack, player, x, y, z, bodyYaw, totalScale, false);
        }
        return true;
    }

    /**
     * Hooked from {@code ItemRenderer.renderPlayerArm} when bare-handed in first person.
     */
    public static boolean renderFirstPersonArm(AbstractClientPlayer player, float equipProgress, float swingProgress) {
        return renderFirstPersonArmInternal(player, equipProgress, swingProgress, false);
    }

    /**
     * Hooked from {@code ItemRenderer.renderItemInFirstPerson} when holding an item so the player
     * still sees their YSM / MMD character's anime sleeve and hand gripping/swinging with the item.
     */
    public static void renderFirstPersonHeldArm(AbstractClientPlayer player, float equipProgress, float swingProgress) {
        renderFirstPersonArmInternal(player, equipProgress, swingProgress, true);
    }

    private static boolean renderFirstPersonArmInternal(
            AbstractClientPlayer player, float equipProgress, float swingProgress, boolean holdingItem) {
        YsmMod mod = getInstance();
        if (mod == null || !mod.isEnable() || !mod.firstPersonArm.getValue() || player == null) {
            return false;
        }
        YsmPackManager.YsmPack pack = mod.resolveActivePack();
        if (pack == null) return false;
        mod.syncPackVars(pack);

        if (pack.isMmd()) {
            return mod.renderMmdFirstPersonArm(pack, equipProgress, swingProgress, holdingItem);
        }
        if (pack.armModel == null) return false;

        BedrockGeoModel.Bone rightArm = pack.armModel.findBone("RightArm", "rightArm", "arm_right", "right_arm");
        if (rightArm == null || !rightArm.hasAnyCubes()) {
            // Fallback to mainModel RightArm if armModel didn't have cubes under RightArm
            if (pack.mainModel != null) {
                rightArm = pack.mainModel.findBone("RightArm", "rightArm", "arm_right", "right_arm");
            }
            if (rightArm == null || !rightArm.hasAnyCubes()) return false;
        }
        int texIdx = mod.textureIndex.getValue().intValue();
        if (YsmPackManager.get().bindTexture(pack, texIdx) == null) {
            return false;
        }

        // Compute arm subtree bounds so both 11px Steve-scale arms and 23px Hi-Res YSM arms frame naturally
        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        BedrockGeoModel.computeSubtreeBounds(rightArm, bounds);
        float armLen = Math.max(4.0f, bounds[4] - bounds[1]);
        float cx = (bounds[0] + bounds[3]) * 0.5f;
        float cz = (bounds[2] + bounds[5]) * 0.5f;
        float topY = bounds[4];
        float normScale = (11.5f / armLen) * PIXEL;

        try (RenderState saved = RenderState.capture()) {
            float f = -0.3f * MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
            float f1 = 0.4f * MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI * 2.0f);
            float f2 = -0.4f * MathHelper.sin(swingProgress * (float) Math.PI);
            GlStateManager.translate(f, f1, f2);
            if (holdingItem) {
                // Position the YSM forearm/hand neatly beneath and behind the held item handle, hand pointing forward
                GlStateManager.translate(0.46f, -0.56f - equipProgress * 0.55f, -0.68f);
                float f3 = MathHelper.sin(swingProgress * swingProgress * (float) Math.PI);
                float f4 = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
                GlStateManager.rotate(24.0f + f3 * -18.0f, 0f, 1f, 0f);
                GlStateManager.rotate(106.0f - f4 * 46.0f, 1f, 0f, 0f);
                GlStateManager.rotate(-14.0f + f4 * -16.0f, 0f, 0f, 1f);
                GlStateManager.scale(0.92f, 0.92f, 0.92f);
            } else {
                // Bare-handed YSM arm extending from bottom-right with hand & fingers pointing forward-left!
                GlStateManager.translate(0.50f, -0.48f - equipProgress * 0.6f, -0.64f);
                float f3 = MathHelper.sin(swingProgress * swingProgress * (float) Math.PI);
                float f4 = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
                GlStateManager.rotate(26.0f + f4 * 52.0f, 0f, 1f, 0f);
                GlStateManager.rotate(108.0f - f4 * 32.0f, 1f, 0f, 0f);
                GlStateManager.rotate(-16.0f + f3 * -18.0f, 0f, 0f, 1f);
            }

            GlStateManager.enableTexture2D();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.disableCull();
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(516, 0.1f);
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.disableLighting();
            GlStateManager.color(1f, 1f, 1f, 1f);

            GlStateManager.scale(normScale, normScale, normScale);
            // Put mid-forearm at origin so shoulder extends toward +Y (behind camera) and hand extends toward -Y (forward!)
            GlStateManager.translate(-cx, -(topY - armLen * 0.45f), -cz);
            mod.renderArmBoneRecursive(rightArm, pack, true, 1f, 1f, 1f, 1f);
        }
        return true;
    }

    private boolean renderMmdFirstPersonArm(
            YsmPackManager.YsmPack pack, float equipProgress, float swingProgress, boolean holdingItem) {
        if (pack == null || !pack.isMmd()) return false;
        PmxModel pmx = pack.pmxModel;
        if (!pack.mmdAnimator.getRightArmAnchor(scratchVec3)) return false;

        // Straighten MMD right arm downward along -Y so sleeve & hand point cleanly forward in 1st-person
        molang.animTime = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);
        molang.limbSwingAmount = 0f;
        molang.headYaw = 0f;
        molang.headPitch = 0f;
        molang.swingProgress = 0f;
        molang.sneaking = false;
        molang.sprinting = false;
        molang.onGround = true;
        pack.mmdAnimator.updatePose(molang, null, 0f);
        float[] handPos = new float[3];
        boolean hasHand = pack.mmdAnimator.getRightHandWorldPos(handPos);
        float midX = hasHand ? (scratchVec3[0] + handPos[0]) * 0.5f : scratchVec3[0] + 1.4f;
        float midY = hasHand ? (scratchVec3[1] + handPos[1]) * 0.5f : scratchVec3[1] - 2.4f;
        float midZ = hasHand ? (scratchVec3[2] + handPos[2]) * 0.5f : scratchVec3[2];

        try (RenderState saved = RenderState.capture()) {
            float f = -0.3f * MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
            float f1 = 0.4f * MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI * 2.0f);
            float f2 = -0.4f * MathHelper.sin(swingProgress * (float) Math.PI);
            GlStateManager.translate(f, f1, f2);
            if (holdingItem) {
                GlStateManager.translate(0.46f, -0.56f - equipProgress * 0.55f, -0.66f);
                float f3 = MathHelper.sin(swingProgress * swingProgress * (float) Math.PI);
                float f4 = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
                GlStateManager.rotate(24.0f + f3 * -18.0f, 0f, 1f, 0f);
                GlStateManager.rotate(104.0f - f4 * 46.0f, 1f, 0f, 0f);
                GlStateManager.rotate(-22.0f + f4 * -16.0f, 0f, 0f, 1f);
            } else {
                GlStateManager.translate(0.48f, -0.48f - equipProgress * 0.6f, -0.62f);
                float f3 = MathHelper.sin(swingProgress * swingProgress * (float) Math.PI);
                float f4 = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
                GlStateManager.rotate(26.0f + f4 * 50.0f, 0f, 1f, 0f);
                GlStateManager.rotate(106.0f - f4 * 32.0f, 1f, 0f, 0f);
                GlStateManager.rotate(-24.0f + f3 * -18.0f, 0f, 0f, 1f);
            }
            // Compensate remaining slight outward A-pose tilt of MMD right arm (+X, -Y) -> align cleanly along -Y
            GlStateManager.rotate(22.0f, 0f, 0f, 1f);

            GlStateManager.enableTexture2D();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.disableCull();
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(516, 0.1f);
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.disableLighting();
            GlStateManager.color(1f, 1f, 1f, 1f);

            float s = pmx.autoScale * 1.25f;
            GlStateManager.scale(s, s, s);
            GlStateManager.translate(-midX, -midY, -midZ);
            pack.mmdAnimator.drawSkinnedMesh(
                    idx -> YsmPackManager.get().bindTexture(pack, idx) != null,
                    1f, 1f, 1f, 1f, true);
        }
        return true;
    }

    private void renderArmBoneRecursive(BedrockGeoModel.Bone bone, YsmPackManager.YsmPack pack,
                                        boolean isArmRoot, float r, float g, float b, float a) {
        if (bone == null || bone.neverRender) return;
        GlStateManager.pushMatrix();
        // Skip the top-level RightArm bindRot (A-pose flare) so arm extends straight in camera frame
        float rx = isArmRoot ? 0f : bone.bindRotX;
        float ry = isArmRoot ? 0f : bone.bindRotY;
        float rz = isArmRoot ? 0f : bone.bindRotZ;
        if (rx != 0f || ry != 0f || rz != 0f) {
            GlStateManager.translate(bone.pivotX, bone.pivotY, bone.pivotZ);
            if (rz != 0f) GlStateManager.rotate(rz, 0f, 0f, 1f);
            if (ry != 0f) GlStateManager.rotate(-ry, 0f, 1f, 0f);
            if (rx != 0f) GlStateManager.rotate(-rx, 1f, 0f, 0f);
            GlStateManager.translate(-bone.pivotX, -bone.pivotY, -bone.pivotZ);
        }
        if (!bone.cubes.isEmpty()) {
            drawBoneCubes(bone, r, g, b, a);
        }
        for (BedrockGeoModel.Bone child : bone.children) {
            renderArmBoneRecursive(child, pack, false, r, g, b, a);
        }
        GlStateManager.popMatrix();
    }

    /** Direct standalone render entry point used by GPU verification tests. */
    public void renderPackDirect(YsmPackManager.YsmPack pack, float animTimeSec, float bodyYawDeg, float renderScale) {
        renderPackWithClip(pack, null, textureIndex.getValue().intValue(), animTimeSec, bodyYawDeg, renderScale);
    }

    /**
     * Renders any YSM or MMD pack with an explicit clip / VMD name and texture index,
     * powering both the live interactive 3D {@code YsmBrowserScreen} and GPU verification tests.
     */
    public void renderPackWithClip(YsmPackManager.YsmPack pack, String clipName, int texIdx,
                                   float animTimeSec, float bodyYawDeg, float renderScale) {
        if (pack == null) return;
        syncPackVars(pack);
        molang.animTime = animTimeSec;
        molang.lifeTime = animTimeSec;
        molang.deltaTime = 0.016f;
        molang.limbSwing = animTimeSec * 4.0f;
        molang.limbSwingAmount = 0.0f;
        molang.groundSpeed = 0.0f;
        molang.verticalSpeed = 0.0f;
        molang.yawSpeed = 0.0f;
        molang.headYaw = 0f;
        molang.headPitch = 0f;
        molang.hurtTime = 0f;
        molang.swingProgress = 0f;
        molang.sneaking = false;
        molang.sprinting = false;
        molang.onGround = true;
        molang.inWater = false;

        if (pack.isMmd()) {
            VmdMotion vmd = (clipName != null && !clipName.isEmpty() && !"idle".equalsIgnoreCase(clipName))
                    ? pack.findVmdMotion(clipName) : null;
            pack.mmdAnimator.updatePose(molang, vmd, animTimeSec);
            GlStateManager.pushMatrix();
            GlStateManager.rotate(180.0f - bodyYawDeg, 0f, 1f, 0f);
            float s = renderScale * pack.pmxModel.autoScale;
            GlStateManager.scale(s, s, s);
            GlStateManager.translate(0f, -pack.pmxModel.minY, 0f);
            setupModelRenderState(1f, 1f, 1f, 1f);
            pack.mmdAnimator.drawSkinnedMesh(
                    idx -> YsmPackManager.get().bindTexture(pack, idx) != null,
                    1f, 1f, 1f, 1f, false);
            GlStateManager.popMatrix();
            return;
        }

        if (pack.mainModel == null) return;
        if (YsmPackManager.get().bindTexture(pack, texIdx) == null) return;

        BedrockAnimSet.Clip clip = null;
        if (clipName != null && !clipName.isEmpty()) {
            clip = pack.findEmoteClip(clipName);
            if (clip == null) clip = pack.animations.findClip(clipName);
        }
        if (clip == null) {
            clip = pack.animations.findClip("idle", "stand");
        }
        evaluateMolangHooks(pack, clip);

        GlStateManager.pushMatrix();
        GlStateManager.rotate(180.0f - bodyYawDeg, 0f, 1f, 0f);
        // Normalize overly tall YSM models (e.g. 38px) subtly only when previewing if needed; keep 1:1 PIXEL in-world
        GlStateManager.scale(renderScale * PIXEL, renderScale * PIXEL, renderScale * PIXEL);
        setupModelRenderState(1f, 1f, 1f, 1f);
        for (BedrockGeoModel.Bone root : pack.mainModel.roots) {
            renderBoneHierarchy(root, pack, clip, texIdx, null, false, 1.0f, 1.0f, 1.0f, 1.0f);
        }
        GlStateManager.popMatrix();
    }

    /** Standalone direct 1st-person arm render used by GPU visual verification tests. */
    public void renderPackFirstPersonArmDirect(YsmPackManager.YsmPack pack, int texIdx, boolean holdingItem) {
        if (pack == null) return;
        syncPackVars(pack);
        if (pack.isMmd()) {
            renderMmdFirstPersonArm(pack, 0f, 0f, holdingItem);
            return;
        }
        if (pack.armModel == null) return;
        BedrockGeoModel.Bone rightArm = pack.armModel.findBone("RightArm", "rightArm", "arm_right", "right_arm");
        if (rightArm == null || !rightArm.hasAnyCubes()) {
            rightArm = pack.mainModel != null ? pack.mainModel.findBone("RightArm", "rightArm", "arm_right", "right_arm") : null;
        }
        if (rightArm == null || !rightArm.hasAnyCubes()) return;
        if (YsmPackManager.get().bindTexture(pack, texIdx) == null) return;

        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        BedrockGeoModel.computeSubtreeBounds(rightArm, bounds);
        float armLen = Math.max(4.0f, bounds[4] - bounds[1]);
        float cx = (bounds[0] + bounds[3]) * 0.5f;
        float cz = (bounds[2] + bounds[5]) * 0.5f;
        float topY = bounds[4];
        float normScale = (11.5f / armLen) * PIXEL;

        try (RenderState saved = RenderState.capture()) {
            GlStateManager.translate(0.46f, -0.46f, -0.70f);
            GlStateManager.rotate(26.0f, 0f, 1f, 0f);
            GlStateManager.rotate(108.0f, 1f, 0f, 0f);
            GlStateManager.rotate(-16.0f, 0f, 0f, 1f);
            setupModelRenderState(1f, 1f, 1f, 1f);
            GlStateManager.scale(normScale, normScale, normScale);
            GlStateManager.translate(-cx, -(topY - armLen * 0.45f), -cz);
            renderArmBoneRecursive(rightArm, pack, true, 1f, 1f, 1f, 1f);
        }
    }

    private void drawThirdPersonInternal(
            YsmPackManager.YsmPack pack, AbstractClientPlayer player,
            double x, double y, double z, float bodyYaw, float totalScale, boolean drawHeldItem) {
        boolean isHurt = player != null && (player.hurtTime > 0 || player.deathTime > 0);
        boolean useCustomHitOverlay = isHurt && AnimationsMod.isHitColorActive();
        float hurtTint = (isHurt && !useCustomHitOverlay) ? 0.55f : 1.0f;

        cn.sux1ng.client.render.vulkan.VkRenderState vkState = VkEngine.get().state;
        boolean prevCombine = vkState != null && vkState.texEnvCombine;
        float prevR = vkState != null ? vkState.texEnvR : 0f;
        float prevG = vkState != null ? vkState.texEnvG : 0f;
        float prevB = vkState != null ? vkState.texEnvB : 0f;
        float prevA = vkState != null ? vkState.texEnvA : 0f;

        if (useCustomHitOverlay && vkState != null) {
            float[] hitRgba = AnimationsMod.resolveHitColor(player, 0.0f);
            vkState.texEnvCombine = true;
            vkState.texEnvR = hitRgba[0];
            vkState.texEnvG = hitRgba[1];
            vkState.texEnvB = hitRgba[2];
            vkState.texEnvA = hitRgba[3];
        }

        try {
            if (pack.isMmd()) {
                GlStateManager.pushMatrix();
                GlStateManager.translate(x, y, z);
                GlStateManager.rotate(180.0f - bodyYaw, 0f, 1f, 0f);
                float s = totalScale * pack.pmxModel.autoScale;
                GlStateManager.scale(s, s, s);
                GlStateManager.translate(0f, -pack.pmxModel.minY, 0f);
                setupModelRenderState(1.0f, hurtTint, hurtTint, 1.0f);
                if (player != null) {
                    int bright = player.getBrightnessForRender(1.0f);
                    OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) (bright % 65536), (float) (bright / 65536));
                }
                pack.mmdAnimator.drawSkinnedMesh(
                        idx -> YsmPackManager.get().bindTexture(pack, idx) != null,
                        1.0f, hurtTint, hurtTint, 1.0f, false);

                // Optional held item at right hand bone (without hit tint on weapon)
                if (drawHeldItem && showHeldItem.getValue() && player != null && player.getHeldItem() != null
                        && pack.mmdAnimator.getRightHandWorldPos(scratchVec3)) {
                    if (useCustomHitOverlay && vkState != null) vkState.texEnvCombine = false;
                    ItemStack held = player.getHeldItem();
                    try (RenderState itemSaved = RenderState.capture()) {
                        GlStateManager.translate(scratchVec3[0], scratchVec3[1], scratchVec3[2]);
                        float invS = 1.0f / Math.max(1e-4f, s);
                        GlStateManager.scale(invS, invS, invS);
                        if (!ValorantKnifeMod.renderThirdPerson(player, held) && !Cs2KnifeMod.renderThirdPerson(player, held)) {
                            GlStateManager.rotate(-90f, 1f, 0f, 0f);
                            GlStateManager.scale(0.55f, 0.55f, 0.55f);
                            Minecraft.getMinecraft().getItemRenderer().renderItem(player, held, ItemCameraTransforms.TransformType.THIRD_PERSON);
                        }
                    }
                }
                GlStateManager.popMatrix();
                return;
            }

            int texIdx = textureIndex.getValue().intValue();
            if (YsmPackManager.get().bindTexture(pack, texIdx) == null) {
                return;
            }
            BedrockAnimSet.Clip clip = selectClip(pack);
            evaluateMolangHooks(pack, clip);

            GlStateManager.pushMatrix();
            GlStateManager.translate(x, y, z);
            GlStateManager.rotate(180.0f - bodyYaw, 0f, 1f, 0f);
            GlStateManager.scale(totalScale * PIXEL, totalScale * PIXEL, totalScale * PIXEL);
            setupModelRenderState(1.0f, hurtTint, hurtTint, 1.0f);

            if (player != null) {
                int bright = player.getBrightnessForRender(1.0f);
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) (bright % 65536), (float) (bright / 65536));
            }

            for (BedrockGeoModel.Bone root : pack.mainModel.roots) {
                renderBoneHierarchy(root, pack, clip, texIdx, player, drawHeldItem, 1.0f, hurtTint, hurtTint, 1.0f);
            }
            GlStateManager.popMatrix();
        } finally {
            if (useCustomHitOverlay && vkState != null) {
                vkState.texEnvCombine = prevCombine;
                vkState.texEnvR = prevR;
                vkState.texEnvG = prevG;
                vkState.texEnvB = prevB;
                vkState.texEnvA = prevA;
            }
        }
    }

    private static void setupModelRenderState(float r, float g, float b, float a) {
        GlStateManager.enableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.disableCull();
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(516, 0.1f);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableLighting();
        GlStateManager.color(r, g, b, a);
    }

    private void evaluateMolangHooks(YsmPackManager.YsmPack pack, BedrockAnimSet.Clip activeClip) {
        if (pack == null || pack.animations == null) return;
        for (BedrockAnimSet.Clip c : pack.animations.preParallelClips) c.evaluateMolangHook(molang);
        if (activeClip != null) activeClip.evaluateMolangHook(molang);
        for (BedrockAnimSet.Clip c : pack.animations.parallelClips) c.evaluateMolangHook(molang);
    }

    private void renderBoneHierarchy(
            BedrockGeoModel.Bone bone, YsmPackManager.YsmPack pack, BedrockAnimSet.Clip clip, int texIdx,
            AbstractClientPlayer player, boolean drawHeldItem, float r, float g, float b, float a) {
        if (bone == null || bone.neverRender) return;

        // Start from bind pose (additive rotation/position, multiplicative scale per Bedrock / GeckoLib / YSM spec!)
        float rx = bone.bindRotX;
        float ry = bone.bindRotY;
        float rz = bone.bindRotZ;
        float px = 0f, py = 0f, pz = 0f;
        float sx = 1f, sy = 1f, sz = 1f;

        // 1. Pre-parallel layers (eye blink, clothing visibility v.WaiTao / v.ZhuaZi / v.face, tail sway)
        if (pack.animations != null) {
            for (BedrockAnimSet.Clip pre : pack.animations.preParallelClips) {
                pre.evaluateBone(bone.name, molang, scratchPose);
                if (scratchPose.hasRot) { rx += scratchPose.rotX; ry += scratchPose.rotY; rz += scratchPose.rotZ; }
                if (scratchPose.hasPos) { px += scratchPose.posX; py += scratchPose.posY; pz += scratchPose.posZ; }
                if (scratchPose.hasScale) { sx *= scratchPose.scaleX; sy *= scratchPose.scaleY; sz *= scratchPose.scaleZ; }
            }
        }

        // 2. Primary locomotion or emote clip
        boolean clipDrivesHead = false;
        if (clip != null) {
            clip.evaluateBone(bone.name, molang, scratchPose);
            if (scratchPose.hasRot) {
                rx += scratchPose.rotX; ry += scratchPose.rotY; rz += scratchPose.rotZ;
                clipDrivesHead = (activeEmoteName != null);
            }
            if (scratchPose.hasPos) { px += scratchPose.posX; py += scratchPose.posY; pz += scratchPose.posZ; }
            if (scratchPose.hasScale) { sx *= scratchPose.scaleX; sy *= scratchPose.scaleY; sz *= scratchPose.scaleZ; }
        }

        // 3. Post-parallel layers (hair/breast spring physics, cat ear twitch, v.DiKu clothing variants)
        if (pack.animations != null) {
            for (BedrockAnimSet.Clip par : pack.animations.parallelClips) {
                par.evaluateBone(bone.name, molang, scratchPose);
                if (scratchPose.hasRot) { rx += scratchPose.rotX; ry += scratchPose.rotY; rz += scratchPose.rotZ; }
                if (scratchPose.hasPos) { px += scratchPose.posX; py += scratchPose.posY; pz += scratchPose.posZ; }
                if (scratchPose.hasScale) { sx *= scratchPose.scaleX; sy *= scratchPose.scaleY; sz *= scratchPose.scaleZ; }
            }
        }

        // Zero-scaled bones (e.g. conditional accessories/outfits like ZhuaZi, Open, UnderWaer, UnHappy) skip entire subtree!
        if (Math.abs(sx) < 1e-4f || Math.abs(sy) < 1e-4f || Math.abs(sz) < 1e-4f) {
            return;
        }

        // Procedural head-look & attack swing layering so every YSM pack responds naturally to PvP
        String low = bone.lowerName;
        if (!clipDrivesHead && low.equals("head")) {
            rx += molang.headPitch;
            ry += molang.headYaw;
        } else if ((low.equals("rightarm") || low.equals("right_arm") || low.equals("arm_right"))
                && molang.swingProgress > 0.001f) {
            float swing = MathHelper.sin(molang.swingProgress * (float) Math.PI);
            rx -= swing * 72.0f;
            ry += swing * 18.0f;
        }

        GlStateManager.pushMatrix();
        // Exact GeckoLib / YSM Bedrock bone transform:
        // translate(pivot + (-posX, posY, posZ)) -> rotZ(+rz) -> rotY(-ry) -> rotX(-rx) -> scale -> translate(-pivot)
        GlStateManager.translate(bone.pivotX - px, bone.pivotY + py, bone.pivotZ + pz);
        if (rz != 0f) GlStateManager.rotate(rz, 0f, 0f, 1f);
        if (ry != 0f) GlStateManager.rotate(-ry, 0f, 1f, 0f);
        if (rx != 0f) GlStateManager.rotate(-rx, 1f, 0f, 0f);
        if (sx != 1f || sy != 1f || sz != 1f) GlStateManager.scale(sx, sy, sz);
        GlStateManager.translate(-bone.pivotX, -bone.pivotY, -bone.pivotZ);

        if (!bone.cubes.isEmpty()) {
            drawBoneCubes(bone, r, g, b, a);
        }

        // Held item attachment on RightItem / RightHandLocator (preserving & re-binding YSM texture afterwards!)
        if (drawHeldItem && showHeldItem.getValue() && player != null && player.getHeldItem() != null
                && (low.equals("rightitem") || low.equals("righthandlocator"))) {
            ItemStack held = player.getHeldItem();
            try (RenderState itemSaved = RenderState.capture()) {
                GlStateManager.translate(bone.pivotX, bone.pivotY, bone.pivotZ);
                GlStateManager.scale(16.0f, 16.0f, 16.0f);
                if (!ValorantKnifeMod.renderThirdPerson(player, held) && !Cs2KnifeMod.renderThirdPerson(player, held)) {
                    GlStateManager.rotate(-90f, 1f, 0f, 0f);
                    GlStateManager.scale(0.55f, 0.55f, 0.55f);
                    Minecraft.getMinecraft().getItemRenderer().renderItem(player, held, ItemCameraTransforms.TransformType.THIRD_PERSON);
                }
            }
            // CRITICAL: renderItem binds locationBlocksTexture; restore the YSM character texture & state immediately!
            YsmPackManager.get().bindTexture(pack, texIdx);
            setupModelRenderState(r, g, b, a);
        }

        for (BedrockGeoModel.Bone child : bone.children) {
            renderBoneHierarchy(child, pack, clip, texIdx, player, drawHeldItem, r, g, b, a);
        }
        GlStateManager.popMatrix();
    }

    private static void drawBoneCubes(BedrockGeoModel.Bone bone, float r, float g, float b, float a) {
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        boolean emissive = bone.glow;
        boolean batchOpen = false;
        for (BedrockGeoModel.CubeMesh cube : bone.cubes) {
            if (cube.quads.isEmpty()) continue;
            if (cube.hasRotation) {
                if (batchOpen) {
                    tess.draw();
                    batchOpen = false;
                }
                GlStateManager.pushMatrix();
                GlStateManager.translate(cube.pivotX, cube.pivotY, cube.pivotZ);
                if (cube.rotZ != 0f) GlStateManager.rotate(cube.rotZ, 0f, 0f, 1f);
                if (cube.rotY != 0f) GlStateManager.rotate(-cube.rotY, 0f, 1f, 0f);
                if (cube.rotX != 0f) GlStateManager.rotate(-cube.rotX, 1f, 0f, 0f);
                GlStateManager.translate(-cube.pivotX, -cube.pivotY, -cube.pivotZ);
                wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR_NORMAL);
                appendCubeVertices(wr, cube, emissive, r, g, b, a);
                tess.draw();
                GlStateManager.popMatrix();
            } else {
                if (!batchOpen) {
                    wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR_NORMAL);
                    batchOpen = true;
                }
                appendCubeVertices(wr, cube, emissive, r, g, b, a);
            }
        }
        if (batchOpen) {
            tess.draw();
        }
    }

    private static void appendCubeVertices(WorldRenderer wr, BedrockGeoModel.CubeMesh cube,
                                           boolean emissive, float r, float g, float b, float a) {
        for (BedrockGeoModel.Quad q : cube.quads) {
            float shade = emissive ? 1.0f : (0.86f + 0.14f * Math.max(0f, q.ny) + 0.04f * Math.abs(q.nx));
            int ri = Math.min(255, Math.round(r * shade * 255f));
            int gi = Math.min(255, Math.round(g * shade * 255f));
            int bi = Math.min(255, Math.round(b * shade * 255f));
            int ai = Math.min(255, Math.round(a * 255f));
            for (int vi = 0; vi < 4; vi++) {
                wr.pos(q.pos[vi * 3], q.pos[vi * 3 + 1], q.pos[vi * 3 + 2])
                        .tex(q.uv[vi * 2], q.uv[vi * 2 + 1])
                        .color(ri, gi, bi, ai)
                        .normal(q.nx, q.ny, q.nz)
                        .endVertex();
            }
        }
    }

    private VmdMotion selectVmd(YsmPackManager.YsmPack pack) {
        if (activeEmoteName == null || pack == null || !pack.isMmd()) return null;
        VmdMotion mot = pack.findVmdMotion(activeEmoteName);
        float elapsed = Math.max(0f, (System.nanoTime() - emoteStartNanos) * 1.0e-9f);
        boolean moved = elapsed > 0.28f && (molang.limbSwingAmount > 0.24f || molang.sneaking || !molang.onGround || molang.inWater);
        if (mot == null || moved) {
            stopEmote();
            return null;
        }
        return mot;
    }

    private BedrockAnimSet.Clip selectClip(YsmPackManager.YsmPack pack) {
        BedrockAnimSet set = pack.animations;
        if (activeEmoteName != null) {
            BedrockAnimSet.Clip emote = pack.findEmoteClip(activeEmoteName);
            float elapsed = Math.max(0f, (System.nanoTime() - emoteStartNanos) * 1.0e-9f);
            boolean moved = elapsed > 0.28f && (molang.limbSwingAmount > 0.24f || molang.sneaking || !molang.onGround || molang.inWater);
            boolean finished = emote == null || (!emote.loop && !emote.holdOnLastFrame && emote.length > 0.01f && elapsed >= emote.length);
            if (moved || finished) {
                stopEmote();
            } else {
                molang.animTime = elapsed;
                return emote;
            }
        }
        if (set == null || set.clips.isEmpty()) return null;
        if (molang.inWater) {
            BedrockAnimSet.Clip c = set.findClip("swim", "swimming");
            if (c != null) return c;
        }
        if (!molang.onGround) {
            BedrockAnimSet.Clip c = set.findClip("jump", "fall", "fly");
            if (c != null) return c;
        }
        if (molang.sneaking) {
            BedrockAnimSet.Clip c = set.findClip(molang.limbSwingAmount > 0.08f ? "sneak" : "sneaking", "sneak", "crouch");
            if (c != null) return c;
        }
        if (molang.limbSwingAmount > 0.12f) {
            if (molang.sprinting) {
                BedrockAnimSet.Clip c = set.findClip("run", "sprint", "walk");
                if (c != null) return c;
            }
            BedrockAnimSet.Clip c = set.findClip("walk", "move");
            if (c != null) return c;
        }
        return set.findClip("idle", "stand");
    }

    private void fillMolang(AbstractClientPlayer player, float partialTicks) {
        long now = System.nanoTime();
        float dt = lastMolangNanos == 0L ? 0.016f : Math.max(0.001f, Math.min(0.05f, (now - lastMolangNanos) * 1.0e-9f));
        lastMolangNanos = now;

        float timeSec = (float) (((now - START_NANOS) % 600_000_000_000L) * 1e-9);
        float bodyYaw = interpolateAngle(player.prevRenderYawOffset, player.renderYawOffset, partialTicks);
        float headYaw = interpolateAngle(player.prevRotationYawHead, player.rotationYawHead, partialTicks);
        float headPitch = player.prevRotationPitch + (player.rotationPitch - player.prevRotationPitch) * partialTicks;
        float limbAmt = player.prevLimbSwingAmount + (player.limbSwingAmount - player.prevLimbSwingAmount) * partialTicks;
        float limbSwing = player.limbSwing - player.limbSwingAmount * (1.0f - partialTicks);
        float yawDiff = MathHelper.wrapAngleTo180_float(bodyYaw - lastBodyYaw);
        lastBodyYaw = bodyYaw;

        molang.animTime = timeSec;
        molang.lifeTime = (player.ticksExisted + partialTicks) * 0.05f;
        molang.deltaTime = dt;
        molang.limbSwing = limbSwing;
        molang.limbSwingAmount = Math.min(1.0f, Math.max(0f, limbAmt));
        molang.groundSpeed = (float) Math.hypot(player.motionX, player.motionZ) * 20f;
        molang.verticalSpeed = (float) player.motionY * 20f;
        molang.yawSpeed = yawDiff / dt;
        molang.headYaw = MathHelper.wrapAngleTo180_float(headYaw - bodyYaw);
        molang.headPitch = headPitch;
        molang.hurtTime = player.hurtTime;
        molang.swingProgress = player.getSwingProgress(partialTicks);
        molang.sneaking = player.isSneaking();
        molang.sprinting = player.isSprinting();
        molang.onGround = player.onGround;
        molang.inWater = player.isInWater();
    }

    private static float interpolateAngle(float prev, float cur, float partial) {
        return prev + MathHelper.wrapAngleTo180_float(cur - prev) * partial;
    }
}
