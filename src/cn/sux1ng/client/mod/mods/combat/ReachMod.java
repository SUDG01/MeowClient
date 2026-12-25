package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;

/**
 * Extends combat entity raycast reach and block interaction reach cleanly via EntityRenderer
 * and PlayerControllerMP hooks (Blatant-gated).
 */
public final class ReachMod extends Mod {
    public final NumberValue combatReach = new NumberValue("CombatReach", 3.3, 3.0, 6.0, 0.05);
    public final NumberValue blockReach = new NumberValue("BlockReach", 4.5, 4.5, 6.0, 0.1);
    public final BooleanValue throughWalls = new BooleanValue("ThroughWalls", false);

    public ReachMod() {
        super("Reach", Category.COMBAT);
        addValues(combatReach, blockReach, throughWalls);
        tagBy(combatReach);
    }

    public static double combatDistance(double vanillaDefault) {
        ModManager mgr = MeowClient.modManager;
        if (mgr == null) return vanillaDefault;
        ReachMod mod = mgr.getByClass(ReachMod.class);
        if (mod == null || !mod.isEnable()) return vanillaDefault;
        return Math.max(vanillaDefault, mod.combatReach.getValue());
    }

    public static float blockDistance(float vanillaDefault) {
        ModManager mgr = MeowClient.modManager;
        if (mgr == null) return vanillaDefault;
        ReachMod mod = mgr.getByClass(ReachMod.class);
        if (mod == null || !mod.isEnable()) return vanillaDefault;
        return Math.max(vanillaDefault, mod.blockReach.getValue().floatValue());
    }

    public static boolean allowThroughWalls() {
        ModManager mgr = MeowClient.modManager;
        if (mgr == null) return false;
        ReachMod mod = mgr.getByClass(ReachMod.class);
        return mod != null && mod.isEnable() && mod.throughWalls.getValue();
    }
}
