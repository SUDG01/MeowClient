package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.Render3D;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.AxisAlignedBB;

import java.awt.Color;

/** NeoRaven glowing gradient block selection box with optional native Vulkan silhouette outline glow. */
public final class BlockOverlayMod extends Mod {
    private static final long START_NANOS = System.nanoTime();

    public final BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public final BooleanValue fill = new BooleanValue("Fill", true);
    public final BooleanValue outline = new BooleanValue("Outline", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.15, 0.3, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());
    public final NumberValue lineWidth = new NumberValue("LineWidth", 2.0, 1.0, 5.0, 0.5);
    public final NumberValue fillAlpha = new NumberValue("Opacity", 45.0, 0.0, 160.0, 5.0)
            .setVisibility(() -> fill.getValue());
    public final ColorValue color = new ColorValue("Color", new Color(246, 168, 204))
            .setVisibility(() -> !themeColor.getValue());

    public BlockOverlayMod() {
        super("BlockOverlay", Category.RENDER);
        addValues(themeColor, fill, outline, outlineGlow, glowStrength, lineWidth, fillAlpha, color);
    }

    /** Hooked from RenderGlobal.drawSelectionBox(). Returns true when handled. */
    public static boolean renderSelectionBox(AxisAlignedBB box) {
        if (MeowClient.modManager == null || box == null) return false;
        BlockOverlayMod mod = MeowClient.modManager.getByClass(BlockOverlayMod.class);
        if (mod == null || !mod.isEnable()) return false;

        Color base = mod.color.getColor();
        Color top = MeowTheme.effect(base, mod.themeColor.getValue(), 0.0);
        Color bot = mod.themeColor.getValue() ? MeowTheme.effect(base, true, 1.9) : top;
        float fillA = mod.fill.getValue() ? (mod.fillAlpha.getValue().floatValue() / 255f) : 0f;
        float lineA = mod.outline.getValue() ? 0.92f : 0f;
        float lw = mod.lineWidth.getValue().floatValue();

        try (RenderState state = RenderState.capture()) {
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.depthMask(false);
            Render3D.drawGlowBox(box, top, bot, fillA, lw, lineA);
        }

        if (mod.outlineGlow.getValue()) {
            VkEngine vk = VkEngine.get();
            if (vk.isReady() && !vk.isSilhouetteMaskActive()) {
                float r1 = top.getRed() / 255f, g1 = top.getGreen() / 255f, b1 = top.getBlue() / 255f;
                float r2 = bot.getRed() / 255f, g2 = bot.getGreen() / 255f, b2 = bot.getBlue() / 255f;
                float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);
                try (RenderState saved = RenderState.capture()) {
                    if (vk.beginSilhouetteMask(r1, g1, b1, true)) {
                        try {
                            GlStateManager.enableDepth();
                            GlStateManager.depthMask(true);
                            GlStateManager.depthFunc(515);
                            GlStateManager.disableTexture2D();
                            GlStateManager.disableLighting();
                            GlStateManager.disableCull();
                            Render3D.drawGradientBoxFill(box, top, top, 1.0f);
                        } finally {
                            vk.endSilhouetteMask();
                        }
                        vk.compositeSilhouetteGlow(Math.max(1.5f, lw), 1.45f,
                                mod.glowStrength.getValue().floatValue(), 0.0f,
                                mod.themeColor.getValue(), r2, g2, b2, timeSec);
                    }
                }
            }
        }
        return true;
    }
}
