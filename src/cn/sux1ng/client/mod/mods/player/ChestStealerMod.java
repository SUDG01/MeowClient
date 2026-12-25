package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.FloatingChestHud;
import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.render.FloatingChestMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Smart ChestStealer supporting Silent No-UI looting (right-click chest -> items transfer straight
 * into inventory without ever opening GuiChest) as well as traditional GUI stealing and SkyWars filtering.
 */
public final class ChestStealerMod extends Mod {
    private static final Set<String> CHEST_KEYS = new HashSet<>(Arrays.asList(
            "container.chest", "container.chestDouble", "container.chestTrap", "container.minecart"));
    private static final Set<String> CHEST_TITLES = new HashSet<>(Arrays.asList(
            "Chest", "Large Chest", "Trapped Chest", "Large Trapped Chest", "Minecart with Chest",
            "箱子", "大型箱子", "陷阱箱", "大型陷阱箱", "儲物箱", "大型儲物箱"));

    public final BooleanValue silent = new BooleanValue("Silent", true);
    public final ModeValue filter = new ModeValue("Filter", "All", new String[]{"All", "SkyWars"});
    public final BooleanValue includeNamed = new BooleanValue("IncludeNamedChests", false);
    public final BooleanValue autoClose = new BooleanValue("AutoClose", true);
    public final NumberValue delay = new NumberValue("StealDelay", 0, 0, 500, 10);

    private ContainerChest activeChest;
    private ContainerChest silentChest;
    private boolean silentItemsReady;
    private long silentOpenedAtNs;
    private double silentStartX, silentStartY, silentStartZ;
    private int nextSlot;
    private long openReadyAt;

    // Subtle toast pill feedback for silent looting
    private int toastLootedCount;
    private long toastUntilNs;
    private boolean toastActiveLooting;

    public ChestStealerMod() {
        super("ChestStealer", Category.PLAYER);
        addValues(silent, filter, includeNamed, autoClose, delay);
        tagBy(filter);
    }

    private static ChestStealerMod instance() {
        ModManager mgr = MeowClient.modManager;
        return mgr == null ? null : mgr.getByClass(ChestStealerMod.class);
    }

    /**
     * Hooked from {@code EntityPlayerSP.displayGUIChest}. When Silent mode is enabled and the container
     * is a valid chest (not a custom plugin menu), binds {@code player.openContainer} without displaying
     * {@code GuiChest}, keeping the crosshair & movement uninterrupted.
     */
    public static boolean tryInterceptSilentChest(EntityPlayerSP player, IInventory chestInventory) {
        ChestStealerMod mod = instance();
        if (mod == null || !mod.isEnable() || !mod.silent.getValue() || mod.mc == null
                || player == null || player != mod.mc.thePlayer || mod.mc.theWorld == null) {
            return false;
        }
        if (mod.mc.currentScreen != null || player.capabilities.isCreativeMode || player.isSpectator()
                || !player.isEntityAlive() || chestInventory == null) {
            return false;
        }
        int size = chestInventory.getSizeInventory();
        if (size <= 0 || size > 54 || size % 9 != 0 || !mod.isAllowedTitle(chestInventory)) {
            return false;
        }
        if (mod.silentChest != null) {
            mod.closeSilentChest(player);
        }

        ContainerChest container = new ContainerChest(player.inventory, chestInventory, player);
        player.openContainer = container;
        mod.silentChest = container;
        mod.activeChest = container;
        mod.silentItemsReady = false;
        mod.silentOpenedAtNs = System.nanoTime();
        mod.openReadyAt = mod.silentOpenedAtNs + mod.delay.getValue().longValue() * 1_000_000L;
        mod.silentStartX = player.posX;
        mod.silentStartY = player.posY;
        mod.silentStartZ = player.posZ;
        mod.nextSlot = 0;
        mod.toastLootedCount = 0;
        mod.toastActiveLooting = true;
        if (FloatingChestMod.isChestFloatingActive()) {
            FloatingChestHud.beginSession(mod.mc, container);
        }
        return true;
    }

    /**
     * Hooked from {@code NetHandlerPlayClient.handleWindowItems} on the main client thread right after
     * the server finishes sending all slot stacks for the opened window.
     */
    public static void onWindowItemsLoaded(int windowId) {
        ChestStealerMod mod = instance();
        if (mod == null || !mod.isEnable() || mod.silentChest == null || mod.mc == null || mod.mc.thePlayer == null) {
            return;
        }
        if (mod.silentChest.windowId != windowId) return;
        mod.silentItemsReady = true;
        if (mod.delay.getValue().longValue() <= 0L) {
            mod.lootAllSilentImmediate(mod.mc.thePlayer, mod.silentChest);
        }
    }

    /**
     * Hooked from {@code NetHandlerPlayClient.handleCloseWindow} so server-initiated closes of our
     * silent container never call {@code displayGuiScreen(null)} and twitch the cursor.
     */
    public static boolean handleSilentServerClose(EntityPlayerSP player) {
        ChestStealerMod mod = instance();
        if (mod == null || mod.silentChest == null || player == null || mod.mc == null) return false;
        if (player.openContainer == mod.silentChest && mod.mc.currentScreen == null) {
            player.inventory.setItemStack(null);
            player.openContainer = player.inventoryContainer;
            mod.finishSilentState();
            return true;
        }
        return false;
    }

    @Override
    public void disable() {
        if (mc != null && mc.thePlayer != null && silentChest != null) {
            closeSilentChest(mc.thePlayer);
        }
        activeChest = null;
        silentChest = null;
        silentItemsReady = false;
        toastActiveLooting = false;
        FloatingChestHud.clear();
    }

    @Override
    public void update() {
        EntityPlayerSP player = mc == null ? null : mc.thePlayer;
        if (player == null || mc.theWorld == null || player.worldObj != mc.theWorld || mc.playerController == null
                || mc.isGamePaused() || !player.isEntityAlive() || player.isSpectator() || player.capabilities.isCreativeMode) {
            if (player != null && silentChest != null) {
                closeSilentChest(player);
            }
            activeChest = null;
            return;
        }

        // Path A: Active silent no-UI chest session
        if (silentChest != null) {
            updateSilentChest(player);
            return;
        }

        // Path B: Standard visible GuiChest stealing (when Silent is off or chest opened manually)
        if (!(mc.currentScreen instanceof GuiChest) || !(player.openContainer instanceof ContainerChest)) {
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
        long delayMs = delay.getValue().longValue();
        if (activeChest != chest) {
            activeChest = chest;
            nextSlot = 0;
            openReadyAt = now + delayMs * 1_000_000L;
            if (FloatingChestMod.isChestFloatingActive()) {
                FloatingChestHud.beginSession(mc, chest);
            }
        }
        if (FloatingChestMod.isChestFloatingActive()) {
            FloatingChestHud.syncSlots(chest, nextSlot, countEligible(player, chest, size));
        }
        if (delayMs > 0L && now - openReadyAt < 0) return;

        if (delayMs <= 0L) {
            // Instant sweep inside GUI too when StealDelay == 0
            for (int slot = 0; slot < size; slot++) {
                ItemStack stack = chest.getSlot(slot).getStack();
                if (stack == null || !accept(player, stack) || !canFit(chest, size, stack)) continue;
                if (FloatingChestMod.isChestFloatingActive()) FloatingChestHud.recordTransfer(slot, stack);
                mc.playerController.windowClick(chest.windowId, slot, 0, 1, player);
            }
            if (FloatingChestMod.isChestFloatingActive()) FloatingChestHud.endSession();
            if (autoClose.getValue()) {
                player.closeScreen();
                activeChest = null;
            }
            return;
        }

        for (int offset = 0; offset < size; offset++) {
            int slot = (nextSlot + offset) % size;
            ItemStack stack = chest.getSlot(slot).getStack();
            if (stack == null || !accept(player, stack) || !canFit(chest, size, stack)) continue;
            if (!InventoryActions.begin(player, delayMs)) return;
            if (FloatingChestMod.isChestFloatingActive()) FloatingChestHud.recordTransfer(slot, stack);
            mc.playerController.windowClick(chest.windowId, slot, 0, 1, player);
            nextSlot = (slot + 1) % size;
            return;
        }
        if (FloatingChestMod.isChestFloatingActive()) FloatingChestHud.endSession();
        if (autoClose.getValue()) {
            player.closeScreen();
            activeChest = null;
        }
    }

    private void updateSilentChest(EntityPlayerSP player) {
        ContainerChest chest = silentChest;
        long now = System.nanoTime();
        // Close cleanly if player switched GUI, walked away (> 6 blocks), or timed out (6 seconds)
        if (player.openContainer != chest || mc.currentScreen != null
                || player.getDistanceSq(silentStartX, silentStartY, silentStartZ) > 36.0
                || (now - silentOpenedAtNs) > 6_000_000_000L) {
            closeSilentChest(player);
            return;
        }
        // Wait for S30PacketWindowItems (or 250ms fallback if server populates via SetSlot only)
        if (!silentItemsReady && (now - silentOpenedAtNs) < 250_000_000L) {
            return;
        }
        silentItemsReady = true;

        long delayMs = delay.getValue().longValue();
        if (delayMs <= 0L) {
            lootAllSilentImmediate(player, chest);
            return;
        }
        if (now - openReadyAt < 0) return;

        int size = chest.getLowerChestInventory().getSizeInventory();
        if (FloatingChestMod.isChestFloatingActive()) {
            FloatingChestHud.syncSlots(chest, nextSlot, countEligible(player, chest, size));
        }
        for (int offset = 0; offset < size; offset++) {
            int slot = (nextSlot + offset) % size;
            ItemStack stack = chest.getSlot(slot).getStack();
            if (stack == null || !accept(player, stack) || !canFit(chest, size, stack)) continue;
            if (!InventoryActions.begin(player, delayMs)) return;
            if (FloatingChestMod.isChestFloatingActive()) FloatingChestHud.recordTransfer(slot, stack);
            mc.playerController.windowClick(chest.windowId, slot, 0, 1, player);
            toastLootedCount++;
            nextSlot = (slot + 1) % size;
            return;
        }
        // All eligible items looted (or inventory full) -> close silently!
        closeSilentChest(player);
    }

    private void lootAllSilentImmediate(EntityPlayerSP player, ContainerChest chest) {
        if (player == null || chest == null || mc == null || mc.playerController == null || player.openContainer != chest) {
            return;
        }
        int size = chest.getLowerChestInventory().getSizeInventory();
        if (FloatingChestMod.isChestFloatingActive()) {
            FloatingChestHud.syncSlots(chest, 0, countEligible(player, chest, size));
        }
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = chest.getSlot(slot).getStack();
            if (stack == null || !accept(player, stack) || !canFit(chest, size, stack)) continue;
            if (FloatingChestMod.isChestFloatingActive()) FloatingChestHud.recordTransfer(slot, stack);
            mc.playerController.windowClick(chest.windowId, slot, 0, 1, player);
            toastLootedCount++;
        }
        closeSilentChest(player);
    }

    private int countEligible(EntityPlayerSP player, ContainerChest chest, int size) {
        int count = 0;
        for (int i = 0; i < size; i++) {
            ItemStack stack = chest.getSlot(i).getStack();
            if (stack != null && accept(player, stack)) count++;
        }
        return count;
    }

    private void closeSilentChest(EntityPlayerSP player) {
        ContainerChest chest = silentChest;
        if (chest != null && player != null) {
            if (player.sendQueue != null) {
                player.sendQueue.addToSendQueue(new C0DPacketCloseWindow(chest.windowId));
            }
            if (player.openContainer == chest) {
                player.inventory.setItemStack(null);
                player.openContainer = player.inventoryContainer;
            }
        }
        finishSilentState();
    }

    private void finishSilentState() {
        silentChest = null;
        activeChest = null;
        silentItemsReady = false;
        toastActiveLooting = false;
        if (toastLootedCount > 0) {
            toastUntilNs = System.nanoTime() + 900_000_000L;
        }
        if (FloatingChestMod.isChestFloatingActive()) {
            FloatingChestHud.endSession();
        }
    }

    @Override
    public void draw() {
        if (mc == null || mc.thePlayer == null || mc.currentScreen != null) return;
        // When standalone FloatingChestMod is active, it renders the 3D-projected floating loot card instead.
        if (FloatingChestMod.isChestFloatingActive() && FloatingChestHud.isVisibleNow()) return;
        long now = System.nanoTime();
        boolean show = toastActiveLooting || (toastLootedCount > 0 && now < toastUntilNs);
        if (!show) return;

        ScaledResolution sr = new ScaledResolution(mc);
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        String label = toastActiveLooting
                ? (ClientLanguage.isChinese() ? ("静默取箱中 · " + toastLootedCount) : ("Silent Loot · " + toastLootedCount))
                : (ClientLanguage.isChinese() ? ("已取完箱子 · " + toastLootedCount + " 组") : ("Looted · " + toastLootedCount));
        int textW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, label);
        float pillW = Math.max(82f, textW + 24f);
        float pillH = 20f;
        float x = (sr.getScaledWidth() - pillW) * 0.5f;
        float y = sr.getScaledHeight() * 0.5f + 44f;

        MeowTheme.glassPanel(x, y, pillW, pillH, 9);
        DrawUtil.drawCircle(x + 9f, y + pillH * 0.5f, 2.4, toastActiveLooting ? s.warning : s.primary);
        font.drawString(FontAtlas.TextStyle.CAPTION, label, x + 16f, y + 4.5f, s.onSurface);
    }

    private boolean accept(EntityPlayerSP player, ItemStack stack) {
        if (!filter.is("SkyWars")) return true;
        Item item = stack.getItem();
        if (item instanceof ItemPotion) {
            return !EquipmentScoring.isNegativePotion(stack);
        }
        if (item instanceof ItemArmor) {
            int type = ((ItemArmor) item).armorType;
            double incoming = EquipmentScoring.armor(stack, type, false);
            ItemStack worn = player.inventory.armorInventory[3 - type];
            double currentBest = EquipmentScoring.armor(worn, type, false);
            for (ItemStack inv : player.inventory.mainInventory) {
                currentBest = Math.max(currentBest, EquipmentScoring.armor(inv, type, false));
            }
            return incoming > currentBest;
        }
        return InventoryActions.isBridgeBlock(stack)
                || EquipmentScoring.sword(stack) > 0 || EquipmentScoring.bow(stack) > 0
                || EquipmentScoring.pickaxe(stack) > 0 || EquipmentScoring.axe(stack) > 0
                || EquipmentScoring.food(stack) > 0 || EquipmentScoring.throwable(stack) > 0
                || item == Items.ender_pearl || item == Items.golden_apple || item == Items.arrow
                || item == Items.water_bucket || item == Items.lava_bucket || item == Items.flint_and_steel;
    }

    private static boolean canFit(Container chest, int chestSize, ItemStack incoming) {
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
