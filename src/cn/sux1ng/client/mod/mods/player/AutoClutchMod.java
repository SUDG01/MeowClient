package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.Block;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;

/**
 * Automatic MLG Water Bucket landing rescue (with auto-pickup) and emergency edge block clutch.
 */
public final class AutoClutchMod extends Mod {
    public final NumberValue minFall = new NumberValue("MinFall", 3.5, 2.5, 10.0, 0.5);
    public final BooleanValue waterBucket = new BooleanValue("WaterBucket", true);
    public final BooleanValue autoPickup = new BooleanValue("AutoPickup", true)
            .setVisibility(() -> waterBucket.getValue());
    public final BooleanValue blockClutch = new BooleanValue("BlockClutch", true);

    private int waterSlot = -1;
    private int savedSlot = -1;
    private BlockPos placedWaterPos;
    private int pickupCountdown;
    private int actionType; // 1 = place water, 2 = pickup water, 3 = place block
    private BlockPos pendingSupport;
    private EnumFacing pendingFace;
    private int pendingSlot = -1;

    public AutoClutchMod() {
        super("AutoClutch", Category.PLAYER);
        addValues(minFall, waterBucket, autoPickup, blockClutch);
    }

    @Override
    public void disable() {
        restoreSlot();
        reset();
    }

    private void reset() {
        waterSlot = -1;
        savedSlot = -1;
        placedWaterPos = null;
        pickupCountdown = 0;
        actionType = 0;
        pendingSupport = null;
        pendingFace = null;
        pendingSlot = -1;
    }

    private void restoreSlot() {
        if (mc != null && mc.thePlayer != null && savedSlot >= 0 && savedSlot < 9) {
            mc.thePlayer.inventory.currentItem = savedSlot;
        }
        savedSlot = -1;
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMotion(MotionEvent event) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) return;
        EntityPlayerSP player = mc.thePlayer;

        if (event.type == MotionEvent.Type.POST) {
            executePending(player);
            return;
        }

        actionType = 0;
        pendingSupport = null;
        pendingFace = null;
        pendingSlot = -1;

        if (!MovementSupport.active(mc) || player.capabilities.isFlying) return;

        // 1. Auto-pickup water bucket shortly after safe landing
        if (placedWaterPos != null && autoPickup.getValue()) {
            if (pickupCountdown > 0) {
                pickupCountdown--;
                event.pitch = 89.0F;
                return;
            }
            int emptyBucket = findItemSlot(player, Items.bucket);
            if (emptyBucket >= 0 && player.getDistanceSq(placedWaterPos) <= 16.0) {
                event.pitch = 89.0F;
                actionType = 2;
                pendingSlot = emptyBucket;
                pendingSupport = placedWaterPos.down();
                pendingFace = EnumFacing.UP;
            } else {
                placedWaterPos = null;
                restoreSlot();
            }
            return;
        }

        if (player.onGround || player.isInWater() || player.isInLava() || player.motionY >= -0.05) {
            if (savedSlot >= 0) restoreSlot();
            return;
        }

        // 2. MLG Water Bucket check when falling close to ground
        if (waterBucket.getValue() && player.fallDistance >= minFall.getValue().floatValue()) {
            int bucketSlot = findItemSlot(player, Items.water_bucket);
            if (bucketSlot >= 0) {
                BlockPos ground = findGroundBelow(player, 4);
                if (ground != null && (player.posY - (ground.getY() + 1.0)) <= 3.6) {
                    if (savedSlot < 0) savedSlot = player.inventory.currentItem;
                    waterSlot = bucketSlot;
                    event.pitch = 89.0F;
                    actionType = 1;
                    pendingSlot = bucketSlot;
                    pendingSupport = ground;
                    pendingFace = EnumFacing.UP;
                    return;
                }
            }
        }

        // 3. Emergency Block Clutch when falling past a side wall over open drop
        if (blockClutch.getValue() && player.fallDistance >= Math.max(2.0f, minFall.getValue().floatValue() - 1.0f)) {
            int blkSlot = findBridgeBlockSlot(player);
            if (blkSlot >= 0) {
                BlockPos feetUnder = new BlockPos(player.posX, Math.floor(player.posY) - 1.0, player.posZ);
                if (mc.theWorld.isAirBlock(feetUnder)) {
                    for (EnumFacing face : new EnumFacing[]{EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST}) {
                        BlockPos support = feetUnder.offset(face.getOpposite());
                        Block b = mc.theWorld.getBlockState(support).getBlock();
                        if (InventoryActions.isBridgeSupport(b) && !b.isReplaceable(mc.theWorld, support)) {
                            Vec3 hit = new Vec3(support.getX() + 0.5 + face.getFrontOffsetX() * 0.5,
                                    support.getY() + 0.5,
                                    support.getZ() + 0.5 + face.getFrontOffsetZ() * 0.5);
                            double dx = hit.xCoord - player.posX;
                            double dy = hit.yCoord - (player.posY + player.getEyeHeight());
                            double dz = hit.zCoord - player.posZ;
                            event.yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                            event.pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
                            actionType = 3;
                            pendingSlot = blkSlot;
                            pendingSupport = support;
                            pendingFace = face;
                            return;
                        }
                    }
                }
            }
        }
    }

    private void executePending(EntityPlayerSP player) {
        if (actionType == 0 || pendingSlot < 0 || pendingSlot >= 9 || pendingSupport == null || pendingFace == null) return;
        int prev = player.inventory.currentItem;
        player.inventory.currentItem = pendingSlot;
        ItemStack stack = player.inventory.mainInventory[pendingSlot];
        try {
            if (stack == null) return;
            Vec3 hitVec = new Vec3(
                    pendingSupport.getX() + 0.5 + pendingFace.getFrontOffsetX() * 0.5,
                    pendingSupport.getY() + 0.5 + pendingFace.getFrontOffsetY() * 0.5,
                    pendingSupport.getZ() + 0.5 + pendingFace.getFrontOffsetZ() * 0.5);
            if (actionType == 1) {
                if (mc.playerController.onPlayerRightClick(player, mc.theWorld, stack, pendingSupport, pendingFace, hitVec)
                        || mc.playerController.sendUseItem(player, mc.theWorld, stack)) {
                    placedWaterPos = pendingSupport.up();
                    pickupCountdown = 3;
                }
            } else if (actionType == 2) {
                mc.playerController.sendUseItem(player, mc.theWorld, stack);
                placedWaterPos = null;
                restoreSlot();
            } else if (actionType == 3) {
                if (mc.playerController.onPlayerRightClick(player, mc.theWorld, stack, pendingSupport, pendingFace, hitVec)) {
                    player.swingItem();
                }
                player.inventory.currentItem = prev;
            }
        } finally {
            actionType = 0;
            pendingSupport = null;
            pendingFace = null;
            pendingSlot = -1;
        }
    }

    private BlockPos findGroundBelow(EntityPlayerSP player, int maxDepth) {
        int bx = (int) Math.floor(player.posX);
        int by = (int) Math.floor(player.posY);
        int bz = (int) Math.floor(player.posZ);
        for (int dy = 1; dy <= maxDepth; dy++) {
            BlockPos pos = new BlockPos(bx, by - dy, bz);
            if (!mc.theWorld.isAirBlock(pos) && mc.theWorld.getBlockState(pos).getBlock().getMaterial().isSolid()) {
                return pos;
            }
        }
        return null;
    }

    private static int findItemSlot(EntityPlayerSP player, net.minecraft.item.Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.inventory.mainInventory[i];
            if (st != null && st.getItem() == item) return i;
        }
        return -1;
    }

    private static int findBridgeBlockSlot(EntityPlayerSP player) {
        for (int i = 0; i < 9; i++) {
            if (InventoryActions.isBridgeBlock(player.inventory.mainInventory[i])) return i;
        }
        return -1;
    }
}
