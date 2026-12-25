package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.gui.clickgui.ClickGUI;
import cn.sux1ng.client.gui.csgo.CSGOGui;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiCommandBlock;
import net.minecraft.client.gui.GuiRepair;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenBook;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Allows full movement inside inventory, container, and ClickGUI screens using real hardware
 * key polling, proper 0.3x sneak scaling, text-input guards, and seamless key-state restore on close.
 */
public final class InventoryMoveMod extends Mod {
    public final BooleanValue allowJump = new BooleanValue("Jump", true);
    public final BooleanValue allowSneak = new BooleanValue("Sneak", true);
    public final BooleanValue allowSprint = new BooleanValue("Sprint", true);
    public final BooleanValue allowClickGui = new BooleanValue("AllowClickGUI", true);

    private boolean wasDrivingGui;

    public InventoryMoveMod() {
        super("InventoryMove", Category.PLAYER);
        addValues(allowJump, allowSneak, allowSprint, allowClickGui);
    }

    @Override
    public void disable() {
        restoreKeyStatesIfNeeded();
        wasDrivingGui = false;
    }

    @Override
    public void update() {
        if (mc == null || mc.gameSettings == null) return;
        if (mc.currentScreen == null && wasDrivingGui) {
            restoreKeyStatesIfNeeded();
            wasDrivingGui = false;
        }
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMovementInput(MovementInputEvent event) {
        if (mc == null || mc.gameSettings == null || event.player == null || event.player != mc.thePlayer) return;
        GuiScreen screen = mc.currentScreen;
        if (screen == null) {
            if (wasDrivingGui) {
                restoreKeyStatesIfNeeded();
                wasDrivingGui = false;
            }
            return;
        }
        if (isTextInput(screen) || !isSafeMovementScreen(screen)) return;

        wasDrivingGui = true;
        float forward = axis(mc.gameSettings.keyBindForward, mc.gameSettings.keyBindBack);
        float strafe = axis(mc.gameSettings.keyBindLeft, mc.gameSettings.keyBindRight);
        boolean jump = allowJump.getValue() && isPhysicallyDown(mc.gameSettings.keyBindJump);
        boolean sneak = allowSneak.getValue() && isPhysicallyDown(mc.gameSettings.keyBindSneak);

        // Apply vanilla 0.3x sneak speed scaling so anticheats never flag full-speed sneaking in GUI.
        if (sneak) {
            forward *= 0.3F;
            strafe *= 0.3F;
        }

        event.input.moveForward = forward;
        event.input.moveStrafe = strafe;
        event.input.jump = jump;
        event.input.sneak = sneak;

        if (allowSprint.getValue() && forward > 0.0F && !sneak && isPhysicallyDown(mc.gameSettings.keyBindSprint)
                && !event.player.isCollidedHorizontally && !event.player.isUsingItem()
                && (event.player.getFoodStats().getFoodLevel() > 6 || event.player.capabilities.allowFlying)) {
            event.player.setSprinting(true);
        }
    }

    private void restoreKeyStatesIfNeeded() {
        if (mc == null || mc.gameSettings == null) return;
        syncBinding(mc.gameSettings.keyBindForward);
        syncBinding(mc.gameSettings.keyBindBack);
        syncBinding(mc.gameSettings.keyBindLeft);
        syncBinding(mc.gameSettings.keyBindRight);
        syncBinding(mc.gameSettings.keyBindJump);
        syncBinding(mc.gameSettings.keyBindSneak);
        syncBinding(mc.gameSettings.keyBindSprint);
    }

    private static void syncBinding(KeyBinding binding) {
        if (binding == null) return;
        int code = binding.getKeyCode();
        if (code == 0) return;
        KeyBinding.setKeyBindState(code, isPhysicallyDown(binding));
    }

    private boolean isSafeMovementScreen(GuiScreen screen) {
        if (screen instanceof GuiInventory) return true;
        if (allowClickGui.getValue() && (screen instanceof CSGOGui || screen instanceof ClickGUI)) return true;
        if (!(screen instanceof GuiContainer)) return false;
        Container container = ((GuiContainer) screen).inventorySlots;
        if (container == null || mc.thePlayer == null) return false;
        for (Object value : container.inventorySlots) {
            if (value instanceof Slot && ((Slot) value).inventory == mc.thePlayer.inventory) return true;
        }
        return false;
    }

    private static float axis(KeyBinding positive, KeyBinding negative) {
        return (isPhysicallyDown(positive) ? 1.0F : 0.0F) - (isPhysicallyDown(negative) ? 1.0F : 0.0F);
    }

    /**
     * Reads true hardware key/mouse state because Minecraft calls KeyBinding.unPressAllKeys()
     * whenever a GuiScreen opens, leaving KeyBinding.isKeyDown() stuck at false.
     */
    public static boolean isPhysicallyDown(KeyBinding binding) {
        if (binding == null) return false;
        int code = binding.getKeyCode();
        if (code == 0) return false;
        if (code > 0) {
            if (Keyboard.isCreated()) return Keyboard.isKeyDown(code);
            return binding.isKeyDown();
        }
        int btn = code + 100;
        if (Mouse.isCreated() && btn >= 0) return Mouse.isButtonDown(btn);
        return binding.isKeyDown();
    }

    public static boolean isTextInput(GuiScreen screen) {
        if (screen instanceof GuiChat || screen instanceof GuiEditSign
                || screen instanceof GuiCommandBlock || screen instanceof GuiScreenBook
                || screen instanceof GuiRepair) {
            return true;
        }
        if (screen instanceof GuiContainerCreative) {
            return ((GuiContainerCreative) screen).getSelectedTabIndex() == CreativeTabs.tabAllSearch.getTabIndex();
        }
        if (screen instanceof CSGOGui) {
            return ((CSGOGui) screen).isCapturingKeyboard();
        }
        if (screen instanceof ClickGUI) {
            return ((ClickGUI) screen).isCapturingKeyboard();
        }
        return false;
    }
}
