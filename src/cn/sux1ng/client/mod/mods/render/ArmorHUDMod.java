package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

public class ArmorHUDMod extends Mod {

    // 1. 位置控制 (你可以像 LogoMod 那样用滑块，或者接入拖拽系统)
    public NumberValue x = new NumberValue("X", 10.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 200.0, 0.0, 1000.0, 1.0);

    // 2. 布局模式 (Horizontal: 横排, Vertical: 竖排)
    public ModeValue mode = new ModeValue("Mode", "Horizontal", new String[]{"Horizontal", "Vertical"});

    // 3. 是否显示手持物品
    public BooleanValue showHeldItem = new BooleanValue("ShowHeld", true);

    public ArmorHUDMod() {
        super("ArmorHUD", Category.HUD);
        addValues(x, y, mode, showHeldItem);
    }

    @Override
    public void draw() {
        if(mc.thePlayer==null) return;
        // 1. 获取屏幕缩放，确保渲染比例正确
        ScaledResolution sr = new ScaledResolution(mc);

        // 2. 准备要渲染的物品列表
        List<ItemStack> itemsToRender = new ArrayList<>();

        // Minecraft 的装备栏索引：3=头盔, 2=胸甲, 1=裤子, 0=鞋子
        // 我们通常希望从头盔开始画，所以倒序遍历
        for (int i = 3; i >= 0; i--) {
            ItemStack stack = mc.thePlayer.inventory.armorInventory[i];
            if (stack != null) {
                itemsToRender.add(stack);
            }
        }

        // 如果开启了显示手持物品，并且手里有东西
        if (showHeldItem.getValue() && mc.thePlayer.getCurrentEquippedItem() != null) {
            itemsToRender.add(mc.thePlayer.getCurrentEquippedItem());
        }

        // 如果没穿装备也没拿东西，直接不画
        if (itemsToRender.isEmpty()) return;

        float left=x.getValue().floatValue(),top=y.getValue().floatValue();
        cn.sux1ng.client.ui.MeowTheme.Palette theme=cn.sux1ng.client.ui.MeowTheme.current();
        try(cn.sux1ng.client.util.RenderState state=cn.sux1ng.client.util.RenderState.capture()) {
            for(int i=0;i<itemsToRender.size();i++) {
                ItemStack stack=itemsToRender.get(i);
                int slotX=(int)left+(mode.is("Horizontal")?i*26:0);
                int slotY=(int)top+(mode.is("Horizontal")?0:i*32);
                cn.sux1ng.client.util.DrawUtil.drawRoundedRect(slotX,slotY,24,30,6,theme.surface);
                RenderHelper.enableGUIStandardItemLighting();
                GlStateManager.enableDepth();
                mc.getRenderItem().renderItemAndEffectIntoGUI(stack,slotX+4,slotY+3);
                mc.getRenderItem().renderItemOverlays(mc.fontRendererObj,stack,slotX+4,slotY+3);
                RenderHelper.disableStandardItemLighting();
                GlStateManager.disableDepth();
                if(stack.isItemStackDamageable()) {
                    double ratio=stack.getMaxDamage()<=0?0:1-stack.getItemDamage()/(double)stack.getMaxDamage();
                    cn.sux1ng.client.ui.MeowTheme.progress(slotX+4,slotY+25,16,2,ratio,cn.sux1ng.client.ui.MeowTheme.health(ratio));
                } else cn.sux1ng.client.util.DrawUtil.drawCircle(slotX+12,slotY+26,1,theme.muted);
            }
        }
    }
}
