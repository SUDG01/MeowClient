package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import java.awt.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;

/**
 * First-person sword block &amp; swing animations (NeoRaven 7 classic styles: 1.8, 1.7, Slide,
 * XIV, Exhibition, OldExhibition, Wingy), complete with 1.7-style customizable <b>HitColor</b>
 * (entity + armor + YSM hurt tint) and authentic 1.7 PvP feel enhancements:
 * <ul>
 *   <li><b>HitColor</b>: Classic 1.7 crimson, Custom RGB, Theme, or Rainbow hit tint with
 *       configurable opacity, optional hurt-time fade, and iconic 1.7 armor damage flash.</li>
 *   <li><b>PunchWhileUsing</b>: 1.7-style client-only swing &amp; block-hit feedback while
 *       blocking, eating, drinking, or drawing a bow (zero extra packets).</li>
 *   <li><b>SmoothSneak</b>: 1.7 smooth eye-height sneak easing instead of 1.8's instant snap.</li>
 *   <li><b>OldBowRod</b>: Classic 1.7 first-person bow &amp; fishing rod grip/angles.</li>
 *   <li><b>OldThirdPersonBlock</b>: Classic 1.7 diagonal third-person sword blocking stance.</li>
 *   <li><b>NoHeartFlash</b>: Classic 1.7 health bar without 1.8's distracting white flash.</li>
 *   <li><b>HurtCamScale</b>: Adjustable camera damage tilt intensity (0% = NoHurtCam).</li>
 *   <li><b>NoEquipReset</b>: Prevents jarring drop-down equip reset on fast hotbar switches.</li>
 * </ul>
 */
public class AnimationsMod extends Mod {
    private static final float PI = (float) Math.PI;
    private static final long START_NANOS = System.nanoTime();
    private static final float[] VANILLA_HIT_RGBA = new float[]{1.0F, 0.0F, 0.0F, 0.3F};
    private static final float[] SCRATCH_HIT_RGBA = new float[4];

    // Block & swing animation settings
    public final ModeValue mode = new ModeValue("Mode", "Slide",
            new String[]{"1.8", "1.7", "Slide", "XIV", "Exhibition", "OldExhibition", "Wingy"});
    public final BooleanValue slowDown = new BooleanValue("SlowDown", false);
    public final NumberValue slowStrength = new NumberValue("SlowStrength", 5.0, 1.0, 15.0, 1.0);
    public final BooleanValue alwaysTranslate = new BooleanValue("AlwaysTranslate", false);
    public final NumberValue x = new NumberValue("X", 0.0, -1.5, 1.0, 0.025);
    public final NumberValue y = new NumberValue("Y", 0.0, -0.5, 0.5, 0.025);
    public final NumberValue z = new NumberValue("Z", 0.0, -1.0, 1.0, 0.025);
    public final NumberValue scale = new NumberValue("Scale", 1.0, 0.1, 3.0, 0.025);

    // 1.7 HitColor (enemy damage tint + armor tint)
    public final BooleanValue hitColor = new BooleanValue("HitColor", true);
    public final ModeValue hitColorMode = new ModeValue("HitColorMode", "Classic1.7",
            new String[]{"Classic1.7", "Custom", "Theme", "Rainbow"});
    public final ColorValue hitColorRgb = new ColorValue("HitColorRGB", new Color(255, 42, 72));
    public final NumberValue hitAlpha = new NumberValue("HitAlpha", 0.42, 0.10, 0.85, 0.05);
    public final BooleanValue hitFade = new BooleanValue("HitFade", false);
    public final BooleanValue armorHitColor = new BooleanValue("ArmorHitColor", true);

    // 1.7 PvP feel & OldAnimations suite
    public final BooleanValue punchWhileUsing = new BooleanValue("PunchWhileUsing", true);
    public final BooleanValue smoothSneak = new BooleanValue("SmoothSneak", true);
    public final BooleanValue oldBowRod = new BooleanValue("OldBowRod", true);
    public final BooleanValue oldThirdPersonBlock = new BooleanValue("OldThirdPersonBlock", true);
    public final BooleanValue noHeartFlash = new BooleanValue("NoHeartFlash", true);
    public final NumberValue hurtCamScale = new NumberValue("HurtCamScale", 0.75, 0.0, 1.5, 0.05);
    public final BooleanValue noEquipReset = new BooleanValue("NoEquipReset", false);

    // SmoothSneak camera state (render thread)
    private static int smoothSneakEntityId = Integer.MIN_VALUE;
    private static float smoothedEyeHeight = 1.62F;
    private static long lastSneakNanos = 0L;

    public AnimationsMod() {
        super("Animations", Category.PLAYER);
        slowStrength.setVisibility(() -> slowDown.getValue());
        hitColorMode.setVisibility(() -> hitColor.getValue());
        hitColorRgb.setVisibility(() -> hitColor.getValue() && hitColorMode.is("Custom"));
        hitAlpha.setVisibility(() -> hitColor.getValue());
        hitFade.setVisibility(() -> hitColor.getValue());
        armorHitColor.setVisibility(() -> hitColor.getValue());
        addValues(
                mode, slowDown, slowStrength, alwaysTranslate, x, y, z, scale,
                hitColor, hitColorMode, hitColorRgb, hitAlpha, hitFade, armorHitColor,
                punchWhileUsing, smoothSneak, oldBowRod, oldThirdPersonBlock,
                noHeartFlash, hurtCamScale, noEquipReset
        );
    }

    public static AnimationsMod active() {
        if (MeowClient.modManager == null) return null;
        AnimationsMod mod = MeowClient.modManager.getByClass(AnimationsMod.class);
        return mod != null && mod.isEnable() ? mod : null;
    }

    // ==================== HitColor (1.7 Entity & Armor Damage Tint) ====================

    public static boolean isHitColorActive() {
        AnimationsMod mod = active();
        return mod != null && mod.hitColor.getValue();
    }

    public static boolean isArmorHitColorActive() {
        AnimationsMod mod = active();
        return mod != null && mod.hitColor.getValue() && mod.armorHitColor.getValue();
    }

    /**
     * Resolves the RGBA entity hurt overlay color {@code [r, g, b, alpha]} for
     * {@code RendererLivingEntity.setBrightness} and {@code YsmMod}.
     * Returns vanilla {@code [1, 0, 0, 0.3]} when Animations or HitColor is disabled.
     */
    public static float[] resolveHitColor(EntityLivingBase entity, float partialTicks) {
        AnimationsMod mod = active();
        if (mod == null || !mod.hitColor.getValue()) {
            return VANILLA_HIT_RGBA;
        }
        float r;
        float g;
        float b;
        String style = mod.hitColorMode.getValue();
        if ("Custom".equalsIgnoreCase(style)) {
            Color c = mod.hitColorRgb.getColor();
            r = c.getRed() / 255.0F;
            g = c.getGreen() / 255.0F;
            b = c.getBlue() / 255.0F;
        } else if ("Theme".equalsIgnoreCase(style)) {
            int rgb = MeowTheme.scheme().primary;
            r = ((rgb >> 16) & 255) / 255.0F;
            g = ((rgb >> 8) & 255) / 255.0F;
            b = (rgb & 255) / 255.0F;
        } else if ("Rainbow".equalsIgnoreCase(style)) {
            float hue = (float) (((System.nanoTime() - START_NANOS) % 3_000_000_000L) / 3_000_000_000.0);
            int rgb = Color.HSBtoRGB(hue, 0.85F, 1.0F);
            r = ((rgb >> 16) & 255) / 255.0F;
            g = ((rgb >> 8) & 255) / 255.0F;
            b = (rgb & 255) / 255.0F;
        } else {
            // Classic 1.7 vivid crimson red
            r = 1.0F;
            g = 0.10F;
            b = 0.10F;
        }

        float alpha = Math.max(0.05F, Math.min(0.90F, mod.hitAlpha.getValue().floatValue()));
        if (mod.hitFade.getValue() && entity != null && entity.hurtTime > 0) {
            float maxHurt = entity.maxHurtTime > 0 ? (float) entity.maxHurtTime : 10.0F;
            float remaining = Math.max(0.0F, Math.min(1.0F, ((float) entity.hurtTime - partialTicks) / maxHurt));
            alpha *= (0.22F + 0.78F * remaining);
        }

        SCRATCH_HIT_RGBA[0] = r;
        SCRATCH_HIT_RGBA[1] = g;
        SCRATCH_HIT_RGBA[2] = b;
        SCRATCH_HIT_RGBA[3] = alpha;
        return SCRATCH_HIT_RGBA;
    }

    // ==================== 1.7 PvP Feel Hooks ====================

    /** Smoothly eases camera eye-height during sneaking (1.7 feel) instead of 1.8's instant snap. */
    public static float smoothEyeHeight(Entity entity, float targetEyeHeight) {
        AnimationsMod mod = active();
        if (mod == null || !mod.smoothSneak.getValue() || entity == null) {
            smoothSneakEntityId = Integer.MIN_VALUE;
            lastSneakNanos = 0L;
            return targetEyeHeight;
        }
        long now = System.nanoTime();
        int id = entity.getEntityId();
        float dt = lastSneakNanos == 0L ? 0.016F : (now - lastSneakNanos) * 1e-9F;
        lastSneakNanos = now;
        if (id != smoothSneakEntityId || dt < 0.0F || dt > 0.25F || Math.abs(targetEyeHeight - smoothedEyeHeight) > 0.35F) {
            smoothSneakEntityId = id;
            smoothedEyeHeight = targetEyeHeight;
            return targetEyeHeight;
        }
        float alpha = 1.0F - (float) Math.exp(-dt * 24.0);
        smoothedEyeHeight += (targetEyeHeight - smoothedEyeHeight) * alpha;
        if (Math.abs(targetEyeHeight - smoothedEyeHeight) < 0.0005F) {
            smoothedEyeHeight = targetEyeHeight;
        }
        return smoothedEyeHeight;
    }

    /** Resets smooth sneak interpolation state (useful for tests or world switches). */
    public static void resetSmoothSneakState() {
        smoothSneakEntityId = Integer.MIN_VALUE;
        lastSneakNanos = 0L;
    }

    public static float hurtCameraScale() {
        AnimationsMod mod = active();
        if (mod == null) return 1.0F;
        return Math.max(0.0F, Math.min(1.5F, mod.hurtCamScale.getValue().floatValue()));
    }

    public static boolean isNoHeartFlashActive() {
        AnimationsMod mod = active();
        return mod != null && mod.noHeartFlash.getValue();
    }

    public static boolean isNoEquipResetActive() {
        AnimationsMod mod = active();
        return mod != null && mod.noEquipReset.getValue();
    }

    public static boolean isOldThirdPersonBlockActive() {
        AnimationsMod mod = active();
        return mod != null && mod.oldThirdPersonBlock.getValue();
    }

    public static boolean isPunchWhileUsingActive() {
        AnimationsMod mod = active();
        return mod != null && mod.punchWhileUsing.getValue();
    }

    /** Applies classic 1.7 first-person Fishing Rod angle &amp; position when OldBowRod is enabled. */
    public static void applyOldRodTransform(ItemStack stack) {
        AnimationsMod mod = active();
        if (mod == null || !mod.oldBowRod.getValue() || stack == null) return;
        if (stack.getItem() instanceof ItemFishingRod) {
            GlStateManager.translate(0.06F, -0.04F, -0.10F);
            GlStateManager.rotate(10.0F, 0.0F, 1.0F, 0.0F);
        }
    }

    /** Applies classic 1.7 first-person Bow draw offset when OldBowRod is enabled. */
    public static void applyOldBowTransform(ItemStack stack) {
        AnimationsMod mod = active();
        if (mod == null || !mod.oldBowRod.getValue() || stack == null) return;
        if (stack.getItem() instanceof ItemBow) {
            GlStateManager.translate(-0.01F, 0.05F, -0.06F);
        }
    }

    /** Applies classic 1.7 third-person diagonal sword blocking stance inside {@code LayerHeldItem}. */
    public static void applyOldThirdPersonBlockTransform() {
        GlStateManager.translate(0.05F, 0.0F, -0.10F);
        GlStateManager.rotate(-50.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-10.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(-60.0F, 0.0F, 0.0F, 1.0F);
    }

    // ==================== Existing Swing & Block Animations ====================

    /** Returns custom visual swing length ({@code 10 + slowStrength} ticks) for the local player when SlowDown is on. */
    public int slowTicks() {
        return 10 + (int) Math.round(slowStrength.getValue());
    }

    public static int resolveSwingDuration(Object entity, int vanillaTicks) {
        AnimationsMod mod = active();
        if (mod == null || !mod.slowDown.getValue()) return vanillaTicks;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || entity != mc.thePlayer) return vanillaTicks;
        return mod.slowTicks();
    }

    /**
     * Restarts local client-only swing progress when left-clicking while blocking (or while eating,
     * drinking, or drawing a bow if {@link #punchWhileUsing} is enabled). Sends zero packets.
     */
    public static void swingWhileBlocking(Minecraft minecraft) {
        AnimationsMod mod = active();
        if (mod == null || minecraft == null) return;
        EntityPlayerSP player = minecraft.thePlayer;
        if (player == null) return;
        boolean allowed = player.isBlocking() || (mod.punchWhileUsing.getValue() && player.isUsingItem());
        if (!allowed) return;
        restartLocalSwing(player, mod);
    }

    /**
     * 1.7-style held left-click block-punch visual feedback while using an item (blocking, eating,
     * drinking, or drawing a bow): restarts local swing &amp; emits client-only block-hit particles
     * without sending any packets to the server.
     */
    public static void handleHeldPunchWhileUsing(Minecraft minecraft) {
        AnimationsMod mod = active();
        if (mod == null || !mod.punchWhileUsing.getValue() || minecraft == null) return;
        EntityPlayerSP player = minecraft.thePlayer;
        if (player == null || !player.isUsingItem()) return;
        if (minecraft.currentScreen != null || !minecraft.inGameHasFocus) return;
        if (minecraft.gameSettings == null || !minecraft.gameSettings.keyBindAttack.isKeyDown()) return;
        MovingObjectPosition mop = minecraft.objectMouseOver;
        if (mop == null || mop.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;
        BlockPos pos = mop.getBlockPos();
        if (pos == null || minecraft.theWorld == null) return;
        if (minecraft.theWorld.getBlockState(pos).getBlock().getMaterial().isReplaceable()) return;
        if (minecraft.effectRenderer != null) {
            minecraft.effectRenderer.addBlockHitEffects(pos, mop.sideHit);
        }
        restartLocalSwing(player, mod);
    }

    private static void restartLocalSwing(EntityPlayerSP player, AnimationsMod mod) {
        int end = mod.slowDown.getValue()
                ? mod.slowTicks()
                : (player.isPotionActive(Potion.digSpeed)
                ? 6 - (1 + player.getActivePotionEffect(Potion.digSpeed).getAmplifier())
                : (player.isPotionActive(Potion.digSlowdown)
                ? 6 + (1 + player.getActivePotionEffect(Potion.digSlowdown).getAmplifier()) * 2
                : 6));
        if (!player.isSwingInProgress || player.swingProgressInt >= end / 2 || player.swingProgressInt < 0) {
            player.swingProgressInt = -1;
            player.isSwingInProgress = true;
        }
    }

    /** Applies screen-space item offset (while blocking, or for every held item when AlwaysTranslate is enabled). */
    public void applyTranslate() {
        float tx = x.getValue().floatValue();
        float ty = y.getValue().floatValue();
        float tz = z.getValue().floatValue();
        if (tx != 0.0F || ty != 0.0F || tz != 0.0F) {
            GlStateManager.translate(tx, ty, tz);
        }
    }

    public float itemScale() {
        return scale.getValue().floatValue();
    }

    public float equipArg(float equip) {
        String s = mode.getValue();
        if ("Slide".equals(s)) return 0.0F;
        if ("1.7".equals(s)) return equip - 0.3F;
        if ("Exhibition".equals(s) || "OldExhibition".equals(s)) return equip / 2.0F;
        return equip;
    }

    /** Swing progress handed to vanilla {@code transformFirstPersonItem}; only 1.7 and Wingy move with the swing. */
    public float swingArg(float swing) {
        String s = mode.getValue();
        return ("1.7".equals(s) || "Wingy".equals(s)) ? swing : 0.0F;
    }

    /** Step 1: Style-specific pre-transform nudge before {@code transformFirstPersonItem}. */
    public void beforeTransform(float swing) {
        float k = MathHelper.sin(MathHelper.sqrt_float(swing) * PI);
        String s = mode.getValue();
        if ("Exhibition".equals(s)) {
            GlStateManager.translate(-0.1F, 0.15F, 0.0F);
        } else if ("OldExhibition".equals(s)) {
            GlStateManager.translate(-0.1F, 0.1F, 0.0F);
        } else if ("Wingy".equals(s)) {
            GlStateManager.translate(0.1F, 0.1F, 0.1F);
            GlStateManager.rotate(-k * 30.0F, -8.0F, -0.2F, 9.0F);
        }
    }

    /** Step 2: Extra rotation after {@code transformFirstPersonItem}, before {@code doBlockTransformations}. */
    public void afterTransform(float swing) {
        float k = MathHelper.sin(MathHelper.sqrt_float(swing) * PI);
        String s = mode.getValue();
        if ("Exhibition".equals(s)) {
            GlStateManager.rotate(-k * 45.0F / 1.5F, k / 1.5F, 0.0F, 9.0F);
            GlStateManager.rotate(-k * 55.0F, 1.0F, k / 2.0F, 0.0F);
        } else if ("OldExhibition".equals(s)) {
            GlStateManager.rotate(-k * 40.0F / 2.0F, k / 2.0F, 0.0F, 9.0F);
            GlStateManager.rotate(-k * 30.0F, 1.0F, k / 2.0F, 0.0F);
        }
    }

    /** Step 3: Swing-driven slide and jab after vanilla {@code doBlockTransformations}. */
    public void afterPose(float swing) {
        float k = MathHelper.sin(MathHelper.sqrt_float(swing) * PI);
        String s = mode.getValue();
        if ("Slide".equals(s)) {
            GlStateManager.translate(-0.05F, 0.0F, 0.35F);
            GlStateManager.rotate(-k * 60.0F / 2.0F, -15.0F, 0.0F, 9.0F);
            GlStateManager.rotate(-k * 70.0F, 1.0F, -0.4F, 0.0F);
        } else if ("XIV".equals(s)) {
            float t = MathHelper.sin(swing * swing * PI);
            GlStateManager.rotate(-t * 20.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(-k * 20.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.rotate(-k * 80.0F, 1.0F, 0.0F, 0.0F);
        }
    }
}
