package cn.sux1ng.client.mod.mods.world;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;

/**
 * Speeds up block breaking by removing post-break hit delay and accelerating or finishing dig progress early.
 */
public final class FastBreakMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "Packet", new String[]{"Packet", "Vanilla", "Instant"});
    public final NumberValue speed = new NumberValue("Speed", 1.45, 1.0, 5.0, 0.05);
    public final NumberValue breakPercent = new NumberValue("BreakPercent", 0.70, 0.10, 1.00, 0.05);
    public final BooleanValue noDelay = new BooleanValue("NoDelay", true);
    public final BooleanValue creative = new BooleanValue("Creative", true);

    public FastBreakMod() {
        super("FastBreak", Category.WORLD);
        addValues(mode, speed, breakPercent, noDelay, creative);
        tagBy(mode);
    }

    private static FastBreakMod active() {
        if (MeowClient.modManager == null) return null;
        FastBreakMod mod = MeowClient.modManager.getByClass(FastBreakMod.class);
        return mod != null && mod.isEnable() ? mod : null;
    }

    public static boolean shouldRemoveDelay(boolean isCreative) {
        FastBreakMod mod = active();
        if (mod == null || !mod.noDelay.getValue()) return false;
        return !isCreative || mod.creative.getValue();
    }

    public static int resolveBlockHitDelay(boolean isCreative, int vanillaDelay) {
        return shouldRemoveDelay(isCreative) ? 0 : vanillaDelay;
    }

    public static boolean shouldInstantBreak(float vanillaHardness) {
        FastBreakMod mod = active();
        return mod != null && mod.mode.is("Instant") && vanillaHardness > 0.0F;
    }

    public static float modifyDamageStep(float vanillaStep) {
        if (vanillaStep <= 0.0F) return vanillaStep;
        FastBreakMod mod = active();
        if (mod == null) return vanillaStep;
        if (mod.mode.is("Instant")) {
            return 1.0F;
        }
        if (mod.mode.is("Vanilla")) {
            return vanillaStep * mod.speed.getValue().floatValue();
        }
        return vanillaStep;
    }

    public static float getBreakThreshold(float vanillaStep) {
        if (vanillaStep <= 0.0F) return 1.0F;
        FastBreakMod mod = active();
        if (mod != null && mod.mode.is("Packet")) {
            return Math.max(0.05F, Math.min(1.0F, mod.breakPercent.getValue().floatValue()));
        }
        return 1.0F;
    }
}
