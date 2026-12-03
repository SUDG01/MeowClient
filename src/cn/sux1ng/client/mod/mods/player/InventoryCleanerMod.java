package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.Block;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemRecord;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;

import java.util.Arrays;

import static cn.sux1ng.client.inventory.InventoryActions.ARMOR_START;
import static cn.sux1ng.client.inventory.InventoryActions.HOTBAR_START;
import static cn.sux1ng.client.inventory.InventoryActions.STORAGE_END;
import static cn.sux1ng.client.inventory.InventoryActions.STORAGE_START;

public final class InventoryCleanerMod extends Mod {
    private static final int ARMOR_TYPES = 4;
    private static final int EQUIPMENT_TYPES = 11;

    private final ModeValue mode = new ModeValue("Mode", "JunkOnly", new String[]{"JunkOnly", "Duplicates", "Thorough"});
    private final NumberValue delay = new NumberValue("InventoryDelay", 250, 50, 1000, 25);

    public InventoryCleanerMod() {
        super("InventoryCleaner", Category.PLAYER);
        addValues(mode, delay);
        tagBy(mode);
    }

    @Override
    public void update() {
        if (!InventoryActions.canManage(mc, true)) return;
        EntityPlayerSP player = mc.thePlayer;
        Container inventory = player.inventoryContainer;
        boolean thorough = mode.is("Thorough");
        int heldSlot = HOTBAR_START + player.inventory.currentItem;
        int[] best = mode.is("JunkOnly") ? null : bestSlots(inventory, heldSlot);
        for (int slot = STORAGE_START; slot < STORAGE_END; slot++) {
            ItemStack stack = inventory.getSlot(slot).getStack();
            if (stack == null || stack.stackSize <= 0 || slot == heldSlot || stack.hasDisplayName()
                    || protectedTags(stack, thorough)) continue;
            boolean discard = EquipmentScoring.isJunk(stack) || thorough && isSkyWarsJunk(stack);
            if (!discard && best != null) {
                int type = equipmentType(stack);
                if (type >= 0 && best[type] >= 0 && best[type] != slot) {
                    ItemStack kept = inventory.getSlot(best[type]).getStack();
                    discard = thorough || score(kept, type) > score(stack, type);
                }
            }
            if (!discard) continue;
            if (InventoryActions.begin(player, delay.getValue().longValue())) {
                mc.playerController.windowClick(inventory.windowId, slot, 1, 4, player);
            }
            return;
        }
    }

    private static int[] bestSlots(Container inventory, int heldSlot) {
        int[] best = new int[EQUIPMENT_TYPES];
        double[] scores = new double[EQUIPMENT_TYPES];
        Arrays.fill(best, -1);
        for (int slot = ARMOR_START; slot < STORAGE_END; slot++) {
            ItemStack stack = inventory.getSlot(slot).getStack();
            int type = equipmentType(stack);
            if (type < 0) continue;
            double score = score(stack, type);
            if (!Double.isFinite(score)) continue;
            // Prefer equipped or held gear on ties, then the earlier slot.
            if (best[type] < 0 || score > scores[type]
                    || score == scores[type] && slot == heldSlot && best[type] >= STORAGE_START) {
                best[type] = slot;
                scores[type] = score;
            }
        }
        return best;
    }

    private static int equipmentType(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return -1;
        Item item = stack.getItem();
        if (item instanceof ItemArmor) return ((ItemArmor) item).armorType;
        if (item instanceof ItemSword) return ARMOR_TYPES;
        if (item instanceof ItemBow) return ARMOR_TYPES + 1;
        if (item instanceof ItemPickaxe) return ARMOR_TYPES + 2;
        if (item instanceof ItemAxe) return ARMOR_TYPES + 3;
        if (item instanceof ItemSpade) return ARMOR_TYPES + 4;
        if (item == Items.fishing_rod) return ARMOR_TYPES + 5;
        if (item == Items.shears) return ARMOR_TYPES + 6;
        return -1;
    }

    private static double score(ItemStack stack, int type) {
        switch (type - ARMOR_TYPES) {
            case 0: return EquipmentScoring.sword(stack);
            case 1: return EquipmentScoring.bow(stack);
            case 2:
                double harvestTier = stack.canHarvestBlock(Blocks.obsidian) ? 300 : stack.canHarvestBlock(Blocks.diamond_ore)
                        ? 200 : stack.canHarvestBlock(Blocks.iron_ore) ? 100 : 0;
                return harvestTier + EquipmentScoring.pickaxe(stack);
            case 3: return EquipmentScoring.axe(stack);
            case 4: return EquipmentScoring.shovel(stack);
            case 5: return EquipmentScoring.fishingRod(stack);
            case 6: return EquipmentScoring.shears(stack);
            default: return EquipmentScoring.armor(stack, type, false);
        }
    }

    private static boolean protectedTags(ItemStack stack, boolean thorough) {
        if (!stack.hasTagCompound()) return false;
        if (!thorough) return true;
        // Preserve plugin/custom data and cosmetic metadata, but let ordinary vanilla enchantments
        // and repair cost participate in equipment ranking and duplicate cleanup.
        for (String key : stack.getTagCompound().getKeySet()) {
            if (!"ench".equals(key) && !"RepairCost".equals(key) && !"Unbreakable".equals(key)) return true;
        }
        return false;
    }

    private static boolean isSkyWarsJunk(ItemStack stack) {
        Item item = stack.getItem();
        if (stack.hasDisplayName() || stack.isItemEnchanted() || item instanceof ItemArmor || item instanceof ItemSword
                || item instanceof ItemBow || item instanceof ItemPickaxe || item instanceof ItemAxe || item instanceof ItemSpade) return false;
        if (item == Items.feather || item == Items.bone || item == Items.rabbit_hide
                || item == Items.clay_ball || item == Items.bowl || item == Items.glass_bottle
                || item == Items.pumpkin_seeds || item == Items.melon_seeds || item == Items.painting
                || item == Items.flower_pot || item instanceof ItemRecord
                || item == Items.fish && stack.getMetadata() == 3) return true;
        if (!(item instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) item).getBlock();
        return block == Blocks.sapling || block == Blocks.tallgrass || block == Blocks.deadbush
                || block == Blocks.yellow_flower || block == Blocks.red_flower || block == Blocks.double_plant
                || block == Blocks.brown_mushroom || block == Blocks.red_mushroom;
    }
}
