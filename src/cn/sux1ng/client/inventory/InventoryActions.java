package cn.sux1ng.client.inventory;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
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
import net.minecraft.nbt.NBTTagCompound;

import java.lang.ref.WeakReference;
import java.util.concurrent.ThreadLocalRandom;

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
        if (inventoryOnly || mc.currentScreen != null || !mc.inGameHasFocus
                || mc.gameSettings.keyBindAttack.isKeyDown() || mc.gameSettings.keyBindUseItem.isKeyDown()) {
            return false;
        }
        // Pause background (no-GUI) inventory sorting/cleaning while actively fighting or bridging
        ModManager mgr = MeowClient.modManager;
        if (mgr != null) {
            KillAuraMod aura = mgr.getByClass(KillAuraMod.class);
            if (aura != null && aura.isEnable() && aura.getTarget() != null) return false;
            ScaffoldMod scaffold = mgr.getByClass(ScaffoldMod.class);
            if (scaffold != null && scaffold.isEnable() && scaffold.isActivelyPlacing()) return false;
        }
        return true;
    }

    /** Share the inventory action rate limit across modules with light natural jitter. */
    public static boolean begin(EntityPlayerSP player, long delayMs) {
        long now = System.nanoTime();
        if (lastPlayer.get() == player && (player.ticksExisted == lastTick || now - nextActionAt < 0)) return false;
        lastPlayer = new WeakReference<>(player);
        lastTick = player.ticksExisted;
        long jitter = delayMs >= 40 ? ThreadLocalRandom.current().nextLong(-delayMs / 10, delayMs / 10 + 1) : 0L;
        nextActionAt = now + Math.max(0L, delayMs + jitter) * 1_000_000L;
        return true;
    }

    /**
     * Returns true for custom/plugin items (custom name, lore, or non-vanilla NBT tags),
     * while allowing ordinary vanilla enchantments, RepairCost, Unbreakable, HideFlags,
     * and dyed leather armor colors to participate in inventory sorting and cleanup.
     */
    public static boolean hasProtectedPluginData(ItemStack stack) {
        if (stack == null) return false;
        if (stack.hasDisplayName()) return true;
        if (!stack.hasTagCompound()) return false;
        NBTTagCompound tag = stack.getTagCompound();
        for (String key : tag.getKeySet()) {
            if ("ench".equals(key) || "RepairCost".equals(key) || "Unbreakable".equals(key) || "HideFlags".equals(key)) {
                continue;
            }
            if ("display".equals(key)) {
                NBTTagCompound display = tag.getCompoundTag("display");
                if (display.hasKey("Name") || display.hasKey("Lore")) return true;
                continue;
            }
            return true;
        }
        return false;
    }

    public static boolean isBridgeBlock(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0 || !(stack.getItem() instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        return isBridgeSupport(block) && !(block instanceof BlockFalling)
                && block != Blocks.slime_block && block != Blocks.cactus
                && block != Blocks.ice && block != Blocks.packed_ice
                && block != Blocks.monster_egg && block != Blocks.web;
    }

    public static boolean isBridgeSupport(Block block) {
        return (block.isFullCube() || block instanceof BlockGlass || block instanceof BlockStainedGlass)
                && block.getMaterial().isSolid() && !block.hasTileEntity()
                && block != Blocks.crafting_table && block != Blocks.tnt && block != Blocks.dragon_egg
                && block != Blocks.redstone_ore && block != Blocks.lit_redstone_ore;
    }
}
