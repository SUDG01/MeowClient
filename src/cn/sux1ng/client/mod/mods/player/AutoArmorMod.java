package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;

import static cn.sux1ng.client.inventory.InventoryActions.ARMOR_START;
import static cn.sux1ng.client.inventory.InventoryActions.STORAGE_END;
import static cn.sux1ng.client.inventory.InventoryActions.STORAGE_START;

/** Single-packet-per-interval AutoArmor with full-inventory swap/drop fallback. */
public final class AutoArmorMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "Protection", new String[]{"FillOnly", "Protection", "Projectile"});
    public final BooleanValue inventoryOnly = new BooleanValue("InventoryOnly", false);
    public final NumberValue delay = new NumberValue("InventoryDelay", 100, 0, 500, 20);

    public AutoArmorMod() {
        super("AutoArmor", Category.PLAYER);
        addValues(mode, inventoryOnly, delay);
        tagBy(mode);
    }

    public boolean isProjectileMode() {
        return mode.is("Projectile");
    }

    @Override
    public void update() {
        if (!InventoryActions.canManage(mc, inventoryOnly.getValue())) return;
        EntityPlayerSP player = mc.thePlayer;
        Container inventory = player.inventoryContainer;
        for (int type = 0; type < 4; type++) {
            int equippedSlot = ARMOR_START + type;
            ItemStack equipped = inventory.getSlot(equippedSlot).getStack();
            if (equipped != null && mode.is("FillOnly")) continue;

            int best = -1;
            double bestScore = score(equipped, type);
            for (int slot = STORAGE_START; slot < STORAGE_END; slot++) {
                double s = score(inventory.getSlot(slot).getStack(), type);
                if (s > bestScore) {
                    best = slot;
                    bestScore = s;
                }
            }
            if (best < 0) continue;
            if (!InventoryActions.begin(player, delay.getValue().longValue())) return;

            // Issue strictly ONE C0E click per action interval (never 2 clicks in 0ms).
            if (equipped != null) {
                if (player.inventory.getFirstEmptyStack() >= 0) {
                    mc.playerController.windowClick(inventory.windowId, equippedSlot, 0, 1, player);
                } else {
                    // Inventory full: drop weaker equipped piece cleanly; next interval equips best.
                    mc.playerController.windowClick(inventory.windowId, equippedSlot, 1, 4, player);
                }
            } else {
                mc.playerController.windowClick(inventory.windowId, best, 0, 1, player);
            }
            return;
        }
    }

    private double score(ItemStack stack, int type) {
        return EquipmentScoring.armor(stack, type, mode.is("Projectile"));
    }
}
