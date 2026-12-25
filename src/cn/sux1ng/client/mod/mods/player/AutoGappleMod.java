package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

/**
 * Automatically switches to a Golden Apple and eats it when health drops below threshold,
 * then restores the previous hotbar slot as soon as consumption finishes.
 */
public final class AutoGappleMod extends Mod {
    public final NumberValue health = new NumberValue("Health", 12.0, 2.0, 19.0, 1.0);
    public final NumberValue delay = new NumberValue("Delay", 350, 100, 1500, 50);
    public final BooleanValue autoSwitchBack = new BooleanValue("SwitchBack", true);

    private boolean eating;
    private int savedSlot = -1;
    private int gappleSlot = -1;
    private long lastFinishedMs;

    public AutoGappleMod() {
        super("AutoGapple", Category.PLAYER);
        addValues(health, delay, autoSwitchBack);
    }

    @Override
    public void disable() {
        stopEating();
    }

    @Override
    public void update() {
        if (!MovementSupport.active(mc) || mc.currentScreen != null) {
            stopEating();
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (eating) {
            ItemStack cur = gappleSlot >= 0 && gappleSlot < 9 ? player.inventory.mainInventory[gappleSlot] : null;
            if (cur == null || cur.getItem() != Items.golden_apple
                    || player.getHealth() > health.getValue().floatValue() + 2.0f
                    || (!player.isUsingItem() && player.getAbsorptionAmount() > 0.0f)) {
                stopEating();
                lastFinishedMs = System.currentTimeMillis();
                return;
            }
            player.inventory.currentItem = gappleSlot;
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindUseItem.getKeyCode(), true);
            return;
        }

        if (System.currentTimeMillis() - lastFinishedMs < delay.getValue().longValue()) return;
        if (player.getHealth() > health.getValue().floatValue()) return;

        int slot = findGappleSlot(player);
        if (slot < 0) return;

        savedSlot = player.inventory.currentItem;
        gappleSlot = slot;
        player.inventory.currentItem = slot;
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindUseItem.getKeyCode(), true);
        eating = true;
    }

    private void stopEating() {
        if (!eating) return;
        eating = false;
        if (mc != null && mc.gameSettings != null) {
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindUseItem.getKeyCode(), false);
        }
        if (autoSwitchBack.getValue() && mc != null && mc.thePlayer != null
                && savedSlot >= 0 && savedSlot < 9) {
            mc.thePlayer.inventory.currentItem = savedSlot;
        }
        savedSlot = -1;
        gappleSlot = -1;
    }

    private static int findGappleSlot(EntityPlayerSP player) {
        int regular = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.inventory.mainInventory[i];
            if (st != null && st.getItem() == Items.golden_apple) {
                if (st.getMetadata() > 0) return i; // Prefer enchanted golden apple if critically low
                if (regular < 0) regular = i;
            }
        }
        return regular;
    }
}
