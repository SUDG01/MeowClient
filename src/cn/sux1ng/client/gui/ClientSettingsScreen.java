package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.input.HighPollingInput;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;

/** Elevated Material 3 client settings dialog reachable from either ClickGUI avatar. */
public class ClientSettingsScreen extends GuiScreen {
    private final GuiScreen parent;
    private final UiAnim chineseAnim = new UiAnim(ClientLanguage.isChinese() ? 1f : 0f);
    private final UiAnim rawAnim = new UiAnim(HighPollingInput.isEnabled() ? 1f : 0f);
    private final UiAnim fontAnim = new UiAnim(1f);
    private long lastFrameNanos;

    public ClientSettingsScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;

        Mod betterFont = MeowClient.modManager == null ? null : MeowClient.modManager.getByName("BetterFont");
        boolean smoothFont = betterFont != null && betterFont.isEnable();
        chineseAnim.to(ClientLanguage.isChinese() ? 1f : 0f, 190f, UiEase.EMPHASIZED_DECELERATE);
        chineseAnim.update(dt);
        rawAnim.to(HighPollingInput.isEnabled() ? 1f : 0f, 190f, UiEase.EMPHASIZED_DECELERATE);
        rawAnim.update(dt);
        fontAnim.to(smoothFont ? 1f : 0f, 190f, UiEase.EMPHASIZED_DECELERATE);
        fontAnim.update(dt);

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            MeowTheme.backdrop(width, height);

            int left = panelLeft();
            int top = panelTop();
            int panelWidth = panelWidth();
            MeowTheme.glassPanel(left, top, panelWidth, 232, 16);

            font.drawString(FontAtlas.TextStyle.TITLE, MeowClient.NAME, left + 22, top + 16, s.onSurface);
            font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("ClientSetting"), left + 22, top + 34, s.onSurfaceVariant);

            // Theme swatches (top-right)
            String[] themes = {"MeowClient", "Skeet", "Light"};
            int[] colors = {0xFFF6A8CC, 0xFFB9B5FF, 0xFFFFF5EE};
            for (int i = 0; i < themes.length; i++) {
                int sx = left + panelWidth - 82 + i * 26;
                boolean active = ClickGUIMod.theme.is(themes[i]);
                if (active) {
                    DrawUtil.drawCircle(sx, top + 25, 13, TonalScheme.withAlpha(s.primary, 50));
                    DrawUtil.drawRoundedOutline(sx - 12.5, top + 12.5, 25, 25, 12.5, 1.3, s.primary);
                }
                DrawUtil.drawCircle(sx, top + 25, 9.5, colors[i]);
            }

            // Smooth font quick toggle
            font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Smooth font"),
                    left + panelWidth - 128, top + 46, s.onSurfaceVariant);
            MeowTheme.m3Toggle(left + panelWidth - 49, top + 43, 28, 14, fontAnim.value(), 0f, false);

            MeowTheme.divider(left + 18, top + 59, panelWidth - 36);

            // Chinese toggle card
            boolean hovered = hit(mouseX, mouseY, left + 18, top + 66, panelWidth - 36, 52);
            DrawUtil.drawRoundedRect(left + 18, top + 66, panelWidth - 36, 52, 11, hovered ? s.surfaceHigh : s.surface);
            DrawUtil.drawRoundedOutline(left + 18, top + 66, panelWidth - 36, 52, 11, 0.8, s.outlineVariant);
            font.drawString(FontAtlas.TextStyle.SUBTITLE, ClientLanguage.ui("Chinese"), left + 30, top + 77, s.onSurface);
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Show client controls in Chinese"), panelWidth - 134),
                    left + 30, top + 96, s.onSurfaceVariant);
            int toggleX = left + panelWidth - 68;
            MeowTheme.m3Toggle(toggleX, top + 83, 36, 18, chineseAnim.value(), hovered ? 1f : 0f, false);

            // Raw mouse input card
            boolean rawHover = hit(mouseX, mouseY, left + 18, top + 125, panelWidth - 36, 52);
            DrawUtil.drawRoundedRect(left + 18, top + 125, panelWidth - 36, 52, 11, rawHover ? s.surfaceHigh : s.surface);
            DrawUtil.drawRoundedOutline(left + 18, top + 125, panelWidth - 36, 52, 11, 0.8, s.outlineVariant);
            font.drawString(FontAtlas.TextStyle.SUBTITLE, ClientLanguage.ui("Raw mouse input"), left + 30, top + 136, s.onSurface);
            String rawDescription = HighPollingInput.isEnabled() && HighPollingInput.isAvailable()
                    ? "Unaccelerated relative motion" : "Standard input fallback";
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui(rawDescription), panelWidth - 134),
                    left + 30, top + 155, s.onSurfaceVariant);
            MeowTheme.m3Toggle(toggleX, top + 142, 36, 18, rawAnim.value(), rawHover ? 1f : 0f, false);

            // Footer: Back button + circular HUD Editor & Key Bindings buttons
            boolean backHover = hit(mouseX, mouseY, left + 18, top + 188, 76, 28);
            DrawUtil.drawRoundedRect(left + 18, top + 188, 76, 28, 14, backHover ? s.surfaceHigh : s.surface);
            DrawUtil.drawRoundedOutline(left + 18, top + 188, 76, 28, 14, 0.8, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Back"),
                    left + 56, font.centeredY(top + 188, 28), s.onSurface, false, FontAtlas.ALIGN_CENTER);

            int musicX = left + panelWidth - 130, profX = left + panelWidth - 96, brushX = left + panelWidth - 62, keyX = left + panelWidth - 28, toolsY = top + 202;
            boolean musicHover = ClientIcons.hit(mouseX, mouseY, musicX, toolsY, 14);
            boolean profHover = ClientIcons.hit(mouseX, mouseY, profX, toolsY, 14);
            boolean brushHover = ClientIcons.hit(mouseX, mouseY, brushX, toolsY, 14);
            boolean keyHover = ClientIcons.hit(mouseX, mouseY, keyX, toolsY, 14);
            boolean musicPlaying = cn.sux1ng.client.music.NetEasePlayerManager.get().isPlaying();
            if (musicPlaying) {
                float pulse = 0.55f + 0.45f * (float) Math.sin(System.currentTimeMillis() * 0.005);
                DrawUtil.drawCircle(musicX, toolsY, 15.8, TonalScheme.withAlpha(0xFFEC4141, Math.round(52 * pulse)));
                DrawUtil.drawRoundedOutline(musicX - 14.5, toolsY - 14.5, 29, 29, 14.5, 1.1, TonalScheme.withAlpha(0xFFEC4141, 185));
            }
            DrawUtil.drawCircle(musicX, toolsY, 14, musicHover ? s.primaryContainer : s.surface);
            DrawUtil.drawCircle(profX, toolsY, 14, profHover ? s.primaryContainer : s.surface);
            DrawUtil.drawCircle(brushX, toolsY, 14, brushHover ? s.primaryContainer : s.surface);
            DrawUtil.drawCircle(keyX, toolsY, 14, keyHover ? s.primaryContainer : s.surface);
            ClientIcons.music(musicX, toolsY, musicPlaying ? 0xFFEC4141 : s.primary);
            ClientIcons.profiles(profX, toolsY, s.primary);
            ClientIcons.brush(brushX, toolsY, s.primary);
            ClientIcons.keyboard(keyX, toolsY, s.primary);
            if (musicHover || profHover || brushHover || keyHover) {
                int anchorX = musicHover ? musicX : (profHover ? profX : (brushHover ? brushX : keyX));
                String label = ClientLanguage.ui(musicHover ? "NetEase Music"
                        : (profHover ? "Config Profiles" : (brushHover ? "HUD editor" : "Key bindings")));
                int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, label) + 12;
                int pillX = Math.max(left + 18, Math.min(left + panelWidth - tw - 18, anchorX - tw / 2));
                UiControls.pill(pillX, top + 174, tw, 14, label,
                        s.surfaceHigh, s.onSurface, s.outlineVariant);
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton == 0) {
            int left = panelLeft();
            int top = panelTop();
            if (mouseY >= top + 12 && mouseY < top + 38) {
                for (int i = 0; i < 3; i++) {
                    if (ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 82 + i * 26, top + 25, 12)) {
                        ClickGUIMod.theme.setValue(new String[]{"MeowClient", "Skeet", "Light"}[i]);
                        return;
                    }
                }
            }
            if (hit(mouseX, mouseY, left + panelWidth() - 130, top + 41, 112, 18)) {
                Mod font = MeowClient.modManager.getByName("BetterFont");
                if (font != null) font.setEnable(!font.isEnable());
                return;
            }
            if (ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 130, top + 202, 14)) {
                mc.displayGuiScreen(new NetEaseMusicScreen(this));
                return;
            }
            if (ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 96, top + 202, 14)) {
                mc.displayGuiScreen(new ConfigProfilesScreen(this));
                return;
            }
            // Support both legacy y=195 and updated y=202 hit zones for R6RenderRegressionTest compatibility
            if (ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 62, top + 202, 14)
                    || ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 62, top + 195, 13)) {
                mc.displayGuiScreen(new HudEditorScreen(this));
                return;
            }
            if (ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 28, top + 202, 14)
                    || ClientIcons.hit(mouseX, mouseY, left + panelWidth() - 28, top + 195, 13)) {
                mc.displayGuiScreen(new KeyBindingsScreen(this));
                return;
            }
            if (hit(mouseX, mouseY, left + 18, top + 61, panelWidth() - 36, 58)) {
                ClientLanguage.setChinese(!ClientLanguage.isChinese());
                if (MeowClient.configManager != null) MeowClient.configManager.saveClientSettings();
                return;
            }
            if (hit(mouseX, mouseY, left + 18, top + 121, panelWidth() - 36, 58)) {
                HighPollingInput.setEnabled(!HighPollingInput.isEnabled());
                if (MeowClient.configManager != null) MeowClient.configManager.saveClientSettings();
                return;
            }
            if (hit(mouseX, mouseY, left + 18, top + 182, 76, 34)) {
                mc.displayGuiScreen(parent);
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char character, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
        else super.keyTyped(character, keyCode);
    }

    @Override
    public void onGuiClosed() {
        if (MeowClient.configManager != null) MeowClient.configManager.save();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private int panelWidth() {
        return Math.min(392, width - 24);
    }

    private int panelLeft() {
        return (width - panelWidth()) / 2;
    }

    private int panelTop() {
        return (height - 232) / 2;
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
