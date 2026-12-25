package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.BlockPos;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Native Vulkan Chunk Load Animation (ported from NeoRaven ChunkLoadAnimator).
 * Smoothly animates newly loaded terrain sections directly via VkEngine's per-chunk push-constant
 * offset with zero extra draw calls and zero interference with block-break mesh rebuilds.
 */
public final class ChunkAnimationMod extends Mod {
    private static final Map<RenderChunk, Entry> ENTRIES = new WeakHashMap<>();
    private static Object activeWorld;

    public final ModeValue effect = new ModeValue("Effect", "Rise",
            new String[]{"Rise", "Fall", "FlyIn", "FromBottom", "FromTop", "Horizon", "Side"});
    public final ModeValue easing = new ModeValue("Easing", "CubicOut",
            new String[]{"CubicOut", "SineOut", "Elastic", "Linear"});
    public final NumberValue duration = new NumberValue("Duration", 850.0, 150.0, 3000.0, 50.0);
    public final NumberValue distance = new NumberValue("Distance", 48.0, 12.0, 160.0, 4.0);
    public final BooleanValue skipNearby = new BooleanValue("SkipNearby", false);

    public ChunkAnimationMod() {
        super("ChunkAnimation", Category.RENDER);
        addValues(effect, easing, duration, distance, skipNearby);
    }

    @Override
    public void enable() {
        stopActiveAnimations();
    }

    @Override
    public void disable() {
        stopActiveAnimations();
    }

    public static void clearAll() {
        synchronized (ENTRIES) {
            ENTRIES.clear();
            activeWorld = null;
        }
    }

    private static void stopActiveAnimations() {
        synchronized (ENTRIES) {
            for (Entry e : ENTRIES.values()) {
                e.done = true;
            }
        }
    }

    public static ChunkAnimationMod getInstance() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(ChunkAnimationMod.class);
    }

    /** Hooked from {@code RenderChunk.setPosition(BlockPos)} when a section is assigned a new world coordinate. */
    public static void onChunkPositioned(RenderChunk chunk) {
        if (chunk == null) return;
        synchronized (ENTRIES) {
            ENTRIES.remove(chunk);
            ChunkAnimationMod mod = getInstance();
            Minecraft mc = Minecraft.getMinecraft();
            if (mod != null && mod.isEnable() && mc != null && mc.thePlayer != null && chunk.getPosition() != null) {
                ENTRIES.put(chunk, new Entry(chunk.getPosition(), mc.thePlayer.posX, mc.thePlayer.posZ));
            }
        }
    }

    /**
     * Computes the live translation offset {@code (dx, dy, dz)} for a terrain section in {@code VboRenderList}.
     * Always writes {@code (0, 0, 0)} when disabled or finished.
     */
    public static void computeOffset(RenderChunk chunk, float[] outXYZ) {
        outXYZ[0] = 0f;
        outXYZ[1] = 0f;
        outXYZ[2] = 0f;
        if (chunk == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) {
            clearAll();
            return;
        }
        ChunkAnimationMod mod = getInstance();
        synchronized (ENTRIES) {
            if (activeWorld != mc.theWorld) {
                ENTRIES.clear();
                activeWorld = mc.theWorld;
            }
            BlockPos pos = chunk.getPosition();
            if (pos == null) return;
            Entry e = ENTRIES.get(chunk);
            if (e == null || !e.pos.equals(pos)) {
                e = new Entry(pos, mc.thePlayer.posX, mc.thePlayer.posZ);
                ENTRIES.put(chunk, e);
            }
            if (mod == null || !mod.isEnable()) {
                e.done = true;
                return;
            }
            if (e.done) return;

            long now = System.nanoTime();
            if (e.startNanos == 0L) {
                e.startNanos = now;
                e.effectName = mod.effect.getValue();
                e.easeName = mod.easing.getValue();
                e.durationNanos = Math.max(50_000_000.0, mod.duration.getValue() * 1_000_000.0);
                e.distance = mod.distance.getValue();
                double dx = pos.getX() + 8.0 - mc.thePlayer.posX;
                double dz = pos.getZ() + 8.0 - mc.thePlayer.posZ;
                if (mod.skipNearby.getValue() && dx * dx + dz * dz <= 4096.0) {
                    e.done = true;
                    return;
                }
                double len = Math.sqrt(dx * dx + dz * dz);
                e.flyX = len > 0.001 ? dx / len : 0.0;
                e.flyZ = len > 0.001 ? dz / len : 1.0;
            }

            double t = (now - e.startNanos) / e.durationNanos;
            if (t >= 1.0) {
                e.done = true;
                return;
            }
            double remaining = 1.0 - evaluateEasing(Math.max(0.0, t), e.easeName);
            applyEffectOffset(e.effectName, pos, mc.theWorld.getHorizon(), e.distance,
                    e.flyX, e.flyZ, e.sideX, e.sideZ, remaining, outXYZ);
        }
    }

    public static double evaluateEasing(double t, String easeName) {
        double c = Math.max(0.0, Math.min(1.0, t));
        if ("Linear".equals(easeName)) return c;
        if ("SineOut".equals(easeName)) return Math.sin(c * Math.PI * 0.5);
        if ("Elastic".equals(easeName)) {
            return Math.pow(2.0, -7.0 * c) * (1.0 - c) * Math.sin(6.0 * Math.PI * c - Math.PI * 0.5) + 1.0;
        }
        // Default CubicOut: silky rapid rise with soft landing
        double inv = 1.0 - c;
        return 1.0 - inv * inv * inv;
    }

    public static void applyEffectOffset(
            String effectName, BlockPos pos, double horizonY, double dist,
            double flyX, double flyZ, int sideX, int sideZ, double remaining, float[] outXYZ) {
        if ("Fall".equals(effectName)) {
            outXYZ[1] = (float) (dist * remaining);
        } else if ("FlyIn".equals(effectName)) {
            outXYZ[0] = (float) (flyX * dist * remaining);
            outXYZ[2] = (float) (flyZ * dist * remaining);
        } else if ("FromBottom".equals(effectName)) {
            outXYZ[1] = (float) (-Math.max(16.0, pos.getY()) * remaining);
        } else if ("FromTop".equals(effectName)) {
            outXYZ[1] = (float) ((256.0 - pos.getY()) * remaining);
        } else if ("Horizon".equals(effectName)) {
            double off = pos.getY() < horizonY ? -Math.max(16.0, pos.getY()) : (256.0 - pos.getY());
            outXYZ[1] = (float) (off * remaining);
        } else if ("Side".equals(effectName)) {
            outXYZ[0] = (float) (sideX * Math.max(dist, 96.0) * remaining);
            outXYZ[2] = (float) (sideZ * Math.max(dist, 96.0) * remaining);
        } else {
            // Default Rise
            outXYZ[1] = (float) (-dist * remaining);
        }
    }

    private static final class Entry {
        final BlockPos pos;
        long startNanos;
        boolean done;
        String effectName = "Rise";
        String easeName = "CubicOut";
        double durationNanos;
        double distance;
        double flyX, flyZ;
        int sideX, sideZ;

        Entry(BlockPos pos, double playerX, double playerZ) {
            this.pos = pos;
            double dx = pos.getX() + 8.0 - playerX;
            double dz = pos.getZ() + 8.0 - playerZ;
            sideX = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? 1 : -1) : 0;
            sideZ = sideX == 0 ? (dz > 0 ? 1 : -1) : 0;
        }
    }
}
