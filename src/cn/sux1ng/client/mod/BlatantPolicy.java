package cn.sux1ng.client.mod;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.mods.combat.AutoClickerMod;
import cn.sux1ng.client.mod.mods.combat.AimbotMod;
import cn.sux1ng.client.mod.mods.combat.CriticalsMod;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.combat.NoClickDelayMod;
import cn.sux1ng.client.mod.mods.combat.HitBoxMod;
import cn.sux1ng.client.mod.mods.combat.ReachMod;
import cn.sux1ng.client.mod.mods.combat.VelocityMod;
import cn.sux1ng.client.mod.mods.combat.WTapMod;
import cn.sux1ng.client.mod.mods.misc.BlatantMod;
import cn.sux1ng.client.mod.mods.misc.DisablerMod;
import cn.sux1ng.client.mod.mods.movement.FlyMod;
import cn.sux1ng.client.mod.mods.movement.KeepSprintMod;
import cn.sux1ng.client.mod.mods.movement.NoJumpDelayMod;
import cn.sux1ng.client.mod.mods.movement.NoSlowMod;
import cn.sux1ng.client.mod.mods.movement.SpeedMod;
import cn.sux1ng.client.mod.mods.movement.TargetStrafeMod;
import cn.sux1ng.client.mod.mods.player.AntiVoidMod;
import cn.sux1ng.client.mod.mods.player.AutoArmorMod;
import cn.sux1ng.client.mod.mods.player.AutoClutchMod;
import cn.sux1ng.client.mod.mods.player.AutoGappleMod;
import cn.sux1ng.client.mod.mods.player.AutoPotMod;
import cn.sux1ng.client.mod.mods.player.BlinkMod;
import cn.sux1ng.client.mod.mods.player.FastUseMod;
import cn.sux1ng.client.mod.mods.player.InventoryMoveMod;
import cn.sux1ng.client.mod.mods.player.NoFallMod;
import cn.sux1ng.client.mod.mods.player.ChestStealerMod;
import cn.sux1ng.client.mod.mods.player.InventoryCleanerMod;
import cn.sux1ng.client.mod.mods.player.DerpMod;
import cn.sux1ng.client.mod.mods.player.InventoryManagerMod;
import cn.sux1ng.client.mod.mods.player.SkinDerpMod;
import cn.sux1ng.client.mod.mods.player.TwerkMod;
import cn.sux1ng.client.mod.mods.world.AutoToolMod;
import cn.sux1ng.client.mod.mods.world.EagleMod;
import cn.sux1ng.client.mod.mods.world.FastBreakMod;
import cn.sux1ng.client.mod.mods.world.FastPlaceMod;
import cn.sux1ng.client.mod.mods.world.BedNukerMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Central catalog of modules whose behavior changes gameplay or player actions. */
public final class BlatantPolicy {
    private static final Set<Class<? extends Mod>> RESTRICTED = Collections.unmodifiableSet(
            new HashSet<Class<? extends Mod>>(Arrays.asList(
                    KillAuraMod.class, AimbotMod.class, AutoClickerMod.class, NoClickDelayMod.class,
                    VelocityMod.class, CriticalsMod.class, ReachMod.class, HitBoxMod.class, WTapMod.class,
                    SpeedMod.class, NoSlowMod.class, NoJumpDelayMod.class, DisablerMod.class,
                    TargetStrafeMod.class, FlyMod.class, KeepSprintMod.class,
                    EagleMod.class, FastPlaceMod.class, FastBreakMod.class, AutoToolMod.class, BedNukerMod.class,
                    DerpMod.class, SkinDerpMod.class, TwerkMod.class,
                    InventoryManagerMod.class, InventoryCleanerMod.class, InventoryMoveMod.class, AutoArmorMod.class,
                    AutoPotMod.class, AutoGappleMod.class, FastUseMod.class, AutoClutchMod.class, BlinkMod.class,
                    ChestStealerMod.class, ScaffoldMod.class, AntiVoidMod.class, NoFallMod.class)));

    private BlatantPolicy() {}

    public static boolean requiresBlatant(Mod mod) {
        if (mod instanceof AntiVoidMod) return ((AntiVoidMod) mod).requiresBlatant();
        for (Class<? extends Mod> type : RESTRICTED) {
            if (type.isInstance(mod)) return true;
        }
        return false;
    }

    public static boolean canEnable(Mod mod) {
        if (!requiresBlatant(mod)) return true;
        ModManager manager = MeowClient.modManager;
        BlatantMod blatant = manager == null ? null : manager.getByClass(BlatantMod.class);
        return blatant != null && blatant.isEnable();
    }
}
