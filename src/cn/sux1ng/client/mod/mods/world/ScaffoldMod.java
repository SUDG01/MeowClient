package cn.sux1ng.client.mod.mods.world;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.Block;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.LinkedHashSet;
import java.util.Set;

public final class ScaffoldMod extends Mod {
    private static final EnumFacing[] SUPPORT_DIRECTIONS = {
            EnumFacing.DOWN, EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST
    };
    private static final double FACE_INSET = 0.001;
    private static final double FOOT_INSET = 0.02;
    private static final double[] FACE_SAMPLES = {0.5, 0.15, 0.85, 0.03, 0.97};

    private final ModeValue mode = new ModeValue("Mode", "Bridge", new String[]{"Bridge", "Expand", "Tower"});
    private final NumberValue delay = new NumberValue("Delay", 100, 50, 500, 25);
    private final NumberValue distance = new NumberValue("ExpandDistance", 0.65, 0.25, 1.0, 0.05)
            .setVisibility(() -> mode.is("Expand"));
    private final BooleanValue autoSelect = new BooleanValue("AutoSelectBlocks", true);
    private final BooleanValue onlyMoving = new BooleanValue("OnlyMoving", true);
    private EntityPlayerSP activePlayer;
    private long nextPlacementAt;
    private Placement pending;

    public ScaffoldMod() {
        super("Scaffold", Category.WORLD);
        onlyMoving.setVisibility(() -> !mode.is("Tower"));
        addValues(mode, delay, distance, autoSelect, onlyMoving);
        tagBy(mode);
    }

    @Override
    public void disable() {
        activePlayer = null;
        pending = null;
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (event.type == MotionEvent.Type.POST) {
            finishPlacement(event);
            return;
        }
        pending = null;
        if (!MovementSupport.active(mc) || mc.playerController == null || mc.getRenderViewEntity() != mc.thePlayer) {
            activePlayer = null;
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        KillAuraMod aura = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(KillAuraMod.class);
        if (aura != null && aura.isEnable() && aura.getTarget() != null) return;
        long now = System.nanoTime();
        if (activePlayer != player) {
            activePlayer = player;
            nextPlacementAt = now;
        }
        if (now - nextPlacementAt < 0 || player.movementInput == null || player.capabilities.isFlying || player.isUsingItem()
                || player.isInWater() || player.isInLava() || mc.gameSettings.keyBindUseItem.isKeyDown()
                || mc.gameSettings.keyBindAttack.isKeyDown()) return;
        float forward = player.movementInput.moveForward;
        float strafe = player.movementInput.moveStrafe;
        boolean moving = Math.abs(forward) > 0.001f || Math.abs(strafe) > 0.001f;
        if (mode.is("Tower")) {
            if (moving || !mc.gameSettings.keyBindJump.isKeyDown() || player.motionY <= 0) return;
        } else if (onlyMoving.getValue() && !moving) return;

        int slot = blockSlot(player);
        if (slot < 0) return;
        ItemStack stack = player.inventory.mainInventory[slot];
        AxisAlignedBB feet = player.getEntityBoundingBox();
        double y = feet.minY - FACE_INSET;
        Set<BlockPos> targets = new LinkedHashSet<>();
        if (mode.is("Expand") && moving) {
            double speed = distance.getValue() / Math.hypot(forward, strafe);
            double[] offset = MovementSupport.direction(forward, strafe, player.rotationYaw, speed);
            targets.add(new BlockPos(player.posX + offset[0], y, player.posZ + offset[1]));
        }
        targets.add(new BlockPos(player.posX, y, player.posZ));
        if (!mode.is("Tower")) {
            for (double x : new double[]{feet.minX + FOOT_INSET, feet.maxX - FOOT_INSET}) {
                for (double z : new double[]{feet.minZ + FOOT_INSET, feet.maxZ - FOOT_INSET}) {
                    targets.add(new BlockPos(x, y, z));
                }
            }
        }
        for (BlockPos target : targets) {
            Placement placement = findPlacement(player, slot, stack, target, event.yaw, event.pitch);
            if (placement == null) continue;
            event.yaw = placement.yaw;
            event.pitch = placement.pitch;
            pending = placement;
            return;
        }
    }

    private void finishPlacement(MotionEvent event) {
        Placement placement = pending;
        pending = null;
        if (placement == null || !MovementSupport.active(mc) || mc.playerController == null || mc.thePlayer != activePlayer
                || mc.getRenderViewEntity() != activePlayer || event.yaw != placement.yaw || event.pitch != placement.pitch
                || activePlayer.inventory.mainInventory[placement.slot] != placement.stack
                || !InventoryActions.isBridgeBlock(placement.stack)) return;
        BlockPos support = placement.hit.getBlockPos();
        EnumFacing face = placement.hit.sideHit;
        if (!canPlaceOn(activePlayer, (ItemBlock) placement.stack.getItem(), placement.stack, support, face)) return;
        Vec3 eyes = new Vec3(event.x, event.y + activePlayer.getEyeHeight(), event.z);
        MovingObjectPosition hit = traceFace(eyes, event.yaw, event.pitch, support, face);
        if (hit == null) return;
        nextPlacementAt = System.nanoTime() + delay.getValue().longValue() * 1_000_000L;
        place(activePlayer, placement.slot, placement.stack, hit);
    }

    private int blockSlot(EntityPlayerSP player) {
        int current = player.inventory.currentItem;
        if (InventoryActions.isBridgeBlock(player.getHeldItem())) return current;
        if (!autoSelect.getValue()) return -1;
        int best = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.inventory.mainInventory[slot];
            if (InventoryActions.isBridgeBlock(stack)
                    && (best < 0 || stack.stackSize > player.inventory.mainInventory[best].stackSize)) best = slot;
        }
        return best;
    }

    private Placement findPlacement(EntityPlayerSP player, int slot, ItemStack stack, BlockPos target,
                                    float currentYaw, float currentPitch) {
        if (!isReplaceable(target)) return null;
        Vec3 eyes = player.getPositionEyes(1);
        ItemBlock item = (ItemBlock) stack.getItem();
        Placement best = null;
        double bestTurn = Double.POSITIVE_INFINITY;
        for (EnumFacing direction : SUPPORT_DIRECTIONS) {
            if (mode.is("Tower") && direction != EnumFacing.DOWN) break;
            BlockPos support = target.offset(direction);
            EnumFacing face = direction.getOpposite();
            if (!canPlaceOn(player, item, stack, support, face)) continue;
            MovingObjectPosition currentHit = traceFace(eyes, currentYaw, currentPitch, support, face);
            if (currentHit != null) return new Placement(slot, stack, currentHit, currentYaw, currentPitch);
            for (double u : FACE_SAMPLES) {
                for (double v : FACE_SAMPLES) {
                    Vec3 point = facePoint(support, face, u, v);
                    double dx = point.xCoord - eyes.xCoord;
                    double dy = point.yCoord - eyes.yCoord;
                    double dz = point.zCoord - eyes.zCoord;
                    double horizontal = Math.hypot(dx, dz);
                    float yawDelta = horizontal < 1.0E-6 ? 0 : MathHelper.wrapAngleTo180_float(
                            (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F - currentYaw);
                    float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
                    double turn = Math.hypot(yawDelta, pitch - currentPitch);
                    if (turn >= bestTurn) continue;
                    float yaw = currentYaw + yawDelta;
                    MovingObjectPosition hit = traceFace(eyes, yaw, pitch, support, face);
                    if (hit == null) continue;
                    best = new Placement(slot, stack, hit, yaw, pitch);
                    bestTurn = turn;
                }
            }
        }
        return best;
    }

    private boolean isReplaceable(BlockPos target) {
        return mc.theWorld.isBlockLoaded(target) && mc.theWorld.getWorldBorder().contains(target)
                && mc.theWorld.getBlockState(target).getBlock().isReplaceable(mc.theWorld, target);
    }

    private boolean canPlaceOn(EntityPlayerSP player, ItemBlock item, ItemStack stack, BlockPos support, EnumFacing face) {
        BlockPos target = support.offset(face);
        if (!isReplaceable(target) || !mc.theWorld.isBlockLoaded(support)
                || !mc.theWorld.getWorldBorder().contains(support)) return false;
        Block block = mc.theWorld.getBlockState(support).getBlock();
        return InventoryActions.isBridgeSupport(block) && !block.isReplaceable(mc.theWorld, support)
                && player.canPlayerEdit(target, face, stack)
                && item.canPlaceBlockOnSide(mc.theWorld, support, face, player, stack);
    }

    private static Vec3 facePoint(BlockPos support, EnumFacing face, double u, double v) {
        switch (face.getAxis()) {
            case X: return new Vec3(support.getX() + (face == EnumFacing.EAST ? 1 : 0), support.getY() + v, support.getZ() + u);
            case Z: return new Vec3(support.getX() + u, support.getY() + v, support.getZ() + (face == EnumFacing.SOUTH ? 1 : 0));
            default: return new Vec3(support.getX() + u, support.getY() + 1, support.getZ() + v);
        }
    }

    private MovingObjectPosition traceFace(Vec3 eyes, float yaw, float pitch, BlockPos support, EnumFacing face) {
        // Match Minecraft's angle-to-vector calculation without changing the camera.
        float yawRadians = -yaw * 0.017453292F - (float) Math.PI;
        float pitchRadians = -pitch * 0.017453292F;
        double horizontal = -MathHelper.cos(pitchRadians);
        double reach = mc.playerController.getBlockReachDistance();
        Vec3 end = eyes.addVector(MathHelper.sin(yawRadians) * horizontal * reach,
                MathHelper.sin(pitchRadians) * reach, MathHelper.cos(yawRadians) * horizontal * reach);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes, end, false, false, false);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                || !support.equals(hit.getBlockPos()) || hit.sideHit != face) return null;
        return hit;
    }

    private static final class Placement {
        final int slot;
        final ItemStack stack;
        final MovingObjectPosition hit;
        final float yaw;
        final float pitch;

        Placement(int slot, ItemStack stack, MovingObjectPosition hit, float yaw, float pitch) {
            this.slot = slot;
            this.stack = stack;
            this.hit = hit;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private void place(EntityPlayerSP player, int slot, ItemStack stack, MovingObjectPosition hit) {
        int previous = player.inventory.currentItem;
        player.inventory.currentItem = slot;
        try {
            if (mc.playerController.onPlayerRightClick(player, mc.theWorld, stack,
                    hit.getBlockPos(), hit.sideHit, hit.hitVec)) {
                player.swingItem();
                if (stack.stackSize <= 0) player.inventory.mainInventory[slot] = null;
            }
        } finally {
            if (slot != previous && player.inventory.currentItem == slot) {
                player.inventory.currentItem = previous;
                mc.playerController.syncCurrentPlayItem();
            }
        }
    }
}
