package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiScrollController;
import cn.sux1ng.client.gui.component.UiTextField;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Searchable Onyx Studio module visibility picker for {@code ArrayListMod}.
 * Lets users customize exactly which modules appear in ArrayList via search, category chips,
 * one-click batch presets (Show All / Hide All / Hide HUD / Hide Visuals / Active Only), and
 * animated per-module visibility toggles persisted in {@code ModConfig}.
 */
public class ArrayListFilterScreen extends GuiScreen {
    private static final int ROW_STRIDE = 30;
    private static final int CARD_H = 26;

    private final GuiScreen parent;
    private final UiTextField searchField = new UiTextField("", true);
    private final UiScrollController scroller = new UiScrollController();
    private final Map<Mod, UiAnim> toggleAnims = new IdentityHashMap<>();
    private final Map<Mod, UiAnim> hoverAnims = new IdentityHashMap<>();
    private Category selectedCategory; // null = All
    private boolean activeOnly;
    private long lastFrameNanos;

    public ArrayListFilterScreen(GuiScreen parent) {
        this.parent = parent;
        searchField.setMaxLength(80);
    }

    private int panelWidth() { return Math.min(596, width - 20); }
    private int left() { return (width - panelWidth()) / 2; }
    private int top() { return 14; }
    private int panelHeight() { return Math.max(220, height - 28); }
    private int bottom() { return top() + panelHeight() - 36; }

    private int columns() { return panelWidth() >= 450 ? 2 : 1; }

    private List<Mod> filteredModules() {
        List<Mod> result = new ArrayList<>();
        if (MeowClient.modManager == null) return result;
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (selectedCategory != null && mod.getCategory() != selectedCategory) continue;
            if (activeOnly && !mod.isEnable()) continue;
            if (!query.isEmpty()) {
                String raw = mod.getName().toLowerCase(Locale.ROOT);
                String loc = ClientLanguage.module(mod).toLowerCase(Locale.ROOT);
                if (!raw.contains(query) && !loc.contains(query)) continue;
            }
            result.add(mod);
        }
        return result;
    }

    private int countShownTotal() {
        if (MeowClient.modManager == null) return 0;
        int n = 0;
        for (Mod m : MeowClient.modManager.getMods()) {
            if (m.isShownInArrayList()) n++;
        }
        return n;
    }

    private int countAllTotal() {
        return MeowClient.modManager == null ? 0 : MeowClient.modManager.getMods().size();
    }

    @Override
    public void drawScreen(int mx, int my, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            MeowTheme.backdrop(width, height);

            int l = left(), t = top(), pw = panelWidth(), ph = panelHeight();
            DrawUtil.drawBloom(l + 16, t - 3, 150, 26, 14, 22,
                    TonalScheme.withAlpha(s.primary, s.dark ? 28 : 34));
            MeowTheme.glassPanel(l, t, pw, ph, 16);
            DrawUtil.roundedGradient(l + 20, t + 0.8, pw - 40, 1.3, 0.65,
                    TonalScheme.withAlpha(s.primary, 150),
                    TonalScheme.withAlpha(s.secondary, 130));

            // Header title + live shown count badge
            ClientIcons.filterList(l + 21, t + 17, s.primary);
            font.drawString(FontAtlas.TextStyle.SUBTITLE, ClientLanguage.ui("ArrayList Modules"),
                    l + 32, t + 11, s.onSurface);
            String badge = ClientLanguage.ui("Shown") + ": " + countShownTotal() + " / " + countAllTotal();
            int badgeW = Math.max(66, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 14);
            UiControls.pill(l + pw - badgeW - 14, t + 11, badgeW, 14, badge,
                    s.primaryContainer, s.onPrimaryContainer, TonalScheme.withAlpha(s.primary, 120));

            // Search bar
            searchField.setPlaceholder(ClientLanguage.ui("Search"));
            searchField.update(dt, mx, my, l + 14, t + 30, pw - 28, 22);
            searchField.draw(l + 14, t + 30, pw - 28, 22, mx, my);

            // Category filter pills (row 1: t + 57)
            int catY = t + 57;
            int cx = l + 14;
            int catMaxX = l + pw - 14;
            cx = drawCategoryChip(font, s, mx, my, cx, catY, catMaxX, null);
            for (Category cat : Category.values()) {
                cx = drawCategoryChip(font, s, mx, my, cx, catY, catMaxX, cat);
            }

            // Quick batch action bar (row 2: t + 76)
            int actY = t + 76;
            int ax = l + 14;
            ax = drawActionChip(font, s, mx, my, ax, actY, ClientLanguage.ui("Show all"), false);
            ax = drawActionChip(font, s, mx, my, ax, actY, ClientLanguage.ui("Hide all"), false);
            ax = drawActionChip(font, s, mx, my, ax, actY, ClientLanguage.ui("Hide HUD"), false);
            ax = drawActionChip(font, s, mx, my, ax, actY, ClientLanguage.ui("Hide visuals"), false);
            drawActionChip(font, s, mx, my, ax, actY, ClientLanguage.ui("Active only"), activeOnly);

            // Scrollable module grid
            List<Mod> mods = filteredModules();
            int cols = columns();
            int rows = (mods.size() + cols - 1) / cols;
            int listTop = t + 97;
            int listH = Math.max(24, bottom() - listTop);
            scroller.setBounds(listH, rows * ROW_STRIDE);
            scroller.update(dt);
            int scroll = scroller.intValue();

            int contentW = pw - 34;
            int colGap = 8;
            int cardW = cols == 2 ? (contentW - colGap) / 2 : contentW;

            try (UiClip clip = new UiClip(l + 12, listTop, pw - 26, listH)) {
                if (mods.isEmpty()) {
                    font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("No results"),
                            l + pw * 0.5f, listTop + 26, s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);
                } else {
                    for (int i = 0; i < mods.size(); i++) {
                        Mod mod = mods.get(i);
                        int col = i % cols;
                        int row = i / cols;
                        int cardX = l + 14 + col * (cardW + colGap);
                        int cardY = listTop + row * ROW_STRIDE - scroll;
                        if (cardY + CARD_H < listTop || cardY > listTop + listH) continue;

                        boolean shown = mod.isShownInArrayList();
                        boolean hovered = mx >= cardX && mx < cardX + cardW
                                && my >= Math.max(listTop, cardY) && my < Math.min(listTop + listH, cardY + CARD_H);
                        UiAnim tAnim = toggleAnims.computeIfAbsent(mod, k -> new UiAnim(shown ? 1f : 0f));
                        tAnim.to(shown ? 1f : 0f, 180f, UiEase.EMPHASIZED_DECELERATE);
                        tAnim.update(dt);
                        UiAnim hAnim = hoverAnims.computeIfAbsent(mod, k -> new UiAnim(0f));
                        hAnim.to(hovered ? 1f : 0f, 130f, UiEase.STANDARD);
                        hAnim.update(dt);
                        float tv = tAnim.value();
                        float hv = hAnim.value();

                        int bg = TonalScheme.mix(
                                TonalScheme.mix(s.surfaceLowest, s.surface, tv),
                                s.surfaceHigh, hv * 0.85f);
                        DrawUtil.drawRoundedRect(cardX, cardY, cardW, CARD_H, 8, bg);
                        DrawUtil.drawRoundedOutline(cardX, cardY, cardW, CARD_H, 8, 0.75,
                                shown ? TonalScheme.withAlpha(s.primary, Math.round(75 + 65 * hv))
                                        : TonalScheme.withAlpha(s.outlineVariant, 95));

                        // Live enabled status dot
                        DrawUtil.drawCircle(cardX + 10, cardY + CARD_H * 0.5, 2.4,
                                mod.isEnable() ? s.primary : TonalScheme.withAlpha(s.outline, 150));

                        // Module name + subtle category label
                        int nameMaxW = Math.max(24, cardW - 56);
                        font.drawString(font.trimStringToWidth(ClientLanguage.module(mod), nameMaxW),
                                cardX + 18, cardY + 3.5f,
                                shown ? s.onSurface : TonalScheme.withAlpha(s.onSurfaceVariant, 165));
                        String sub = ClientLanguage.category(mod.getCategory())
                                + (mod.isEnable() ? " · " + ClientLanguage.ui("ON") : "");
                        font.drawString(FontAtlas.TextStyle.CAPTION,
                                font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, sub, nameMaxW),
                                cardX + 18, cardY + 14.5f,
                                mod.isEnable() ? s.secondary : s.onSurfaceVariant);

                        // Animated M3 visibility toggle
                        MeowTheme.m3Toggle(cardX + cardW - 30, cardY + (CARD_H - 12) * 0.5, 22, 12, tv, hv, false);
                    }
                }
            }
            scroller.drawScrollbar(l + pw - 14, listTop, 2.5f,
                    mx >= l + pw - 18 && mx <= l + pw - 8 && my >= listTop && my < listTop + listH);

            // Footer: Reset + Back buttons
            int footerY = t + ph - 30;
            boolean resetHov = hit(mx, my, l + 14, footerY, 82, 22);
            DrawUtil.drawRoundedRect(l + 14, footerY, 82, 22, 11, resetHov ? s.surfaceHigh : s.surface);
            DrawUtil.drawRoundedOutline(l + 14, footerY, 82, 22, 11, 0.75, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Reset all"),
                    l + 55, font.centeredY(FontAtlas.TextStyle.CAPTION, footerY, 22), s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);

            boolean backHov = hit(mx, my, l + pw - 82, footerY, 68, 22);
            DrawUtil.drawRoundedRect(l + pw - 82, footerY, 68, 22, 11, backHov ? s.primaryContainer : s.surface);
            DrawUtil.drawRoundedOutline(l + pw - 82, footerY, 68, 22, 11, 0.8, backHov ? s.primary : s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Done"),
                    l + pw - 48, font.centeredY(footerY, 22),
                    backHov ? s.onPrimaryContainer : s.onSurface, false, FontAtlas.ALIGN_CENTER);
        }
    }

    private int drawCategoryChip(UiFont font, TonalScheme s, int mx, int my, int x, int y, int maxX, Category cat) {
        String label = cat == null ? ClientLanguage.ui("All") : ClientLanguage.category(cat);
        int w = Math.max(28, font.getStringWidth(FontAtlas.TextStyle.CAPTION, label) + 12);
        if (x + w > maxX) return x;
        boolean active = selectedCategory == cat;
        boolean hov = hit(mx, my, x, y, w, 14);
        UiControls.pill(x, y, w, 14, label,
                active ? s.primaryContainer : (hov ? s.surfaceHigh : s.surface),
                active ? s.onPrimaryContainer : s.onSurfaceVariant,
                active ? s.primary : 0);
        return x + w + 4;
    }

    private int drawActionChip(UiFont font, TonalScheme s, int mx, int my, int x, int y, String label, boolean active) {
        int w = Math.max(42, font.getStringWidth(FontAtlas.TextStyle.CAPTION, label) + 14);
        boolean hov = hit(mx, my, x, y, w, 15);
        UiControls.pill(x, y, w, 15, label,
                active ? s.primaryContainer : (hov ? s.surfaceHighest : s.surfaceLowest),
                active ? s.onPrimaryContainer : (hov ? s.primary : s.onSurfaceVariant),
                active ? s.primary : TonalScheme.withAlpha(s.outlineVariant, 130));
        return x + w + 5;
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) throws IOException {
        int l = left(), t = top(), pw = panelWidth(), ph = panelHeight();
        int footerY = t + ph - 30;

        if (button == 0 && hit(mx, my, l + pw - 82, footerY, 68, 22)) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (button == 0 && hit(mx, my, l + 14, footerY, 82, 22)) {
            if (MeowClient.modManager != null) {
                for (Mod m : MeowClient.modManager.getMods()) m.setShownInArrayList(true);
            }
            return;
        }
        if (searchField.mouseClicked(mx, my, button, l + 14, t + 30, pw - 28, 22)) {
            scroller.reset();
            return;
        }

        // Category filter chip clicks
        UiFont font = UiFont.get();
        int catY = t + 57;
        int cx = l + 14;
        int catMaxX = l + pw - 14;
        if (button == 0 && my >= catY && my < catY + 14) {
            int allW = Math.max(28, font.getStringWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("All")) + 12);
            if (mx >= cx && mx < cx + allW) {
                selectedCategory = null;
                scroller.reset();
                return;
            }
            cx += allW + 4;
            for (Category cat : Category.values()) {
                int w = Math.max(28, font.getStringWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.category(cat)) + 12);
                if (cx + w > catMaxX) break;
                if (mx >= cx && mx < cx + w) {
                    selectedCategory = cat;
                    scroller.reset();
                    return;
                }
                cx += w + 4;
            }
        }

        // Batch preset chip clicks
        int actY = t + 76;
        if (button == 0 && my >= actY && my < actY + 15) {
            String[] labels = {
                    ClientLanguage.ui("Show all"), ClientLanguage.ui("Hide all"),
                    ClientLanguage.ui("Hide HUD"), ClientLanguage.ui("Hide visuals"),
                    ClientLanguage.ui("Active only")
            };
            int ax = l + 14;
            for (int idx = 0; idx < labels.length; idx++) {
                int w = Math.max(42, font.getStringWidth(FontAtlas.TextStyle.CAPTION, labels[idx]) + 14);
                if (mx >= ax && mx < ax + w) {
                    applyBatchAction(idx);
                    return;
                }
                ax += w + 5;
            }
        }

        // Module grid card toggle click
        int listTop = t + 97;
        int listH = Math.max(24, bottom() - listTop);
        if (button == 0 && my >= listTop && my < listTop + listH && mx >= l + 14 && mx < l + pw - 18) {
            List<Mod> mods = filteredModules();
            int cols = columns();
            int contentW = pw - 34;
            int colGap = 8;
            int cardW = cols == 2 ? (contentW - colGap) / 2 : contentW;
            int row = (my - listTop + scroller.intValue()) / ROW_STRIDE;
            int col = cols == 2 ? ((mx - (l + 14)) >= cardW + colGap ? 1 : 0) : 0;
            int idx = row * cols + col;
            if (idx >= 0 && idx < mods.size()) {
                Mod m = mods.get(idx);
                m.setShownInArrayList(!m.isShownInArrayList());
            }
        }
    }

    private void applyBatchAction(int idx) {
        if (MeowClient.modManager == null) return;
        switch (idx) {
            case 0: // Show all in current filter
                for (Mod m : filteredModules()) m.setShownInArrayList(true);
                break;
            case 1: // Hide all in current filter
                for (Mod m : filteredModules()) m.setShownInArrayList(false);
                break;
            case 2: // Hide HUD & DRAW modules
                for (Mod m : MeowClient.modManager.getMods()) {
                    if (m.getCategory() == Category.HUD || m.getCategory() == Category.DRAW) {
                        m.setShownInArrayList(false);
                    }
                }
                break;
            case 3: // Hide RENDER modules
                for (Mod m : MeowClient.modManager.getMods()) {
                    if (m.getCategory() == Category.RENDER) {
                        m.setShownInArrayList(false);
                    }
                }
                break;
            case 4: // Toggle Active-only filter
                activeOnly = !activeOnly;
                scroller.reset();
                break;
            default:
                break;
        }
    }

    @Override
    protected void keyTyped(char character, int key) throws IOException {
        if (searchField.isFocused()) {
            String before = searchField.getText();
            searchField.keyTyped(character, key);
            if (!before.equals(searchField.getText())) scroller.reset();
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (key == Keyboard.KEY_UP) scroller.wheel(120, ROW_STRIDE);
        if (key == Keyboard.KEY_DOWN) scroller.wheel(-120, ROW_STRIDE);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) scroller.wheel(wheel, ROW_STRIDE * 2.5f);
    }

    @Override
    public void onGuiClosed() {
        searchField.setFocused(false);
        if (MeowClient.configManager != null) MeowClient.configManager.save();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
