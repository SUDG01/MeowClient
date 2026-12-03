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
import cn.sux1ng.client.value.ModeValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer.C04PacketPlayerPosition;
import net.minecraft.potion.Potion;
import net.minecraft.util.MovingObjectPosition;

public final class CriticalsMod extends Mod {
    private static final int MAX_WAIT_TICKS = 20;
    private final ModeValue mode = new ModeValue("Mode", "AutoJump", new String[]{"AutoJump", "JumpTiming", "Hop", "Packet"});
    private PendingAttack pending;
    private EntityPlayerSP lastPacketPlayer;
    private int lastPacketTick;

    public CriticalsMod() {
        super("Criticals", Category.COMBAT);
        addValues(mode);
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
        if (!canAssist(player, false) || !TargetRules.canAttack(target)) {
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
        if (mod != null && mod.isEnable() && mod.mode.is("Packet")) mod.sendCriticalMovement(player, target);
    }

    private void sendCriticalMovement(EntityPlayerSP player, Entity target) {
        if (!canAssist(player, true) || !player.onGround || !TargetRules.canAttack(target)
                || player == lastPacketPlayer && player.ticksExisted == lastPacketTick) return;
        if (!mc.theWorld.getCollidingBoundingBoxes(player, player.getEntityBoundingBox().offset(0, 0.0625, 0)).isEmpty()) return;
        lastPacketPlayer = player;
        lastPacketTick = player.ticksExisted;
        double y = player.getEntityBoundingBox().minY;
        player.sendQueue.addToSendQueue(new C04PacketPlayerPosition(player.posX, y + 0.0625, player.posZ, false));
        player.sendQueue.addToSendQueue(new C04PacketPlayerPosition(player.posX, y, player.posZ, false));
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
        attack.player.motionY = Math.min(attack.player.motionY, 0.20);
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
        boolean timedOut = player.ticksExisted - attack.tick >= MAX_WAIT_TICKS;
        if (!timedOut && !player.onGround && (!falling(player) || event.onGround)) return;
        pending = null;
        // Refresh the crosshair at the current position before committing a queued click.
        mc.entityRenderer.getMouseOver(1.0F);
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY && hit.entityHit == attack.target) {
            player.swingItem();
            mc.playerController.attackEntity(player, attack.target);
        }
    }

    private boolean valid(PendingAttack attack, EntityPlayerSP player) {
        return attack.player == player && mode.is(attack.mode) && canAssist(player, false) && attack.slot == player.inventory.currentItem
                && attack.heldItem == player.getHeldItem() && TargetRules.canAttack(attack.target);
    }

    private boolean canAssist(EntityPlayerSP player, boolean packetMode) {
        if (!MovementSupport.active(mc) || player != mc.thePlayer || mc.playerController == null || mc.entityRenderer == null
                || mc.getRenderViewEntity() != player || player.capabilities.isCreativeMode || player.capabilities.isFlying
                || player.isOnLadder() || player.isInWater() || player.isInLava() || player.isUsingItem()
                || player.isPotionActive(Potion.blindness)) return false;
        if (packetMode) return player.sendQueue != null;
        KillAuraMod aura = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(KillAuraMod.class);
        return aura == null || !aura.isEnable() || aura.getTarget() == null;
    }

    private static boolean falling(EntityPlayerSP player) {
        return !player.onGround && player.fallDistance > 0 && player.motionY < 0;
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

        PendingAttack(EntityPlayerSP player, Entity target, String mode, boolean requestJump) {
            this.player = player;
            this.target = target;
            this.heldItem = player.getHeldItem();
            this.slot = player.inventory.currentItem;
            this.tick = player.ticksExisted;
            this.mode = mode;
            this.requestJump = requestJump;
        }
    }
}
