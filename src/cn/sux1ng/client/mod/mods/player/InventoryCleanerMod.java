package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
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

/**
 * Smart inventory cleaner synchronized with AutoArmor scoring, handling enchanted duplicates,
 * protecting custom plugin items & utility enchants (KB/SilkTouch/Fortune), and dropping PvP junk.
 */
public final class InventoryCleanerMod extends Mod {
    private static final int ARMOR_TYPES = 4;
    private static final int EQUIPMENT_TYPES = 11;

    public final ModeValue mode = new ModeValue("Mode", "Duplicates", new String[]{"JunkOnly", "Duplicates", "Thorough"});
    public final BooleanValue inventoryOnly = new BooleanValue("InventoryOnly", false);
    public final NumberValue delay = new NumberValue("InventoryDelay", 100, 0, 1000, 20);

    public InventoryCleanerMod() {
        super("InventoryCleaner", Category.PLAYER);
        addValues(mode, inventoryOnly, delay);
        tagBy(mode);
    }

    @Override
    public void update() {
        if (!InventoryActions.canManage(mc, inventoryOnly.getValue())) return;
        EntityPlayerSP player = mc.thePlayer;
        Container inventory = player.inventoryContainer;
        boolean thorough = mode.is("Thorough");
        boolean projectileArmor = isProjectileArmorPreferred();
        int heldSlot = HOTBAR_START + player.inventory.currentItem;
        int[] best = mode.is("JunkOnly") ? null : bestSlots(inventory, heldSlot, projectileArmor);

        for (int slot = STORAGE_START; slot < STORAGE_END; slot++) {
            ItemStack stack = inventory.getSlot(slot).getStack();
            if (stack == null || stack.stackSize <= 0 || slot == heldSlot
                    || InventoryActions.hasProtectedPluginData(stack)) continue;
            boolean discard = EquipmentScoring.isJunk(stack) || (thorough && isSkyWarsJunk(stack));
            if (!discard && best != null && !EquipmentScoring.hasKeepUtilityEnchant(stack)) {
                int type = equipmentType(stack);
                if (type >= 0 && best[type] >= 0 && best[type] != slot) {
                    ItemStack kept = inventory.getSlot(best[type]).getStack();
                    // Drop strictly weaker AND equal-score duplicate pieces (kept already prefers equipped/held/earlier slot).
                    discard = thorough || score(kept, type, projectileArmor) >= score(stack, type, projectileArmor);
                }
            }
            if (!discard) continue;
            if (InventoryActions.begin(player, delay.getValue().longValue())) {
                mc.playerController.windowClick(inventory.windowId, slot, 1, 4, player);
            }
            return;
        }
    }

    private static boolean isProjectileArmorPreferred() {
        if (MeowClient.modManager == null) return false;
        AutoArmorMod autoArmor = MeowClient.modManager.getByClass(AutoArmorMod.class);
        return autoArmor != null && autoArmor.isEnable() && autoArmor.isProjectileMode();
    }

    private static int[] bestSlots(Container inventory, int heldSlot, boolean projectileArmor) {
        int[] best = new int[EQUIPMENT_TYPES];
        double[] scores = new double[EQUIPMENT_TYPES];
        Arrays.fill(best, -1);
        for (int slot = ARMOR_START; slot < STORAGE_END; slot++) {
            ItemStack stack = inventory.getSlot(slot).getStack();
            if (stack == null || stack.stackSize <= 0 || InventoryActions.hasProtectedPluginData(stack)) continue;
            int type = equipmentType(stack);
            if (type < 0) continue;
            double score = score(stack, type, projectileArmor);
            if (!Double.isFinite(score) || score <= 0) continue;
            // Prefer equipped or held gear on ties, then the earlier slot.
            if (best[type] < 0 || score > scores[type]
                    || (score == scores[type] && slot == heldSlot && best[type] >= STORAGE_START)) {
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

    private static double score(ItemStack stack, int type, boolean projectileArmor) {
        switch (type - ARMOR_TYPES) {
            case 0: return EquipmentScoring.sword(stack);
            case 1: return EquipmentScoring.bow(stack);
            case 2: return EquipmentScoring.pickaxe(stack);
            case 3: return EquipmentScoring.axe(stack);
            case 4: return EquipmentScoring.shovel(stack);
            case 5: return EquipmentScoring.fishingRod(stack);
            case 6: return EquipmentScoring.shears(stack);
            default: return EquipmentScoring.armor(stack, type, projectileArmor);
        }
    }

    private static boolean isSkyWarsJunk(ItemStack stack) {
        Item item = stack.getItem();
        if (InventoryActions.hasProtectedPluginData(stack) || stack.isItemEnchanted()
                || item instanceof ItemArmor || item instanceof ItemSword
                || item instanceof ItemBow || item instanceof ItemPickaxe
                || item instanceof ItemAxe || item instanceof ItemSpade) return false;
        if (item == Items.feather || item == Items.bone || item == Items.rabbit_hide
                || item == Items.clay_ball || item == Items.bowl || item == Items.glass_bottle
                || item == Items.pumpkin_seeds || item == Items.melon_seeds || item == Items.painting
                || item == Items.flower_pot || item instanceof ItemRecord
                || item == Items.string || item == Items.leather || item == Items.paper
                || item == Items.gunpowder || item == Items.stick || item == Items.flint
                || item == Items.saddle || item == Items.boat || item == Items.sign
                || (item == Items.fish && stack.getMetadata() == 3)) return true;
        if (!(item instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) item).getBlock();
        return block == Blocks.sapling || block == Blocks.tallgrass || block == Blocks.deadbush
                || block == Blocks.yellow_flower || block == Blocks.red_flower || block == Blocks.double_plant
                || block == Blocks.brown_mushroom || block == Blocks.red_mushroom
                || block == Blocks.torch || block == Blocks.chest || block == Blocks.furnace;
    }
}
