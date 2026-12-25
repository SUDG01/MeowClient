package cn.sux1ng.client.gui.clickgui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.ClickGuiState;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Floating frosted glass category column for Dropdown ClickGUI with animated collapse. */
public class CategoryPanel {
    public float x, y;
    private final Category category;
    private final int width = 132;
    private final int headerHeight = 30;

    private float dragOffsetX, dragOffsetY;
    private boolean dragging;
    private boolean hasCustomPos;
    private boolean hovered;
    private Mod hoveredMod;
    private final List<ModPanel> modPanels = new ArrayList<>();
    private boolean displayMod = true;
    private final UiAnim collapseAnim = new UiAnim(1f);
    private final UiAnim headerHover = new UiAnim(0f);

    public CategoryPanel(int x, int y, Category category) {
        this.x = x;
        this.y = y;
        this.category = category;
        for (Mod mod : MeowClient.modManager.getByCategory(category)) {
            modPanels.add(new ModPanel(mod));
        }
    }

    public Category getCategory() {
        return category;
    }

    public boolean isDisplayMod() {
        return displayMod;
    }

    public void setDisplayModInstant(boolean expanded) {
        this.displayMod = expanded;
        this.collapseAnim.set(expanded ? 1f : 0f);
    }

    public boolean hasCustomPos() {
        return hasCustomPos;
    }

    public void setCustomPosition(float px, float py) {
        this.x = px;
        this.y = py;
        this.hasCustomPos = true;
    }

    public List<ModPanel> getModPanels() {
        return modPanels;
    }

    public boolean isCapturingKeyboard() {
        for (ModPanel mp : modPanels) {
            if (mp.isCapturingKeyboard()) return true;
        }
        return false;
    }

    public boolean isDragging() {
        if (dragging) return true;
        for (ModPanel mp : modPanels) {
            if (mp.isDragging()) return true;
        }
        return false;
    }

    public void blur() {
        for (ModPanel mp : modPanels) {
            mp.blur();
        }
    }

    public Mod hoveredMod() {
        return hoveredMod;
    }

    public void shift(float dx, float dy) {
        this.x += dx;
        this.y += dy;
    }

    public void drawScreen(int mouseX, int mouseY, float dt, String filter) {
        drawScreen(mouseX, mouseY, mouseY, dt, filter, false);
    }

    public void drawScreen(int mouseX, int mouseY, int rawMouseY, float dt, String filter, boolean favoritesOnly) {
        hoveredMod = null;
        if (dragging) {
            ScaledResolution screen = new ScaledResolution(Minecraft.getMinecraft());
            x = Math.max(8, Math.min(screen.getScaledWidth() - width - 8, mouseX + dragOffsetX));
            y = Math.max(52, Math.min(screen.getScaledHeight() - 62 - headerHeight, rawMouseY + dragOffsetY));
            hasCustomPos = true;
        }

        hovered = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + headerHeight;
        headerHover.to(hovered ? 1f : 0f, 130f, UiEase.STANDARD);
        headerHover.update(dt);
        collapseAnim.to(displayMod ? 1f : 0f, 220f, UiEase.EMPHASIZED_DECELERATE);
        collapseAnim.update(dt);

        List<ModPanel> visible = visiblePanels(filter, favoritesOnly);
        float fullBodyHeight = 4f;
        for (ModPanel panel : visible) {
            fullBodyHeight += panel.measureHeight();
        }
        if (visible.isEmpty()) fullBodyHeight = 20f;
        float shownBody = fullBodyHeight * collapseAnim.value();
        float totalHeight = headerHeight + shownBody;

        TonalScheme s = MeowTheme.scheme();
        UiFont fr = UiFont.get();

        // Optical frosted glass column container
        MeowTheme.clickGuiGlass(x, y, width, totalHeight, 12);

        // Translucent frosted header surface
        int headerBg = MeowTheme.glassSurface(
                TonalScheme.mix(s.surfaceLowest, s.surfaceHigh, headerHover.value() * 0.7f),
                Math.round(112 + 34 * headerHover.value()),
                Math.round(146 + 32 * headerHover.value()));
        DrawUtil.drawRoundedRect(x + 3, y + 3, width - 6, headerHeight - 6, 9, headerBg);
        DrawUtil.drawRoundedOutline(x + 3, y + 3, width - 6, headerHeight - 6, 9, 0.7,
                TonalScheme.withAlpha(s.frostBorder, s.dark ? 62 : 95));
        ClientIcons.category(category, Math.round(x + 15), Math.round(y + headerHeight * 0.5f), s.primary);

        int activeCount = 0;
        for (ModPanel mp : modPanels) if (mp.mod.isEnable()) activeCount++;
        int countReserve = activeCount > 0 ? 18 : 0;
        fr.drawString(fr.trimStringToWidth(ClientLanguage.category(category), width - 46 - countReserve),
                x + 27, fr.centeredY(y, headerHeight), s.onSurface);
        if (activeCount > 0) {
            UiControls.pill(x + width - 35, y + (headerHeight - 12) * 0.5f, 15, 12,
                    String.valueOf(activeCount), s.primaryContainer, s.onPrimaryContainer, 0);
        }
        ClientIcons.chevron(x + width - 12, y + headerHeight * 0.5, displayMod, s.onSurfaceVariant);

        if (shownBody > 1f) {
            try (UiClip clip = new UiClip(x + 1, y + headerHeight, width - 2, shownBody)) {
                if (visible.isEmpty()) {
                    fr.drawString(ClientLanguage.ui("No results"), x + 10, y + headerHeight + 5, s.onSurfaceVariant);
                } else {
                    float currentY = y + headerHeight + 2;
                    for (ModPanel modPanel : visible) {
                        modPanel.x = Math.round(x);
                        modPanel.y = Math.round(currentY);
                        modPanel.width = width;
                        int mpMouseY = modPanel.isDragging() ? rawMouseY : mouseY;
                        modPanel.drawScreen(mouseX, mpMouseY, dt);
                        if (modPanel.isHeaderHovered(mouseX, mouseY)) {
                            hoveredMod = modPanel.mod;
                        }
                        currentY += modPanel.finalHeight;
                    }
                }
            }
        }
    }

    public boolean mouseClicked(int mouseX, int mouseY, int mouseButton, String filter) {
        return mouseClicked(mouseX, mouseY, mouseButton, filter, false);
    }

    public boolean mouseClicked(int mouseX, int mouseY, int mouseButton, String filter, boolean favoritesOnly) {
        if (hovered && mouseButton == 0) {
            dragging = true;
            dragOffsetX = x - mouseX;
            dragOffsetY = y - mouseY;
            return true;
        }
        if (hovered && mouseButton == 1) {
            displayMod = !displayMod;
            return true;
        }
        if (displayMod) {
            for (ModPanel mp : visiblePanels(filter, favoritesOnly)) {
                if (mp.mouseClicked(mouseX, mouseY, mouseButton)) return true;
            }
        }
        return false;
    }

    public boolean keyTyped(char typedChar, int keyCode) {
        if (displayMod) {
            for (ModPanel modPanel : modPanels) {
                if (modPanel.keyTyped(typedChar, keyCode)) return true;
            }
        }
        return false;
    }

    public void mouseReleased(int mouseX, int mouseY, int state) {
        dragging = false;
        for (ModPanel mp : modPanels) {
            mp.mouseReleased(mouseX, mouseY, state);
        }
    }

    public int getContentHeight() {
        float total = headerHeight;
        if (displayMod || collapseAnim.value() > 0.01f) {
            float body = 4f;
            for (ModPanel panel : modPanels) body += panel.measureHeight();
            total += body * collapseAnim.value();
        }
        return Math.round(total);
    }

    private List<ModPanel> visiblePanels(String filter, boolean favoritesOnly) {
        boolean hasFilter = filter != null && !filter.isEmpty();
        String q = hasFilter ? filter.toLowerCase(Locale.ROOT) : "";
        List<ModPanel> favs = new ArrayList<>();
        List<ModPanel> others = new ArrayList<>();
        for (ModPanel mp : modPanels) {
            boolean fav = ClickGuiState.isFavorite(mp.mod);
            if (favoritesOnly && !fav) continue;
            if (hasFilter && !mp.mod.getName().toLowerCase(Locale.ROOT).contains(q)
                    && !ClientLanguage.module(mp.mod).toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            if (fav) favs.add(mp);
            else others.add(mp);
        }
        if (favs.isEmpty()) return others;
        favs.addAll(others);
        return favs;
    }
}
