package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.model.ButterflyModel;
import cn.sux1ng.client.render.model.KarambitArmsModel;
import cn.sux1ng.client.render.model.KarambitModel;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.util.SoundUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import java.awt.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import org.lwjgl.input.Keyboard;

/**
 * Unified CS2 Knife 3D Viewmodel &amp; Authentic AnimGraph2 Module ({@code Cs2Knife}):
 * supports both the 7-bone articulated <b>CS2 Butterfly Knife</b> (蝴蝶刀) and the iconic
 * <b>CS2 Karambit</b> (爪子刀), complete with 9 authentic skins each, 52-bone Sport Gloves arms,
 * full first-person &amp; third-person combat/inspect animations, and real CS2 knife WAV audio.
 */
public final class Cs2KnifeMod extends Mod {

    public final ModeValue knife = new ModeValue("Knife", "Butterfly", new String[]{"Butterfly", "Karambit"});
    public final ModeValue skin = new ModeValue("Skin", "Vanilla", KarambitModel.Skin.modeNames());
    public final ModeValue hands = new ModeValue("Hands", "CS2Arms", new String[]{"CS2Arms", "MCBoth", "MCRight", "Off"});
    public final ModeValue gloves = new ModeValue("Gloves", "Vice", KarambitArmsModel.GloveSkin.modeNames());
    public final ModeValue items = new ModeValue("Items", "SwordsOnly", new String[]{"SwordsOnly", "AllMelee", "Always"});
    public final ModeValue inspectKey = new ModeValue("InspectKey", "F", new String[]{"F", "R", "G", "V", "X", "None"});
    public final BooleanValue autoInspect = new BooleanValue("AutoInspect", false);
    public final BooleanValue sound = new BooleanValue("Sound", true);
    public final NumberValue volume = new NumberValue("Volume", 0.72, 0.05, 1.5, 0.05)
            .setVisibility(() -> sound.getValue());
    public final BooleanValue thirdPerson = new BooleanValue("ThirdPerson", true);
    public final BooleanValue thirdPersonAnim = new BooleanValue("ThirdPersonAnim", true);
    public final NumberValue scale = new NumberValue("Scale", 1.0, 0.65, 1.55, 0.05);
    public final NumberValue offsetX = new NumberValue("OffsetX", 0.0, -0.25, 0.25, 0.01);
    public final NumberValue offsetY = new NumberValue("OffsetY", 0.0, -0.25, 0.25, 0.01);
    public final NumberValue offsetZ = new NumberValue("OffsetZ", 0.0, -0.25, 0.25, 0.01);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final BooleanValue glowTheme = new BooleanValue("GlowTheme", true)
            .setVisibility(() -> outlineGlow.getValue());
    public final ColorValue glowColor = new ColorValue("GlowColor", new Color(246, 168, 204))
            .setVisibility(() -> outlineGlow.getValue() && !glowTheme.getValue());
    public final NumberValue glowWidth = new NumberValue("GlowWidth", 2.2, 0.8, 6.0, 0.2)
            .setVisibility(() -> outlineGlow.getValue());
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.15, 0.2, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());
    public final BooleanValue auroraFlow = new BooleanValue("AuroraFlow", true)
            .setVisibility(() -> outlineGlow.getValue());

    private static volatile Cs2KnifeMod instance;

    private final KarambitArmsModel.WorldPose worldPoseA = new KarambitArmsModel.WorldPose();
    private final KarambitArmsModel.WorldPose worldPoseB = new KarambitArmsModel.WorldPose();
    private final KarambitArmsModel.WorldPose worldPoseOut = new KarambitArmsModel.WorldPose();

    private String currentClip = "idle1";
    private float currentTime = 0f;
    private String prevClip = "idle1";
    private float prevTime = 0f;
    private float blendDuration = 0.08f;
    private float blendElapsed = 1.0f;

    private String lastKnifeMode = "";
    private long lastFrameNanos = 0L;
    private int lastHeldSlot = -1;
    private boolean wasEligible = false;
    private boolean lastSwingInProgress = false;
    private int lastSwingProgressInt = 0;
    private boolean inspectKeyWasDown = false;
    private boolean slashToggle = false;
    private boolean drawToggle = false;
    private boolean idleToggle = false;
    private int butterflyInspectIndex = 0;
    private float idleElapsed = 0f;
    private float swayYaw = 0f;
    private float swayPitch = 0f;
    private float lastPlayerYaw = Float.NaN;
    private float lastPlayerPitch = Float.NaN;

    private volatile long lastAttackHitMs = 0L;
    private volatile boolean lastAttackCrit = false;

    private volatile String forcedClipOverride = null;
    private volatile float forcedTimeOverride = -1f;

    public Cs2KnifeMod() {
        super("Cs2Knife", Category.RENDER);
        instance = this;
        gloves.setVisibility(() -> "CS2Arms".equalsIgnoreCase(hands.getValue()));
        thirdPersonAnim.setVisibility(() -> thirdPerson.getValue());
        addValues(knife, skin, hands, gloves, items, inspectKey, autoInspect, sound, volume,
                thirdPerson, thirdPersonAnim, scale, offsetX, offsetY, offsetZ,
                outlineGlow, glowTheme, glowColor, glowWidth, glowStrength, auroraFlow);
        tagBy(knife);
        setEnable(true);
    }

    public static Cs2KnifeMod getInstance() {
        if (instance != null) return instance;
        if (MeowClient.instance != null && MeowClient.instance.modManager != null) {
            return MeowClient.instance.modManager.getByClass(Cs2KnifeMod.class);
        }
        return null;
    }

    public boolean isButterfly() {
        return "Butterfly".equalsIgnoreCase(knife.getValue());
    }

    @Override
    public void enable() {
        wasEligible = false;
        lastHeldSlot = -1;
        lastKnifeMode = "";
        lastFrameNanos = 0L;
        lastPlayerYaw = Float.NaN;
        lastPlayerPitch = Float.NaN;
        ValorantKnifeMod val = ValorantKnifeMod.getInstance();
        if (val != null && val.isEnable()) {
            val.setEnable(false);
        }
        KarambitModel.get().ensureAssetsLoaded();
        ButterflyModel.get().ensureAssetsLoaded();
        KarambitArmsModel.get().ensureAssetsLoaded();
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!isEnable() || event == null || event.getTarget() == null) return;
        lastAttackHitMs = System.currentTimeMillis();
        Minecraft mc = Minecraft.getMinecraft();
        boolean crit = mc != null && mc.thePlayer != null
                && mc.thePlayer.fallDistance > 0.0f
                && !mc.thePlayer.onGround
                && !mc.thePlayer.isInWater();
        lastAttackCrit = crit;
    }

    public boolean matchesItem(ItemStack stack) {
        String mode = items.getValue();
        if ("Always".equalsIgnoreCase(mode)) return true;
        if (stack == null || stack.getItem() == null) return false;
        Item item = stack.getItem();
        if ("AllMelee".equalsIgnoreCase(mode)) {
            return item instanceof ItemSword || item instanceof ItemAxe;
        }
        return item instanceof ItemSword;
    }

    /** Triggers authentic CS2 draw animation & sound for the active knife. */
    public void triggerDraw() {
        if (isButterfly()) {
            drawToggle = !drawToggle;
            transitionTo(drawToggle ? "draw" : "draw2", 0.03f, true);
            playSound(drawToggle ? "butterfly/draw1.wav" : "butterfly/draw2.wav", 1.0f);
        } else {
            transitionTo("draw", 0.03f, true);
            playSound("karambit/deploy.wav", 1.0f);
        }
    }

    /** Triggers authentic CS2 inspect trick (Karambit finger spin or Butterfly 3-trick flip cycle). */
    public void triggerInspect() {
        if (isButterfly()) {
            String[] clips = {"inspect", "inspect2", "inspect3"};
            String[] snds = {"butterfly/look1.wav", "butterfly/look2.wav", "butterfly/look3.wav"};
            int idx = butterflyInspectIndex % clips.length;
            butterflyInspectIndex = (idx + 1) % clips.length;
            transitionTo(clips[idx], 0.075f, true);
            playSound(snds[idx], 1.0f);
        } else {
            transitionTo("inspect", 0.08f, true);
        }
    }

    public void setPreviewOverride(String clipName, float timeSec) {
        this.forcedClipOverride = clipName;
        this.forcedTimeOverride = timeSec;
    }

    public String getCurrentClipName() {
        return currentClip;
    }

    public float getCurrentClipTime() {
        return currentTime;
    }

    public static boolean shouldSuppressBlockAnimation(EntityLivingBase entity, ItemStack stack) {
        Cs2KnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || entity == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && entity != mc.thePlayer) return false;
        return mod.matchesItem(stack);
    }

    public static boolean renderFirstPerson(AbstractClientPlayer player, ItemStack stack, float partialTicks) {
        Cs2KnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || player == null) return false;
        if (!mod.matchesItem(stack)) {
            mod.wasEligible = false;
            mod.lastHeldSlot = player.inventory != null ? player.inventory.currentItem : -1;
            return false;
        }
        boolean bf = mod.isButterfly();
        if (bf ? !ButterflyModel.get().ensureAssetsLoaded() : !KarambitModel.get().ensureAssetsLoaded()) {
            return false;
        }

        if (!VkEngine.get().isSilhouetteMaskActive()) {
            mod.updateAnimation(player, partialTicks);
        }

        float light = sampleEntityLight(player);
        KarambitModel.Skin activeSkin = KarambitModel.Skin.fromModeName(mod.skin.getValue());
        String fromClip = mod.prevClip;
        float fromT = mod.prevTime;
        String toClip = mod.currentClip;
        float toT = mod.currentTime;
        float blend = mod.blendDuration > 1e-4f
                ? Math.min(1.0f, mod.blendElapsed / mod.blendDuration)
                : 1.0f;

        if (mod.forcedClipOverride != null && mod.forcedTimeOverride >= 0f) {
            toClip = mod.forcedClipOverride;
            toT = mod.forcedTimeOverride;
            blend = 1.0f;
        }

        String handMode = mod.hands.getValue();
        boolean showCs2Arms = "CS2Arms".equalsIgnoreCase(handMode);
        boolean showMcRight = "MCBoth".equalsIgnoreCase(handMode) || "MCRight".equalsIgnoreCase(handMode);
        boolean showMcLeft = "MCBoth".equalsIgnoreCase(handMode);
        KarambitArmsModel.GloveSkin activeGloves = KarambitArmsModel.GloveSkin.fromModeName(mod.gloves.getValue());

        if (bf) {
            ButterflyModel.get().renderFirstPerson(
                    player, activeSkin, activeGloves,
                    fromClip, fromT, toClip, toT, blend,
                    mod.scale.getValue().floatValue(),
                    mod.offsetX.getValue().floatValue(),
                    mod.offsetY.getValue().floatValue(),
                    mod.offsetZ.getValue().floatValue(),
                    mod.swayYaw, mod.swayPitch,
                    light, showCs2Arms, showMcRight, showMcLeft
            );
        } else {
            KarambitModel.get().renderFirstPerson(
                    player, activeSkin, activeGloves,
                    fromClip, fromT, toClip, toT, blend,
                    mod.scale.getValue().floatValue(),
                    mod.offsetX.getValue().floatValue(),
                    mod.offsetY.getValue().floatValue(),
                    mod.offsetZ.getValue().floatValue(),
                    mod.swayYaw, mod.swayPitch,
                    0.0f, light, showCs2Arms, showMcRight, showMcLeft
            );
        }
        return true;
    }

    public static void applyThirdPersonModel(ModelBiped model, Entity entity) {
        Cs2KnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || !mod.thirdPerson.getValue() || !mod.thirdPersonAnim.getValue()) return;
        if (model == null || !(entity instanceof AbstractClientPlayer)) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || entity != mc.thePlayer) return;
        AbstractClientPlayer player = (AbstractClientPlayer) entity;
        if (ValorantKnifeMod.shouldSuppressBlockAnimation(player, player.getHeldItem())) return;
        if (!mod.matchesItem(player.getHeldItem())) return;
        if (!KarambitArmsModel.get().ensureAssetsLoaded()) return;

        if (!VkEngine.get().isSilhouetteMaskActive()) {
            mod.updateAnimation(player, 1.0f);
        }

        String toClip = normalizeWorldClip(mod.currentClip);
        String fromClip = normalizeWorldClip(mod.prevClip);
        float toT = mod.currentTime;
        float blend = mod.blendDuration > 1e-4f
                ? Math.min(1.0f, mod.blendElapsed / mod.blendDuration)
                : 1.0f;
        if (mod.forcedClipOverride != null && mod.forcedTimeOverride >= 0f) {
            toClip = normalizeWorldClip(mod.forcedClipOverride);
            toT = mod.forcedTimeOverride;
            blend = 1.0f;
        }

        boolean sneaking = player.isSneaking();
        KarambitArmsModel arms = KarambitArmsModel.get();
        if (blend < 0.999f && fromClip != null) {
            arms.evaluateWorldPose(fromClip, mod.prevTime, sneaking, 0f, mod.worldPoseA);
            arms.evaluateWorldPose(toClip, toT, sneaking, 0f, mod.worldPoseB);
            mod.blendWorldPose(mod.worldPoseA, mod.worldPoseB, blend, mod.worldPoseOut);
        } else {
            arms.evaluateWorldPose(toClip, toT, sneaking, 0f, mod.worldPoseOut);
        }

        KarambitArmsModel.WorldPose wp = mod.worldPoseOut;
        model.bipedBody.rotateAngleY = wp.torsoYaw;
        model.bipedBody.rotateAngleX = sneaking ? Math.max(0.45f, wp.torsoPitch) : wp.torsoPitch;

        model.bipedRightArm.rotationPointZ = MathHelper.sin(wp.torsoYaw) * 5.0F;
        model.bipedRightArm.rotationPointX = -MathHelper.cos(wp.torsoYaw) * 5.0F;
        model.bipedLeftArm.rotationPointZ = -MathHelper.sin(wp.torsoYaw) * 5.0F;
        model.bipedLeftArm.rotationPointX = MathHelper.cos(wp.torsoYaw) * 5.0F;

        model.bipedRightArm.rotateAngleX = wp.rightArmX;
        model.bipedRightArm.rotateAngleY = wp.rightArmY + wp.torsoYaw * 0.55f;
        model.bipedRightArm.rotateAngleZ = wp.rightArmZ;

        model.bipedLeftArm.rotateAngleX = wp.leftArmX;
        model.bipedLeftArm.rotateAngleY = wp.leftArmY + wp.torsoYaw * 0.55f;
        model.bipedLeftArm.rotateAngleZ = wp.leftArmZ;
    }

    private static String normalizeWorldClip(String clip) {
        if (clip == null) return "idle1";
        if (clip.startsWith("inspect")) return "inspect";
        if ("draw2".equals(clip)) return "draw";
        if ("heavy_backstab".equals(clip)) return "heavy_hit1";
        return clip;
    }

    private void blendWorldPose(KarambitArmsModel.WorldPose a, KarambitArmsModel.WorldPose b,
                                float f, KarambitArmsModel.WorldPose out) {
        float inv = 1f - f;
        out.torsoYaw = a.torsoYaw * inv + b.torsoYaw * f;
        out.torsoPitch = a.torsoPitch * inv + b.torsoPitch * f;
        out.rightArmX = a.rightArmX * inv + b.rightArmX * f;
        out.rightArmY = a.rightArmY * inv + b.rightArmY * f;
        out.rightArmZ = a.rightArmZ * inv + b.rightArmZ * f;
        out.leftArmX = a.leftArmX * inv + b.leftArmX * f;
        out.leftArmY = a.leftArmY * inv + b.leftArmY * f;
        out.leftArmZ = a.leftArmZ * inv + b.leftArmZ * f;
    }

    public static boolean renderThirdPerson(EntityLivingBase entity, ItemStack stack) {
        Cs2KnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || !mod.thirdPerson.getValue() || entity == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || entity != mc.thePlayer) return false;
        if (!mod.matchesItem(stack)) return false;

        boolean bf = mod.isButterfly();
        if (bf ? !ButterflyModel.get().ensureAssetsLoaded() : !KarambitModel.get().ensureAssetsLoaded()) {
            return false;
        }
        if (entity instanceof AbstractClientPlayer && !VkEngine.get().isSilhouetteMaskActive()) {
            mod.updateAnimation((AbstractClientPlayer) entity, 1.0f);
        }

        float light = sampleEntityLight(entity);
        KarambitModel.Skin activeSkin = KarambitModel.Skin.fromModeName(mod.skin.getValue());
        String clip = (mod.forcedClipOverride != null && mod.forcedTimeOverride >= 0f)
                ? mod.forcedClipOverride : mod.currentClip;
        float t = (mod.forcedClipOverride != null && mod.forcedTimeOverride >= 0f)
                ? mod.forcedTimeOverride : mod.currentTime;

        if (bf) {
            ButterflyModel.get().renderThirdPerson(activeSkin, mod.scale.getValue().floatValue(), clip, t, light);
        } else {
            KarambitModel.get().renderThirdPerson(activeSkin, mod.scale.getValue().floatValue(), false, clip, t, light);
        }
        return true;
    }

    private void updateAnimation(AbstractClientPlayer player, float partialTicks) {
        long now = System.nanoTime();
        if (lastFrameNanos != 0L && (now - lastFrameNanos) < 400_000L) return;
        float dt = (lastFrameNanos == 0L) ? (1f / 60f) : (now - lastFrameNanos) * 1e-9f;
        lastFrameNanos = now;
        if (dt < 0f || dt > 0.1f) dt = 1f / 60f;

        int slot = player.inventory != null ? player.inventory.currentItem : 0;
        String activeKnife = knife.getValue();

        // 1) Equip, slot change, or knife type switch -> play authentic CS2 draw!
        if (!wasEligible || slot != lastHeldSlot || !activeKnife.equalsIgnoreCase(lastKnifeMode)) {
            wasEligible = true;
            lastHeldSlot = slot;
            lastKnifeMode = activeKnife;
            triggerDraw();
        }

        // 2) Swing / attack detection
        boolean swinging = player.isSwingInProgress;
        int swingInt = player.swingProgressInt;
        boolean newSwing = (swinging && !lastSwingInProgress) || (swinging && swingInt < lastSwingProgressInt);
        lastSwingInProgress = swinging;
        lastSwingProgressInt = swingInt;
        if (newSwing) {
            long ageMs = System.currentTimeMillis() - lastAttackHitMs;
            boolean hitEntity = ageMs >= 0L && ageMs <= 160L;
            slashToggle = !slashToggle;
            if (hitEntity && lastAttackCrit) {
                if (isButterfly()) {
                    transitionTo("heavy_backstab", 0.045f, true);
                    playSound("butterfly/backstab.wav", 1.0f);
                } else {
                    transitionTo("heavy_hit1", 0.045f, true);
                    playSound("karambit/stab.wav", 1.0f);
                }
            } else if (hitEntity) {
                transitionTo(slashToggle ? "light_hit1" : "light_hit2", 0.045f, true);
                playSound(slashToggle ? "karambit/hit1.wav" : "karambit/hit2.wav", 0.96f + (slashToggle ? 0.04f : 0f));
            } else {
                transitionTo(slashToggle ? "light_miss1" : "light_miss2", 0.045f, true);
                playSound(slashToggle ? "karambit/slash1.wav" : "karambit/slash2.wav", 0.98f + (slashToggle ? 0.04f : 0f));
            }
            idleElapsed = 0f;
        }

        // 3) F-key CS2 Inspect + classic infinite spin/flip cancel
        Minecraft mc = Minecraft.getMinecraft();
        int keyCode = resolveInspectKeyCode();
        boolean keyDown = keyCode > 0 && mc != null && mc.currentScreen == null && Keyboard.isKeyDown(keyCode);
        boolean keyJustPressed = keyDown && !inspectKeyWasDown;
        inspectKeyWasDown = keyDown;

        boolean inInspect = currentClip != null && currentClip.startsWith("inspect");
        if (keyJustPressed) {
            if (!inInspect || currentTime > 0.28f) {
                triggerInspect();
                idleElapsed = 0f;
            }
        } else if (keyDown && inInspect && currentTime > (isButterfly() ? 1.15f : 0.62f)) {
            triggerInspect();
            idleElapsed = 0f;
        }

        // 4) Advance clip clocks
        currentTime += dt;
        prevTime += dt;
        blendElapsed += dt;

        float dur = resolveClipDuration(currentClip);
        if ("idle1".equals(currentClip) || "idle2".equals(currentClip)) {
            idleElapsed += dt;
            if (currentTime >= dur) {
                currentTime -= dur;
                idleToggle = !idleToggle;
                transitionTo(idleToggle ? "idle2" : "idle1", 0.20f, false);
            }
            if (autoInspect.getValue() && idleElapsed > 6.5f) {
                idleElapsed = 0f;
                triggerInspect();
            }
        } else {
            idleElapsed = 0f;
            if (currentTime >= dur) {
                transitionTo("idle1", 0.14f, true);
            }
        }

        // 5) Subtle mouse inertia sway
        float yaw = player.prevRotationYaw + (player.rotationYaw - player.prevRotationYaw) * partialTicks;
        float pitch = player.prevRotationPitch + (player.rotationPitch - player.prevRotationPitch) * partialTicks;
        if (!Float.isNaN(lastPlayerYaw)) {
            float dYaw = wrapDeltaDegrees(yaw - lastPlayerYaw);
            float dPitch = pitch - lastPlayerPitch;
            swayYaw = clamp(swayYaw - dYaw * 0.22f, -4.5f, 4.5f);
            swayPitch = clamp(swayPitch - dPitch * 0.18f, -3.5f, 3.5f);
        }
        lastPlayerYaw = yaw;
        lastPlayerPitch = pitch;
        float damp = (float) Math.exp(-dt * 11.0);
        swayYaw *= damp;
        swayPitch *= damp;
    }

    private float resolveClipDuration(String clipName) {
        if (isButterfly()) {
            KarambitArmsModel.ArmsClip c = ButterflyModel.get().getClip(clipName);
            return c != null ? Math.max(0.05f, c.duration) : 2.0f;
        }
        KarambitModel.AnimClip c = KarambitModel.get().getClip(clipName);
        return c != null ? Math.max(0.05f, c.duration) : 2.0f;
    }

    private void transitionTo(String nextClip, float fadeSec, boolean resetTime) {
        this.prevClip = this.currentClip;
        this.prevTime = this.currentTime;
        this.currentClip = nextClip;
        if (resetTime) {
            this.currentTime = 0f;
        }
        this.blendDuration = Math.max(0.01f, fadeSec);
        this.blendElapsed = 0f;
    }

    private int resolveInspectKeyCode() {
        String key = inspectKey.getValue();
        if ("F".equalsIgnoreCase(key)) return Keyboard.KEY_F;
        if ("R".equalsIgnoreCase(key)) return Keyboard.KEY_R;
        if ("G".equalsIgnoreCase(key)) return Keyboard.KEY_G;
        if ("V".equalsIgnoreCase(key)) return Keyboard.KEY_V;
        if ("X".equalsIgnoreCase(key)) return Keyboard.KEY_X;
        return 0;
    }

    private void playSound(String resource, float pitch) {
        if (!sound.getValue()) return;
        float vol = volume.getValue().floatValue();
        if (vol > 0.01f) {
            SoundUtil.playResource(resource, vol, pitch);
        }
    }

    private static float sampleEntityLight(EntityLivingBase entity) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null) return 0.95f;
        BlockPos pos = new BlockPos(entity.posX, entity.posY + entity.getEyeHeight(), entity.posZ);
        int combined = mc.theWorld.getCombinedLight(pos, 0);
        int blockL = (combined & 0xFFFF) >> 4;
        int skyL = ((combined >> 16) & 0xFFFF) >> 4;
        float skyFactor = mc.theWorld.getSunBrightness(1.0f);
        float eff = Math.max(blockL / 15.0f, (skyL / 15.0f) * Math.max(0.35f, skyFactor));
        return 0.42f + 0.58f * Math.max(0f, Math.min(1f, eff));
    }

    private static float wrapDeltaDegrees(float d) {
        while (d >= 180f) d -= 360f;
        while (d < -180f) d += 360f;
        return d;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
