package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;

import java.util.function.ToDoubleFunction;

import static cn.sux1ng.client.inventory.InventoryActions.HOTBAR_START;
import static cn.sux1ng.client.inventory.InventoryActions.STORAGE_END;
import static cn.sux1ng.client.inventory.InventoryActions.STORAGE_START;

/**
 * Collision-free hotbar organizer supporting enchanted gear, custom plugin item protection,
 * and clean SortOnly / SkyWars layouts without hotbar ping-pong loops.
 */
public final class InventoryManagerMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "SkyWars", new String[]{"SortOnly", "SkyWars"});
    public final BooleanValue inventoryOnly = new BooleanValue("InventoryOnly", false);
    public final BooleanValue protectSpecialItems = new BooleanValue("ProtectSpecialItems", true);
    public final NumberValue swordSlot = new NumberValue("HotbarWeaponSlot", 1, 1, 9, 1);
    public final NumberValue bowSlot = new NumberValue("HotbarBowSlot", 2, 1, 9, 1);
    public final NumberValue blockSlot = new NumberValue("HotbarBlockSlot", 9, 1, 9, 1);
    public final NumberValue delay = new NumberValue("InventoryDelay", 100, 0, 1000, 20);

    public InventoryManagerMod() {
        super("InventoryManager", Category.PLAYER);
        swordSlot.setVisibility(() -> !mode.is("SortOnly"));
        bowSlot.setVisibility(() -> !mode.is("SortOnly"));
        blockSlot.setVisibility(() -> !mode.is("SortOnly"));
        addValues(mode, inventoryOnly, protectSpecialItems, swordSlot, bowSlot, blockSlot, delay);
        tagBy(mode);
    }

    @Override
    public void update() {
        if (!InventoryActions.canManage(mc, inventoryOnly.getValue())) return;
        EntityPlayerSP player = mc.thePlayer;
        Container inventory = player.inventoryContainer;

        boolean sortOnly = mode.is("SortOnly");
        int sword = sortOnly ? 0 : clampHotbar((int) Math.round(swordSlot.getValue()) - 1);
        int bow = sortOnly ? 1 : clampHotbar((int) Math.round(bowSlot.getValue()) - 1);
        int blocks = sortOnly ? 8 : clampHotbar((int) Math.round(blockSlot.getValue()) - 1);

        boolean[] claimed = new boolean[9];
        if (trySort(player, inventory, sword, claimed, EquipmentScoring::sword)) return;
        if (trySort(player, inventory, bow, claimed, EquipmentScoring::bow)) return;
        if (trySort(player, inventory, blocks, claimed, stack -> InventoryActions.isBridgeBlock(stack) ? stack.stackSize : 0)) return;
        if (trySort(player, inventory, 2, claimed, EquipmentScoring::pickaxe)) return;
        if (trySort(player, inventory, 3, claimed, EquipmentScoring::axe)) return;
        if (trySort(player, inventory, 7, claimed, EquipmentScoring::food)) return;
        if (sortOnly) return;

        if (trySort(player, inventory, 4, claimed, stack -> stack != null && stack.getItem() == Items.ender_pearl ? stack.stackSize : 0)) return;
        if (trySort(player, inventory, 5, claimed, EquipmentScoring::throwable)) return;
        trySort(player, inventory, 6, claimed, stack -> stack != null && stack.getItem() == Items.golden_apple
                ? 100 * stack.getMetadata() + stack.stackSize : 0);
    }

    private boolean trySort(EntityPlayerSP player, Container inventory, int hotbar,
                            boolean[] claimed, ToDoubleFunction<ItemStack> scorer) {
        if (hotbar < 0 || hotbar > 8 || claimed[hotbar]) return false;
        int destination = HOTBAR_START + hotbar;
        ItemStack destinationStack = inventory.getSlot(destination).getStack();
        if (protectSpecialItems.getValue() && InventoryActions.hasProtectedPluginData(destinationStack)) {
            claimed[hotbar] = true;
            return false;
        }
        double bestScore = score(destinationStack, scorer);
        int best = destination;
        for (int slot = STORAGE_START; slot < STORAGE_END; slot++) {
            if (slot == destination) continue;
            // Never steal from a hotbar slot already claimed by a higher-priority category.
            if (slot >= HOTBAR_START && claimed[slot - HOTBAR_START]) continue;
            ItemStack candidateStack = inventory.getSlot(slot).getStack();
            if (protectSpecialItems.getValue() && InventoryActions.hasProtectedPluginData(candidateStack)) continue;
            double candidate = score(candidateStack, scorer);
            if (candidate > bestScore) {
                best = slot;
                bestScore = candidate;
            }
        }
        if (bestScore > 0) {
            claimed[hotbar] = true;
        }
        if (best == destination) return false;
        if (InventoryActions.begin(player, delay.getValue().longValue())) {
            mc.playerController.windowClick(inventory.windowId, best, hotbar, 2, player);
        }
        return true;
    }

    private static int clampHotbar(int slot) {
        return Math.max(0, Math.min(8, slot));
    }

    private static double score(ItemStack stack, ToDoubleFunction<ItemStack> scorer) {
        return stack == null || stack.stackSize <= 0 ? 0 : scorer.applyAsDouble(stack);
    }
}
