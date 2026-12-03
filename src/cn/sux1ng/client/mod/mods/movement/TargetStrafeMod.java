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
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;

/** Redirects existing horizontal movement without steering the camera or increasing speed. */
public final class TargetStrafeMod extends Mod {
    private final NumberValue radius = new NumberValue("OrbitRadius", 2.5, 1.0, 4.0, 0.1);
    private final BooleanValue jumpOnly = new BooleanValue("JumpOnly", false);

    public TargetStrafeMod() {
        super("TargetStrafe", Category.MOVEMENT);
        addValues(radius, jumpOnly);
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
        MovementInput input = player.movementInput;
        if (input == null || input.sneak || player.capabilities.isFlying
                || player.isInWater() || player.isInLava() || player.isOnLadder()
                || jumpOnly.getValue() && !mc.gameSettings.keyBindJump.isKeyDown()
                || Math.abs(input.moveForward) + Math.abs(input.moveStrafe) < 0.001) return;
        ScaffoldMod scaffold = manager.getByClass(ScaffoldMod.class);
        if (scaffold != null && scaffold.isEnable()) return;
        KillAuraMod aura = manager.getByClass(KillAuraMod.class);
        if (player.isUsingItem() && (aura == null || !aura.ownsAutomaticBlock(player)
                || mc.gameSettings.keyBindUseItem.isKeyDown())) return;
        MovingObjectPosition hit = mc.objectMouseOver;
        Entity target = aura != null && aura.isEnable() ? aura.getTarget() : null;
        if (target == null && hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY) target = hit.entityHit;
        if (!TargetRules.canAttack(target) || player.getDistanceSqToEntity(target) > 36 || !player.canEntityBeSeen(target)) return;

        double dx = target.posX - player.posX, dz = target.posZ - player.posZ;
        double distance = Math.hypot(dx, dz), motion = Math.hypot(event.x, event.z);
        if (!Double.isFinite(distance) || !Double.isFinite(motion) || distance < 0.001 || motion < 0.001) return;
        dx /= distance;
        dz /= distance;
        double radial = Math.max(-0.75, Math.min(0.75, distance - radius.getValue()));
        double direction = input.moveStrafe < 0 ? -1 : 1;
        double factor = motion / Math.hypot(radial, 1);
        double x = (dx * radial + dz * direction) * factor;
        double z = (dz * radial - dx * direction) * factor;
        if (!canStep(player, x, z)) {
            x = (dx * radial - dz * direction) * factor;
            z = (dz * radial + dx * direction) * factor;
            if (!canStep(player, x, z)) {
                event.x = event.z = player.motionX = player.motionZ = 0;
                return;
            }
        }
        event.x = player.motionX = x;
        event.z = player.motionZ = z;
    }

    private boolean canStep(EntityPlayerSP player, double x, double z) {
        AxisAlignedBB body = player.getEntityBoundingBox().offset(x, 0, z);
        AxisAlignedBB ground = new AxisAlignedBB(body.minX, body.minY - (player.onGround ? 1.0 : 3.0),
                body.minZ, body.maxX, body.minY, body.maxZ);
        return mc.theWorld.getWorldBorder().contains(body)
                && mc.theWorld.isAreaLoaded(new BlockPos(body.minX, 64, body.minZ), new BlockPos(body.maxX, 64, body.maxZ), false)
                && mc.theWorld.func_147461_a(body).isEmpty() && !mc.theWorld.func_147461_a(ground).isEmpty();
    }
}
