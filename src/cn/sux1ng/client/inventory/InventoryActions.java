package cn.sux1ng.client.inventory;

import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockGlass;
import net.minecraft.block.BlockStainedGlass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

import java.lang.ref.WeakReference;

public final class InventoryActions {
    public static final int ARMOR_START = 5;
    public static final int STORAGE_START = 9;
    public static final int HOTBAR_START = 36;
    public static final int STORAGE_END = 45;

    private static WeakReference<EntityPlayerSP> lastPlayer = new WeakReference<>(null);
    private static int lastTick;
    private static long nextActionAt;

    private InventoryActions() {}

    public static boolean canManage(Minecraft mc, boolean inventoryOnly) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || player.worldObj != mc.theWorld || mc.playerController == null
                || mc.isGamePaused() || !player.isEntityAlive() || player.isSpectator() || player.capabilities.isCreativeMode
                || player.openContainer != player.inventoryContainer || player.inventory.getItemStack() != null
                || player.isUsingItem()) return false;
        if (mc.currentScreen instanceof GuiInventory) return true;
        return !inventoryOnly && mc.currentScreen == null && mc.inGameHasFocus
                && !mc.gameSettings.keyBindAttack.isKeyDown() && !mc.gameSettings.keyBindUseItem.isKeyDown();
    }

    /** Share the inventory action rate limit across modules. */
    public static boolean begin(EntityPlayerSP player, long delayMs) {
        long now = System.nanoTime();
        if (lastPlayer.get() == player && (player.ticksExisted == lastTick || now - nextActionAt < 0)) return false;
        lastPlayer = new WeakReference<>(player);
        lastTick = player.ticksExisted;
        nextActionAt = now + delayMs * 1_000_000L;
        return true;
    }

    public static boolean isBridgeBlock(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0 || !(stack.getItem() instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        return isBridgeSupport(block) && !(block instanceof BlockFalling)
                && block != Blocks.slime_block && block != Blocks.cactus;
    }

    public static boolean isBridgeSupport(Block block) {
        return (block.isFullCube() || block instanceof BlockGlass || block instanceof BlockStainedGlass)
                && block.getMaterial().isSolid() && !block.hasTileEntity()
                && block != Blocks.crafting_table && block != Blocks.tnt && block != Blocks.dragon_egg
                && block != Blocks.redstone_ore && block != Blocks.lit_redstone_ore;
    }
}
