package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;

/**
 * Standalone 3D Anime / FPS Energy Slash VFX module (inspired by high-contrast dark-crimson X-slashes).
 * Renders camera-facing razor energy blades (dark silhouette outline + blazing mid energy + hot core),
 * flying diagonal sparks, and expanding circular impact shockwaves over hit, crit, or killed targets.
 */
public final class SlashEffectMod extends Mod {
    private static final long TRACK_WINDOW_MS = 4500L;
    private static final long DEDUP_MS = 3500L;

    public final ModeValue style = new ModeValue("Style", "CrimsonX",
            new String[]{"CrimsonX", "Mystbloom", "Cyber", "Theme"});
    public final ModeValue trigger = new ModeValue("Trigger", "HitAndKill",
            new String[]{"HitAndKill", "CritAndKill", "KillOnly"});
    public final NumberValue scale = new NumberValue("Scale", 1.15, 0.6, 2.2, 0.05);
    public final NumberValue duration = new NumberValue("Duration", 420, 220, 750, 20);
    public final BooleanValue shockwave = new BooleanValue("Shockwave", true);

    private final LongSupplier clock;
    private final List<SlashBurst> bursts = new CopyOnWriteArrayList<>();
    private final Map<Integer, EntityLivingBase> trackedTargets = new ConcurrentHashMap<>();
    private final Map<Integer, Long> trackedTimes = new ConcurrentHashMap<>();
    private final Map<Integer, Long> killedIds = new ConcurrentHashMap<>();

    private World world;
    private EntityPlayerSP player;
    private int slashParity;

    public SlashEffectMod() {
        this(System::currentTimeMillis);
    }

    public SlashEffectMod(LongSupplier clock) {
        super("SlashEffect", Category.RENDER);
        this.clock = Objects.requireNonNull(clock, "clock");
        addValues(style, trigger, scale, duration, shockwave);
        tagBy(style);
    }

    @Override
    public void enable() {
        bursts.clear();
        trackedTargets.clear();
        trackedTimes.clear();
        killedIds.clear();
        if (mc != null) {
            world = mc.theWorld;
            player = mc.thePlayer;
        }
    }

    @Override
    public void disable() {
        bursts.clear();
        trackedTargets.clear();
        trackedTimes.clear();
        killedIds.clear();
    }

    private boolean syncWorld() {
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) {
            world = null;
            player = null;
            return false;
        }
        if (world != mc.theWorld || player != mc.thePlayer) {
            world = mc.theWorld;
            player = mc.thePlayer;
            bursts.clear();
            trackedTargets.clear();
            trackedTimes.clear();
            killedIds.clear();
        }
        return true;
    }

    public int activeSlashCount() {
        long now = clock.getAsLong();
        long life = duration.getValue().longValue();
        bursts.removeIf(b -> now - b.startMs >= life);
        return bursts.size();
    }

    /** Spawns a dramatic double X-Slash right in front of the player's crosshair for instant preview. */
    public void triggerPreview() {
        syncWorld();
        long now = clock.getAsLong();
        double x = 0, y = 0, z = 0;
        if (mc != null && mc.thePlayer != null) {
            Vec3 look = mc.thePlayer.getLook(1.0f);
            x = mc.thePlayer.posX + look.xCoord * 4.2;
            y = mc.thePlayer.posY + mc.thePlayer.getEyeHeight() + look.yCoord * 4.2;
            z = mc.thePlayer.posZ + look.zCoord * 4.2;
        }
        spawnSlash(x, y, z, now, true, true);
    }

    /** Invoked on confirmed kills (either internally or via KillEffectMod) with automatic entity deduplication. */
    public void triggerKillSlash(int entityId, double x, double y, double z) {
        if (!isEnable()) return;
        long now = clock.getAsLong();
        if (entityId >= 0) {
            Long prev = killedIds.get(entityId);
            if (prev != null && now - prev < DEDUP_MS) return;
            killedIds.put(entityId, now);
        }
        spawnSlash(x, y + 1.02, z, now, true, true);
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!syncWorld() || event.getPlayer() != player || !(event.getTarget() instanceof EntityLivingBase)) return;
        EntityLivingBase target = (EntityLivingBase) event.getTarget();
        if (target == player || target.worldObj != world || !TargetRules.canRender(target)) return;
        if (!target.isEntityAlive() || target.getHealth() <= 0f) return;

        long now = clock.getAsLong();
        boolean crit = player.fallDistance > 0.0F && !player.onGround && !player.isOnLadder()
                && !player.isInWater() && !player.isRiding();
        trackedTargets.put(target.getEntityId(), target);
        trackedTimes.put(target.getEntityId(), now);

        if (trigger.is("HitAndKill") || (trigger.is("CritAndKill") && crit)) {
            spawnSlash(target.posX, target.posY + target.height * 0.58, target.posZ, now, crit, false);
        }
    }

    @Override
    public void update() {
        if (!syncWorld()) return;
        long now = clock.getAsLong();
        long life = duration.getValue().longValue();
        bursts.removeIf(b -> now - b.startMs >= life);
        killedIds.entrySet().removeIf(e -> now - e.getValue() > DEDUP_MS);

        Iterator<Map.Entry<Integer, EntityLivingBase>> it = trackedTargets.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, EntityLivingBase> entry = it.next();
            int id = entry.getKey();
            EntityLivingBase ent = entry.getValue();
            Long hitMs = trackedTimes.get(id);
            if (ent == null || ent.worldObj != world || hitMs == null || now - hitMs > TRACK_WINDOW_MS) {
                it.remove();
                trackedTimes.remove(id);
                continue;
            }
            float hp = ent.getHealth();
            if (ent.isDead || ent.deathTime > 0 || (Float.isFinite(hp) && hp <= 0f)) {
                it.remove();
                trackedTimes.remove(id);
                triggerKillSlash(id, ent.posX, ent.posY, ent.posZ);
            }
        }
    }

    public void spawnSlash(double x, double y, double z, long now, boolean crossX, boolean killScale) {
        synchronized (bursts) {
            slashParity = (slashParity + 1) & 1;
            float angle = (slashParity == 0 ? 0.68f : -0.68f) + (float) ((now % 17) - 8) * 0.018f;
            float userScale = scale.getValue().floatValue();
            float size = userScale * (killScale ? 1.65f : (crossX ? 1.18f : 0.90f));
            bursts.add(new SlashBurst(x, y, z, now, angle, size, crossX, killScale));
            while (bursts.size() > 12) bursts.remove(0);
        }
    }

    private int outerColor(boolean kill) {
        if (style.is("Cyber")) return 0xFF0A1026;
        if (style.is("Mystbloom")) return 0xFF22081C;
        if (style.is("Theme")) return DrawUtil.blend(MeowTheme.scheme().primary, 0xFF0B070E, 0.80f);
        return kill ? 0xFF14040A : 0xFF1C060E;
    }

    private int midColor() {
        if (style.is("Cyber")) return 0xFF00D8FF;
        if (style.is("Mystbloom")) return 0xFFFF5EB0;
        if (style.is("Theme")) return MeowTheme.scheme().primary;
        return 0xFFFF2048; // Signature high-contrast Crimson X-Slash
    }

    private int coreColor() {
        if (style.is("Cyber")) return 0xFFE6FCFF;
        if (style.is("Mystbloom")) return 0xFFFFF0FA;
        if (style.is("Theme")) return DrawUtil.blend(MeowTheme.scheme().primary, 0xFFFFFFFF, 0.72f);
        return 0xFFFFE8EE;
    }

    private int ringColor() {
        if (style.is("Cyber")) return 0xFFE040FB;
        if (style.is("Mystbloom")) return 0xFFFFB2DE;
        if (style.is("Theme")) return MeowTheme.scheme().secondary;
        return 0xFFFF385C;
    }

    @Override
    public void render(float partialTicks) {
        if (!syncWorld() || bursts.isEmpty()) return;
        long now = clock.getAsLong();
        long life = duration.getValue().longValue();
        bursts.removeIf(b -> now - b.startMs >= life);
        if (bursts.isEmpty()) return;

        RenderManager rm = mc.getRenderManager();
        double yawRad = Math.toRadians(rm.playerViewY);
        double pitchRad = Math.toRadians(rm.playerViewX);
        double rx = Math.cos(yawRad);
        double ry = 0.0;
        double rz = Math.sin(yawRad);
        double ux = -Math.sin(yawRad) * Math.sin(pitchRad);
        double uy = Math.cos(pitchRad);
        double uz = Math.cos(yawRad) * Math.sin(pitchRad);

        int cMid = midColor();
        int cCore = coreColor();
        int cRing = ringColor();

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();

            WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
            wr.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
            for (SlashBurst sl : bursts) {
                float p = Math.max(0f, Math.min(1f, (now - sl.startMs) / (float) life));
                float env = (1f - p) * (1f - p);
                if (env <= 0.01f) continue;

                double cx = sl.x - rm.renderPosX;
                double cy = sl.y - rm.renderPosY;
                double cz = sl.z - rm.renderPosZ;

                float extendT = Math.min(1f, p / 0.20f);
                float extend = 1f - (1f - extendT) * (1f - extendT);
                double halfLen = sl.size * (0.72 + 1.38 * extend);
                double halfW = sl.size * (sl.kill ? 0.105 : 0.075) * (1f - p * 0.62f);
                int cOuter = outerColor(sl.kill);

                int blades = sl.crossX ? 2 : 1;
                for (int b = 0; b < blades; b++) {
                    double ang = sl.angle + (b == 1 ? -2.0 * sl.angle : 0.0);
                    double ca = Math.cos(ang), sa = Math.sin(ang);
                    double dx = rx * ca + ux * sa, dy = ry * ca + uy * sa, dz = rz * ca + uz * sa;
                    double nx = -rx * sa + ux * ca, ny = -ry * sa + uy * ca, nz = -rz * sa + uz * ca;

                    emitSlashDiamond(wr, cx, cy, cz, dx, dy, dz, nx, ny, nz,
                            halfLen * 1.12, halfW * 1.65, cOuter, env * 0.90f);
                    emitSlashDiamond(wr, cx, cy, cz, dx, dy, dz, nx, ny, nz,
                            halfLen, halfW, cMid, env * 0.96f);
                    emitSlashDiamond(wr, cx, cy, cz, dx, dy, dz, nx, ny, nz,
                            halfLen * 0.88, halfW * 0.34, cCore, env);
                }

                if (shockwave.getValue()) {
                    int sparks = sl.kill ? 10 : 5;
                    float sr = ((cMid >> 16) & 255) / 255f;
                    float sg = ((cMid >> 8) & 255) / 255f;
                    float sb = (cMid & 255) / 255f;
                    for (int k = 0; k < sparks; k++) {
                        double a = sl.angle + k * (Math.PI * 2.0 / sparks) + (k % 2 == 0 ? 0.12 : -0.12);
                        double dist = sl.size * (0.28 + p * (1.28 + (k % 3) * 0.32));
                        double ca = Math.cos(a), sa = Math.sin(a);
                        double sx = cx + (rx * ca + ux * sa) * dist;
                        double sy = cy + (ry * ca + uy * sa) * dist;
                        double sz = cz + (rz * ca + uz * sa) * dist;
                        double szLen = (0.14 + (k % 3) * 0.05) * (1f - p * 0.6f);
                        double szW = szLen * 0.32;
                        double sdx = rx * ca + ux * sa, sdy = ry * ca + uy * sa, sdz = rz * ca + uz * sa;
                        double snx = -rx * sa + ux * ca, sny = -ry * sa + uy * ca, snz = -rz * sa + uz * ca;

                        wr.pos(sx + sdx * szLen, sy + sdy * szLen, sz + sdz * szLen).color(1f, 0.96f, 0.98f, env).endVertex();
                        wr.pos(sx + snx * szW, sy + sny * szW, sz + snz * szW).color(sr, sg, sb, env * 0.92f).endVertex();
                        wr.pos(sx - sdx * szLen, sy - sdy * szLen, sz - sdz * szLen).color(sr, sg, sb, env * 0.30f).endVertex();

                        wr.pos(sx + sdx * szLen, sy + sdy * szLen, sz + sdz * szLen).color(1f, 0.96f, 0.98f, env).endVertex();
                        wr.pos(sx - sdx * szLen, sy - sdy * szLen, sz - sdz * szLen).color(sr, sg, sb, env * 0.30f).endVertex();
                        wr.pos(sx - snx * szW, sy - sny * szW, sz - snz * szW).color(sr, sg, sb, env * 0.92f).endVertex();
                    }
                }
            }
            Tessellator.getInstance().draw();

            if (shockwave.getValue()) {
                float rr = ((cRing >> 16) & 255) / 255f;
                float rg = ((cRing >> 8) & 255) / 255f;
                float rb = (cRing & 255) / 255f;
                GL11.glEnable(GL11.GL_LINE_SMOOTH);
                GL11.glLineWidth(2.4f);
                wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                for (SlashBurst sl : bursts) {
                    if (!sl.crossX) continue;
                    float p = Math.max(0f, Math.min(1f, (now - sl.startMs) / (float) life));
                    float env = (1f - p) * (1f - p);
                    if (env <= 0.01f) continue;
                    double cx = sl.x - rm.renderPosX, cy = sl.y - rm.renderPosY, cz = sl.z - rm.renderPosZ;
                    double rad = sl.size * (0.24 + (1f - (1f - p) * (1f - p)) * (sl.kill ? 1.15 : 0.78));
                    int segs = 24;
                    for (int i = 0; i < segs; i++) {
                        double a0 = Math.PI * 2.0 * i / segs, a1 = Math.PI * 2.0 * (i + 1) / segs;
                        wr.pos(cx + (rx * Math.cos(a0) + ux * Math.sin(a0)) * rad,
                                cy + (ry * Math.cos(a0) + uy * Math.sin(a0)) * rad,
                                cz + (rz * Math.cos(a0) + uz * Math.sin(a0)) * rad).color(rr, rg, rb, env * 0.92f).endVertex();
                        wr.pos(cx + (rx * Math.cos(a1) + ux * Math.sin(a1)) * rad,
                                cy + (ry * Math.cos(a1) + uy * Math.sin(a1)) * rad,
                                cz + (rz * Math.cos(a1) + uz * Math.sin(a1)) * rad).color(rr, rg, rb, env * 0.92f).endVertex();
                    }
                }
                Tessellator.getInstance().draw();
            }
        }
    }

    private static void emitSlashDiamond(WorldRenderer wr, double cx, double cy, double cz,
                                         double dx, double dy, double dz, double nx, double ny, double nz,
                                         double halfLen, double halfW, int rgb, float alpha) {
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        double tip1X = cx + dx * halfLen, tip1Y = cy + dy * halfLen, tip1Z = cz + dz * halfLen;
        double tip2X = cx - dx * halfLen, tip2Y = cy - dy * halfLen, tip2Z = cz - dz * halfLen;
        double side1X = cx + nx * halfW, side1Y = cy + ny * halfW, side1Z = cz + nz * halfW;
        double side2X = cx - nx * halfW, side2Y = cy - ny * halfW, side2Z = cz - nz * halfW;

        wr.pos(tip1X, tip1Y, tip1Z).color(r, g, b, alpha * 0.15f).endVertex();
        wr.pos(side1X, side1Y, side1Z).color(r, g, b, alpha).endVertex();
        wr.pos(side2X, side2Y, side2Z).color(r, g, b, alpha).endVertex();

        wr.pos(tip2X, tip2Y, tip2Z).color(r, g, b, alpha * 0.15f).endVertex();
        wr.pos(side2X, side2Y, side2Z).color(r, g, b, alpha).endVertex();
        wr.pos(side1X, side1Y, side1Z).color(r, g, b, alpha).endVertex();
    }

    private static final class SlashBurst {
        final double x, y, z;
        final long startMs;
        final float angle, size;
        final boolean crossX, kill;

        SlashBurst(double x, double y, double z, long startMs, float angle, float size, boolean crossX, boolean kill) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.startMs = startMs;
            this.angle = angle;
            this.size = size;
            this.crossX = crossX;
            this.kill = kill;
        }
    }
}
