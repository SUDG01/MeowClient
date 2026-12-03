package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiCommandBlock;
import net.minecraft.client.gui.GuiScreenBook;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;

public final class InventoryMoveMod extends Mod {
    public InventoryMoveMod() {
        super("InventoryMove", Category.PLAYER);
    }

    @EventTarget
    public void onMovementInput(MovementInputEvent event) {
        if (mc == null || event.player == null || event.player != mc.thePlayer || mc.currentScreen == null
                || isTextInput(mc.currentScreen) || !isSafeInventoryScreen(mc.currentScreen)) return;
        event.input.moveForward = axis(mc.gameSettings.keyBindForward, mc.gameSettings.keyBindBack);
        event.input.moveStrafe = axis(mc.gameSettings.keyBindLeft, mc.gameSettings.keyBindRight);
        event.input.jump = mc.gameSettings.keyBindJump.isKeyDown();
        event.input.sneak = mc.gameSettings.keyBindSneak.isKeyDown();
    }

    private boolean isSafeInventoryScreen(GuiScreen screen) {
        if (screen instanceof GuiInventory) return true;
        if (!(screen instanceof GuiContainer)) return false;
        Container container = ((GuiContainer) screen).inventorySlots;
        if (container == null || mc.thePlayer == null) return false;
        for (Object value : container.inventorySlots) {
            if (value instanceof Slot && ((Slot) value).inventory == mc.thePlayer.inventory) return true;
        }
        return false;
    }

    private static float axis(KeyBinding positive, KeyBinding negative) {
        return (positive.isKeyDown() ? 1.0F : 0.0F) - (negative.isKeyDown() ? 1.0F : 0.0F);
    }

    private static boolean isTextInput(GuiScreen screen) {
        return screen instanceof GuiChat || screen instanceof GuiEditSign || screen instanceof GuiCommandBlock
                || screen instanceof GuiScreenBook || screen.getClass().getName().contains("GuiRepair");
    }
}
