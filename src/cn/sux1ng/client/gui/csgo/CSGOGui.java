package cn.sux1ng.client.gui.csgo;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.ClickGuiState;
import cn.sux1ng.client.gui.ClientSettingsScreen;
import cn.sux1ng.client.gui.ConfigProfilesScreen;
import cn.sux1ng.client.gui.HudEditorScreen;
import cn.sux1ng.client.gui.KeyBindingsScreen;
import cn.sux1ng.client.gui.ModuleSettings;
import cn.sux1ng.client.gui.SkinAvatar;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiScrollController;
import cn.sux1ng.client.gui.component.UiTextField;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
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
import cn.sux1ng.client.value.Value;
import cn.sux1ng.client.value.ValueGroup;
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
 * Redesigned "MeowClient Onyx Studio" windowed ClickGUI: luminous frosted-glass three-pane
 * workspace with prismatic rim highlight, multi-metadata NeoRaven module cards, unified glowing
 * inspector hero banner, quick tool shortcuts, favorites pinning, and persistent session state.
 */
public class CSGOGui extends GuiScreen {
    private int x, y, w, h, side, listWidth;
    private Category category = Category.COMBAT;
    private Mod selected;
    private boolean dragging;
    private int dragX, dragY;
    private boolean hasCustomPos;
    private boolean activeOnly;
    private boolean favoritesOnly;
    private boolean stateRestored;
    private float pendingSettingsScroll = -1f;
    private String pendingExpandedColor;
    private final ModuleSettings settings = new ModuleSettings();
    private final UiTextField searchField = new UiTextField("", true);
    private final UiScrollController listScroll = new UiScrollController();
    private final UiAnim openAnim = new UiAnim(0f);
    private final UiAnim pillY = new UiAnim(0f);
    private final UiAnim masterToggleAnim = new UiAnim(0f);
    private final Map<Mod, UiAnim> rowHover = new IdentityHashMap<>();
    private final Map<Mod, UiAnim> rowEnable = new IdentityHashMap<>();
    private final Map<Category, UiAnim> catHover = new IdentityHashMap<>();
    private long lastFrameNanos;
    private boolean initialized;

    @Override
    public void initGui() {
        if (!stateRestored) {
            restoreState();
        }
        w = Math.min(628, width - 16);
        h = Math.min(384, height - 16);
        side = w < 420 ? 68 : 118;
        listWidth = w < 420 ? 104 : 178;
        if (hasCustomPos) {
            x = Math.max(6, Math.min(Math.max(6, width - w - 6), x));
            y = Math.max(6, Math.min(Math.max(6, height - h - 6), y));
        } else {
            x = (width - w) / 2;
            y = (height - h) / 2;
        }
        searchField.setMaxLength(60);
        ensureSelection(modules());
        if (selected != null) {
            settings.select(selected);
            if (pendingExpandedColor != null) {
                settings.restoreExpandedColor(pendingExpandedColor);
                pendingExpandedColor = null;
            }
            settingsLayout();
            if (pendingSettingsScroll >= 0f) {
                settings.setScroll(pendingSettingsScroll);
                pendingSettingsScroll = -1f;
            }
        }
        if (!initialized) {
            initialized = true;
            if (Mouse.isCreated()) {
                openAnim.set(0.08f);
                openAnim.to(1f, 200f, UiEase.EMPHASIZED_DECELERATE);
            } else {
                openAnim.set(1f);
            }
            pillY.set(category.ordinal() * step());
            if (selected != null) masterToggleAnim.set(selected.isEnable() ? 1f : 0f);
        }
        lastFrameNanos = System.nanoTime();
    }

    public boolean isCapturingKeyboard() {
        return searchField.isFocused() || settings.isCapturingKeyboard();
    }

    /** Restores last category, selected module, scroll offsets, filter, and window placement. */
    public void restoreState() {
        stateRestored = true;
        favoritesOnly = ClickGuiState.windowFavoritesOnly();
        if (!ClickGuiState.hasWindowState()) return;
        category = ClickGuiState.windowCategory();
        activeOnly = ClickGuiState.windowActiveOnly();
        String modName = ClickGuiState.windowSelectedMod();
        Mod restored = (modName != null && MeowClient.modManager != null)
                ? MeowClient.modManager.getByName(modName) : null;
        if (restored != null) {
            selected = restored;
            if (restored.getCategory() != null) category = restored.getCategory();
            settings.select(restored);
            pendingExpandedColor = ClickGuiState.windowExpandedColor();
            pendingSettingsScroll = ClickGuiState.windowSettingsScroll();
            masterToggleAnim.set(restored.isEnable() ? 1f : 0f);
        }
        listScroll.jumpTo(ClickGuiState.windowListScroll());
        if (ClickGuiState.hasWindowPos()) {
            hasCustomPos = true;
            x = ClickGuiState.windowX();
            y = ClickGuiState.windowY();
        }
    }

    /** Captures current browsing/editing context so reopening ClickGUI resumes right here. */
    public void captureState() {
        ClickGuiState.setWindowFavoritesOnly(favoritesOnly);
        ClickGuiState.captureWindow(
                category, selected, activeOnly,
                listScroll.target(), settings.scrollValue(), settings.expandedColorName(),
                hasCustomPos, x, y);
    }

    private List<ModuleMatch> modules() {
        List<ModuleMatch> favResults = new ArrayList<>();
        List<ModuleMatch> results = new ArrayList<>();
        List<ModuleMatch> settingMatches = new ArrayList<>();
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (activeOnly && !mod.isEnable()) continue;
            boolean fav = ClickGuiState.isFavorite(mod);
            if (favoritesOnly && !fav) continue;
            if (query.isEmpty()) {
                if (favoritesOnly || mod.getCategory() == category) {
                    (fav ? favResults : results).add(new ModuleMatch(mod, null));
                }
            } else if (matches(mod.getName(), query) || matches(ClientLanguage.module(mod), query)) {
                (fav ? favResults : results).add(new ModuleMatch(mod, null));
            } else {
                String label = matchingSetting(mod.getValues(), query);
                if (label != null) settingMatches.add(new ModuleMatch(mod, label));
            }
        }
        favResults.addAll(results);
        favResults.addAll(settingMatches);
        return favResults;
    }

    private static String matchingSetting(List<? extends Value> values, String query) {
        for (Value<?> value : values) {
            if (!value.isVisible()) continue;
            String label = ClientLanguage.value(value);
            if (matches(label, query) || matches(value.getName(), query)) return label;
            if (value instanceof ValueGroup) {
                String match = matchingSetting(((ValueGroup) value).getChildren(), query);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static boolean matches(String label, String query) {
        return label.toLowerCase(Locale.ROOT).contains(query);
    }

    private void ensureSelection(List<ModuleMatch> mods) {
        for (ModuleMatch match : mods) {
            if (match.module == selected) return;
        }
        selected = mods.isEmpty() ? null : mods.get(0).module;
        settings.select(selected);
        if (selected != null) masterToggleAnim.set(selected.isEnable() ? 1f : 0f);
    }

    private int enabledCount(Category cat) {
        int count = 0;
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (mod.getCategory() == cat && mod.isEnable()) count++;
        }
        return count;
    }

    private int totalEnabledCount() {
        int count = 0;
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (mod.isEnable()) count++;
        }
        return count;
    }

    private int step() {
        return Math.max(16, Math.min(29, (h - 99) / Category.values().length));
    }

    private boolean isCompact() {
        return side < 90;
    }

    private int rowStride() {
        return isCompact() ? 31 : 35;
    }

    private int cardHeight() {
        return isCompact() ? 28 : 32;
    }

    private void settingsLayout() {
        settings.layout(x + side + listWidth + 14, y + 84, w - side - listWidth - 24, h - 94);
    }

    @Override
    public void drawScreen(int mx, int my, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;
        openAnim.update(dt);
        float targetPillY = category.ordinal() * step();
        if (!Mouse.isCreated()) {
            pillY.set(targetPillY);
        } else {
            pillY.to(targetPillY, 220f, UiEase.EMPHASIZED_DECELERATE);
            pillY.update(dt);
        }
        listScroll.update(dt);

        if (dragging) {
            x = Math.max(6, Math.min(width - w - 6, mx - dragX));
            y = Math.max(6, Math.min(height - h - 6, my - dragY));
            hasCustomPos = true;
        }

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont f = UiFont.get();
            boolean compactSide = isCompact();

            MeowTheme.clickGuiBackdrop(width, height);

            float open = openAnim.value();
            if (open < 0.999f) {
                float scale = 0.95f + 0.05f * open;
                float cx = x + w * 0.5f;
                float cy = y + h * 0.5f;
                frame.list().pushAlpha(open);
                frame.list().pushTransform(cx * (1f - scale), cy * (1f - scale), scale, scale);
            }

            // ==================== 0. Luminous Acrylic Frosted Glass Window Shell ====================
            DrawUtil.drawBloom(x + 14, y - 4, 140, 32, 16, 26,
                    TonalScheme.withAlpha(s.primary, s.dark ? 28 : 34));
            DrawUtil.drawBloom(x + w - 160, y + h - 26, 150, 30, 15, 24,
                    TonalScheme.withAlpha(s.secondary, s.dark ? 22 : 28));
            MeowTheme.clickGuiGlass(x, y, w, h, 16);

            // Prismatic specular highlight along top window rim
            DrawUtil.roundedGradient(x + 20, y + 0.8, w - 40, 1.3, 0.65,
                    TonalScheme.withAlpha(s.primary, s.dark ? 160 : 128),
                    TonalScheme.withAlpha(s.secondary, s.dark ? 138 : 108));

            // ==================== 1. Frosted Navigation Sidebar Rail ====================
            DrawUtil.roundedGradientVertical(x + 6, y + 6, side - 6, h - 12, 12,
                    MeowTheme.glassSurface(TonalScheme.withAlpha(s.surfaceLowest, s.dark ? 222 : 242), 96, 126),
                    MeowTheme.glassSurface(TonalScheme.withAlpha(s.surfaceDim, s.dark ? 236 : 248), 118, 148));
            DrawUtil.drawRoundedOutline(x + 6, y + 6, side - 6, h - 12, 12, 0.75,
                    TonalScheme.withAlpha(s.frostBorder, s.dark ? 68 : 105));

            // Brand Crest Header
            int titleX = x + (compactSide ? 13 : 16);
            if (!compactSide) {
                DrawUtil.drawCircle(titleX + 3.5, y + 19.5, 5.2, TonalScheme.withAlpha(s.primary, 48));
                DrawUtil.drawCircle(titleX + 3.5, y + 19.5, 2.8, s.primary);
                f.drawString(FontAtlas.TextStyle.SUBTITLE,
                        f.trimStringToWidth(FontAtlas.TextStyle.SUBTITLE, MeowClient.NAME, side - 32),
                        titleX + 11, y + 14, s.onSurface);
            } else {
                f.drawString(FontAtlas.TextStyle.SUBTITLE,
                        f.trimStringToWidth(FontAtlas.TextStyle.SUBTITLE, "Meow", side - 16),
                        titleX, y + 14, s.onSurface);
            }

            // Live active module count chip
            if (!compactSide) {
                String activeBadge = totalEnabledCount() + " " + ClientLanguage.ui("ON");
                int abW = Math.min(side - 24, Math.max(30, f.getStringWidth(FontAtlas.TextStyle.CAPTION, activeBadge) + 12));
                UiControls.pill(titleX, y + 30, abW, 12, activeBadge,
                        TonalScheme.withAlpha(s.surfaceHigh, 210), s.secondary,
                        TonalScheme.withAlpha(s.outlineVariant, 120));
            }

            // Category Navigation Rail (exact Y stride preserved for tests)
            int catStartY = y + 50;
            int catStep = step();
            int catH = catStep - 3;
            boolean showCategorySelection = searchField.getText().trim().isEmpty() && !favoritesOnly;

            if (showCategorySelection) {
                float py = catStartY + pillY.value();
                DrawUtil.drawBloom(x + 10, py + 2, side - 14, catH - 4, 8, 9,
                        TonalScheme.withAlpha(s.primary, s.dark ? 32 : 24));
                DrawUtil.roundedGradient(x + 9, py, side - 12, catH, 9,
                        s.primaryContainer,
                        DrawUtil.blend(s.primaryContainer, s.secondaryContainer, 0.35f));
                DrawUtil.drawRoundedOutline(x + 9, py, side - 12, catH, 9, 0.75,
                        TonalScheme.withAlpha(s.primary, 130));
                DrawUtil.drawRoundedRect(x + 10, py + (catH - 12) * 0.5, 2.5, 12, 1.25, s.primary);
            }

            int cy = catStartY;
            for (Category entry : Category.values()) {
                boolean active = showCategorySelection && category == entry;
                boolean hover = hit(mx, my, x + 9, cy, side - 12, catH);
                UiAnim ca = catHover.computeIfAbsent(entry, k -> new UiAnim(0f));
                ca.to(hover ? 1f : 0f, 130f, UiEase.STANDARD);
                ca.update(dt);
                if (!active && ca.value() > 0.01f) {
                    DrawUtil.drawRoundedRect(x + 9, cy, side - 12, catH, 9,
                            TonalScheme.withAlpha(s.onSurface, Math.round(18 * ca.value())));
                }
                int iconX = x + (compactSide ? 19 : 23);
                int labelX = x + (compactSide ? 30 : 35);
                int centerY = cy + catH / 2;
                ClientIcons.category(entry, iconX, centerY, active ? s.primary : (hover ? s.onSurface : s.onSurfaceVariant));
                int activeCount = enabledCount(entry);
                int badgeReserve = (!compactSide && activeCount > 0) ? 20 : 6;
                f.drawString(f.trimStringToWidth(ClientLanguage.category(entry), Math.max(12, side - (labelX - x) - badgeReserve)),
                        labelX, f.centeredY(cy, catH),
                        active ? s.onPrimaryContainer : (hover ? s.onSurface : s.onSurfaceVariant));
                if (!compactSide && activeCount > 0) {
                    String badge = String.valueOf(activeCount);
                    UiControls.pill(x + side - 21, cy + (catH - 12) * 0.5f, 15, 12, badge,
                            active ? s.primary : TonalScheme.withAlpha(s.surfaceHigh, 220),
                            active ? s.onPrimary : s.primary, 0);
                }
                cy += catStep;
            }

            // Bottom Frosted Profile & Quick-Tools Capsule
            int avatarX = x + side / 2;
            int avatarY = y + h - 27;
            String bottomTip = null;
            if (!compactSide) {
                DrawUtil.drawRoundedRect(x + 10, avatarY - 17, side - 14, 34, 11,
                        MeowTheme.glassSurface(TonalScheme.withAlpha(s.surface, s.dark ? 195 : 225), 110, 146));
                DrawUtil.drawRoundedOutline(x + 10, avatarY - 17, side - 14, 34, 11, 0.75,
                        TonalScheme.withAlpha(s.frostBorder, s.dark ? 72 : 110));

                int hudBtnX = x + 24;
                int profBtnX = x + side - 20;
                boolean hudHov = ClientIcons.hit(mx, my, hudBtnX, avatarY, 11);
                boolean profHov = ClientIcons.hit(mx, my, profBtnX, avatarY, 11);
                DrawUtil.drawCircle(hudBtnX, avatarY, 10, hudHov ? s.primaryContainer : s.surfaceHigh);
                ClientIcons.brush(hudBtnX, avatarY, hudHov ? s.primary : s.onSurfaceVariant);
                DrawUtil.drawCircle(profBtnX, avatarY, 10, profHov ? s.primaryContainer : s.surfaceHigh);
                ClientIcons.profiles(profBtnX, avatarY, profHov ? s.primary : s.onSurfaceVariant);
                if (hudHov) bottomTip = ClientLanguage.ui("HUD editor");
                else if (profHov) bottomTip = ClientLanguage.ui("Config Profiles");
            }
            boolean avatarHover = SkinAvatar.hit(mx, my, avatarX, avatarY, 15);
            if (avatarHover) {
                DrawUtil.drawCircle(avatarX, avatarY, 16.5, TonalScheme.withAlpha(s.primary, 55));
                bottomTip = ClientLanguage.ui("ClientSetting");
            }
            SkinAvatar.draw(mc, avatarX, avatarY, 13, avatarHover);

            // ==================== 2. Module Browser Column ====================
            int listX = x + side + 10;
            int listInnerW = listWidth - 14;
            DrawUtil.drawRoundedRect(listX - 4, y + 7, listInnerW + 8, h - 14, 11,
                    MeowTheme.glassSurface(TonalScheme.withAlpha(s.surfaceLowest, s.dark ? 135 : 170), 56, 82));
            DrawUtil.drawRoundedOutline(listX - 4, y + 7, listInnerW + 8, h - 14, 11, 0.65,
                    TonalScheme.withAlpha(s.frostBorder, s.dark ? 58 : 88));

            searchField.setPlaceholder(ClientLanguage.ui("Search"));
            searchField.update(dt, mx, my, listX, y + 12, listInnerW, 24);
            searchField.draw(listX, y + 12, listInnerW, 24, mx, my);

            // Header bar: category label + ★ Favorites chip + ON filter chip
            List<ModuleMatch> mods = modules();
            ensureSelection(mods);
            String filterLabel = activeOnly ? ClientLanguage.ui("ON") : String.valueOf(mods.size());
            int chipW = Math.max(24, f.getStringWidth(FontAtlas.TextStyle.CAPTION, filterLabel) + 12);
            int chipX = listX + listInnerW - chipW;
            boolean chipHover = hit(mx, my, chipX, y + 38, chipW, 12);
            int favChipW = 18;
            int favChipX = chipX - favChipW - 4;
            boolean favChipHover = hit(mx, my, favChipX, y + 38, favChipW, 12);
            String subHeader = searchField.getText().trim().isEmpty()
                    ? (favoritesOnly ? ClientLanguage.ui("Favorites") : ClientLanguage.category(category))
                    : ClientLanguage.ui("MODULES");
            f.drawString(FontAtlas.TextStyle.CAPTION,
                    f.trimStringToWidth(FontAtlas.TextStyle.CAPTION, subHeader, Math.max(16, favChipX - listX - 4)),
                    listX + 2, y + 40, s.onSurfaceVariant);
            DrawUtil.drawRoundedRect(favChipX, y + 38, favChipW, 12, 6,
                    favoritesOnly ? s.primaryContainer : (favChipHover ? s.surfaceHighest : s.surface));
            if (favoritesOnly) {
                DrawUtil.drawRoundedOutline(favChipX, y + 38, favChipW, 12, 6, 0.75, s.primary);
            }
            ClientIcons.star(favChipX + favChipW * 0.5, y + 44, 3.6, favoritesOnly,
                    favoritesOnly ? 0xFFFFD278 : (favChipHover ? s.primary : s.onSurfaceVariant));
            UiControls.pill(chipX, y + 38, chipW, 12, filterLabel,
                    activeOnly ? s.primaryContainer : (chipHover ? s.surfaceHighest : s.surface),
                    activeOnly ? s.onPrimaryContainer : s.onSurfaceVariant,
                    activeOnly ? s.primary : 0);

            int listTop = y + 53;
            int visible = Math.max(20, h - 63);
            int stride = rowStride();
            int cardH = cardHeight();
            listScroll.setBounds(visible, mods.size() * stride);
            if (selected != null) settingsLayout();

            if (Mouse.isCreated()) {
                int wheel = Mouse.getDWheel();
                if (hit(mx, my, listX, listTop, listWidth - 10, visible)) {
                    listScroll.wheel(wheel, stride);
                } else if (hit(mx, my, x + side + listWidth, y + 84, w - side - listWidth, h - 94)) {
                    settings.wheel(wheel);
                }
            }

            int curScroll = listScroll.intValue();
            int cardW = listScroll.isScrollable() ? listInnerW - 6 : listInnerW;
            Mod hoveredRowMod = null;
            try (UiClip clip = new UiClip(listX, listTop, listInnerW, visible)) {
                for (int i = 0; i < mods.size(); i++) {
                    ModuleMatch match = mods.get(i);
                    Mod mod = match.module;
                    int top = listTop + i * stride - curScroll;
                    if (top + cardH < listTop || top > listTop + visible) continue;
                    boolean sel = selected == mod;
                    boolean hover = hit(mx, my, listX, top, cardW, cardH) && my >= listTop && my < listTop + visible;
                    if (hover) hoveredRowMod = mod;
                    UiAnim ha = rowHover.computeIfAbsent(mod, k -> new UiAnim(0f));
                    ha.to(hover ? 1f : 0f, 130f, UiEase.STANDARD);
                    ha.update(dt);
                    UiAnim ea = rowEnable.computeIfAbsent(mod, k -> new UiAnim(mod.isEnable() ? 1f : 0f));
                    ea.to(mod.isEnable() ? 1f : 0f, 180f, UiEase.EMPHASIZED_DECELERATE);
                    ea.update(dt);
                    float en = ea.value();

                    // Multi-layered frosted card surface
                    if (sel) {
                        DrawUtil.roundedGradient(listX, top, cardW, cardH, 9,
                                MeowTheme.glassSurface(s.primaryContainer, 178, 210),
                                MeowTheme.glassSurface(DrawUtil.blend(s.primaryContainer, s.surfaceHigh, 0.55f), 156, 192));
                        DrawUtil.drawRoundedOutline(listX, top, cardW, cardH, 9, 0.95,
                                TonalScheme.withAlpha(s.primary, 195));
                    } else {
                        int baseBg = TonalScheme.mix(s.surface, TonalScheme.mix(s.surface, s.primaryContainer, 0.38f), en);
                        int cardBg = TonalScheme.mix(baseBg, s.surfaceHigh, ha.value() * 0.85f);
                        int topA = Math.round(96 + 34 * en + 28 * ha.value());
                        int botA = Math.round(80 + 30 * en + 24 * ha.value());
                        DrawUtil.roundedGradientVertical(listX, top, cardW, cardH, 9,
                                MeowTheme.glassSurface(cardBg, topA, topA + 38),
                                MeowTheme.glassSurface(TonalScheme.mix(cardBg, s.surfaceLow, 0.35f), botA, botA + 36));
                        DrawUtil.drawRoundedOutline(listX, top, cardW, cardH, 9, 0.75,
                                en > 0.1f ? TonalScheme.withAlpha(s.primary, Math.round(88 + 45 * ha.value()))
                                        : TonalScheme.withAlpha(s.frostBorder, s.dark ? 54 : 88));
                    }
                    if (en > 0.05f) {
                        float barH = (cardH - 12) * en;
                        DrawUtil.drawRoundedRect(listX + 2.2, top + (cardH - barH) * 0.5, 2.3, barH, 1.15, s.primary);
                    }

                    boolean fav = ClickGuiState.isFavorite(mod);
                    int rightControlsW = compactSide ? (fav ? 30 : 20) : (fav ? 40 : 30);
                    int labelW = Math.max(20, cardW - rightControlsW - 9);
                    int labelColor = sel ? s.onPrimaryContainer
                            : (mod.isEnable() ? s.onSurface : TonalScheme.mix(s.onSurface, s.onSurfaceVariant, 0.38f));

                    // Secondary metadata line (matched setting / active suffix / keybind)
                    String meta = match.settingLabel;
                    if (meta == null && !compactSide) {
                        String suf = mod.getSuffix();
                        String keyName = mod.getKey() != 0 ? Keyboard.getKeyName(mod.getKey()) : null;
                        if (suf != null && !suf.isEmpty() && keyName != null) {
                            meta = ClientLanguage.option(suf) + " · " + keyName;
                        } else if (suf != null && !suf.isEmpty()) {
                            meta = ClientLanguage.option(suf);
                        } else if (keyName != null) {
                            meta = "[" + keyName + "]";
                        }
                    }

                    if (meta != null) {
                        f.drawString(f.trimStringToWidth(ClientLanguage.module(mod), labelW),
                                listX + 9, top + (compactSide ? 3.5f : 5.5f), labelColor);
                        f.drawString(FontAtlas.TextStyle.CAPTION,
                                f.trimStringToWidth(FontAtlas.TextStyle.CAPTION, meta, labelW),
                                listX + 9, top + (compactSide ? 16f : 18.5f),
                                match.settingLabel != null ? s.secondary
                                        : (sel ? TonalScheme.withAlpha(s.onPrimaryContainer, 185) : s.onSurfaceVariant));
                    } else {
                        f.drawString(f.trimStringToWidth(ClientLanguage.module(mod), labelW),
                                listX + 9, f.centeredY(top, cardH), labelColor);
                    }

                    // Favorite star + sleek right toggle indicator
                    float midY = top + cardH * 0.5f;
                    if (compactSide) {
                        float dotX = listX + cardW - 10f;
                        if (fav) ClientIcons.star(dotX - 10f, midY, 3.0, true, 0xFFFFD278);
                        if (en > 0.1f) {
                            DrawUtil.drawCircle(dotX, midY, 4.8, TonalScheme.withAlpha(s.primary, Math.round(52 * en)));
                            DrawUtil.drawCircle(dotX, midY, 2.8, s.primary);
                        } else {
                            DrawUtil.drawCircle(dotX, midY, 2.6, s.outline);
                        }
                    } else {
                        float swX = listX + cardW - 24f;
                        if (fav) ClientIcons.star(swX - 8.5f, midY, 3.1, true, 0xFFFFD278);
                        MeowTheme.m3Toggle(swX, midY - 4.5, 18, 9, en, hover ? 0.8f : 0f, false);
                    }
                }
            }
            listScroll.drawScrollbar(listX + listInnerW - 3, listTop, 2.5f,
                    hit(mx, my, listX + listInnerW - 6, listTop, 8, visible));

            // ==================== 3. Detail Inspector Column ====================
            int detailX = x + side + listWidth + 14;
            int detailW = w - side - listWidth - 24;
            if (selected != null) {
                boolean enabled = selected.isEnable();
                masterToggleAnim.to(enabled ? 1f : 0f, 190f, UiEase.EMPHASIZED_DECELERATE);
                masterToggleAnim.update(dt);
                float men = masterToggleAnim.value();

                // Unified Elevated Frosted Hero Banner Card (y + 10 .. y + 77)
                int heroTop = MeowTheme.glassSurface(TonalScheme.mix(s.surface, s.primaryContainer, men * 0.72f), 132, 168);
                int heroBot = MeowTheme.glassSurface(TonalScheme.mix(s.surfaceLow, s.surfaceHigh, men * 0.55f), 112, 150);
                if (men > 0.08f) {
                    DrawUtil.drawBloom(detailX + 6, y + 12, detailW - 12, 34, 10, 14,
                            TonalScheme.withAlpha(s.primary, Math.round(28 * men)));
                }
                DrawUtil.roundedGradientVertical(detailX, y + 10, detailW, 67, 12, heroTop, heroBot);
                DrawUtil.drawRoundedOutline(detailX, y + 10, detailW, 67, 12, 0.9,
                        TonalScheme.mix(TonalScheme.withAlpha(s.frostBorder, s.dark ? 74 : 112),
                                TonalScheme.withAlpha(s.primary, 180), men));

                // Top Row inside Hero Banner: Icon badge + Title/Description + Quick Actions
                DrawUtil.roundedGradient(detailX + 8, y + 16, 26, 26, 8,
                        s.primaryContainer,
                        DrawUtil.blend(s.primaryContainer, s.secondaryContainer, 0.4f));
                DrawUtil.drawRoundedOutline(detailX + 8, y + 16, 26, 26, 8, 0.75,
                        TonalScheme.withAlpha(s.primary, 120));
                ClientIcons.category(selected.getCategory(), detailX + 21, y + 29, s.primary);

                // Right-aligned Favorite ★ + ArrayList Eye + Keybindings shortcut buttons
                int favBtnX = detailX + detailW - 26;
                int favBtnY = y + 17;
                boolean selFav = ClickGuiState.isFavorite(selected);
                boolean favBtnHov = hit(mx, my, favBtnX, favBtnY, 20, 20);
                DrawUtil.drawRoundedRect(favBtnX, favBtnY, 20, 20, 7,
                        selFav ? s.primaryContainer : (favBtnHov ? s.surfaceHigh : TonalScheme.withAlpha(s.surfaceLowest, 175)));
                DrawUtil.drawRoundedOutline(favBtnX, favBtnY, 20, 20, 7, 0.75,
                        selFav ? TonalScheme.withAlpha(0xFFFFD278, 175) : TonalScheme.withAlpha(s.outlineVariant, 120));
                ClientIcons.star(favBtnX + 10, favBtnY + 10, 4.4, selFav,
                        selFav ? 0xFFFFD278 : (favBtnHov ? s.primary : s.onSurfaceVariant));

                int headerRightReserve = 66;
                if (!compactSide && detailW >= 210) {
                    int eyeBtnX = favBtnX - 24;
                    boolean eyeShown = selected.isShownInArrayList();
                    boolean eyeHov = hit(mx, my, eyeBtnX, favBtnY, 20, 20);
                    DrawUtil.drawRoundedRect(eyeBtnX, favBtnY, 20, 20, 7,
                            eyeShown ? (eyeHov ? s.primaryContainer : TonalScheme.withAlpha(s.surfaceLowest, 175))
                                    : TonalScheme.withAlpha(s.surfaceLowest, 130));
                    DrawUtil.drawRoundedOutline(eyeBtnX, favBtnY, 20, 20, 7, 0.75,
                            eyeHov ? s.primary : (eyeShown ? TonalScheme.withAlpha(s.outlineVariant, 120)
                                    : TonalScheme.withAlpha(s.error, 140)));
                    ClientIcons.eye(eyeBtnX + 10, favBtnY + 10, eyeShown,
                            eyeShown ? (eyeHov ? s.primary : s.onSurfaceVariant) : s.error);
                    if (eyeHov) {
                        bottomTip = ClientLanguage.ui(eyeShown ? "Shown in ArrayList" : "Hidden in ArrayList");
                    }

                    int kbBtnX = eyeBtnX - 24;
                    boolean kbHov = hit(mx, my, kbBtnX, favBtnY, 20, 20);
                    DrawUtil.drawRoundedRect(kbBtnX, favBtnY, 20, 20, 7,
                            kbHov ? s.primaryContainer : TonalScheme.withAlpha(s.surfaceLowest, 175));
                    DrawUtil.drawRoundedOutline(kbBtnX, favBtnY, 20, 20, 7, 0.75,
                            kbHov ? s.primary : TonalScheme.withAlpha(s.outlineVariant, 120));
                    ClientIcons.keyboard(kbBtnX + 10, favBtnY + 10, kbHov ? s.primary : s.onSurfaceVariant);
                    if (kbHov) bottomTip = ClientLanguage.ui("Key bindings");
                    headerRightReserve = 114;
                }

                int headerW = Math.max(20, detailW - headerRightReserve);
                f.drawString(FontAtlas.TextStyle.TITLE,
                        f.trimStringToWidth(FontAtlas.TextStyle.TITLE, ClientLanguage.module(selected), headerW),
                        detailX + 41, y + 15, s.onSurface);
                String desc = ClientLanguage.description(selected);
                String subtitle = desc.isEmpty() ? ClientLanguage.category(selected.getCategory()) : desc;
                f.drawString(FontAtlas.TextStyle.CAPTION,
                        f.trimStringToWidth(FontAtlas.TextStyle.CAPTION, subtitle, headerW),
                        detailX + 41, y + 32, s.onSurfaceVariant);

                // Integrated Master Power Strip inside Hero Banner (y + 46 .. y + 73)
                boolean toggleHover = hit(mx, my, detailX, y + 46, detailW, 28);
                int stripBg = TonalScheme.mix(
                        MeowTheme.glassSurface(TonalScheme.withAlpha(s.surfaceLowest, s.dark ? 160 : 205), 118, 152),
                        MeowTheme.glassSurface(TonalScheme.withAlpha(s.primaryContainer, s.dark ? 215 : 230), 178, 206),
                        men);
                if (toggleHover) {
                    stripBg = TonalScheme.mix(stripBg, s.surfaceHigh, 0.35f);
                }
                DrawUtil.drawRoundedRect(detailX + 6, y + 47, detailW - 12, 24, 8, stripBg);
                DrawUtil.drawCircle(detailX + 16, y + 59, 3.0,
                        TonalScheme.mix(s.outline, s.primary, men));
                if (men > 0.1f) {
                    DrawUtil.drawCircle(detailX + 16, y + 59, 5.5,
                            TonalScheme.withAlpha(s.primary, Math.round(52 * men)));
                }
                String stateLabel = ClientLanguage.ui(enabled ? "Enabled" : "Disabled");
                f.drawString(f.trimStringToWidth(stateLabel, Math.max(24, detailW - 76)),
                        detailX + 25, f.centeredY(y + 47, 24),
                        enabled ? s.onPrimaryContainer : s.onSurfaceVariant);
                if (!compactSide && selected.getKey() != 0) {
                    String kBadge = Keyboard.getKeyName(selected.getKey());
                    int kw = Math.max(22, f.getStringWidth(FontAtlas.TextStyle.CAPTION, kBadge) + 10);
                    UiControls.pill(detailX + detailW - 44 - kw, y + 53, kw, 12, kBadge,
                            TonalScheme.withAlpha(s.surfaceHighest, 210), s.onSurfaceVariant, 0);
                }
                MeowTheme.m3Toggle(detailX + detailW - 38, y + 52, 26, 14, men, toggleHover ? 1f : 0f, false);

                settings.draw(mx, my);
            } else {
                f.drawString(FontAtlas.TextStyle.SUBTITLE, ClientLanguage.ui("No results"),
                        detailX + 8, y + 54, s.onSurfaceVariant);
            }

            // Contextual bottom floating pill tooltip
            String tipText = bottomTip;
            if (tipText == null && hoveredRowMod != null && hoveredRowMod != selected && !settings.hasOpenMenu()) {
                String desc = ClientLanguage.description(hoveredRowMod);
                if (!desc.isEmpty()) {
                    tipText = ClientLanguage.module(hoveredRowMod) + " · " + desc;
                }
            }
            if (tipText != null && !tipText.isEmpty()) {
                int maxTipW = Math.min(w - 28, 380);
                String trimmedTip = f.trimStringToWidth(FontAtlas.TextStyle.CAPTION, tipText, maxTipW - 18);
                int tipW = f.getStringWidth(FontAtlas.TextStyle.CAPTION, trimmedTip) + 18;
                int tipX = Math.max(8, Math.min(width - tipW - 8, x + (w - tipW) / 2));
                int tipY = Math.min(height - 20, y + h + 6);
                UiControls.pill(tipX, tipY, tipW, 15, trimmedTip,
                        TonalScheme.withAlpha(s.surfaceHigh, 242), s.onSurface, s.outlineVariant);
            }

            if (open < 0.999f) {
                frame.list().popTransform();
                frame.list().popAlpha();
            }
        }
        super.drawScreen(mx, my, partialTicks);
    }

    @Override
    public void mouseClicked(int mx, int my, int button) throws IOException {
        if (settings.hasOpenMenu()) {
            String prevStyle = ClickGUIMod.style.getValue();
            settingsLayout();
            if (settings.clickOpenMenu(mx, my, button)) {
                captureState();
                if (selected instanceof ClickGUIMod && !prevStyle.equals(ClickGUIMod.style.getValue())
                        && ClickGUIMod.style.is("Dropdown") && mc != null && MeowClient.clickGUI != null) {
                    mc.displayGuiScreen(MeowClient.clickGUI);
                }
                return;
            }
        }
        settings.blur();

        int avatarX = x + side / 2;
        int avatarY = y + h - 27;
        if (button == 0 && SkinAvatar.hit(mx, my, avatarX, avatarY, 15)) {
            mc.displayGuiScreen(new ClientSettingsScreen(this));
            return;
        }
        if (button == 0 && !isCompact()) {
            if (ClientIcons.hit(mx, my, x + 24, avatarY, 11)) {
                mc.displayGuiScreen(new HudEditorScreen(this));
                return;
            }
            if (ClientIcons.hit(mx, my, x + side - 20, avatarY, 11)) {
                mc.displayGuiScreen(new ConfigProfilesScreen(this));
                return;
            }
        }

        int listX = x + side + 10;
        int listInnerW = listWidth - 14;
        String beforeSearch = searchField.getText();
        if (searchField.mouseClicked(mx, my, button, listX, y + 12, listInnerW, 24)) {
            if (!beforeSearch.equals(searchField.getText())) {
                listScroll.reset();
                ensureSelection(modules());
            }
            return;
        }

        // Favorites & Active-only filter chips
        List<ModuleMatch> mods = modules();
        String filterLabel = activeOnly ? ClientLanguage.ui("ON") : String.valueOf(mods.size());
        int chipW = Math.max(24, UiFont.get().getStringWidth(FontAtlas.TextStyle.CAPTION, filterLabel) + 12);
        int chipX = listX + listInnerW - chipW;
        int favChipW = 18;
        int favChipX = chipX - favChipW - 4;
        if (button == 0 && hit(mx, my, favChipX, y + 38, favChipW, 12)) {
            favoritesOnly = !favoritesOnly;
            listScroll.reset();
            ensureSelection(modules());
            captureState();
            return;
        }
        if (button == 0 && hit(mx, my, chipX, y + 38, chipW, 12)) {
            activeOnly = !activeOnly;
            listScroll.reset();
            ensureSelection(modules());
            return;
        }

        // Detail inspector hero quick buttons (checked before top window drag strip)
        int detailX = x + side + listWidth + 14;
        int detailW = w - side - listWidth - 24;
        int favBtnX = detailX + detailW - 26;
        int favBtnY = y + 17;
        if (button == 0 && selected != null && hit(mx, my, favBtnX, favBtnY, 20, 20)) {
            ClickGuiState.toggleFavorite(selected);
            captureState();
            return;
        }
        if (button == 0 && selected != null && !isCompact() && detailW >= 210) {
            if (hit(mx, my, favBtnX - 24, favBtnY, 20, 20)) {
                selected.setShownInArrayList(!selected.isShownInArrayList());
                if (MeowClient.configManager != null) MeowClient.configManager.save();
                return;
            }
            if (hit(mx, my, favBtnX - 48, favBtnY, 20, 20)) {
                mc.displayGuiScreen(new KeyBindingsScreen(this));
                return;
            }
        }

        // Category rail clicks
        int cy = y + 50;
        int categoryStep = step();
        for (Category entry : Category.values()) {
            if (hit(mx, my, x + 7, cy, side - 10, categoryStep - 2)) {
                category = entry;
                favoritesOnly = false;
                setSearch("");
                return;
            }
            cy += categoryStep;
        }

        // Top window drag area
        if (button == 0 && hit(mx, my, x, y, w, 40)) {
            dragging = true;
            dragX = mx - x;
            dragY = my - y;
            return;
        }

        // Module list clicks (y + 53 .. y + h - 10)
        int listTop = y + 53;
        int visible = Math.max(20, h - 63);
        if (hit(mx, my, listX, listTop, listInnerW, visible)) {
            int index = (my - listTop + listScroll.intValue()) / rowStride();
            if (index >= 0 && index < mods.size()) {
                selected = mods.get(index).module;
                settings.select(selected);
                masterToggleAnim.set(selected.isEnable() ? 1f : 0f);
                if (button == 2) {
                    ClickGuiState.toggleFavorite(selected);
                    captureState();
                } else if (button == 1 || mx >= listX + listInnerW - 26) {
                    toggle(selected);
                }
            }
            return;
        }

        // Master enable power strip inside hero banner
        if (button == 0 && selected != null && hit(mx, my, detailX, y + 46, detailW, 28)) {
            toggle(selected);
            return;
        }

        settingsLayout();
        settings.click(mx, my, button);
    }

    private void toggle(Mod mod) {
        if (!(mod instanceof ClickGUIMod)) {
            mod.setEnable(!mod.isEnable());
        }
    }

    @Override
    public void mouseReleased(int mx, int my, int state) {
        dragging = false;
        settings.release();
    }

    @Override
    protected void keyTyped(char c, int key) throws IOException {
        if (settings.key(c, key)) return;
        if (searchField.isFocused()) {
            String before = searchField.getText();
            searchField.keyTyped(c, key);
            if (!before.equals(searchField.getText())) {
                listScroll.reset();
                ensureSelection(modules());
            }
            return;
        }
        if (key == Keyboard.KEY_F && Keyboard.isCreated()
                && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) {
            searchField.setFocused(true);
            return;
        }
        super.keyTyped(c, key);
    }

    private void setSearch(String query) {
        searchField.setText(query);
        listScroll.reset();
        ensureSelection(modules());
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    @Override
    public void onGuiClosed() {
        captureState();
        settings.blur();
        dragging = false;
        searchField.setFocused(false);
        initialized = false;
        if (MeowClient.configManager != null) MeowClient.configManager.save();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static final class ModuleMatch {
        final Mod module;
        final String settingLabel;

        ModuleMatch(Mod module, String settingLabel) {
            this.module = module;
            this.settingLabel = settingLabel;
        }
    }
}
