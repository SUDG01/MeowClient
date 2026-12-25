package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.impl.MoveEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.material.Material;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * NeoRaven TargetStrafe with persistent collision-flip direction (no wall jitter), radial fallback,
 * lava/void safety, step-height awareness, and a glowing 3D orbit ring indicator.
 */
public final class TargetStrafeMod extends Mod {
    public final NumberValue radius = new NumberValue("OrbitRadius", 2.5, 1.0, 4.5, 0.1);
    public final BooleanValue jumpOnly = new BooleanValue("JumpOnly", false);
    public final BooleanValue renderRing = new BooleanValue("RenderRing", true);

    private int strafeDir = 1;
    private int lastFlipTick = Integer.MIN_VALUE;
    private Entity activeTarget;

    public TargetStrafeMod() {
        super("TargetStrafe", Category.MOVEMENT);
        addValues(radius, jumpOnly, renderRing);
    }

    @Override
    public void enable() {
        strafeDir = 1;
        lastFlipTick = Integer.MIN_VALUE;
        activeTarget = null;
    }

    @Override
    public void disable() {
        activeTarget = null;
    }

    /** Run after other movement listeners have set the current displacement. */
    public static void redirectMovement(Entity entity, MoveEvent event) {
        ModManager manager = MeowClient.modManager;
        if (!(entity instanceof EntityPlayerSP) || manager == null) return;
        TargetStrafeMod mod = manager.getByClass(TargetStrafeMod.class);
        if (mod == null || !mod.isEnable() || !MovementSupport.active(mod.mc)
                || entity != mod.mc.thePlayer || mod.mc.getRenderViewEntity() != entity) return;
        mod.strafe((EntityPlayerSP) entity, event, manager);
    }

    private void strafe(EntityPlayerSP player, MoveEvent event, ModManager manager) {
        activeTarget = null;
        MovementInput input = player.movementInput;
        if (input == null || input.sneak || player.capabilities.isFlying
                || player.isInWater() || player.isInLava() || player.isOnLadder()
                || (jumpOnly.getValue() && !mc.gameSettings.keyBindJump.isKeyDown())
                || Math.abs(input.moveForward) + Math.abs(input.moveStrafe) < 0.001) return;

        ScaffoldMod scaffold = manager.getByClass(ScaffoldMod.class);
        if (scaffold != null && scaffold.isEnable() && scaffold.isActivelyPlacing()) return;

        KillAuraMod aura = manager.getByClass(KillAuraMod.class);
        if (player.isUsingItem() && (aura == null || !aura.ownsAutomaticBlock(player)
                || mc.gameSettings.keyBindUseItem.isKeyDown())) return;

        MovingObjectPosition hit = mc.objectMouseOver;
        Entity target = aura != null && aura.isEnable() ? aura.getTarget() : null;
        if (target == null && hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY) target = hit.entityHit;
        if (!TargetRules.canAttack(target) || player.getDistanceSqToEntity(target) > 42.0 || !player.canEntityBeSeen(target)) return;

        double dx = target.posX - player.posX, dz = target.posZ - player.posZ;
        double distance = Math.hypot(dx, dz), motion = Math.hypot(event.x, event.z);
        if (!Double.isFinite(distance) || !Double.isFinite(motion) || distance < 0.001 || motion < 0.001) return;

        activeTarget = target;
        dx /= distance;
        dz /= distance;

        // Honor explicit manual strafe steering, otherwise keep persistent orbit direction
        if (input.moveStrafe > 0.1f) strafeDir = -1;
        else if (input.moveStrafe < -0.1f) strafeDir = 1;

        double radial = Math.max(-0.75, Math.min(0.75, distance - radius.getValue()));
        double factor = motion / Math.hypot(radial, 1.0);
        double x = (dx * radial + dz * strafeDir) * factor;
        double z = (dz * radial - dx * strafeDir) * factor;

        if (player.isCollidedHorizontally || !canStep(player, x, z)) {
            int flipped = -strafeDir;
            double fx = (dx * radial + dz * flipped) * factor;
            double fz = (dz * radial - dx * flipped) * factor;
            if (canStep(player, fx, fz)) {
                if (player.ticksExisted - lastFlipTick >= 3) {
                    strafeDir = flipped;
                    lastFlipTick = player.ticksExisted;
                }
                x = fx;
                z = fz;
            } else {
                // Smoothly fall back to vanilla movement instead of hard-freezing to zero velocity!
                return;
            }
        }
        event.x = player.motionX = x;
        event.z = player.motionZ = z;
    }

    private boolean canStep(EntityPlayerSP player, double x, double z) {
        AxisAlignedBB body = player.getEntityBoundingBox().offset(x, 0, z);
        if (!mc.theWorld.getWorldBorder().contains(body)) return false;
        BlockPos dest = new BlockPos(body.minX + 0.3, body.minY, body.minZ + 0.3);
        if (!mc.theWorld.isBlockLoaded(dest)) return false;
        // Avoid stepping into lava or fire hazards
        Material mat = mc.theWorld.getBlockState(dest).getBlock().getMaterial();
        Material matBelow = mc.theWorld.getBlockState(dest.down()).getBlock().getMaterial();
        if (mat == Material.lava || mat == Material.fire || matBelow == Material.lava) return false;

        boolean blocked = !mc.theWorld.func_147461_a(body).isEmpty();
        if (blocked && player.onGround) {
            // Permit stepping up slabs/stairs within player.stepHeight
            blocked = !mc.theWorld.func_147461_a(body.offset(0, player.stepHeight, 0)).isEmpty();
        }
        if (blocked) return false;

        AxisAlignedBB ground = new AxisAlignedBB(body.minX, body.minY - (player.onGround ? 1.5 : 3.5),
                body.minZ, body.maxX, body.minY, body.maxZ);
        return !mc.theWorld.func_147461_a(ground).isEmpty();
    }

    /** Draws a subtle NeoRaven luminous orbit ring around the active strafe target. */
    @Override
    public void render(float partialTicks) {
        if (!renderRing.getValue() || activeTarget == null || activeTarget.isDead
                || mc == null || mc.theWorld == null || mc.thePlayer == null) return;
        RenderManager rm = mc.getRenderManager();
        double cx = activeTarget.lastTickPosX + (activeTarget.posX - activeTarget.lastTickPosX) * partialTicks - rm.renderPosX;
        double cy = activeTarget.lastTickPosY + (activeTarget.posY - activeTarget.lastTickPosY) * partialTicks - rm.renderPosY + 0.04;
        double cz = activeTarget.lastTickPosZ + (activeTarget.posZ - activeTarget.lastTickPosZ) * partialTicks - rm.renderPosZ;
        double r = radius.getValue();
        Color primary = MeowTheme.effect(new Color(246, 168, 204), true, 0.0);
        Color secondary = MeowTheme.effect(new Color(180, 152, 245), true, 2.2);

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
            double phase = (System.currentTimeMillis() % 4000L) / 4000.0 * Math.PI * 2.0;

            // Outer bloom ring
            GL11.glLineWidth(4.0F);
            drawOrbitLoop(wr, cx, cy, cz, r, primary, secondary, phase, 0.24f);
            // Crisp neon core ring
            GL11.glLineWidth(1.6F);
            drawOrbitLoop(wr, cx, cy, cz, r, primary, secondary, phase, 0.90f);
        }
    }

    private static void drawOrbitLoop(WorldRenderer wr, double cx, double cy, double cz, double r,
                                      Color c1, Color c2, double phase, float alpha) {
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < 48; i++) {
            double ang = Math.PI * 2.0 * i / 48.0;
            float mix = (float) (0.5 + 0.5 * Math.sin(ang * 2.0 + phase));
            int rgb = cn.sux1ng.client.util.DrawUtil.blend(c1.getRGB(), c2.getRGB(), mix);
            wr.pos(cx + Math.cos(ang) * r, cy, cz + Math.sin(ang) * r)
                    .color(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, alpha)
                    .endVertex();
        }
        Tessellator.getInstance().draw();
    }
}
