package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;

/** Preserves sprint through melee attack slowdown with configurable momentum retention. */
public final class KeepSprintMod extends Mod {
    public final BooleanValue keepMomentum = new BooleanValue("KeepMomentum", true);
    public final NumberValue motionFactor = new NumberValue("MotionFactor", 1.0, 0.6, 1.0, 0.05)
            .setVisibility(() -> keepMomentum.getValue());
    public final BooleanValue airOnly = new BooleanValue("AirOnly", false);

    public KeepSprintMod() {
        super("KeepSprint", Category.MOVEMENT);
        addValues(keepMomentum, motionFactor, airOnly);
    }

    static KeepSprintMod activeFor(EntityPlayer player) {
        ModManager manager = MeowClient.modManager;
        if (!(player instanceof EntityPlayerSP) || manager == null) return null;
        KeepSprintMod mod = manager.getByClass(KeepSprintMod.class);
        return mod != null && mod.isEnable() && mod.mc != null && mod.mc.thePlayer == player ? mod : null;
    }

    /** Called only where vanilla would slow the attacker and end the sprint. */
    public static boolean handleAttackSlowdown(EntityPlayer player) {
        KeepSprintMod mod = activeFor(player);
        if (mod == null || !player.isSprinting()) return false;
        if (mod.airOnly.getValue() && player.onGround) return false;
        double factor = mod.keepMomentum.getValue() ? mod.motionFactor.getValue() : 0.6D;
        if (factor < 0.999D) {
            player.motionX *= factor;
            player.motionZ *= factor;
        }
        return true;
    }
}
