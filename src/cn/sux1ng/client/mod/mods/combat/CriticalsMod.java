package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.JumpEvent;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer.C04PacketPlayerPosition;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;

public final class CriticalsMod extends Mod {
    private static final int MAX_WAIT_TICKS = 20;
    public final ModeValue mode = new ModeValue("Mode", "Packet", new String[]{"Packet", "Hop", "AutoJump", "JumpTiming"});
    public final NumberValue hurtTime = new NumberValue("HurtTime", 10.0, 0.0, 10.0, 1.0);
    public final BooleanValue allEntities = new BooleanValue("AllEntities", true);

    private PendingAttack pending;
    private EntityPlayerSP lastPacketPlayer;
    private int lastPacketTick;

    public CriticalsMod() {
        super("Criticals", Category.COMBAT);
        addValues(mode, hurtTime, allEntities);
        tagBy(mode);
    }

    /** Called from the normal left-click path before the swing and attack. */
    public static boolean deferClick(MovingObjectPosition hit) {
        if (MeowClient.modManager == null) return false;
        CriticalsMod mod = MeowClient.modManager.getByClass(CriticalsMod.class);
        if (mod == null || !mod.isEnable()) return false;
        Entity target = hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY ? hit.entityHit : null;
        return mod.defer(target);
    }

    private boolean defer(Entity target) {
        EntityPlayerSP player = mc.thePlayer;
        if (!canAssist(player, false) || !isValidTarget(player, target)) {
            pending = null;
            return false;
        }
        if (mode.is("Packet")) {
            pending = null;
            return false;
        }
        if (pending != null && pending.target == target && valid(pending, player)) return true;
        pending = null;
        boolean autoJump = !mode.is("JumpTiming");
        if (player.onGround ? !autoJump : falling(player)) return false;
        pending = new PendingAttack(player, target, mode.getValue(), autoJump && player.onGround);
        return true;
    }

    /** Called after held-item synchronization and immediately before the controller sends an attack. */
    public static void beforeAttack(EntityPlayerSP player, Entity target) {
        if (MeowClient.modManager == null) return;
        CriticalsMod mod = MeowClient.modManager.getByClass(CriticalsMod.class);
        if (mod != null && mod.isEnable() && mod.mode.is("Packet")) {
            mod.sendCriticalMovement(player, target);
        }
    }

    private void sendCriticalMovement(EntityPlayerSP player, Entity target) {
        if (!canAssist(player, true) || !player.onGround || !isValidTarget(player, target)
                || (player == lastPacketPlayer && player.ticksExisted == lastPacketTick)) {
            return;
        }
        AxisAlignedBB box = player.getEntityBoundingBox();
        double step = 0.0625;
        if (box != null && mc.theWorld != null) {
            if (!mc.theWorld.getCollidingBoundingBoxes(player, box.offset(0.0, step, 0.0)).isEmpty()) {
                step = 0.03125;
                if (!mc.theWorld.getCollidingBoundingBoxes(player, box.offset(0.0, step, 0.0)).isEmpty()) {
                    return;
                }
            }
        }
        lastPacketPlayer = player;
        lastPacketTick = player.ticksExisted;
        double y = box != null ? box.minY : player.posY;
        player.sendQueue.addToSendQueue(new C04PacketPlayerPosition(player.posX, y + step, player.posZ, false));
        player.sendQueue.addToSendQueue(new C04PacketPlayerPosition(player.posX, y + 1.0E-4, player.posZ, false));
    }

    @Override
    public void disable() {
        pending = null;
        lastPacketPlayer = null;
    }

    @EventTarget
    public void onMovementInput(MovementInputEvent event) {
        PendingAttack attack = pending;
        if (attack == null) return;
        if (!valid(attack, event.player)) {
            pending = null;
            return;
        }
        if (attack.requestJump && event.player.onGround) {
            attack.shortenJump = mode.is("Hop") && !event.input.jump;
            event.input.jump = true;
            attack.requestJump = false;
        }
    }

    @EventTarget
    public void onJump(JumpEvent event) {
        PendingAttack attack = pending;
        if (attack == null || !attack.shortenJump || event.getPlayer() != attack.player) return;
        attack.shortenJump = false;
        attack.player.motionY = Math.min(attack.player.motionY, 0.22);
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        PendingAttack attack = pending;
        if (attack == null || event.type != MotionEvent.Type.POST) return;
        EntityPlayerSP player = mc.thePlayer;
        if (!valid(attack, player)) {
            pending = null;
            return;
        }
        if (!player.onGround) {
            attack.leftGround = true;
        }
        boolean timedOut = player.ticksExisted - attack.tick >= MAX_WAIT_TICKS;
        if (!timedOut) {
            // Wait until the requested jump has actually lifted the player off the ground.
            if (attack.requestJump || !attack.leftGround) return;
            // While airborne, keep waiting until the downward falling tick is transmitted with onGround=false.
            if (!player.onGround && (!falling(player) || event.onGround)) return;
        }
        pending = null;
        // Refresh the crosshair at the current position before committing the queued attack.
        if (mc.entityRenderer != null) {
            mc.entityRenderer.getMouseOver(1.0F);
        }
        MovingObjectPosition hit = mc.objectMouseOver;
        boolean directHit = hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY && hit.entityHit == attack.target;
        boolean creative = player.capabilities != null && player.capabilities.isCreativeMode;
        double reachLimit = ReachMod.combatDistance(creative ? 5.0 : 3.0) + 0.6;
        boolean airborneTargetInReach = attack.leftGround && player.getDistanceToEntity(attack.target) <= reachLimit
                && player.canEntityBeSeen(attack.target);
        if (directHit || airborneTargetInReach) {
            player.swingItem();
            mc.playerController.attackEntity(player, attack.target);
        }
    }

    private boolean valid(PendingAttack attack, EntityPlayerSP player) {
        return attack.player == player && mode.is(attack.mode) && canAssist(player, false)
                && attack.slot == player.inventory.currentItem
                && attack.heldItem == player.getHeldItem()
                && isValidTarget(player, attack.target);
    }

    private boolean isValidTarget(EntityPlayerSP player, Entity target) {
        if (!(target instanceof EntityLivingBase) || target == player || target.isDead || !target.isEntityAlive()) {
            return false;
        }
        if (target.worldObj != null && player.worldObj != null && target.worldObj != player.worldObj) {
            return false;
        }
        if (target instanceof EntityPlayer && ((EntityPlayer) target).isSpectator()) {
            return false;
        }
        EntityLivingBase living = (EntityLivingBase) target;
        float health = living.getHealth();
        if (!Float.isFinite(health) || health <= 0.0F) {
            return false;
        }
        if (living.hurtTime > hurtTime.getValue().intValue()) {
            return false;
        }
        return allEntities.getValue() || TargetRules.canAttack(target);
    }

    private boolean canAssist(EntityPlayerSP player, boolean packetMode) {
        if (mc == null || player == null || player != mc.thePlayer || mc.theWorld == null || mc.playerController == null) {
            return false;
        }
        // Vanilla 1.8.9 allows critical hits in Creative mode as long as the player is not flying.
        if (player.capabilities != null && player.capabilities.isFlying) {
            return false;
        }
        if (player.isOnLadder() || player.isInWater() || player.isInLava() || player.isRiding()
                || player.isPotionActive(Potion.blindness)) {
            return false;
        }
        if (packetMode) {
            return player.sendQueue != null;
        }
        if (!MovementSupport.active(mc) || mc.entityRenderer == null || mc.getRenderViewEntity() != player
                || player.isUsingItem()) {
            return false;
        }
        KillAuraMod aura = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(KillAuraMod.class);
        return aura == null || !aura.isEnable() || aura.getTarget() == null;
    }

    private static boolean falling(EntityPlayerSP player) {
        return !player.onGround && player.fallDistance > 0.0F && player.motionY < 0.0;
    }

    private static final class PendingAttack {
        final EntityPlayerSP player;
        final Entity target;
        final ItemStack heldItem;
        final int slot;
        final int tick;
        final String mode;
        boolean requestJump;
        boolean shortenJump;
        boolean leftGround;

        PendingAttack(EntityPlayerSP player, Entity target, String mode, boolean requestJump) {
            this.player = player;
            this.target = target;
            this.heldItem = player.getHeldItem();
            this.slot = player.inventory.currentItem;
            this.tick = player.ticksExisted;
            this.mode = mode;
            this.requestJump = requestJump;
            this.leftGround = !player.onGround;
        }
    }
}
