package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MoveEvent;
import cn.sux1ng.client.events.impl.PacketReceiveEvent;
import cn.sux1ng.client.events.impl.PacketSendEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.Block;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Full-featured AntiVoid with real safe-ground Pullback, packet-buffered Blink recovery,
 * server Flag setback, Edge stopping, and Warning modes.
 */
public final class AntiVoidMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "Pullback",
            new String[]{"Pullback", "Blink", "Flag", "Edge", "Warning"});
    public final NumberValue fallDistance = new NumberValue("MinFall", 3.5, 1.0, 12.0, 0.5)
            .setVisibility(() -> mode.is("Pullback") || mode.is("Blink") || mode.is("Flag"));
    public final NumberValue scanDepth = new NumberValue("ScanDepth", 64, 4, 128, 4);
    public final NumberValue edgeDistance = new NumberValue("EdgeDistance", 1.5, 0.5, 4.0, 0.25)
            .setVisibility(() -> mode.is("Edge"));
    public final BooleanValue warn = new BooleanValue("Warn", true);

    private final Deque<Packet<?>> blinkBuffer = new ConcurrentLinkedDeque<>();
    private volatile boolean blinking;
    private volatile boolean flushing;
    private boolean warned;
    private boolean hasSafePos;
    private double safeX, safeY, safeZ;
    private volatile long lastRecoverMs;
    private World lastWorld;

    public AntiVoidMod() {
        super("AntiVoid", Category.PLAYER);
        addValues(mode, fallDistance, scanDepth, edgeDistance, warn);
        tagBy(mode);
    }

    public boolean requiresBlatant() {
        return !mode.is("Warning");
    }

    @Override
    public void enable() {
        resetState(false);
        EntityPlayerSP player = player();
        if (player != null && player.onGround) {
            recordSafePos(player.posX, player.posY, player.posZ);
        }
    }

    @Override
    public void disable() {
        resetState(true);
    }

    private void resetState(boolean flushPackets) {
        if (flushPackets) {
            flushBlink();
        } else {
            blinkBuffer.clear();
        }
        blinking = false;
        warned = false;
        hasSafePos = false;
        lastWorld = null;
    }

    @Override
    public void update() {
        EntityPlayerSP player = player();
        if (player == null) {
            resetState(false);
            return;
        }
        if (lastWorld != mc.theWorld) {
            resetState(false);
            lastWorld = mc.theWorld;
        }
        if (player.capabilities.isFlying || player.capabilities.disableDamage || player.isOnLadder()
                || player.isInWater() || player.isInLava() || player.isRiding()) {
            flushBlink();
            blinking = false;
            warned = false;
            return;
        }

        AxisAlignedBB box = player.getEntityBoundingBox();
        boolean groundBelow = hasSupport(mc.theWorld, box, scanDepth.getValue());

        if (player.onGround) {
            // Landed safely on solid ground! Flush buffered Blink packets and record safe anchor.
            if (blinking) {
                flushBlink();
                blinking = false;
            }
            if (isStandablePlatform(mc.theWorld, player.posX, player.posY, player.posZ)) {
                recordSafePos(player.posX, player.posY, player.posZ);
            }
            warned = false;
            return;
        }

        if (groundBelow) {
            if (blinking) {
                flushBlink();
                blinking = false;
            }
            warned = false;
            return;
        }

        // Player is airborne over void!
        if (!loaded(mc.theWorld, box)) return;

        if (mode.is("Warning")) {
            if (!warned && warn.getValue() && player.fallDistance > 2.0f) {
                player.addChatMessage(new ChatComponentText(ClientLanguage.ui("No nearby ground below")));
                warned = true;
            }
            return;
        }

        if (mode.is("Edge")) {
            return;
        }

        long now = System.currentTimeMillis();
        if (mode.is("Blink") && hasSafePos && !blinking && now - lastRecoverMs > 600L) {
            blinking = true;
        }

        // Safety valve: if blink buffer grew too long (> 45 ticks), flush so we don't time out
        if (blinking && blinkBuffer.size() > 45) {
            flushBlink();
            blinking = false;
        }

        float threshold = fallDistance.getValue().floatValue();
        if (player.motionY < 0 && player.fallDistance >= threshold && now - lastRecoverMs > 600L) {
            recoverFromVoid(player, now);
        }
    }

    private void recoverFromVoid(EntityPlayerSP player, long now) {
        double[] target = resolveSafeReturnPoint(player);
        lastRecoverMs = now;

        if (mode.is("Flag")) {
            // Trigger server movement setback back to last validated solid position.
            if (mc.getNetHandler() != null) {
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                        player.posX, player.posY + 11.0, player.posZ, false));
            }
            player.fallDistance = 0f;
            return;
        }

        if (mode.is("Blink")) {
            // Drop all buffered void-falling movement packets so the server never saw us fall!
            blinkBuffer.clear();
            blinking = false;
            if (target != null) {
                teleportToSafe(player, target[0], target[1], target[2]);
            } else if (mc.getNetHandler() != null) {
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                        player.posX, player.posY + 11.0, player.posZ, false));
            }
            return;
        }

        // Default "Pullback": directly snap back onto nearest/last solid ground with zero velocity & fall damage,
        // and send grounded position sync packet.
        if (target != null) {
            teleportToSafe(player, target[0], target[1], target[2]);
        } else if (mc.getNetHandler() != null) {
            // No solid block within reach: fallback to upward flag setback
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    player.posX, player.posY + 11.0, player.posZ, false));
            player.motionY = 0.0;
            player.fallDistance = 0f;
        }
    }

    private void teleportToSafe(EntityPlayerSP player, double x, double y, double z) {
        double safeTop = y + 0.05;
        player.setPosition(x, safeTop, z);
        player.motionX = 0.0;
        player.motionY = 0.0;
        player.motionZ = 0.0;
        player.fallDistance = 0f;
        player.onGround = true;
        if (mc.getNetHandler() != null) {
            flushing = true;
            try {
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(x, safeTop, z, true));
            } finally {
                flushing = false;
            }
        }
        if (warn.getValue() && !warned) {
            player.addChatMessage(new ChatComponentText("\u00a7b[AntiVoid]\u00a7r "
                    + (ClientLanguage.isChinese() ? "已拉回至附近安全地面" : "Pulled back to nearby safe ground")));
            warned = true;
        }
    }

    private double[] resolveSafeReturnPoint(EntityPlayerSP player) {
        World world = mc.theWorld;
        // 1. Prefer last recorded solid ground if still intact & reasonably close
        if (hasSafePos && isStandablePlatform(world, safeX, safeY, safeZ)) {
            double dx = safeX - player.posX;
            double dz = safeZ - player.posZ;
            if (dx * dx + dz * dz <= 32.0 * 32.0) {
                return new double[]{safeX, safeY, safeZ};
            }
        }
        // 2. Fallback: scan nearby radius for closest standable solid block (e.g. knocked off before recording)
        return findNearestSolidGround(world, player, 6);
    }

    private static double[] findNearestSolidGround(World world, EntityPlayerSP player, int radius) {
        int px = (int) Math.floor(player.posX);
        int py = (int) Math.floor(player.posY);
        int pz = (int) Math.floor(player.posZ);
        double bestDistSq = Double.POSITIVE_INFINITY;
        double[] best = null;
        for (int dy = 6; dy >= -2; dy--) {
            int y = py + dy;
            if (y < 1 || y > 253) continue;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    double cx = px + dx + 0.5;
                    double cz = pz + dz + 0.5;
                    if (!isStandablePlatform(world, cx, y, cz)) continue;
                    double distSq = (cx - player.posX) * (cx - player.posX)
                            + (y - player.posY) * (y - player.posY) * 0.5
                            + (cz - player.posZ) * (cz - player.posZ);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        best = new double[]{cx, y, cz};
                    }
                }
            }
        }
        return best;
    }

    private static boolean isStandablePlatform(World world, double x, double y, double z) {
        BlockPos feet = new BlockPos(x, y, z);
        BlockPos below = feet.down();
        BlockPos head = feet.up();
        if (!world.isBlockLoaded(below, false)) return false;
        Block solid = world.getBlockState(below).getBlock();
        if (!solid.getMaterial().isSolid() || solid.isReplaceable(world, below)) return false;
        Block feetBlk = world.getBlockState(feet).getBlock();
        Block headBlk = world.getBlockState(head).getBlock();
        return !feetBlk.getMaterial().blocksMovement() && !headBlk.getMaterial().blocksMovement();
    }

    private void recordSafePos(double x, double y, double z) {
        // Nudge slightly toward block center if standing on a razor edge so pullback never slips back off
        double bx = Math.floor(x) + 0.5;
        double bz = Math.floor(z) + 0.5;
        safeX = x + (bx - x) * 0.35;
        safeY = y;
        safeZ = z + (bz - z) * 0.35;
        hasSafePos = true;
    }

    @EventTarget
    public void onPacketSend(PacketSendEvent event) {
        if (!blinking || flushing || !mode.is("Blink")) return;
        if (event.getPacket() instanceof C03PacketPlayer) {
            blinkBuffer.addLast(event.getPacket());
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacket() instanceof S08PacketPlayerPosLook) {
            // Server already synced/pulled back position; drop stale buffered packets cleanly
            blinkBuffer.clear();
            blinking = false;
            lastRecoverMs = System.currentTimeMillis();
        }
    }

    private void flushBlink() {
        if (blinkBuffer.isEmpty() || mc == null || mc.getNetHandler() == null) {
            blinkBuffer.clear();
            return;
        }
        flushing = true;
        try {
            while (!blinkBuffer.isEmpty()) {
                mc.getNetHandler().addToSendQueue(blinkBuffer.pollFirst());
            }
        } finally {
            flushing = false;
        }
    }

    @EventTarget
    public void onMove(MoveEvent event) {
        EntityPlayerSP player = player();
        if (player == null || !mode.is("Edge") || player.capabilities.isFlying || player.capabilities.disableDamage
                || player.isOnLadder() || player.isInWater() || player.isInLava() || player.isRiding()) return;
        if (!player.onGround || event.y > 0 || (event.x == 0 && event.z == 0)) return;
        AxisAlignedBB box = player.getEntityBoundingBox();
        double distance = edgeDistance.getValue();
        AxisAlignedBB next = box.offset(event.x, 0, event.z);
        AxisAlignedBB leading = next.expand(Math.abs(event.x) * distance, 0, Math.abs(event.z) * distance);
        if (loaded(mc.theWorld, leading) && !hasSupport(mc.theWorld, leading, 1.0)) {
            event.x = event.z = 0;
        }
    }

    private EntityPlayerSP player() {
        return mc == null || mc.thePlayer == null || mc.theWorld == null ? null : mc.thePlayer;
    }

    static boolean loaded(World world, AxisAlignedBB box) {
        return world.isBlockLoaded(new BlockPos(box.minX, 64, box.minZ), false)
                && world.isBlockLoaded(new BlockPos(box.minX, 64, box.maxZ), false)
                && world.isBlockLoaded(new BlockPos(box.maxX, 64, box.minZ), false)
                && world.isBlockLoaded(new BlockPos(box.maxX, 64, box.maxZ), false);
    }

    static boolean hasSupport(World world, AxisAlignedBB box, double depth) {
        double minY = Math.max(0.0, box.minY - depth);
        if (minY >= box.minY) return false;
        AxisAlignedBB probe = new AxisAlignedBB(box.minX, minY, box.minZ, box.maxX, box.minY, box.maxZ);
        return !world.func_147461_a(probe).isEmpty();
    }
}
