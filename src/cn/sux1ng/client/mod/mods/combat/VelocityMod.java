package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;

public final class VelocityMod extends Mod {
    private final ModeValue mode = new ModeValue("Mode", "Scale", new String[]{"Scale", "HorizontalOnly", "Cancel"});
    private final ModeValue groundFilter = new ModeValue("VelocityGroundFilter", "Always", new String[]{"Always", "OnGround", "InAir"});
    private final NumberValue horizontal = new NumberValue("HorizontalVelocity", 60, 0, 100, 1)
            .setVisibility(() -> !mode.is("Cancel"));
    private final NumberValue vertical = new NumberValue("VerticalVelocity", 100, 0, 100, 1)
            .setVisibility(() -> mode.is("Scale"));
    private final BooleanValue explosions = new BooleanValue("AffectExplosions", false);

    public VelocityMod() {
        super("Velocity", Category.COMBAT);
        addValues(mode, horizontal, vertical, groundFilter, explosions);
        tagBy(mode);
    }

    /** Called by the vanilla packet handler on the game thread. S12 replaces the entity's motion. */
    public static void applyEntityVelocity(Entity entity, EntityPlayerSP localPlayer, double x, double y, double z) {
        VelocityMod mod = entity == localPlayer ? activeFor(localPlayer) : null;
        if (mod == null) {
            entity.setVelocity(x, y, z);
            return;
        }
        double h = mod.horizontalFactor();
        double v = mod.verticalFactor();
        if (h == 0 && v == 0) return;
        entity.setVelocity(h == 0 ? entity.motionX : x * h,
                v == 0 ? entity.motionY : y * v,
                h == 0 ? entity.motionZ : z * h);
    }

    /** Explosion motion is additive. The vanilla handler has already processed the explosion itself. */
    public static void applyExplosionVelocity(EntityPlayerSP player, double x, double y, double z) {
        VelocityMod mod = activeFor(player);
        if (mod != null && mod.explosions.getValue()) {
            double h = mod.horizontalFactor();
            double v = mod.verticalFactor();
            if (h != 0) {
                player.motionX += x * h;
                player.motionZ += z * h;
            }
            if (v != 0) player.motionY += y * v;
            return;
        }
        player.motionX += x;
        player.motionY += y;
        player.motionZ += z;
    }

    private static VelocityMod activeFor(EntityPlayerSP player) {
        if (player == null || MeowClient.modManager == null) return null;
        VelocityMod mod = MeowClient.modManager.getByClass(VelocityMod.class);
        if (mod == null || !mod.isEnable() || !player.isEntityAlive() || player.isSpectator()
                || player.isRiding() || player.capabilities.isFlying) return null;
        if (mod.groundFilter.is("OnGround") && !player.onGround
                || mod.groundFilter.is("InAir") && player.onGround) return null;
        return mod;
    }

    private double horizontalFactor() {
        return mode.is("Cancel") ? 0 : horizontal.getValue() / 100;
    }

    private double verticalFactor() {
        if (mode.is("Cancel")) return 0;
        return mode.is("Scale") ? vertical.getValue() / 100 : 1;
    }
}
