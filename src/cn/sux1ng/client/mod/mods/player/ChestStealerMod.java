package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.init.Items;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class ChestStealerMod extends Mod {
    private static final Set<String> CHEST_KEYS = new HashSet<>(Arrays.asList(
            "container.chest", "container.chestDouble", "container.chestTrap", "container.minecart"));
    private static final Set<String> CHEST_TITLES = new HashSet<>(Arrays.asList(
            "Chest", "Large Chest", "Trapped Chest", "Large Trapped Chest", "Minecart with Chest",
            "箱子", "大型箱子", "陷阱箱", "大型陷阱箱", "儲物箱", "大型儲物箱"));

    private final ModeValue filter = new ModeValue("Filter", "All", new String[]{"All", "SkyWars"});
    private final BooleanValue includeNamed = new BooleanValue("IncludeNamedChests", false);
    private final BooleanValue autoClose = new BooleanValue("AutoClose", true);
    private final NumberValue delay = new NumberValue("StealDelay", 150, 50, 1000, 25);
    private ContainerChest activeChest;
    private int nextSlot;
    private long nextActionAt;
    private boolean tookItems;

    public ChestStealerMod() {
        super("ChestStealer", Category.PLAYER);
        addValues(filter, includeNamed, autoClose, delay);
        tagBy(filter);
    }

    @Override
    public void disable() {
        activeChest = null;
    }

    @Override
    public void update() {
        EntityPlayerSP player = mc.thePlayer;
        if (!(mc.currentScreen instanceof GuiChest) || player == null || mc.theWorld == null
                || player.worldObj != mc.theWorld || mc.playerController == null || mc.isGamePaused()
                || !player.isEntityAlive() || player.isSpectator() || player.capabilities.isCreativeMode
                || !(player.openContainer instanceof ContainerChest)) {
            activeChest = null;
            return;
        }
        ContainerChest chest = (ContainerChest) player.openContainer;
        IInventory source = chest.getLowerChestInventory();
        int size = source.getSizeInventory();
        if (((GuiChest) mc.currentScreen).inventorySlots != chest
                || size <= 0 || size > 54 || size % 9 != 0 || !chest.canInteractWith(player) || !isAllowedTitle(source)) {
            activeChest = null;
            return;
        }
        if (player.isUsingItem() || player.inventory.getItemStack() != null) return;

        long now = System.nanoTime();
        if (activeChest != chest) {
            activeChest = chest;
            nextSlot = 0;
            tookItems = false;
            nextActionAt = now + delay.getValue().longValue() * 1_000_000L;
        }
        if (now - nextActionAt < 0) return;
        for (int offset = 0; offset < size; offset++) {
            int slot = (nextSlot + offset) % size;
            ItemStack stack = chest.getSlot(slot).getStack();
            if (stack == null || !accept(stack) || !canFit(chest, size, stack)) continue;
            if (!InventoryActions.begin(player, delay.getValue().longValue())) return;
            int oldCount = stack.stackSize;
            mc.playerController.windowClick(chest.windowId, slot, 0, 1, player);
            ItemStack remaining = chest.getSlot(slot).getStack();
            tookItems |= remaining == null || remaining.stackSize < oldCount;
            nextSlot = (slot + 1) % size;
            nextActionAt = now + delay.getValue().longValue() * 1_000_000L;
            return;
        }
        if (autoClose.getValue() && tookItems) {
            player.closeScreen();
            activeChest = null;
        }
    }

    private boolean accept(ItemStack stack) {
        if (!filter.is("SkyWars")) return true;
        Item item = stack.getItem();
        return item instanceof ItemArmor || item instanceof ItemPotion || InventoryActions.isBridgeBlock(stack)
                || EquipmentScoring.sword(stack) > 0 || EquipmentScoring.bow(stack) > 0
                || EquipmentScoring.pickaxe(stack) > 0 || EquipmentScoring.axe(stack) > 0
                || EquipmentScoring.food(stack) > 0 || EquipmentScoring.throwable(stack) > 0
                || item == Items.ender_pearl || item == Items.golden_apple || item == Items.arrow
                || item == Items.water_bucket || item == Items.lava_bucket || item == Items.flint_and_steel;
    }

    private static boolean canFit(ContainerChest chest, int chestSize, ItemStack incoming) {
        for (int i = chestSize; i < chest.inventorySlots.size(); i++) {
            ItemStack existing = chest.getSlot(i).getStack();
            if (existing == null) return true;
            if (incoming.isStackable() && existing.getItem() == incoming.getItem()
                    && (!incoming.getHasSubtypes() || existing.getMetadata() == incoming.getMetadata())
                    && ItemStack.areItemStackTagsEqual(existing, incoming)
                    && existing.stackSize < existing.getMaxStackSize()) return true;
        }
        return false;
    }

    private boolean isAllowedTitle(IInventory inventory) {
        if (includeNamed.getValue()) return true;
        IChatComponent name = inventory.getDisplayName();
        if (name instanceof ChatComponentTranslation && CHEST_KEYS.contains(((ChatComponentTranslation) name).getKey())) return true;
        return CHEST_TITLES.contains(name.getUnformattedText());
    }
}
