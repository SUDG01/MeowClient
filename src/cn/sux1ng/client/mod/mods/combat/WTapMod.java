package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.play.client.C0BPacketEntityAction;

import java.util.Random;

/**
 * Automatic combat sprint-reset / spacing (WTap, STap, or Packet reset) on melee hits
 * to maximize first-hit knockback and maintain combo spacing.
 */
public final class WTapMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "WTap", new String[]{"WTap", "STap", "Packet"});
    public final NumberValue delay = new NumberValue("Delay", 40, 0, 200, 10);
    public final NumberValue duration = new NumberValue("Duration", 90, 30, 250, 10);
    public final NumberValue chance = new NumberValue("Chance", 100, 10, 100, 5);

    private final Random random = new Random();
    private long releaseAtMs;
    private long resumeAtMs;
    private boolean pendingReset;

    public WTapMod() {
        super("WTap", Category.COMBAT);
        addValues(mode, delay, duration, chance);
        tagBy(mode);
    }

    @Override
    public void disable() {
        pendingReset = false;
        releaseAtMs = 0L;
        resumeAtMs = 0L;
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!MovementSupport.active(mc) || mc.thePlayer == null) return;
        if (!(event.getTarget() instanceof EntityLivingBase)) return;
        EntityPlayerSP player = mc.thePlayer;
        if (!player.isSprinting()) return;
        if (chance.getValue() < 100.0 && random.nextDouble() * 100.0 > chance.getValue()) return;

        if (mode.is("Packet")) {
            if (mc.getNetHandler() != null) {
                mc.getNetHandler().addToSendQueue(new C0BPacketEntityAction(player, C0BPacketEntityAction.Action.STOP_SPRINTING));
                mc.getNetHandler().addToSendQueue(new C0BPacketEntityAction(player, C0BPacketEntityAction.Action.START_SPRINTING));
            }
            return;
        }

        long now = System.currentTimeMillis();
        if (pendingReset && now < resumeAtMs) return;
        releaseAtMs = now + delay.getValue().longValue();
        resumeAtMs = releaseAtMs + duration.getValue().longValue();
        pendingReset = true;
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onInput(MovementInputEvent event) {
        if (!pendingReset || mc == null || event.player != mc.thePlayer || !MovementSupport.active(mc)) return;
        long now = System.currentTimeMillis();
        if (now < releaseAtMs) return;
        if (now >= resumeAtMs) {
            pendingReset = false;
            return;
        }
        if (mode.is("STap")) {
            event.input.moveForward = -1.0F;
        } else {
            event.input.moveForward = 0.0F;
        }
    }
}
