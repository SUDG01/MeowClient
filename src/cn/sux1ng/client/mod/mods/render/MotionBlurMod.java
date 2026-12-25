package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;

/**
 * Pure-Vulkan temporal + directional Motion Blur post-pass executed directly on the 3D scene color target
 * before 2D HUD rendering. SmartTurn scales blur smoothly with camera turn speed so standing still stays sharp.
 */
public final class MotionBlurMod extends Mod {
    public final NumberValue strength = new NumberValue("Strength", 0.48, 0.15, 0.78, 0.03);
    public final BooleanValue smartTurn = new BooleanValue("SmartTurn", true);

    private float prevYaw;
    private float prevPitch;
    private float smoothTurnSpeed;
    private float smoothVelX;
    private float smoothVelY;
    private boolean hasPrevAngles;

    public MotionBlurMod() {
        super("MotionBlur", Category.RENDER);
        addValues(strength, smartTurn);
    }

    public static MotionBlurMod get() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(MotionBlurMod.class);
    }

    @Override
    public void enable() {
        hasPrevAngles = false;
        smoothTurnSpeed = 0f;
        smoothVelX = 0f;
        smoothVelY = 0f;
        VkEngine.get().resetMotionBlurHistory();
    }

    @Override
    public void disable() {
        hasPrevAngles = false;
        VkEngine.get().resetMotionBlurHistory();
    }

    /** Called by {@link net.minecraft.client.renderer.EntityRenderer} after 3D world & shaders, before 2D HUD. */
    public static void applyIfActive(Minecraft mc, float partialTicks) {
        MotionBlurMod mod = get();
        if (mod == null || !mod.isEnable() || mc == null || mc.thePlayer == null) return;
        // Skip motion blur while in menus so paused backgrounds stay crisp
        if (mc.currentScreen != null) {
            VkEngine.get().resetMotionBlurHistory();
            mod.hasPrevAngles = false;
            return;
        }

        float yaw = mc.thePlayer.prevRotationYaw + (mc.thePlayer.rotationYaw - mc.thePlayer.prevRotationYaw) * partialTicks;
        float pitch = mc.thePlayer.prevRotationPitch + (mc.thePlayer.rotationPitch - mc.thePlayer.prevRotationPitch) * partialTicks;
        float dYaw = 0f;
        float dPitch = 0f;
        if (mod.hasPrevAngles) {
            dYaw = wrapDegrees(yaw - mod.prevYaw);
            dPitch = pitch - mod.prevPitch;
        }
        mod.prevYaw = yaw;
        mod.prevPitch = pitch;
        mod.hasPrevAngles = true;

        float turnMag = (float) Math.hypot(dYaw, dPitch);
        mod.smoothTurnSpeed += (turnMag - mod.smoothTurnSpeed) * 0.35f;
        mod.smoothVelX += (Math.max(-18f, Math.min(18f, dYaw)) * 0.0012f - mod.smoothVelX) * 0.40f;
        mod.smoothVelY += (Math.max(-14f, Math.min(14f, dPitch)) * 0.0012f - mod.smoothVelY) * 0.40f;

        float base = mod.strength.getValue().floatValue();
        float factor;
        if (mod.smartTurn.getValue()) {
            // Smooth ramp from subtle 0.12 floor while moving to full base strength during fast camera turns
            float turnNorm = Math.max(0f, Math.min(1f, mod.smoothTurnSpeed / 4.2f));
            double moveSpeed = Math.hypot(mc.thePlayer.motionX, mc.thePlayer.motionZ);
            float moveNorm = (float) Math.min(0.45, moveSpeed * 1.4);
            float activity = Math.max(turnNorm, moveNorm);
            factor = base * (0.18f + 0.82f * activity);
            if (activity < 0.03f) factor = 0.0f;
        } else {
            factor = base;
        }

        VkEngine.get().applyMotionBlur(factor, mod.smoothVelX * (base / 0.5f), mod.smoothVelY * (base / 0.5f));
    }

    private static float wrapDegrees(float deg) {
        deg %= 360.0f;
        if (deg >= 180.0f) deg -= 360.0f;
        if (deg < -180.0f) deg += 360.0f;
        return deg;
    }
}
