package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;

/** Preserves an existing sprint through the local knockback-hit slowdown. */
public final class KeepSprintMod extends Mod {
    private final BooleanValue keepMomentum = new BooleanValue("KeepMomentum", true);

    public KeepSprintMod() {
        super("KeepSprint", Category.MOVEMENT);
        addValues(keepMomentum);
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
        if (!mod.keepMomentum.getValue()) {
            player.motionX *= 0.6D;
            player.motionZ *= 0.6D;
        }
        return true;
    }
}
