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

public final class AutoArmorMod extends Mod {
    private final ModeValue mode = new ModeValue("Mode", "Protection", new String[]{"FillOnly", "Protection", "Projectile"});
    private final BooleanValue inventoryOnly = new BooleanValue("InventoryOnly", true);
    private final NumberValue delay = new NumberValue("InventoryDelay", 150, 50, 500, 25);

    public AutoArmorMod() {
        super("AutoArmor", Category.PLAYER);
        addValues(mode, inventoryOnly, delay);
        tagBy(mode);
    }

    @Override
    public void update() {
        if (!InventoryActions.canManage(mc, inventoryOnly.getValue())) return;
        EntityPlayerSP player = mc.thePlayer;
        Container inventory = player.inventoryContainer;
        for (int type = 0; type < 4; type++) {
            int equippedSlot = ARMOR_START + type;
            ItemStack equipped = inventory.getSlot(equippedSlot).getStack();
            if (equipped != null && (mode.is("FillOnly") || player.inventory.getFirstEmptyStack() < 0)) continue;

            int best = -1;
            double bestScore = score(equipped, type);
            for (int slot = STORAGE_START; slot < STORAGE_END; slot++) {
                double score = score(inventory.getSlot(slot).getStack(), type);
                if (score > bestScore) {
                    best = slot;
                    bestScore = score;
                }
            }
            if (best < 0) continue;
            if (!InventoryActions.begin(player, delay.getValue().longValue())) return;
            if (equipped != null) mc.playerController.windowClick(inventory.windowId, equippedSlot, 0, 1, player);
            if (!inventory.getSlot(equippedSlot).getHasStack()) {
                mc.playerController.windowClick(inventory.windowId, best, 0, 1, player);
            }
            return;
        }
    }

    private double score(ItemStack stack, int type) {
        return EquipmentScoring.armor(stack, type, mode.is("Projectile"));
    }
}
