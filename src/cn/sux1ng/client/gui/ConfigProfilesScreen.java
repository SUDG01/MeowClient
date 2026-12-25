package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.config.ConfigManager;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiScrollController;
import cn.sux1ng.client.gui.component.UiTextField;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.ui.notification.NotificationManager;
import cn.sux1ng.client.ui.notification.NotificationType;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Material 3 Expressive Config Profiles manager allowing players to create, load,
 * overwrite, delete, and reset module configuration presets in-game.
 */
public class ConfigProfilesScreen extends GuiScreen {
    private final GuiScreen parent;
    private final UiTextField nameField = new UiTextField("", false);
    private final UiScrollController scroller = new UiScrollController();
    private final UiAnim openAnim = new UiAnim(1f);
    private List<String> profiles = Collections.emptyList();
    private String statusText = "";
    private long statusExpiresAt;
    private long lastFrameNanos;

    public ConfigProfilesScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        super.initGui();
        nameField.setMaxLength(28);
        refreshProfiles();
        if (Mouse.isCreated()) {
            openAnim.set(0.1f);
            openAnim.to(1f, 200f, UiEase.EMPHASIZED_DECELERATE);
        } else {
            openAnim.set(1f);
        }
        lastFrameNanos = System.nanoTime();
    }

    private void refreshProfiles() {
        profiles = MeowClient.configManager != null
                ? MeowClient.configManager.listProfiles()
                : Collections.singletonList(ConfigManager.DEFAULT_PROFILE);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;
        openAnim.update(dt);
        scroller.update(dt);

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            MeowTheme.backdrop(width, height);

            float open = openAnim.value();
            if (open < 0.999f) frame.list().pushAlpha(open);

            int pw = panelWidth();
            int ph = panelHeight();
            int left = (width - pw) / 2;
            int top = (height - ph) / 2;
            MeowTheme.glassPanel(left, top, pw, ph, 16);

            // Header
            font.drawString(FontAtlas.TextStyle.TITLE, ClientLanguage.ui("Config Profiles"), left + 20, top + 14, s.onSurface);
            String activeName = MeowClient.configManager != null
                    ? MeowClient.configManager.getActiveProfile() : ConfigManager.DEFAULT_PROFILE;
            String displayActive = ConfigManager.DEFAULT_PROFILE.equalsIgnoreCase(activeName)
                    ? ClientLanguage.ui("Default") : activeName;
            String activeTag = ClientLanguage.ui("Active") + ": " + displayActive;
            int activeW = Math.min(pw / 2, font.getStringWidth(FontAtlas.TextStyle.CAPTION, activeTag) + 16);
            UiControls.pill(left + 20, top + 34, activeW, 14, activeTag,
                    s.primaryContainer, s.onPrimaryContainer, 0);

            // Reset Defaults pill (top-right)
            String resetLabel = ClientLanguage.ui("Reset defaults");
            int resetW = Math.max(76, font.getStringWidth(FontAtlas.TextStyle.CAPTION, resetLabel) + 18);
            int resetX = left + pw - resetW - 18;
            boolean resetHov = hit(mouseX, mouseY, resetX, top + 18, resetW, 22);
            DrawUtil.drawRoundedRect(resetX, top + 18, resetW, 22, 11, resetHov ? s.surfaceHighest : s.surface);
            DrawUtil.drawRoundedOutline(resetX, top + 18, resetW, 22, 11, 0.8, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.CAPTION, resetLabel, resetX + resetW * 0.5f,
                    font.centeredY(FontAtlas.TextStyle.CAPTION, top + 18, 22), s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);

            MeowTheme.divider(left + 18, top + 54, pw - 36);

            // Create / Save new profile bar
            int barY = top + 62;
            int createW = 66;
            int fieldW = pw - 36 - createW - 8;
            nameField.setPlaceholder(ClientLanguage.ui("Profile name..."));
            nameField.update(dt, mouseX, mouseY, left + 18, barY, fieldW, 24);
            nameField.draw(left + 18, barY, fieldW, 24, mouseX, mouseY);

            int createX = left + 18 + fieldW + 8;
            boolean canCreate = !ConfigManager.sanitizeProfileName(nameField.getText()).isEmpty();
            boolean createHov = hit(mouseX, mouseY, createX, barY, createW, 24);
            int createBg = canCreate
                    ? (createHov ? TonalScheme.mix(s.primary, s.secondary, 0.25f) : s.primary)
                    : s.surface;
            DrawUtil.drawRoundedRect(createX, barY, createW, 24, 9, createBg);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Create"),
                    createX + createW * 0.5f, font.centeredY(barY, 24),
                    canCreate ? s.onPrimary : s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);

            // Profile list viewport
            int listX = left + 18;
            int listY = top + 94;
            int listW = pw - 36;
            int listH = ph - 140;
            int rowStride = 34;
            scroller.setBounds(listH, profiles.size() * rowStride);
            if (Mouse.isCreated()) {
                int wheel = Mouse.getDWheel();
                if (wheel != 0 && hit(mouseX, mouseY, listX, listY, listW, listH)) {
                    scroller.wheel(wheel, rowStride);
                }
            }

            int scroll = scroller.intValue();
            int cardW = scroller.isScrollable() ? listW - 6 : listW;
            try (UiClip clip = new UiClip(listX, listY, listW, listH)) {
                for (int i = 0; i < profiles.size(); i++) {
                    String profile = profiles.get(i);
                    int ry = listY + i * rowStride - scroll;
                    if (ry + 30 < listY || ry > listY + listH) continue;
                    boolean isDefault = ConfigManager.DEFAULT_PROFILE.equalsIgnoreCase(profile);
                    boolean isActive = profile.equalsIgnoreCase(activeName);
                    boolean rowHov = hit(mouseX, mouseY, listX, ry, cardW, 30) && mouseY >= listY && mouseY < listY + listH;

                    int cardBg = isActive ? s.primaryContainer : (rowHov ? s.surfaceHigh : s.surface);
                    DrawUtil.drawRoundedRect(listX, ry, cardW, 30, 9, cardBg);
                    DrawUtil.drawRoundedOutline(listX, ry, cardW, 30, 9, isActive ? 0.95 : 0.75,
                            isActive ? TonalScheme.withAlpha(s.primary, 160) : s.outlineVariant);

                    DrawUtil.drawCircle(listX + 12, ry + 15, 2.8, isActive ? s.primary : s.outline);
                    String label = isDefault ? ClientLanguage.ui("Default") : profile;
                    int actionsW = isDefault ? 104 : 148;
                    font.drawString(font.trimStringToWidth(label, Math.max(30, cardW - actionsW - 24)),
                            listX + 21, font.centeredY(ry, 30), isActive ? s.onPrimaryContainer : s.onSurface);

                    int bx = listX + cardW - 6;
                    if (!isDefault) {
                        bx -= 42;
                        drawMiniBtn(bx, ry + 6, 42, 18, ClientLanguage.ui("Delete"), mouseX, mouseY, false, true);
                        bx -= 5;
                    }
                    bx -= 44;
                    drawMiniBtn(bx, ry + 6, 44, 18, ClientLanguage.ui("Save"), mouseX, mouseY, false, false);
                    bx -= 5;
                    bx -= 44;
                    drawMiniBtn(bx, ry + 6, 44, 18, ClientLanguage.ui("Load"), mouseX, mouseY, true, false);
                }
            }
            scroller.drawScrollbar(listX + listW - 3, listY, 2.5f,
                    hit(mouseX, mouseY, listX + listW - 6, listY, 8, listH));

            // Footer: Back button + optional feedback badge
            int footerY = top + ph - 38;
            boolean backHov = hit(mouseX, mouseY, left + 18, footerY, 76, 26);
            DrawUtil.drawRoundedRect(left + 18, footerY, 76, 26, 13, backHov ? s.surfaceHigh : s.surface);
            DrawUtil.drawRoundedOutline(left + 18, footerY, 76, 26, 13, 0.8, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Back"),
                    left + 56, font.centeredY(footerY, 26), s.onSurface, false, FontAtlas.ALIGN_CENTER);

            if (!statusText.isEmpty() && System.currentTimeMillis() < statusExpiresAt) {
                int sw = Math.min(pw - 118, font.getStringWidth(FontAtlas.TextStyle.CAPTION, statusText) + 18);
                UiControls.pill(left + pw - sw - 18, footerY + 5, sw, 16, statusText,
                        s.primaryContainer, s.onPrimaryContainer, 0);
            }

            if (open < 0.999f) frame.list().popAlpha();
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawMiniBtn(int x, int y, int w, int h, String label, int mx, int my, boolean accent, boolean danger) {
        TonalScheme s = MeowTheme.scheme();
        boolean hov = hit(mx, my, x, y, w, h);
        int bg;
        int fg;
        if (accent) {
            bg = hov ? TonalScheme.mix(s.primary, s.secondary, 0.25f) : s.primary;
            fg = s.onPrimary;
        } else if (danger) {
            bg = hov ? TonalScheme.withAlpha(s.error, 65) : s.surfaceLowest;
            fg = hov ? s.error : s.onSurfaceVariant;
        } else {
            bg = hov ? s.surfaceHighest : s.surfaceLowest;
            fg = s.onSurface;
        }
        DrawUtil.drawRoundedRect(x, y, w, h, 7, bg);
        UiFont.get().drawAligned(FontAtlas.TextStyle.CAPTION, label, x + w * 0.5f,
                UiFont.get().centeredY(FontAtlas.TextStyle.CAPTION, y, h), fg, false, FontAtlas.ALIGN_CENTER);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        int pw = panelWidth();
        int ph = panelHeight();
        int left = (width - pw) / 2;
        int top = (height - ph) / 2;

        int barY = top + 62;
        int createW = 66;
        int fieldW = pw - 36 - createW - 8;
        if (nameField.mouseClicked(mouseX, mouseY, mouseButton, left + 18, barY, fieldW, 24)) {
            return;
        }
        if (mouseButton != 0) {
            super.mouseClicked(mouseX, mouseY, mouseButton);
            return;
        }

        // Back button
        int footerY = top + ph - 38;
        if (hit(mouseX, mouseY, left + 18, footerY, 76, 26)) {
            mc.displayGuiScreen(parent);
            return;
        }

        // Reset defaults
        String resetLabel = ClientLanguage.ui("Reset defaults");
        int resetW = Math.max(76, UiFont.get().getStringWidth(FontAtlas.TextStyle.CAPTION, resetLabel) + 18);
        int resetX = left + pw - resetW - 18;
        if (hit(mouseX, mouseY, resetX, top + 18, resetW, 22) && MeowClient.configManager != null) {
            MeowClient.configManager.resetModulesToDefaults();
            refreshProfiles();
            notifyStatus(ClientLanguage.ui("Reset defaults"), NotificationType.INFO);
            return;
        }

        // Create profile
        int createX = left + 18 + fieldW + 8;
        if (hit(mouseX, mouseY, createX, barY, createW, 24)) {
            createNamedProfile();
            return;
        }

        // Profile rows
        int listX = left + 18;
        int listY = top + 94;
        int listW = pw - 36;
        int listH = ph - 140;
        int rowStride = 34;
        int cardW = scroller.isScrollable() ? listW - 6 : listW;
        if (hit(mouseX, mouseY, listX, listY, listW, listH) && MeowClient.configManager != null) {
            int scroll = scroller.intValue();
            for (int i = 0; i < profiles.size(); i++) {
                String profile = profiles.get(i);
                int ry = listY + i * rowStride - scroll;
                if (mouseY < ry || mouseY >= ry + 30) continue;
                boolean isDefault = ConfigManager.DEFAULT_PROFILE.equalsIgnoreCase(profile);
                int bx = listX + cardW - 6;
                if (!isDefault) {
                    bx -= 42;
                    if (hit(mouseX, mouseY, bx, ry + 6, 42, 18)) {
                        if (MeowClient.configManager.deleteProfile(profile)) {
                            refreshProfiles();
                            notifyStatus(ClientLanguage.ui("Deleted") + ": " + profile, NotificationType.WARNING);
                        }
                        return;
                    }
                    bx -= 5;
                }
                bx -= 44;
                if (hit(mouseX, mouseY, bx, ry + 6, 44, 18)) {
                    if (MeowClient.configManager.saveProfile(profile)) {
                        refreshProfiles();
                        notifyStatus(ClientLanguage.ui("Saved") + ": " + profile, NotificationType.SUCCESS);
                    }
                    return;
                }
                bx -= 5;
                bx -= 44;
                if (hit(mouseX, mouseY, bx, ry + 6, 44, 18)) {
                    if (MeowClient.configManager.loadProfile(profile)) {
                        refreshProfiles();
                        notifyStatus(ClientLanguage.ui("Loaded") + ": " + profile, NotificationType.SUCCESS);
                    }
                    return;
                }
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    private void createNamedProfile() {
        if (MeowClient.configManager == null) return;
        String clean = ConfigManager.sanitizeProfileName(nameField.getText());
        if (clean.isEmpty()) return;
        if (MeowClient.configManager.saveProfile(clean)) {
            nameField.setText("");
            refreshProfiles();
            notifyStatus(ClientLanguage.ui("Saved") + ": " + clean, NotificationType.SUCCESS);
        }
    }

    private void notifyStatus(String msg, NotificationType type) {
        statusText = msg;
        statusExpiresAt = System.currentTimeMillis() + 2600L;
        if (mc != null && mc.thePlayer != null) {
            NotificationManager.show(ClientLanguage.ui("Config Profiles"), msg, type);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (nameField.isFocused()) {
                nameField.setFocused(false);
            } else {
                mc.displayGuiScreen(parent);
            }
            return;
        }
        if (nameField.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN) {
                createNamedProfile();
                return;
            }
            nameField.keyTyped(typedChar, keyCode);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private int panelWidth() {
        return Math.min(430, width - 24);
    }

    private int panelHeight() {
        return Math.min(312, height - 24);
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
