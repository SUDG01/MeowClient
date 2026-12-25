package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.events.impl.PacketReceiveEvent;
import cn.sux1ng.client.events.impl.PacketSendEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.combat.CriticalsMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import cn.sux1ng.client.movement.PacketBuffer;
import cn.sux1ng.client.movement.PacketReplay;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

/**
 * Reliable multi-mode NoFall fixing vanilla 1.8.9 server fall-state accumulation.
 * Tracks true server-side fall distance and resets it before crossing the 3.0-block damage threshold.
 */
public final class NoFallMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "Spoof", new String[]{"Spoof", "Packet", "NoGround", "Blink", "Motion"});
    public final NumberValue minFall = new NumberValue("MinFall", 2.6, 2.0, 4.0, 0.2);
    public final BooleanValue voidCheck = new BooleanValue("VoidCheck", true);

    private final PacketBuffer blinkBuffer = new PacketBuffer(96);
    private EntityPlayerSP activePlayer;
    private World activeWorld;
    private volatile double serverFallDistance;
    private double lastY;
    private volatile boolean hasLastY;
    private volatile boolean blinking;

    public NoFallMod() {
        super("NoFall", Category.PLAYER);
        addValues(mode, minFall, voidCheck);
        tagBy(mode);
    }

    @Override
    public void enable() {
        resetState(false);
    }

    @Override
    public void disable() {
        flushBlink(false);
        resetState(false);
    }

    private void resetState(boolean keepBlink) {
        serverFallDistance = 0.0;
        hasLastY = false;
        if (!keepBlink) {
            blinkBuffer.clear();
            blinking = false;
        }
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMotion(MotionEvent event) {
        if (event.type != MotionEvent.Type.PRE || mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        EntityPlayerSP player = mc.thePlayer;
        if (activePlayer != player || activeWorld != mc.theWorld) {
            flushBlink(false);
            activePlayer = player;
            activeWorld = mc.theWorld;
            resetState(false);
        }

        if (player.capabilities.isFlying || player.capabilities.disableDamage || player.isOnLadder()
                || player.isInWater() || player.isInLava() || player.isRiding()) {
            flushBlink(false);
            serverFallDistance = 0.0;
            hasLastY = false;
            return;
        }

        // Only yield when Scaffold is actively placing right now (not merely enabled).
        ScaffoldMod scaffold = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(ScaffoldMod.class);
        if (scaffold != null && scaffold.isEnable() && scaffold.isActivelyPlacing()) return;
        CriticalsMod criticals = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(CriticalsMod.class);
        if (criticals != null && criticals.isEnable() && player.fallDistance < 2.2f) return;

        // Track server-side fall accumulation independent of client player.fallDistance.
        double dy = hasLastY ? (event.y - lastY) : 0.0;
        lastY = event.y;
        hasLastY = true;
        if (player.onGround) {
            if (blinking) {
                flushBlink(true);
            }
            serverFallDistance = 0.0;
            return;
        }
        if (dy < 0.0) {
            serverFallDistance -= dy;
        }
        double fall = Math.max(serverFallDistance, player.fallDistance);
        double threshold = minFall.getValue();

        if (voidCheck.getValue() && isOverVoid(player)) {
            if (blinking) flushBlink(false);
            return;
        }

        if (mode.is("NoGround")) {
            if (fall >= 0.5) {
                event.onGround = false;
            }
            return;
        }

        if (fall < threshold) return;

        if (mode.is("Spoof")) {
            // Reset server fallDistance mid-air BEFORE it crosses the 3.0 damage threshold!
            event.onGround = true;
            serverFallDistance = 0.0;
            player.fallDistance = 0.0F;
        } else if (mode.is("Packet")) {
            NetHandlerPlayClient conn = mc.getNetHandler();
            if (conn != null) {
                PacketReplay.send(conn, new C03PacketPlayer(true));
                serverFallDistance = 0.0;
                player.fallDistance = 0.0F;
            }
        } else if (mode.is("Motion")) {
            // Dampen vertical speed and spoof safe touch when falling quickly.
            if (player.motionY < -0.45) {
                player.motionY = -0.35;
            }
            event.onGround = true;
            serverFallDistance = 0.0;
            player.fallDistance = 0.0F;
        } else if (mode.is("Blink")) {
            if (!blinking) {
                blinking = true;
            }
            if (blinkBuffer.size() >= 80) {
                flushBlink(true);
            }
        }
    }

    @EventTarget
    public void onSend(PacketSendEvent event) {
        if (PacketReplay.active() || !blinking || !mode.is("Blink")) return;
        Packet<?> packet = event.getPacket();
        if (packet instanceof C03PacketPlayer) {
            if (blinkBuffer.offer(packet)) {
                event.setCancelled(true);
            } else {
                flushBlink(true);
            }
        }
    }

    @EventTarget
    public void onReceive(PacketReceiveEvent event) {
        Packet<?> packet = event.getPacket();
        if (packet instanceof S08PacketPlayerPosLook || packet instanceof S07PacketRespawn) {
            blinkBuffer.clear();
            blinking = false;
            serverFallDistance = 0.0;
            hasLastY = false;
        }
    }

    private void flushBlink(boolean forceOnGround) {
        if (!blinking && blinkBuffer.size() == 0) return;
        blinking = false;
        NetHandlerPlayClient conn = mc == null ? null : mc.getNetHandler();
        if (conn == null) {
            blinkBuffer.clear();
            return;
        }
        for (Packet<?> p : blinkBuffer.takeAll()) {
            if (forceOnGround && p instanceof C03PacketPlayer) {
                C03PacketPlayer move = (C03PacketPlayer) p;
                if (move.isMoving() && move.getRotating()) {
                    PacketReplay.send(conn, new C03PacketPlayer.C06PacketPlayerPosLook(
                            move.getPositionX(), move.getPositionY(), move.getPositionZ(),
                            move.getYaw(), move.getPitch(), true));
                } else if (move.isMoving()) {
                    PacketReplay.send(conn, new C03PacketPlayer.C04PacketPlayerPosition(
                            move.getPositionX(), move.getPositionY(), move.getPositionZ(), true));
                } else {
                    PacketReplay.send(conn, new C03PacketPlayer(true));
                }
            } else {
                PacketReplay.send(conn, p);
            }
        }
    }

    private boolean isOverVoid(EntityPlayerSP player) {
        if (player.posY < 0.0) return true;
        AxisAlignedBB box = player.getEntityBoundingBox();
        if (box == null) return false;
        double scanBottom = Math.max(0.0, box.minY - 64.0);
        return mc.theWorld.getCollidingBoundingBoxes(player,
                new AxisAlignedBB(box.minX, scanBottom, box.minZ, box.maxX, box.minY, box.maxZ)).isEmpty();
    }
}
