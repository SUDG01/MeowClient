package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.src.Config;
import net.optifine.CustomColors;

/**
 * Floating optical frosted-glass bottom hotbar dock with spring-animated slot selection,
 * subtle slot index markers, optional outline glow, and sleek gradient experience bar.
 */
public final class HotbarMod extends Mod {
    public final BooleanValue frosted = new BooleanValue("Frosted", true);
    public final BooleanValue smoothSlide = new BooleanValue("SmoothSlide", true);
    public final BooleanValue slotNumbers = new BooleanValue("SlotNumbers", true);
    public final BooleanValue modernExpBar = new BooleanValue("ModernExpBar", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue glassOpacity = new NumberValue("GlassOpacity", 0.58, 0.25, 0.90, 0.02);

    private static final float SLOT_STEP = 20.0f;
    private static final float DOCK_PAD_X = 4.0f;
    private static final float DOCK_W = 9.0f * SLOT_STEP + DOCK_PAD_X * 2.0f; // 188px
    private static final float DOCK_H = 22.0f;
    private static final float DOCK_BOTTOM_MARGIN = 1.5f;

    private float animatedSlot = 0.0f;
    private float animatedExp = 0.0f;
    private boolean initialized = false;
    private long lastFrameNanos = 0L;

    public HotbarMod() {
        super("Hotbar", Category.HUD);
        addValues(frosted, smoothSlide, slotNumbers, modernExpBar, outlineGlow, glassOpacity);
        setEnable(true);
    }

    public static HotbarMod get() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(HotbarMod.class);
    }

    public static boolean isActive() {
        HotbarMod mod = get();
        return mod != null && mod.isEnable();
    }

    public static boolean isModernExpBarActive() {
        HotbarMod mod = get();
        return mod != null && mod.isEnable() && mod.modernExpBar.getValue();
    }

    private float computeDt() {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : (now - lastFrameNanos) * 1.0e-9f;
        lastFrameNanos = now;
        return Math.max(0.001f, Math.min(0.05f, dt));
    }

    /**
     * Renders the complete frosted-glass floating hotbar dock + vanilla item icons.
     * Called from {@link GuiIngame#renderTooltip(ScaledResolution, float)}.
     */
    public boolean renderHotbar(GuiIngame gui, ScaledResolution sr, float partialTicks, EntityPlayer player) {
        if (!isEnable() || sr == null || player == null) return false;
        int current = Math.max(0, Math.min(8, player.inventory.currentItem));
        float dt = computeDt();
        if (!initialized || !smoothSlide.getValue()) {
            animatedSlot = current;
            initialized = true;
        } else {
            float k = 1.0f - (float) Math.exp(-22.0f * dt);
            animatedSlot += (current - animatedSlot) * k;
            if (Math.abs(current - animatedSlot) < 0.004f) animatedSlot = current;
        }

        float dockX = sr.getScaledWidth() * 0.5f - DOCK_W * 0.5f;
        float dockY = sr.getScaledHeight() - DOCK_H - DOCK_BOTTOM_MARGIN;
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            drawDockShell(dockX, dockY, animatedSlot, current);
        }

        // Render all 9 hotbar items cleanly above the frosted glass backdrop
        GlStateManager.enableRescaleNormal();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        RenderHelper.enableGUIStandardItemLighting();

        for (int j = 0; j < 9; j++) {
            float slotCenterX = dockX + DOCK_PAD_X + j * SLOT_STEP + SLOT_STEP * 0.5f;
            float lift = (j == current) ? -1.0f : 0.0f;
            int itemX = Math.round(slotCenterX - 8.0f);
            int itemY = Math.round(dockY + (DOCK_H - 16.0f) * 0.5f + lift);
            gui.drawHotbarSlotItem(j, itemX, itemY, partialTicks, player);
        }

        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableRescaleNormal();
        GlStateManager.disableBlend();

        if (slotNumbers.getValue()) {
            try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
                drawSlotNumbers(dockX, dockY, current, player.inventory.mainInventory);
            }
        }
        return true;
    }

    /**
     * Standalone visual rendering entry point for offscreen GPU tests & HUD previews
     * without requiring a live {@link EntityPlayer}.
     */
    public void renderDockPreview(float screenWidth, float screenHeight, int selectedSlot, float expFraction, int expLevel) {
        int slot = Math.max(0, Math.min(8, selectedSlot));
        float dockX = screenWidth * 0.5f - DOCK_W * 0.5f;
        float dockY = screenHeight - DOCK_H - DOCK_BOTTOM_MARGIN;
        drawDockShell(dockX, dockY, slot, slot);
        if (slotNumbers.getValue()) {
            drawSlotNumbers(dockX, dockY, slot, null);
        }
        if (modernExpBar.getValue()) {
            drawModernExpBarRaw(screenWidth, screenHeight, expFraction, expLevel);
        }
    }

    private void drawDockShell(float dockX, float dockY, float slideSlot, int currentSlot) {
        TonalScheme s = MeowTheme.scheme();
        double radius = 8.0;

        if (outlineGlow.getValue()) {
            MeowTheme.outlineGlowBackdrop(dockX, dockY, DOCK_W, DOCK_H, radius, s.primary, s.secondary, 0.95f);
        }

        DrawUtil.drawShadow(dockX, dockY, DOCK_W, DOCK_H, radius, 12.0, 1.0, 3.5, s.shadow);
        if (frosted.getValue()) {
            float op = glassOpacity.getValue().floatValue();
            float tintFrac = s.dark ? op : Math.min(0.88f, op + 0.12f);
            int blurTint = MeowTheme.withAlpha(s.frostTint, Math.round(tintFrac * 255.0f));
            DrawUtil.drawBlur(dockX, dockY, DOCK_W, DOCK_H, radius, 7.0, blurTint);
            DrawUtil.roundedGradientVertical(dockX, dockY, DOCK_W, DOCK_H, radius,
                    MeowTheme.withAlpha(s.surfaceLow, s.dark ? 44 : 62),
                    MeowTheme.withAlpha(s.surfaceDim, s.dark ? 68 : 48));
        } else {
            DrawUtil.roundedGradientVertical(dockX, dockY, DOCK_W, DOCK_H, radius,
                    MeowTheme.withAlpha(s.surfaceLow, s.dark ? 218 : 235),
                    MeowTheme.withAlpha(s.surfaceDim, s.dark ? 232 : 242));
        }

        // Subtle vertical dividers between slots
        int sepColor = MeowTheme.withAlpha(s.onSurface, s.dark ? 22 : 28);
        for (int i = 1; i < 9; i++) {
            float dx = dockX + DOCK_PAD_X + i * SLOT_STEP;
            float distToActive = Math.abs((i - 0.5f) - slideSlot);
            if (distToActive < 0.85f) continue;
            DrawUtil.drawRect(dx - 0.25f, dockY + 6.0f, 0.5f, DOCK_H - 12.0f, sepColor);
        }

        // Crisp outer & inner specular glass bevel
        DrawUtil.drawRoundedOutline(dockX, dockY, DOCK_W, DOCK_H, radius, 1.0, s.frostBorder);
        DrawUtil.drawRoundedOutline(dockX + 0.8, dockY + 0.8, DOCK_W - 1.6, DOCK_H - 1.6,
                Math.max(1.0, radius - 0.8), 0.6, s.frostHighlight);
        if (outlineGlow.getValue()) {
            MeowTheme.outlineGlowRim(dockX, dockY, DOCK_W, DOCK_H, radius, s.primary, s.secondary, 0.95f);
        }

        // Smoothly gliding active slot selection capsule
        float selX = dockX + DOCK_PAD_X + slideSlot * SLOT_STEP + 0.5f;
        float selY = dockY + 1.25f;
        float selW = SLOT_STEP - 1.0f;
        float selH = DOCK_H - 2.5f;
        int accentMid = DrawUtil.blend(s.primary, s.secondary, 0.35f);

        DrawUtil.drawBloom(selX, selY, selW, selH, 6.0, 5.0, MeowTheme.withAlpha(s.primary, s.dark ? 82 : 68));
        DrawUtil.roundedGradientVertical(selX, selY, selW, selH, 6.0,
                MeowTheme.withAlpha(s.primary, s.dark ? 78 : 66),
                MeowTheme.withAlpha(accentMid, s.dark ? 42 : 36));
        DrawUtil.drawRoundedOutline(selX, selY, selW, selH, 6.0, 1.0,
                MeowTheme.withAlpha(DrawUtil.blend(s.primary, 0xFFFFFFFF, 0.28f), 210));

        // Glowing bottom indicator pill under active slot
        float barW = 9.0f;
        float barX = selX + (selW - barW) * 0.5f;
        float barY = dockY + DOCK_H - 2.2f;
        DrawUtil.roundedGradient(barX, barY, barW, 1.6, 0.8, s.primary, s.secondary);

        // Subtle focus dot for hovered/current slot stability
        if (currentSlot >= 0 && currentSlot <= 8 && Math.abs(currentSlot - slideSlot) > 0.25f) {
            float targetCx = dockX + DOCK_PAD_X + currentSlot * SLOT_STEP + SLOT_STEP * 0.5f;
            DrawUtil.drawCircle(targetCx, dockY + DOCK_H - 1.5, 1.0, MeowTheme.withAlpha(s.secondary, 150));
        }
    }

    private void drawSlotNumbers(float dockX, float dockY, int currentSlot, ItemStack[] mainInv) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        for (int j = 0; j < 9; j++) {
            float sx = dockX + DOCK_PAD_X + j * SLOT_STEP + 2.2f;
            float sy = dockY + 1.4f;
            boolean active = (j == currentSlot);
            int col = active
                    ? MeowTheme.withAlpha(s.onSurface, 220)
                    : MeowTheme.withAlpha(s.onSurfaceVariant, 105);
            // Keep digits unobtrusive while clearly readable
            font.drawString(FontAtlas.TextStyle.CAPTION, String.valueOf(j + 1), sx, sy, col, true, FontAtlas.ALIGN_LEFT);
        }
    }

    /**
     * Sleek rounded frosted EXP bar positioned cleanly 2px above the floating hotbar dock.
     */
    public boolean renderModernExpBar(ScaledResolution sr, EntityPlayer player) {
        if (!isModernExpBarActive() || sr == null || player == null) return false;
        float target = Math.max(0.0f, Math.min(1.0f, player.experience));
        float dt = computeDt();
        if (!smoothSlide.getValue()) {
            animatedExp = target;
        } else {
            float k = 1.0f - (float) Math.exp(-14.0f * dt);
            animatedExp += (target - animatedExp) * k;
        }
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            drawModernExpBarRaw(sr.getScaledWidth(), sr.getScaledHeight(), animatedExp, player.experienceLevel);
        }
        return true;
    }

    private void drawModernExpBarRaw(float screenWidth, float screenHeight, float fraction, int level) {
        TonalScheme s = MeowTheme.scheme();
        float barW = DOCK_W - 4.0f;
        float barH = 3.6f;
        float barX = screenWidth * 0.5f - barW * 0.5f;
        float barY = screenHeight - DOCK_H - DOCK_BOTTOM_MARGIN - 5.6f;
        float clamped = Math.max(0.0f, Math.min(1.0f, fraction));

        DrawUtil.drawRoundedRect(barX, barY, barW, barH, barH * 0.5f,
                MeowTheme.withAlpha(s.surfaceLowest, s.dark ? 170 : 145));
        DrawUtil.drawRoundedOutline(barX, barY, barW, barH, barH * 0.5f, 0.55,
                MeowTheme.withAlpha(s.frostBorder, 140));

        if (clamped > 0.003f) {
            float fillW = Math.max(barH, barW * clamped);
            int expLeft = 0xFF7BE8B0;
            int expRight = DrawUtil.blend(0xFF66E2D5, s.primary, 0.42f);
            DrawUtil.drawBloom(barX, barY, fillW, barH, barH * 0.5f, 3.0, MeowTheme.withAlpha(expLeft, 75));
            DrawUtil.roundedGradient(barX, barY, fillW, barH, barH * 0.5f, expLeft, expRight);
        }

        if (level > 0) {
            int levelColor = 0xFF9DF5B8;
            try {
                if (Config.isCustomColors()) {
                    levelColor = 0xFF000000 | CustomColors.getExpBarTextColor(8453920);
                }
            } catch (Throwable ignored) {
            }
            String text = String.valueOf(level);
            UiFont font = UiFont.get();
            float tx = screenWidth * 0.5f;
            float ty = barY - 8.2f;
            font.drawString(FontAtlas.TextStyle.CAPTION, text, tx, ty, levelColor, true, FontAtlas.ALIGN_CENTER);
        }
    }
}
