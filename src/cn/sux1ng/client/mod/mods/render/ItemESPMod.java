package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.Render3D;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.AxisAlignedBB;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/** NeoRaven ItemESP highlighting dropped loot with rarity-tinted glow boxes, optional Vulkan silhouette glow, and frosted pills. */
public final class ItemESPMod extends Mod {
    private static final long START_NANOS = System.nanoTime();

    public final BooleanValue showNames = new BooleanValue("ShowNames", true);
    public final BooleanValue themeColor = new BooleanValue("ThemeColor", false);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.1, 0.3, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());
    public final NumberValue range = new NumberValue("Range", 48, 12, 96, 4);

    public ItemESPMod() {
        super("ItemESP", Category.RENDER);
        addValues(showNames, themeColor, outlineGlow, glowStrength, range);
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        RenderManager rm = mc.getRenderManager();
        double maxR = range.getValue();
        double maxRSq = maxR * maxR;
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        boolean useGlow = outlineGlow.getValue();

        List<EntityItem> glowItems = useGlow ? new ArrayList<EntityItem>() : null;
        List<Color> glowColors = useGlow ? new ArrayList<Color>() : null;

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            for (Entity entity : mc.theWorld.loadedEntityList) {
                if (!(entity instanceof EntityItem) || entity.isDead) continue;
                double distSq = mc.thePlayer.getDistanceSqToEntity(entity);
                if (distSq > maxRSq) continue;

                EntityItem itemEntity = (EntityItem) entity;
                ItemStack stack = itemEntity.getEntityItem();
                if (stack == null || stack.stackSize <= 0) continue;

                double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - rm.renderPosX;
                double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - rm.renderPosY;
                double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - rm.renderPosZ;

                Color tint = themeColor.getValue()
                        ? MeowTheme.effect(new Color(246, 168, 204), true, 0.0)
                        : rarityColor(stack);
                Color bot = themeColor.getValue() ? MeowTheme.effect(tint, true, 1.8) : tint.darker();
                float fade = Render3D.distanceFade(distSq, maxR);

                if (glowItems != null) {
                    glowItems.add(itemEntity);
                    glowColors.add(tint);
                }

                AxisAlignedBB bb = new AxisAlignedBB(x - 0.18, y + 0.04, z - 0.18, x + 0.18, y + 0.42, z + 0.18);
                float boxMul = useGlow ? 0.55f : 1.0f;
                Render3D.drawGlowBox(bb, tint, bot, 0.16f * fade * boxMul, 1.3f, 0.90f * fade * boxMul);

                if (showNames.getValue() && distSq <= 30.0 * 30.0) {
                    String label = stack.getDisplayName() + (stack.stackSize > 1 ? " x" + stack.stackSize : "");
                    int textW = font.getStringWidth(label);
                    float dist = (float) Math.sqrt(distSq);
                    float scale = Math.max(0.014f, Math.min(0.028f, dist / 460f));

                    GlStateManager.pushMatrix();
                    GlStateManager.translate(x, y + 0.56, z);
                    GlStateManager.rotate(-rm.playerViewY, 0, 1, 0);
                    GlStateManager.rotate(rm.playerViewX * (mc.gameSettings.thirdPersonView == 2 ? -1 : 1), 1, 0, 0);
                    GlStateManager.scale(-scale, -scale, scale);

                    double pw = textW + 10.0, ph = 13.0;
                    if (useGlow) {
                        DrawUtil.drawRoundedOutline(-pw * 0.5 - 1.2, -3.7, pw + 2.4, ph + 2.4, 5.2, 1.8,
                                TonalScheme.withAlpha(tint.getRGB(), Math.round(105 * fade)));
                    }
                    DrawUtil.drawRoundedRect(-pw * 0.5, -2.5, pw, ph, 4.0, TonalScheme.withAlpha(s.surfaceLow, Math.round(195 * fade)));
                    DrawUtil.drawRoundedOutline(-pw * 0.5, -2.5, pw, ph, 4.0, 0.7, TonalScheme.withAlpha(tint.getRGB(), Math.round(215 * fade)));
                    GlStateManager.enableTexture2D();
                    font.drawStringWithShadow(label, -textW * 0.5f, 0f, TonalScheme.withAlpha(s.onSurface, Math.round(255 * fade)));
                    GlStateManager.disableTexture2D();
                    GlStateManager.popMatrix();
                }
            }
        }

        if (glowItems != null && !glowItems.isEmpty()) {
            renderItemSilhouettes(rm, glowItems, glowColors, partialTicks);
        }
    }

    private void renderItemSilhouettes(RenderManager rm, List<EntityItem> items, List<Color> colors, float partialTicks) {
        VkEngine vk = VkEngine.get();
        if (!vk.isReady() || vk.isSilhouetteMaskActive()) return;

        TonalScheme scheme = MeowTheme.scheme();
        float secR = ((scheme.secondary >> 16) & 255) / 255f;
        float secG = ((scheme.secondary >> 8) & 255) / 255f;
        float secB = (scheme.secondary & 255) / 255f;
        float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);

        try (RenderState saved = RenderState.capture()) {
            Color first = colors.get(0);
            if (!vk.beginSilhouetteMask(first.getRed() / 255f, first.getGreen() / 255f, first.getBlue() / 255f, true)) {
                return;
            }
            boolean prevShadow = rm.isRenderShadow();
            try {
                rm.setRenderShadow(false);
                GlStateManager.enableDepth();
                GlStateManager.depthMask(true);
                GlStateManager.depthFunc(515);
                GlStateManager.enableAlpha();
                GlStateManager.alphaFunc(516, 0.1f);
                for (int i = 0; i < items.size(); i++) {
                    Color c = colors.get(i);
                    vk.setSilhouetteMaskColor(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);
                    try {
                        rm.renderEntityStatic(items.get(i), partialTicks, true);
                    } catch (Throwable ignored) {
                    }
                }
            } finally {
                rm.setRenderShadow(prevShadow);
                vk.endSilhouetteMask();
            }
            vk.compositeSilhouetteGlow(1.8f, 1.45f, glowStrength.getValue().floatValue(), 0.0f,
                    themeColor.getValue(), secR, secG, secB, timeSec);
        }
    }

    private static Color rarityColor(ItemStack stack) {
        Item item = stack.getItem();
        if (item == Items.diamond || item == Items.diamond_sword || item == Items.emerald) return new Color(110, 232, 245);
        if (item == Items.golden_apple || item == Items.gold_ingot) return new Color(255, 212, 108);
        if (item == Items.ender_pearl) return new Color(192, 134, 255);
        if (item instanceof ItemSword || item instanceof ItemArmor || stack.isItemEnchanted()) return new Color(248, 160, 206);
        return new Color(216, 214, 232);
    }
}
