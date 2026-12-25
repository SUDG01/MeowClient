package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;

/**
 * Lightweight native Vulkan post-processing suite running as a single fullscreen pass
 * over the 3D scene before 2D HUD/ClickGUI rendering (zero GPU cost when disabled).
 */
public final class PostProcessMod extends Mod {
    public static final class Params {
        public boolean bloomEnabled;
        public float bloomStrength;
        public float bloomThreshold;
        public float vibrance;
        public float contrast;
        public float warmth;
        public float vignette;
        public float underwater;
        public float timeSec;
    }

    private static final Params SCRATCH = new Params();
    private static final long START_NANOS = System.nanoTime();

    public final BooleanValue bloom = new BooleanValue("Bloom", true);
    public final NumberValue bloomStrength = new NumberValue("BloomStrength", 0.32, 0.05, 1.0, 0.05)
            .setVisibility(() -> bloom.getValue());
    public final NumberValue bloomThreshold = new NumberValue("BloomThreshold", 0.78, 0.40, 0.98, 0.02)
            .setVisibility(() -> bloom.getValue());
    public final NumberValue vibrance = new NumberValue("Vibrance", 1.14, 0.50, 1.80, 0.05);
    public final NumberValue contrast = new NumberValue("Contrast", 1.04, 0.80, 1.35, 0.02);
    public final NumberValue warmth = new NumberValue("Warmth", 0.03, -0.30, 0.30, 0.02);
    public final NumberValue vignette = new NumberValue("Vignette", 0.16, 0.0, 0.60, 0.02);
    public final BooleanValue underwaterTint = new BooleanValue("UnderwaterTint", true);

    public PostProcessMod() {
        super("PostProcess", Category.RENDER);
        addValues(bloom, bloomStrength, bloomThreshold, vibrance, contrast, warmth, vignette, underwaterTint);
    }

    public static Params snapshot(Minecraft mc) {
        ModManager mgr = MeowClient.modManager;
        if (mgr == null) return null;
        PostProcessMod mod = mgr.getByClass(PostProcessMod.class);
        if (mod == null || !mod.isEnable()) return null;

        SCRATCH.bloomEnabled = mod.bloom.getValue();
        SCRATCH.bloomStrength = mod.bloomStrength.getValue().floatValue();
        SCRATCH.bloomThreshold = mod.bloomThreshold.getValue().floatValue();
        SCRATCH.vibrance = mod.vibrance.getValue().floatValue();
        SCRATCH.contrast = mod.contrast.getValue().floatValue();
        SCRATCH.warmth = mod.warmth.getValue().floatValue();
        SCRATCH.vignette = mod.vignette.getValue().floatValue();
        boolean inWater = mod.underwaterTint.getValue()
                && mc != null && mc.thePlayer != null && mc.thePlayer.isInsideOfMaterial(Material.water);
        SCRATCH.underwater = inWater ? 1.0f : 0.0f;
        SCRATCH.timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);
        return SCRATCH;
    }
}
