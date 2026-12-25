package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.model.Champions2024Model;
import cn.sux1ng.client.render.model.KarambitArmsModel;
import cn.sux1ng.client.render.model.KogitsuneModel;
import cn.sux1ng.client.render.model.ValArmsModel;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.util.SoundUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import java.awt.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.BlockPos;
import org.lwjgl.input.Keyboard;

/**
 * Unified VALORANT Melee 3D Viewmodel Module ({@code ValorantKnife}):
 * merges the locally-extracted <b>Champions 2024 Blade (24冠军直刀)</b> and the upgraded
 * <b>Kogitsune Dual Wakizashi (稚狐夜刃)</b> with authentic 96-bone VALORANT 1P Agent Arms
 * (Jett / Omen) or Elbow-&gt;Hand aligned Minecraft arms, analytic 3D motion ribbon trails,
 * swirling inspect VFX (molten Champions gold sparks &amp; Yokai foxfire wisps), and authentic
 * decoded Riot Wwise weapon SFX.
 */
public final class ValorantKnifeMod extends Mod {

    public final ModeValue knife = new ModeValue("Knife", "Champions2024", new String[]{"Champions2024", "Kogitsune"});
    public final ModeValue champAura = new ModeValue("ChampAura", "GoldAura", Champions2024Model.AuraStyle.modeNames());
    public final ModeValue chroma = new ModeValue("Chroma", "Standard", KogitsuneModel.Chroma.modeNames());
    public final ModeValue hands = new ModeValue("Hands", "JettArms", ValArmsModel.HandStyle.modeNames());
    public final ModeValue items = new ModeValue("Items", "SwordsOnly", new String[]{"SwordsOnly", "AllMelee", "Always"});
    public final ModeValue inspectKey = new ModeValue("InspectKey", "F", new String[]{"F", "R", "G", "V", "X", "None"});
    public final BooleanValue weaponVfx = new BooleanValue("WeaponVfx", true);
    public final BooleanValue autoInspect = new BooleanValue("AutoInspect", false);
    public final BooleanValue sound = new BooleanValue("Sound", true);
    public final NumberValue volume = new NumberValue("Volume", 0.78, 0.05, 1.5, 0.05)
            .setVisibility(() -> sound.getValue());
    public final BooleanValue thirdPerson = new BooleanValue("ThirdPerson", true);
    public final NumberValue scale = new NumberValue("Scale", 1.0, 0.65, 1.55, 0.05);
    public final NumberValue offsetX = new NumberValue("OffsetX", 0.0, -0.25, 0.25, 0.01);
    public final NumberValue offsetY = new NumberValue("OffsetY", 0.0, -0.25, 0.25, 0.01);
    public final NumberValue offsetZ = new NumberValue("OffsetZ", 0.0, -0.25, 0.25, 0.01);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final BooleanValue glowTheme = new BooleanValue("GlowTheme", true)
            .setVisibility(() -> outlineGlow.getValue());
    public final ColorValue glowColor = new ColorValue("GlowColor", new Color(255, 198, 72))
            .setVisibility(() -> outlineGlow.getValue() && !glowTheme.getValue());
    public final NumberValue glowWidth = new NumberValue("GlowWidth", 2.2, 0.8, 6.0, 0.2)
            .setVisibility(() -> outlineGlow.getValue());
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.2, 0.2, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());
    public final BooleanValue auroraFlow = new BooleanValue("AuroraFlow", true)
            .setVisibility(() -> outlineGlow.getValue());

    private static volatile ValorantKnifeMod instance;

    private String currentClip = "idle";
    private float currentTime = 0f;
    private String prevClip = "idle";
    private float prevTime = 0f;
    private float blendDuration = 0.09f;
    private float blendElapsed = 1.0f;

    private String lastKnifeMode = "";
    private long lastFrameNanos = 0L;
    private float totalTimeSec = 0f;
    private int lastHeldSlot = -1;
    private boolean wasEligible = false;
    private boolean lastSwingInProgress = false;
    private int lastSwingProgressInt = 0;
    private boolean inspectKeyWasDown = false;
    private int comboStep = 0;
    private float idleElapsed = 0f;
    private float swayYaw = 0f;
    private float swayPitch = 0f;
    private float lastPlayerYaw = Float.NaN;
    private float lastPlayerPitch = Float.NaN;
    private float dynamicAuraCharge = 0f;

    private volatile long lastAttackHitMs = 0L;
    private volatile boolean lastAttackCrit = false;

    private volatile String forcedClipOverride = null;
    private volatile float forcedTimeOverride = -1f;

    public ValorantKnifeMod() {
        super("ValorantKnife", Category.RENDER);
        instance = this;
        champAura.setVisibility(this::isChampions2024);
        chroma.setVisibility(() -> !isChampions2024());
        addValues(knife, champAura, chroma, hands, items, inspectKey, weaponVfx, autoInspect, sound, volume,
                thirdPerson, scale, offsetX, offsetY, offsetZ,
                outlineGlow, glowTheme, glowColor, glowWidth, glowStrength, auroraFlow);
        tagBy(knife);
    }

    public static ValorantKnifeMod getInstance() {
        if (instance != null) return instance;
        if (MeowClient.instance != null && MeowClient.instance.modManager != null) {
            return MeowClient.instance.modManager.getByClass(ValorantKnifeMod.class);
        }
        return null;
    }

    public boolean isChampions2024() {
        return "Champions2024".equalsIgnoreCase(knife.getValue());
    }

    @Override
    public void enable() {
        wasEligible = false;
        lastHeldSlot = -1;
        lastKnifeMode = "";
        lastFrameNanos = 0L;
        lastPlayerYaw = Float.NaN;
        lastPlayerPitch = Float.NaN;
        Cs2KnifeMod cs2 = Cs2KnifeMod.getInstance();
        if (cs2 != null && cs2.isEnable()) {
            cs2.setEnable(false);
        }
        ValArmsModel.get().ensureAssetsLoaded();
        Champions2024Model.get().ensureAssetsLoaded();
        KogitsuneModel.get().ensureAssetsLoaded();
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!isEnable() || event == null || event.getTarget() == null) return;
        lastAttackHitMs = System.currentTimeMillis();
        dynamicAuraCharge = 1.0f;
        Minecraft mc = Minecraft.getMinecraft();
        lastAttackCrit = mc != null && mc.thePlayer != null
                && mc.thePlayer.fallDistance > 0.0f
                && !mc.thePlayer.onGround
                && !mc.thePlayer.isInWater();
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

    public void triggerEquip() {
        transitionTo("equip", 0.04f, true);
        playSound(soundPrefix() + "equip.wav", 1.0f);
    }

    public void triggerInspect() {
        transitionTo("inspect", 0.09f, true);
        playSound(soundPrefix() + "inspect.wav", 1.0f);
    }

    public void setPreviewOverride(String clipName, float timeSec) {
        this.forcedClipOverride = clipName;
        this.forcedTimeOverride = timeSec;
    }

    public static boolean shouldSuppressBlockAnimation(EntityLivingBase entity, ItemStack stack) {
        ValorantKnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || entity == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && entity != mc.thePlayer) return false;
        return mod.matchesItem(stack);
    }

    public static boolean renderFirstPerson(AbstractClientPlayer player, ItemStack stack, float partialTicks) {
        ValorantKnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || player == null) return false;
        if (!mod.matchesItem(stack)) {
            mod.wasEligible = false;
            mod.lastHeldSlot = player.inventory != null ? player.inventory.currentItem : -1;
            return false;
        }

        boolean champ = mod.isChampions2024();
        if (champ ? !Champions2024Model.get().ensureAssetsLoaded() : !KogitsuneModel.get().ensureAssetsLoaded()) {
            return false;
        }

        if (!VkEngine.get().isSilhouetteMaskActive()) {
            mod.updateAnimation(player, partialTicks);
        }

        float light = sampleEntityLight(player);
        ValArmsModel.HandStyle handStyle = ValArmsModel.HandStyle.fromModeName(mod.hands.getValue());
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

        if (champ) {
            Champions2024Model.AuraStyle aura = Champions2024Model.AuraStyle.fromModeName(mod.champAura.getValue());
            Champions2024Model.get().renderFirstPerson(
                    player, aura, handStyle,
                    mod.prevClip, mod.prevTime,
                    toClip, toT, blend,
                    mod.scale.getValue().floatValue(),
                    mod.offsetX.getValue().floatValue(),
                    mod.offsetY.getValue().floatValue(),
                    mod.offsetZ.getValue().floatValue(),
                    mod.swayYaw, mod.swayPitch,
                    light, mod.weaponVfx.getValue(),
                    mod.dynamicAuraCharge, mod.totalTimeSec
            );
        } else {
            KogitsuneModel.Chroma activeChroma = KogitsuneModel.Chroma.fromModeName(mod.chroma.getValue());
            KogitsuneModel.get().renderFirstPerson(
                    player, activeChroma, handStyle,
                    mod.prevClip, mod.prevTime,
                    toClip, toT, blend,
                    mod.scale.getValue().floatValue(),
                    mod.offsetX.getValue().floatValue(),
                    mod.offsetY.getValue().floatValue(),
                    mod.offsetZ.getValue().floatValue(),
                    mod.swayYaw, mod.swayPitch,
                    light, mod.weaponVfx.getValue(), mod.totalTimeSec
            );
        }
        return true;
    }

    public static boolean renderThirdPerson(EntityLivingBase entity, ItemStack stack) {
        ValorantKnifeMod mod = getInstance();
        if (mod == null || !mod.isEnable() || !mod.thirdPerson.getValue() || entity == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || entity != mc.thePlayer) return false;
        if (!mod.matchesItem(stack)) return false;

        boolean champ = mod.isChampions2024();
        if (champ ? !Champions2024Model.get().ensureAssetsLoaded() : !KogitsuneModel.get().ensureAssetsLoaded()) {
            return false;
        }
        if (entity instanceof AbstractClientPlayer && !VkEngine.get().isSilhouetteMaskActive()) {
            mod.updateAnimation((AbstractClientPlayer) entity, 1.0f);
        }
        float light = sampleEntityLight(entity);
        if (champ) {
            Champions2024Model.AuraStyle aura = Champions2024Model.AuraStyle.fromModeName(mod.champAura.getValue());
            Champions2024Model.get().renderThirdPerson(
                    aura, mod.scale.getValue().floatValue(), mod.weaponVfx.getValue(), light, mod.totalTimeSec);
        } else {
            KogitsuneModel.Chroma activeChroma = KogitsuneModel.Chroma.fromModeName(mod.chroma.getValue());
            KogitsuneModel.get().renderThirdPerson(
                    activeChroma, mod.scale.getValue().floatValue(), mod.weaponVfx.getValue(), light, mod.totalTimeSec);
        }
        return true;
    }

    private void updateAnimation(AbstractClientPlayer player, float partialTicks) {
        long now = System.nanoTime();
        if (lastFrameNanos != 0L && (now - lastFrameNanos) < 400_000L) return;
        float dt = (lastFrameNanos == 0L) ? (1f / 60f) : (now - lastFrameNanos) * 1e-9f;
        lastFrameNanos = now;
        if (dt < 0f || dt > 0.1f) dt = 1f / 60f;
        totalTimeSec += dt;
        dynamicAuraCharge = Math.max(0f, dynamicAuraCharge - dt * 0.22f);

        String modeNow = knife.getValue();
        int slot = player.inventory != null ? player.inventory.currentItem : 0;
        if (!wasEligible || slot != lastHeldSlot || !modeNow.equalsIgnoreCase(lastKnifeMode)) {
            wasEligible = true;
            lastHeldSlot = slot;
            lastKnifeMode = modeNow;
            triggerEquip();
        }

        // Swing / 3-hit combo + critical heavy slash
        boolean swinging = player.isSwingInProgress;
        int swingInt = player.swingProgressInt;
        boolean newSwing = (swinging && !lastSwingInProgress) || (swinging && swingInt < lastSwingProgressInt);
        lastSwingInProgress = swinging;
        lastSwingProgressInt = swingInt;
        if (newSwing) {
            long ageMs = System.currentTimeMillis() - lastAttackHitMs;
            boolean hitEntity = ageMs >= 0L && ageMs <= 160L;
            String pfx = soundPrefix();
            if (hitEntity && lastAttackCrit) {
                transitionTo("attack_alt", 0.045f, true);
                playSound(pfx + "heavy.wav", 1.0f);
            } else {
                String[] clips = {"attack1", "attack2", "attack3"};
                String[] snds = {pfx + "slash1.wav", pfx + "slash2.wav", pfx + "slash3.wav"};
                int idx = comboStep % clips.length;
                comboStep = (idx + 1) % clips.length;
                transitionTo(clips[idx], 0.045f, true);
                playSound(snds[idx], 0.98f + idx * 0.02f);
            }
            idleElapsed = 0f;
        }

        // Inspect key (F by default)
        Minecraft mc = Minecraft.getMinecraft();
        int keyCode = resolveInspectKeyCode();
        boolean keyDown = keyCode > 0 && mc != null && mc.currentScreen == null && Keyboard.isKeyDown(keyCode);
        boolean keyJustPressed = keyDown && !inspectKeyWasDown;
        inspectKeyWasDown = keyDown;
        if (keyJustPressed && (!"inspect".equals(currentClip) || currentTime > 0.45f)) {
            triggerInspect();
            idleElapsed = 0f;
        }

        currentTime += dt;
        prevTime += dt;
        blendElapsed += dt;

        KarambitArmsModel.ArmsClip active = isChampions2024()
                ? Champions2024Model.get().getClip(currentClip)
                : KogitsuneModel.get().getClip(currentClip);
        float dur = active != null ? Math.max(0.1f, active.duration) : 1.5f;
        if ("idle".equals(currentClip)) {
            idleElapsed += dt;
            if (currentTime >= dur) currentTime -= dur;
            if (autoInspect.getValue() && idleElapsed > 7.0f) {
                idleElapsed = 0f;
                triggerInspect();
            }
        } else {
            idleElapsed = 0f;
            if (currentTime >= dur) {
                transitionTo("idle", 0.16f, true);
            }
        }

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

    private String soundPrefix() {
        return isChampions2024() ? "champ2024/" : "kogitsune/";
    }

    private void transitionTo(String nextClip, float fadeSec, boolean resetTime) {
        this.prevClip = this.currentClip;
        this.prevTime = this.currentTime;
        this.currentClip = nextClip;
        if (resetTime) this.currentTime = 0f;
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
        if (vol > 0.01f) SoundUtil.playResource(resource, vol, pitch);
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
