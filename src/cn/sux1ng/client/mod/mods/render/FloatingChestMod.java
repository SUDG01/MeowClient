package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.FloatingChestHud;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiBrewingStand;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiCrafting;
import net.minecraft.client.gui.inventory.GuiDispenser;
import net.minecraft.client.gui.inventory.GuiFurnace;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.gui.inventory.GuiScreenHorseInventory;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.tileentity.TileEntityFurnace;

import java.util.Collection;
import java.util.List;

/**
 * Standalone frosted-glass floating container &amp; inventory UI module.
 * <p>
 * Independently upgrades:
 * <ul>
 *   <li><b>Chests</b> ({@link GuiChest} + 3D lid-projected {@link FloatingChestHud} during ChestStealer looting)</li>
 *   <li><b>Player Inventory</b> ({@link GuiInventory} with recessed 3D avatar showcase, frosted potion pills &amp; modern slot tiles)</li>
 *   <li><b>Other Containers</b> (Crafting Table, Furnace with live glowing burn/cook bars, Brewing Stand, Dispenser, Hopper, Anvil, Enchanting Table, Beacon, Horse)</li>
 * </ul>
 * Preserves 100% of Minecraft's native slot clicking, dragging, hotkeys, and item tooltips.
 */
public final class FloatingChestMod extends Mod {
    private static final float OPEN_DURATION_MS = 195.0F;

    public final BooleanValue chests = new BooleanValue("Chests", true);
    public final BooleanValue inventory = new BooleanValue("Inventory", true);
    public final BooleanValue otherContainers = new BooleanValue("OtherContainers", true);
    public final BooleanValue projectOnChest = new BooleanValue("ProjectOnChest", true);
    public final BooleanValue animation = new BooleanValue("Animation", true);
    public final BooleanValue blurScrim = new BooleanValue("BlurScrim", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue opacity = new NumberValue("Opacity", 0.88, 0.45, 1.0, 0.05);

    private static GuiContainer trackedGui;
    private static long openedAtNs;

    public FloatingChestMod() {
        super("FloatingChest", Category.RENDER);
        projectOnChest.setVisibility(() -> chests.getValue());
        addValues(chests, inventory, otherContainers, projectOnChest, animation, blurScrim, outlineGlow, opacity);
        setEnable(true);
    }

    public static FloatingChestMod active() {
        if (MeowClient.modManager == null) return null;
        FloatingChestMod mod = MeowClient.modManager.getByClass(FloatingChestMod.class);
        return mod != null && mod.isEnable() ? mod : null;
    }

    /** Returns true when ChestStealer should feed Silent / active chest loot updates into {@link FloatingChestHud}. */
    public static boolean isChestFloatingActive() {
        FloatingChestMod mod = active();
        return mod != null && mod.chests.getValue();
    }

    public static boolean shouldProjectChestLid() {
        FloatingChestMod mod = active();
        return mod != null && mod.chests.getValue() && mod.projectOnChest.getValue();
    }

    /** Returns true if the given {@link GuiContainer} should be styled by {@code FloatingChestMod}. */
    public static boolean isStyled(GuiContainer gui) {
        if (gui == null || gui instanceof GuiContainerCreative) return false;
        FloatingChestMod mod = active();
        if (mod == null) return false;
        if (gui instanceof GuiChest) return mod.chests.getValue();
        if (gui instanceof GuiInventory) return mod.inventory.getValue();
        return mod.otherContainers.getValue();
    }

    /** Suppresses vanilla's pixelated dark-grey header labels where we draw crisp anti-aliased UiFont titles. */
    public static boolean suppressVanillaForeground(GuiContainer gui) {
        if (!isStyled(gui)) return false;
        return gui instanceof GuiChest || gui instanceof GuiInventory
                || gui instanceof GuiCrafting || gui instanceof GuiFurnace
                || gui instanceof GuiDispenser;
    }

    /** Hooked from {@code GuiContainer.initGui} to start the smooth pop-in animation cleanly. */
    public static void onContainerOpened(GuiContainer gui) {
        if (gui == null) return;
        if (trackedGui != gui) {
            trackedGui = gui;
            openedAtNs = System.nanoTime();
        }
    }

    /** Smooth pop-in progress in {@code [0, 1]} (always 1.0 when Animation is off). */
    public static float openProgress(GuiContainer gui) {
        FloatingChestMod mod = active();
        if (mod == null || !mod.animation.getValue()) return 1.0F;
        if (trackedGui != gui) {
            trackedGui = gui;
            openedAtNs = System.nanoTime();
        }
        float ms = (System.nanoTime() - openedAtNs) / 1_000_000.0F;
        float t = Math.max(0.0F, Math.min(1.0F, (ms + 12.0F) / OPEN_DURATION_MS));
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    /** Subtle tinted scrim behind the floating container panel. */
    public static void drawBackdrop(GuiScreen screen) {
        FloatingChestMod mod = active();
        if (mod == null || screen == null) return;
        if (!mod.blurScrim.getValue()) return;
        float p = screen instanceof GuiContainer ? openProgress((GuiContainer) screen) : 1.0F;
        TonalScheme s = MeowTheme.scheme();
        int alpha = Math.round(78.0F * p);
        if (alpha > 1) {
            DrawUtil.drawRect(0, 0, screen.width, screen.height, TonalScheme.withAlpha(s.scrim, alpha));
        }
    }

    /**
     * Renders the complete frosted-glass floating container card, section headers, dividers,
     * modern rounded slot wells (aligned pixel-for-pixel to vanilla {@link Slot} positions),
     * Furnace burn/cook progress bars, and Inventory 3D player avatar showcase.
     */
    public static void drawContainerSurface(GuiContainer gui, int guiLeft, int guiTop,
                                            int xSize, int ySize, int mouseX, int mouseY, float partialTicks) {
        FloatingChestMod mod = active();
        if (mod == null || gui == null || gui.inventorySlots == null) return;

        float p = openProgress(gui);
        float alpha = mod.opacity.getValue().floatValue() * Math.min(1.0F, p * 2.2F);
        float pad = 6.0F;
        float cardX = guiLeft - pad;
        float cardY = guiTop - pad;
        float cardW = xSize + pad * 2.0F;
        float cardH = ySize + pad * 2.0F;

        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        List<Slot> slots = gui.inventorySlots.inventorySlots;

        String title = resolveContainerTitle(gui, slots);
        String invLabel = I18n.format("container.inventory");

        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            // 1. Main frosted-glass floating container panel
            MeowTheme.glassPanel(cardX, cardY, cardW, cardH, 12.0,
                    mod.outlineGlow.getValue(), s.primary, s.secondary, alpha);

            // Top accent pill strip
            DrawUtil.drawRoundedRect(cardX + 14.0, cardY + 2.0, Math.min(48.0, cardW * 0.28), 2.2, 1.1,
                    TonalScheme.withAlpha(s.primary, Math.round(220 * alpha)));

            // 2. Container-specific chrome (headers, dividers, recessed 3D avatar card, furnace bars)
            if (gui instanceof GuiInventory) {
                // Recessed glass card framing the live 3D player preview
                DrawUtil.drawRoundedRect(guiLeft + 26.0, guiTop + 7.0, 52.0, 70.0, 7.0,
                        TonalScheme.withAlpha(s.surfaceLowest, Math.round(170 * alpha)));
                DrawUtil.drawRoundedOutline(guiLeft + 26.0, guiTop + 7.0, 52.0, 70.0, 7.0, 0.85,
                        TonalScheme.withAlpha(s.outlineVariant, Math.round(145 * alpha)));

                // Crafting title + sleek arrow from 2x2 grid to result slot
                String craftTitle = I18n.format("container.crafting");
                font.drawString(FontAtlas.TextStyle.CAPTION, craftTitle,
                        guiLeft + 88.0F, guiTop + 14.0F, TonalScheme.withAlpha(s.onSurfaceVariant, Math.round(230 * alpha)));
                drawCraftArrow(guiLeft + 127.0F, guiTop + 44.0F, 12.0F, s.primary, alpha);

                // Subtle divider above player 9x3 inventory
                DrawUtil.drawRect(guiLeft + 7.0, guiTop + 80.5, xSize - 14.0, 0.75,
                        TonalScheme.withAlpha(s.outlineVariant, Math.round(110 * alpha)));
            } else {
                // Header dot + anti-aliased container title
                if (suppressVanillaForeground(gui)) {
                    DrawUtil.drawCircle(guiLeft + 11.0, guiTop + 9.5, 2.4,
                            TonalScheme.withAlpha(s.primary, Math.round(240 * alpha)));
                    font.drawString(FontAtlas.TextStyle.CAPTION,
                            font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, title, xSize - 28),
                            guiLeft + 18.0F, guiTop + 4.8F,
                            TonalScheme.withAlpha(s.onSurface, Math.round(245 * alpha)));

                    // Player inventory sub-header right above the lower 9x3 rows
                    float invHeaderY = guiTop + ySize - 95.0F;
                    DrawUtil.drawRect(guiLeft + 7.0, invHeaderY - 3.5F, xSize - 14.0, 0.75,
                            TonalScheme.withAlpha(s.outlineVariant, Math.round(105 * alpha)));
                    font.drawString(FontAtlas.TextStyle.CAPTION, invLabel,
                            guiLeft + 8.0F, invHeaderY,
                            TonalScheme.withAlpha(s.onSurfaceVariant, Math.round(205 * alpha)));
                }

                if (gui instanceof GuiCrafting) {
                    drawCraftArrow(guiLeft + 90.0F, guiTop + 43.0F, 22.0F, s.primary, alpha);
                } else if (gui instanceof GuiFurnace) {
                    drawFurnaceIndicators(slots, guiLeft, guiTop, s, alpha);
                } else if (gui instanceof GuiBrewingStand) {
                    DrawUtil.drawRoundedRect(guiLeft + 97.0, guiTop + 18.0, 6.0, 26.0, 3.0,
                            TonalScheme.withAlpha(s.primary, Math.round(90 * alpha)));
                }
            }

            // 3. Modern rounded glass slot wells aligned 1:1 with every interactive Slot (1.6px clean gap)
            for (int i = 0; i < slots.size(); i++) {
                Slot slot = slots.get(i);
                float sx = guiLeft + slot.xDisplayPosition - 0.2F;
                float sy = guiTop + slot.yDisplayPosition - 0.2F;
                float cell = 16.4F;
                boolean hovered = mouseX >= sx - 0.8F && mouseX < sx + cell + 0.8F
                        && mouseY >= sy - 0.8F && mouseY < sy + cell + 0.8F
                        && slot.canBeHovered();
                boolean hotbarSlot = (slot.inventory instanceof InventoryPlayer) && slot.yDisplayPosition >= ySize - 26;

                int fill;
                if (hovered) {
                    fill = TonalScheme.withAlpha(s.primary, Math.round(78 * alpha));
                } else if (hotbarSlot) {
                    fill = TonalScheme.withAlpha(s.surfaceHighest, Math.round(150 * alpha));
                } else {
                    fill = TonalScheme.withAlpha(s.onSurface, Math.round(24 * alpha));
                }
                DrawUtil.drawRoundedRect(sx, sy, cell, cell, 3.8, fill);
                if (hovered) {
                    DrawUtil.drawRoundedOutline(sx, sy, cell, cell, 3.8, 1.0,
                            TonalScheme.withAlpha(s.primary, Math.round(235 * alpha)));
                } else {
                    DrawUtil.drawRoundedOutline(sx, sy, cell, cell, 3.8, 0.65,
                            TonalScheme.withAlpha(s.outlineVariant, Math.round(72 * alpha)));
                }
            }
        }

        // 4. Live 3D player model inside Inventory's recessed avatar glass box
        if (gui instanceof GuiInventory && Minecraft.getMinecraft().thePlayer != null) {
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GuiInventory.drawEntityOnScreen(guiLeft + 51, guiTop + 73, 29,
                    (float) (guiLeft + 51) - mouseX, (float) (guiTop + 73 - 48) - mouseY,
                    Minecraft.getMinecraft().thePlayer);
        }
    }

    /** Renders sleek frosted-glass side potion badges in {@code InventoryEffectRenderer} instead of grey boxes. */
    public static boolean drawFrostedPotionEffects(GuiContainer gui, int guiLeft, int guiTop) {
        if (!isStyled(gui)) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null) return false;
        Collection<PotionEffect> effects = mc.thePlayer.getActivePotionEffects();
        if (effects == null || effects.isEmpty()) return true;

        FloatingChestMod mod = active();
        float alpha = mod != null ? mod.opacity.getValue().floatValue() : 0.88F;
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        int x = guiLeft - 128;
        int y = guiTop;
        int step = effects.size() > 5 ? (132 / (effects.size() - 1)) : 32;

        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            for (PotionEffect eff : effects) {
                Potion potion = Potion.potionTypes[eff.getPotionID()];
                if (potion == null) continue;
                int accent = 0xFF000000 | potion.getLiquidColor();
                String name = I18n.format(potion.getName());
                if (eff.getAmplifier() == 1) name += " II";
                else if (eff.getAmplifier() == 2) name += " III";
                else if (eff.getAmplifier() == 3) name += " IV";
                String dur = Potion.getDurationString(eff);

                MeowTheme.glassPanel(x, y, 118.0, 26.0, 8.0, false, accent, s.secondary, alpha);
                DrawUtil.drawCircle(x + 9.5, y + 13.0, 3.0, accent);
                font.drawString(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, name, 96),
                        x + 17.0F, y + 4.5F, s.onSurface);
                font.drawString(FontAtlas.TextStyle.CAPTION, dur,
                        x + 17.0F, y + 14.5F, eff.getDuration() <= 100 ? s.error : s.onSurfaceVariant);
                y += step;
            }
        }
        return true;
    }

    private static void drawCraftArrow(float x, float y, float len, int accent, float alpha) {
        int c = TonalScheme.withAlpha(accent, Math.round(220 * alpha));
        DrawUtil.line(x, y, x + len, y, 2.0, c);
        DrawUtil.line(x + len - 4.5, y - 4.0, x + len, y, 2.0, c);
        DrawUtil.line(x + len - 4.5, y + 4.0, x + len, y, 2.0, c);
    }

    private static void drawFurnaceIndicators(List<Slot> slots, int guiLeft, int guiTop, TonalScheme s, float alpha) {
        IInventory furnace = null;
        for (Slot sl : slots) {
            if (sl.inventory != null && !(sl.inventory instanceof InventoryPlayer)) {
                furnace = sl.inventory;
                break;
            }
        }
        float burnFrac = 0.0F;
        float cookFrac = 0.0F;
        if (furnace != null) {
            if (TileEntityFurnace.isBurning(furnace)) {
                int totalBurn = furnace.getField(1);
                if (totalBurn <= 0) totalBurn = 200;
                burnFrac = Math.max(0.0F, Math.min(1.0F, furnace.getField(0) / (float) totalBurn));
            }
            int cookTotal = furnace.getField(3);
            if (cookTotal > 0) {
                cookFrac = Math.max(0.0F, Math.min(1.0F, furnace.getField(2) / (float) cookTotal));
            }
        }
        // Fuel flame bar (vertical pill between input and fuel slots at x+56, y+36)
        float fx = guiLeft + 61.0F, fy = guiTop + 36.0F;
        DrawUtil.drawRoundedRect(fx, fy, 4.0, 14.0, 2.0, TonalScheme.withAlpha(s.surfaceHighest, Math.round(190 * alpha)));
        if (burnFrac > 0.01F) {
            float fh = Math.max(3.0F, 14.0F * burnFrac);
            DrawUtil.drawRoundedRect(fx, fy + (14.0F - fh), 4.0, fh, 2.0, TonalScheme.withAlpha(0xFFFF8C24, Math.round(240 * alpha)));
        }
        // Cook progress bar (horizontal pill at x+80, y+40)
        float cx = guiLeft + 80.0F, cy = guiTop + 40.0F, cw = 24.0F;
        DrawUtil.drawRoundedRect(cx, cy, cw, 4.5, 2.2, TonalScheme.withAlpha(s.surfaceHighest, Math.round(190 * alpha)));
        if (cookFrac > 0.01F) {
            DrawUtil.roundedGradient(cx, cy, Math.max(4.0, cw * cookFrac), 4.5, 2.2,
                    TonalScheme.withAlpha(s.primary, Math.round(245 * alpha)),
                    TonalScheme.withAlpha(s.secondary, Math.round(245 * alpha)));
        }
    }

    private static String resolveContainerTitle(GuiContainer gui, List<Slot> slots) {
        if (gui instanceof GuiChest && gui.inventorySlots instanceof ContainerChest) {
            IInventory lower = ((ContainerChest) gui.inventorySlots).getLowerChestInventory();
            if (lower != null && lower.getDisplayName() != null) {
                String raw = stripFormatting(lower.getDisplayName().getUnformattedText());
                if (!raw.isEmpty()) return raw;
            }
            return ClientLanguage.isChinese() ? "箱子" : "Chest";
        }
        if (gui instanceof GuiCrafting) {
            return I18n.format("container.crafting");
        }
        if (gui instanceof GuiFurnace) {
            return I18n.format("container.furnace");
        }
        if (gui instanceof GuiBrewingStand) {
            return I18n.format("container.brewing");
        }
        if (gui instanceof GuiScreenHorseInventory) {
            return ClientLanguage.isChinese() ? "坐骑背包" : "Mount";
        }
        for (Slot s : slots) {
            if (s.inventory != null && !(s.inventory instanceof InventoryPlayer) && s.inventory.getDisplayName() != null) {
                String raw = stripFormatting(s.inventory.getDisplayName().getUnformattedText());
                if (!raw.isEmpty()) return raw;
            }
        }
        return ClientLanguage.isChinese() ? "容器" : "Container";
    }

    private static String stripFormatting(String s) {
        return s == null ? "" : s.replaceAll("\u00a7[0-9A-FK-ORa-fk-or]", "").trim();
    }

    /** Standalone frosted Backpack/Inventory showcase renderer used by GPU visual verification tests. */
    public static void renderInventoryPreview(float x, float y, float alpha, boolean glow) {
        float w = 188.0F, h = 178.0F;
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            MeowTheme.glassPanel(x, y, w, h, 12.0, glow, s.primary, s.secondary, alpha);
            DrawUtil.drawRoundedRect(x + 14.0, y + 2.0, 44.0, 2.2, 1.1,
                    TonalScheme.withAlpha(s.primary, Math.round(225 * alpha)));

            // 4 Armor slots column (16.4px tiles in 18px pitch for crisp breathing gap)
            float cell = 16.4F;
            for (int r = 0; r < 4; r++) {
                float sx = x + 13.8F, sy = y + 13.8F + r * 18.0F;
                DrawUtil.drawRoundedRect(sx, sy, cell, cell, 3.8, TonalScheme.withAlpha(s.onSurface, Math.round(26 * alpha)));
                DrawUtil.drawRoundedOutline(sx, sy, cell, cell, 3.8, 0.7, TonalScheme.withAlpha(s.outlineVariant, Math.round(80 * alpha)));
            }
            // Recessed 3D Avatar glass box
            DrawUtil.drawRoundedRect(x + 34.0, y + 13.8, 50.0, 70.0, 7.0, TonalScheme.withAlpha(s.surfaceLowest, Math.round(175 * alpha)));
            DrawUtil.drawRoundedOutline(x + 34.0, y + 13.8, 50.0, 70.0, 7.0, 0.85, TonalScheme.withAlpha(s.primary, Math.round(140 * alpha)));
            font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.isChinese() ? "角色预览" : "3D Model",
                    x + 59.0F, y + 43.8F, TonalScheme.withAlpha(s.onSurfaceVariant, Math.round(210 * alpha)),
                    false, FontAtlas.ALIGN_CENTER);

            // 2x2 Crafting grid + arrow + output slot
            font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.isChinese() ? "合成" : "Crafting",
                    x + 92.0F, y + 14.0F, TonalScheme.withAlpha(s.onSurfaceVariant, Math.round(230 * alpha)));
            for (int r = 0; r < 2; r++) {
                for (int c = 0; c < 2; c++) {
                    DrawUtil.drawRoundedRect(x + 92.8 + c * 18.0, y + 28.8 + r * 18.0, cell, cell, 3.8,
                            TonalScheme.withAlpha(s.onSurface, Math.round(26 * alpha)));
                    DrawUtil.drawRoundedOutline(x + 92.8 + c * 18.0, y + 28.8 + r * 18.0, cell, cell, 3.8, 0.65,
                            TonalScheme.withAlpha(s.outlineVariant, Math.round(72 * alpha)));
                }
            }
            drawCraftArrow(x + 131.0F, y + 46.0F, 12.0F, s.primary, alpha);
            DrawUtil.drawRoundedRect(x + 148.8, y + 37.8, cell, cell, 3.8, TonalScheme.withAlpha(s.primary, Math.round(52 * alpha)));
            DrawUtil.drawRoundedOutline(x + 148.8, y + 37.8, cell, cell, 3.8, 0.9, TonalScheme.withAlpha(s.primary, Math.round(210 * alpha)));

            // Divider + 9x3 main inventory + 9x1 hotbar
            DrawUtil.drawRect(x + 12.0, y + 88.5, w - 24.0, 0.75, TonalScheme.withAlpha(s.outlineVariant, Math.round(115 * alpha)));
            for (int r = 0; r < 4; r++) {
                float sy = y + 92.8F + r * 18.0F + (r == 3 ? 4.0F : 0.0F);
                for (int c = 0; c < 9; c++) {
                    float sx = x + 13.8F + c * 18.0F;
                    boolean hovered = (r == 3 && c == 0);
                    int fill = hovered
                            ? TonalScheme.withAlpha(s.primary, Math.round(78 * alpha))
                            : (r == 3 ? TonalScheme.withAlpha(s.surfaceHighest, Math.round(150 * alpha))
                                : TonalScheme.withAlpha(s.onSurface, Math.round(24 * alpha)));
                    DrawUtil.drawRoundedRect(sx, sy, cell, cell, 3.8, fill);
                    DrawUtil.drawRoundedOutline(sx, sy, cell, cell, 3.8, hovered ? 1.0 : 0.65,
                            hovered ? TonalScheme.withAlpha(s.primary, 235)
                                    : TonalScheme.withAlpha(s.outlineVariant, Math.round(68 * alpha)));
                }
            }
        }
    }

    @Override
    public void disable() {
        FloatingChestHud.clear();
        trackedGui = null;
    }

    @Override
    public void render(float partialTicks) {
        if (chests.getValue() && projectOnChest.getValue() && mc != null && mc.thePlayer != null) {
            FloatingChestHud.projectInWorld(mc);
        }
    }

    @Override
    public void draw() {
        if (!chests.getValue() || mc == null || mc.thePlayer == null) return;
        // Render 3D-projected floating loot card during ChestStealer Silent looting or linger fade-out
        if (mc.currentScreen == null && FloatingChestHud.isVisibleNow()) {
            FloatingChestHud.drawHud(mc);
        }
    }
}
