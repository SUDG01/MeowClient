package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Frosted Material 3 armor & held-item durability slots. */
public class ArmorHUDMod extends Mod {
    public NumberValue x = new NumberValue("X", 10.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 200.0, 0.0, 1000.0, 1.0);
    public ModeValue mode = new ModeValue("Mode", "Horizontal", new String[]{"Horizontal", "Vertical"});
    public BooleanValue showHeldItem = new BooleanValue("ShowHeld", true);
    public BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);

    public ArmorHUDMod() {
        super("ArmorHUD", Category.HUD);
        addValues(x, y, mode, showHeldItem, outlineGlow);
    }

    @Override
    public void draw() {
        if (mc.thePlayer == null) return;
        List<ItemStack> itemsToRender = new ArrayList<>();
        for (int i = 3; i >= 0; i--) {
            ItemStack stack = mc.thePlayer.inventory.armorInventory[i];
            if (stack != null) itemsToRender.add(stack);
        }
        if (showHeldItem.getValue() && mc.thePlayer.getCurrentEquippedItem() != null) {
            itemsToRender.add(mc.thePlayer.getCurrentEquippedItem());
        }
        if (itemsToRender.isEmpty()) return;

        float left = x.getValue().floatValue();
        float top = y.getValue().floatValue();
        TonalScheme s = MeowTheme.scheme();
        boolean horiz = mode.is("Horizontal");

        try (RenderState state = RenderState.capture()) {
            for (int i = 0; i < itemsToRender.size(); i++) {
                ItemStack stack = itemsToRender.get(i);
                int slotX = (int) left + (horiz ? i * 28 : 0);
                int slotY = (int) top + (horiz ? 0 : i * 34);
                MeowTheme.glassPanel(slotX, slotY, 25, 31, 8, outlineGlow.getValue());
                RenderHelper.enableGUIStandardItemLighting();
                GlStateManager.enableDepth();
                mc.getRenderItem().renderItemAndEffectIntoGUI(stack, slotX + 4, slotY + 3);
                mc.getRenderItem().renderItemOverlays(mc.fontRendererObj, stack, slotX + 4, slotY + 3);
                RenderHelper.disableStandardItemLighting();
                GlStateManager.disableDepth();

                if (stack.isItemStackDamageable()) {
                    double ratio = stack.getMaxDamage() <= 0 ? 0 : 1.0 - stack.getItemDamage() / (double) stack.getMaxDamage();
                    MeowTheme.progress(slotX + 4.5, slotY + 25.5, 16, 2.5, ratio, MeowTheme.health(ratio));
                } else {
                    DrawUtil.drawCircle(slotX + 12.5, slotY + 26.5, 1.4, s.onSurfaceVariant);
                }
            }
        }
    }
}
