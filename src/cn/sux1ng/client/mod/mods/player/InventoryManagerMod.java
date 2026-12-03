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

public final class InventoryManagerMod extends Mod {
    private final ModeValue mode = new ModeValue("Mode", "SkyWars", new String[]{"SortOnly", "SkyWars"});
    private final BooleanValue inventoryOnly = new BooleanValue("InventoryOnly", true);
    private final BooleanValue protectSpecialItems = new BooleanValue("ProtectSpecialItems", true);
    private final NumberValue swordSlot = new NumberValue("HotbarWeaponSlot", 1, 1, 9, 1);
    private final NumberValue bowSlot = new NumberValue("HotbarBowSlot", 2, 1, 9, 1);
    private final NumberValue blockSlot = new NumberValue("HotbarBlockSlot", 9, 1, 9, 1);
    private final NumberValue delay = new NumberValue("InventoryDelay", 250, 50, 1000, 25);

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
        int sword = (int) Math.round(swordSlot.getValue()) - 1;
        int bow = (int) Math.round(bowSlot.getValue()) - 1;
        int blocks = (int) Math.round(blockSlot.getValue()) - 1;
        if (sort(player, inventory, sword, EquipmentScoring::sword)
                || sort(player, inventory, bow, EquipmentScoring::bow)
                || sort(player, inventory, 2, EquipmentScoring::pickaxe)
                || sort(player, inventory, 3, EquipmentScoring::axe)
                || sort(player, inventory, 7, EquipmentScoring::food)
                || sort(player, inventory, blocks, stack -> InventoryActions.isBridgeBlock(stack) ? stack.stackSize : 0)) return;
        if (mode.is("SortOnly")) return;
        if (sort(player, inventory, 4, stack -> stack != null && stack.getItem() == Items.ender_pearl ? stack.stackSize : 0)) return;
        if (sort(player, inventory, 5, EquipmentScoring::throwable)) return;
        sort(player, inventory, 6, stack -> stack != null && stack.getItem() == Items.golden_apple
                ? 100 * stack.getMetadata() + stack.stackSize : 0);
    }

    private boolean sort(EntityPlayerSP player, Container inventory, int hotbar, ToDoubleFunction<ItemStack> scorer) {
        if (hotbar < 0 || hotbar > 8) return false;
        int destination = HOTBAR_START + hotbar;
        int best = destination;
        ItemStack destinationStack = inventory.getSlot(destination).getStack();
        if (protectSpecialItems.getValue() && destinationStack != null
                && (destinationStack.hasTagCompound() || destinationStack.hasDisplayName())) return false;
        double bestScore = score(destinationStack, scorer);
        for (int slot = STORAGE_START; slot < STORAGE_END; slot++) {
            ItemStack candidateStack = inventory.getSlot(slot).getStack();
            if (protectSpecialItems.getValue() && candidateStack != null
                    && (candidateStack.hasTagCompound() || candidateStack.hasDisplayName())) continue;
            double candidate = score(candidateStack, scorer);
            if (candidate > bestScore) {
                best = slot;
                bestScore = candidate;
            }
        }
        if (best == destination) return false;
        if (InventoryActions.begin(player, delay.getValue().longValue())) {
            mc.playerController.windowClick(inventory.windowId, best, hotbar, 2, player);
        }
        return true;
    }

    private static double score(ItemStack stack, ToDoubleFunction<ItemStack> scorer) {
        return stack == null || stack.stackSize <= 0 ? 0 : scorer.applyAsDouble(stack);
    }
}
