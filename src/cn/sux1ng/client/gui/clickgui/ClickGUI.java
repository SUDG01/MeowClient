package cn.sux1ng.client.gui.clickgui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.ClickGuiState;
import cn.sux1ng.client.gui.ClientSettingsScreen;
import cn.sux1ng.client.gui.ConfigProfilesScreen;
import cn.sux1ng.client.gui.HudEditorScreen;
import cn.sux1ng.client.gui.KeyBindingsScreen;
import cn.sux1ng.client.gui.SkinAvatar;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiTextField;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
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
import java.util.List;

/**
 * NeoRaven Onyx-inspired Dropdown ClickGUI with frosted glass floating columns,
 * top quick-search pill, damped pan scrolling, and quick tool dock.
 */
public class ClickGUI extends GuiScreen {
    private static final int COLUMN_GAP = 142;

    private final List<CategoryPanel> categoryPanels = new ArrayList<>();
    private final UiTextField searchField = new UiTextField("", true);
    private final UiAnim scrollXAnim = new UiAnim(0f);
    private final UiAnim scrollYAnim = new UiAnim(0f);
    private final UiAnim openAnim = new UiAnim(1f);
    private float scrollXTarget;
    private float scrollYTarget;
    private float appliedScrollX;
    private float appliedScrollY;
    private long lastFrameNanos;
    private boolean favoritesOnly;
    private boolean stateRestored;

    public ClickGUI() {
        int x = 14;
        for (Category category : Category.values()) {
            categoryPanels.add(new CategoryPanel(x, 56, category));
            x += COLUMN_GAP;
        }
        searchField.setMaxLength(50);
    }

    public boolean isCapturingKeyboard() {
        if (searchField.isFocused()) return true;
        for (CategoryPanel panel : categoryPanels) {
            if (panel.isCapturingKeyboard()) return true;
        }
        return false;
    }

    /** Restores expanded module drawers (e.g. KillAura), panel collapse/positions, and scroll offsets. */
    public void restoreState() {
        stateRestored = true;
        favoritesOnly = ClickGuiState.panelsFavoritesOnly();
        if (!ClickGuiState.hasPanelsState()) return;
        // Undo any currently applied pan shift before applying saved base coordinates
        if (Math.abs(appliedScrollX) > 1e-3f || Math.abs(appliedScrollY) > 1e-3f) {
            for (CategoryPanel panel : categoryPanels) {
                panel.shift(appliedScrollX, appliedScrollY);
            }
            appliedScrollX = 0f;
            appliedScrollY = 0f;
        }
        for (CategoryPanel panel : categoryPanels) {
            ClickGuiState.PanelLayout pl = ClickGuiState.panelLayout(panel.getCategory());
            if (pl != null) {
                panel.setDisplayModInstant(pl.expanded);
                if (pl.hasPosition) {
                    panel.setCustomPosition(pl.x, pl.y);
                }
            }
            for (ModPanel mp : panel.getModPanels()) {
                String name = mp.mod.getName();
                mp.setExtendedInstant(ClickGuiState.isModuleExtended(name));
                mp.restoreExpandedColor(ClickGuiState.panelExpandedColor(name));
            }
        }
        scrollXTarget = ClickGuiState.panelsScrollX();
        scrollYTarget = ClickGuiState.panelsScrollY();
        scrollXAnim.set(scrollXTarget);
        scrollYAnim.set(scrollYTarget);
        if (Math.abs(scrollXTarget) > 1e-3f || Math.abs(scrollYTarget) > 1e-3f) {
            for (CategoryPanel panel : categoryPanels) {
                panel.shift(-scrollXTarget, -scrollYTarget);
            }
            appliedScrollX = scrollXTarget;
            appliedScrollY = scrollYTarget;
        }
    }

    /** Captures current panel positions, expanded module drawers, and scroll offsets. */
    public void captureState() {
        java.util.Map<String, ClickGuiState.PanelLayout> layouts = new java.util.LinkedHashMap<>();
        java.util.Set<String> extendedMods = new java.util.LinkedHashSet<>();
        java.util.Map<String, String> colors = new java.util.LinkedHashMap<>();
        for (CategoryPanel panel : categoryPanels) {
            ClickGuiState.PanelLayout pl = new ClickGuiState.PanelLayout(
                    panel.x + appliedScrollX, panel.y + appliedScrollY,
                    panel.hasCustomPos(), panel.isDisplayMod());
            layouts.put(panel.getCategory().name(), pl);
            for (ModPanel mp : panel.getModPanels()) {
                if (mp.extended) extendedMods.add(mp.mod.getName());
                String cn = mp.expandedColorName();
                if (cn != null) colors.put(mp.mod.getName(), cn);
            }
        }
        ClickGuiState.setPanelsFavoritesOnly(favoritesOnly);
        ClickGuiState.capturePanels(layouts, extendedMods, colors, scrollXTarget, scrollYTarget);
    }

    @Override
    public void initGui() {
        super.initGui();
        if (!stateRestored) {
            restoreState();
        }
        if (Mouse.isCreated()) {
            openAnim.set(0.1f);
            openAnim.to(1f, 200f, UiEase.EMPHASIZED_DECELERATE);
        } else {
            openAnim.set(1f);
        }
        lastFrameNanos = System.nanoTime();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;
        openAnim.update(dt);
        handleScroll(mouseY, dt);

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            MeowTheme.clickGuiBackdrop(width, height);

            float open = openAnim.value();
            if (open < 0.999f) {
                frame.list().pushAlpha(open);
            }

            // ==================== Top Floating Frosted Glass Header Bar ====================
            MeowTheme.clickGuiGlass(14, 10, width - 28, 36, 14);
            float titleY = font.centeredY(FontAtlas.TextStyle.SUBTITLE, 10, 36);
            DrawUtil.drawCircle(27, 28, 3.2, s.primary);
            font.drawString(FontAtlas.TextStyle.SUBTITLE, MeowClient.NAME, 36, titleY, s.onSurface);
            int brandEnd = 42 + font.getStringWidth(FontAtlas.TextStyle.SUBTITLE, MeowClient.NAME);

            // Inline Search bar + Favorites toggle pill in top header
            int searchW = Math.min(180, Math.max(92, width - brandEnd - 150));
            int searchX = Math.max(brandEnd + 10, (width - searchW - 30) / 2);
            int favX = searchX + searchW + 6;
            if (favX + 24 < width - 108) {
                searchField.setPlaceholder(ClientLanguage.ui("Search"));
                searchField.update(dt, mouseX, mouseY, searchX, 16, searchW, 24);
                searchField.draw(searchX, 16, searchW, 24, mouseX, mouseY);
                boolean favHover = hit(mouseX, mouseY, favX, 16, 24, 24);
                DrawUtil.drawRoundedRect(favX, 16, 24, 24, 9,
                        favoritesOnly ? MeowTheme.glassSurface(s.primaryContainer, 185, 215)
                                : MeowTheme.glassSurface(favHover ? s.surfaceHigh : s.surface, favHover ? 156 : 112, favHover ? 186 : 146));
                DrawUtil.drawRoundedOutline(favX, 16, 24, 24, 9, 0.8,
                        favoritesOnly ? s.primary : s.outlineVariant);
                ClientIcons.star(favX + 12, 28, 4.8, favoritesOnly,
                        favoritesOnly ? 0xFFFFD278 : (favHover ? s.primary : s.onSurfaceVariant));
            } else if (searchX + searchW < width - 108) {
                searchField.setPlaceholder(ClientLanguage.ui("Search"));
                searchField.update(dt, mouseX, mouseY, searchX, 16, searchW, 24);
                searchField.draw(searchX, 16, searchW, 24, mouseX, mouseY);
            }

            // Horizontal pan indicator on top-right
            float maxSX = maxScrollX();
            if (maxSX > 1f) {
                int trackX = width - 104;
                int trackW = 78;
                DrawUtil.drawRoundedRect(trackX, 26, trackW, 3.5, 1.75, s.surfaceHighest);
                float thumb = Math.max(18f, trackW * width / (width + maxSX));
                float offset = (trackW - thumb) * (scrollXAnim.value() / maxSX);
                DrawUtil.roundedGradient(trackX + offset, 26, thumb, 3.5, 1.75, s.primary, s.secondary);
            }

            // ==================== Clipped Category Columns Area ====================
            int contentBottom = height - 58;
            String filter = searchField.getText().trim();
            cn.sux1ng.client.mod.Mod hoveredPanelMod = null;
            if (contentBottom > 52) {
                try (UiClip clip = new UiClip(8, 52, Math.max(1, width - 16), contentBottom - 52)) {
                    int effectiveMouseY = mouseY >= 52 && mouseY < contentBottom ? mouseY : -10000;
                    for (CategoryPanel panel : categoryPanels) {
                        panel.drawScreen(mouseX, effectiveMouseY, mouseY, dt, filter, favoritesOnly);
                        if (panel.hoveredMod() != null) hoveredPanelMod = panel.hoveredMod();
                    }
                }
            }

            // ==================== Bottom-Left Glass Tool Dock ====================
            int dockX = 14, dockY = height - 48, dockH = 36;
            int avatarX = dockX + 20, avatarY = dockY + dockH / 2;
            boolean settingsHover = SkinAvatar.hit(mouseX, mouseY, avatarX, avatarY, 15)
                    || hit(mouseX, mouseY, dockX + 42, dockY + 4, 102, dockH - 8);
            int brushX = dockX + 162, keyX = dockX + 194, profX = dockX + 226, iconY = dockY + dockH / 2;
            boolean brushHover = ClientIcons.hit(mouseX, mouseY, brushX, iconY, 13);
            boolean keyHover = ClientIcons.hit(mouseX, mouseY, keyX, iconY, 13);
            boolean profHover = ClientIcons.hit(mouseX, mouseY, profX, iconY, 13);

            MeowTheme.clickGuiGlass(dockX, dockY, 246, dockH, 16);
            SkinAvatar.draw(mc, avatarX, avatarY, 13, settingsHover);
            DrawUtil.drawRoundedRect(dockX + 42, dockY + 5, 102, dockH - 10, 9,
                    MeowTheme.glassSurface(settingsHover ? s.surfaceHigh : s.surface, settingsHover ? 156 : 108, settingsHover ? 186 : 144));
            font.drawString(font.trimStringToWidth(ClientLanguage.ui("ClientSetting"), 88),
                    dockX + 51, font.centeredY(dockY + 5, dockH - 10), s.onSurface);

            DrawUtil.drawCircle(brushX, iconY, 12, MeowTheme.glassSurface(brushHover ? s.primaryContainer : s.surface, brushHover ? 185 : 112, brushHover ? 215 : 148));
            ClientIcons.brush(brushX, iconY, brushHover ? s.primary : s.onSurfaceVariant);
            DrawUtil.drawCircle(keyX, iconY, 12, MeowTheme.glassSurface(keyHover ? s.primaryContainer : s.surface, keyHover ? 185 : 112, keyHover ? 215 : 148));
            ClientIcons.keyboard(keyX, iconY, keyHover ? s.primary : s.onSurfaceVariant);
            DrawUtil.drawCircle(profX, iconY, 12, MeowTheme.glassSurface(profHover ? s.primaryContainer : s.surface, profHover ? 185 : 112, profHover ? 215 : 148));
            ClientIcons.profiles(profX, iconY, profHover ? s.primary : s.onSurfaceVariant);

            if (brushHover || keyHover || profHover) {
                String tip = ClientLanguage.ui(brushHover ? "HUD editor" : (keyHover ? "Key bindings" : "Config Profiles"));
                int tipW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, tip) + 14;
                int tipX = (brushHover ? brushX : (keyHover ? keyX : profX)) - tipW / 2;
                UiControls.pill(Math.max(8, tipX), dockY - 18, tipW, 14, tip, s.surfaceHigh, s.onSurface, s.outlineVariant);
            } else if (hoveredPanelMod != null) {
                String desc = ClientLanguage.description(hoveredPanelMod);
                if (!desc.isEmpty()) {
                    String label = ClientLanguage.module(hoveredPanelMod) + " · " + desc;
                    int maxW = Math.max(120, width - dockX - 270);
                    String trimmed = font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, label, maxW - 18);
                    int tipW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, trimmed) + 18;
                    UiControls.pill(width - tipW - 14, dockY + 10, tipW, 16, trimmed,
                            TonalScheme.withAlpha(s.surfaceHigh, 235), s.onSurface, s.outlineVariant);
                }
            }

            if (open < 0.999f) {
                frame.list().popAlpha();
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        UiFont font = UiFont.get();
        int brandEnd = 42 + font.getStringWidth(FontAtlas.TextStyle.SUBTITLE, MeowClient.NAME);
        int searchW = Math.min(180, Math.max(92, width - brandEnd - 182));
        int searchX = Math.max(brandEnd + 40, (width - searchW - 30) / 2);
        int favX = searchX + searchW + 6;
        if (favX + 24 < width - 108 && mouseButton == 0 && hit(mouseX, mouseY, favX, 16, 24, 24)) {
            for (CategoryPanel p : categoryPanels) p.blur();
            favoritesOnly = !favoritesOnly;
            captureState();
            return;
        }
        if (searchX + searchW < width - 108 && searchField.mouseClicked(mouseX, mouseY, mouseButton, searchX, 16, searchW, 24)) {
            for (CategoryPanel p : categoryPanels) p.blur();
            return;
        }

        int dockX = 14, dockY = height - 48, dockH = 36;
        int avatarX = dockX + 20, avatarY = dockY + dockH / 2;
        if (mouseButton == 0 && (SkinAvatar.hit(mouseX, mouseY, avatarX, avatarY, 15)
                || hit(mouseX, mouseY, dockX + 42, dockY + 4, 102, dockH - 8))) {
            mc.displayGuiScreen(new ClientSettingsScreen(this));
            return;
        }
        if (mouseButton == 0 && ClientIcons.hit(mouseX, mouseY, dockX + 162, dockY + dockH / 2, 13)) {
            mc.displayGuiScreen(new HudEditorScreen(this));
            return;
        }
        if (mouseButton == 0 && ClientIcons.hit(mouseX, mouseY, dockX + 194, dockY + dockH / 2, 13)) {
            mc.displayGuiScreen(new KeyBindingsScreen(this));
            return;
        }
        if (mouseButton == 0 && ClientIcons.hit(mouseX, mouseY, dockX + 226, dockY + dockH / 2, 13)) {
            mc.displayGuiScreen(new ConfigProfilesScreen(this));
            return;
        }

        if (mouseY >= 52 && mouseY < height - 58) {
            String filter = searchField.getText().trim();
            CategoryPanel handled = null;
            for (int i = categoryPanels.size() - 1; i >= 0; i--) {
                CategoryPanel p = categoryPanels.get(i);
                if (p.mouseClicked(mouseX, mouseY, mouseButton, filter, favoritesOnly)) {
                    handled = p;
                    break;
                }
            }
            for (CategoryPanel p : categoryPanels) {
                if (p != handled) p.blur();
            }
        } else {
            for (CategoryPanel p : categoryPanels) p.blur();
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        for (CategoryPanel panel : categoryPanels) {
            panel.mouseReleased(mouseX, mouseY, state);
        }
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    protected void keyTyped(char character, int keyCode) throws IOException {
        for (CategoryPanel panel : categoryPanels) {
            if (panel.keyTyped(character, keyCode)) return;
        }
        if (searchField.isFocused()) {
            searchField.keyTyped(character, keyCode);
            return;
        }
        if (keyCode == Keyboard.KEY_F && Keyboard.isCreated()
                && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) {
            searchField.setFocused(true);
            return;
        }
        super.keyTyped(character, keyCode);
    }

    @Override
    public void onGuiClosed() {
        captureState();
        searchField.setFocused(false);
        if (MeowClient.configManager != null) MeowClient.configManager.save();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private void handleScroll(int mouseY, float dt) {
        if (Mouse.isCreated()) {
            int wheel = Mouse.getDWheel();
            if (wheel != 0) {
                boolean shift = Keyboard.isCreated()
                        && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT));
                boolean horizontal = mouseY < 52 || shift || maxScrollY() <= 0f;
                if (horizontal) {
                    scrollXTarget = clamp(scrollXTarget - Integer.signum(wheel) * 86f, 0f, maxScrollX());
                    scrollXAnim.to(scrollXTarget, 190f, UiEase.DECELERATE);
                } else {
                    scrollYTarget = clamp(scrollYTarget - Integer.signum(wheel) * 34f, 0f, maxScrollY());
                    scrollYAnim.to(scrollYTarget, 180f, UiEase.DECELERATE);
                }
            }
        }
        scrollXTarget = clamp(scrollXTarget, 0f, maxScrollX());
        scrollYTarget = clamp(scrollYTarget, 0f, maxScrollY());
        scrollXAnim.to(scrollXTarget, 190f, UiEase.DECELERATE);
        scrollYAnim.to(scrollYTarget, 180f, UiEase.DECELERATE);
        scrollXAnim.update(dt);
        scrollYAnim.update(dt);

        float nextX = scrollXAnim.value();
        float nextY = scrollYAnim.value();
        float dx = nextX - appliedScrollX;
        float dy = nextY - appliedScrollY;
        if (Math.abs(dx) > 1e-3f || Math.abs(dy) > 1e-3f) {
            for (CategoryPanel panel : categoryPanels) {
                panel.shift(-dx, -dy);
            }
            appliedScrollX = nextX;
            appliedScrollY = nextY;
        }
    }

    private float maxScrollX() {
        float right = 14f + (categoryPanels.size() - 1) * COLUMN_GAP + 132f;
        return Math.max(0f, right - (width - 14f));
    }

    private float maxScrollY() {
        float tallest = 0f;
        for (CategoryPanel panel : categoryPanels) {
            tallest = Math.max(tallest, panel.getContentHeight());
        }
        return Math.max(0f, 56f + tallest - (height - 62f));
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
