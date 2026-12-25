package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiLanguage;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.gui.GuiMultiplayer;
import org.lwjgl.input.Keyboard;

import java.awt.Desktop;
import java.io.File;

/**
 * Modern Material 3 / Dual-Kawase Frosted Glass Main Menu view featuring the
 * Kitasan Black (北部玄驹) multi-wallpaper & animated GIF showcase.
 * Keeps the right 62% of the screen completely open so artwork shines unobstructed.
 */
public final class MeowMainMenuView {
    private static final int BTN_SINGLE = 0;
    private static final int BTN_MULTI = 1;
    private static final int BTN_OPTIONS = 2;
    private static final int BTN_CLIENT = 3;
    private static final int BTN_LANG = 4;
    private static final int BTN_QUIT = 5;

    private final UiAnim openAnim = new UiAnim(0f);
    private final UiAnim[] btnHover = new UiAnim[6];
    private final UiAnim prevHover = new UiAnim(0f);
    private final UiAnim nextHover = new UiAnim(0f);
    private final UiAnim autoHover = new UiAnim(0f);
    private final UiAnim fxHover = new UiAnim(0f);
    private final UiAnim dirHover = new UiAnim(0f);
    private long lastFrameNanos;

    // Cached layout hitboxes for mouse clicks
    private float cardX, cardY, cardW, cardH;
    private final float[][] btnRects = new float[6][4];
    private final float[] prevRect = new float[4];
    private final float[] nextRect = new float[4];
    private final float[] autoRect = new float[4];
    private final float[] fxRect = new float[4];
    private final float[] dirRect = new float[4];

    public MeowMainMenuView() {
        for (int i = 0; i < btnHover.length; i++) btnHover[i] = new UiAnim(0f);
    }

    public void init(Minecraft mc) {
        openAnim.set(0f);
        openAnim.to(1f, 360f, UiEase.EMPHASIZED_DECELERATE);
        lastFrameNanos = System.nanoTime();
        if (mc != null) {
            MenuWallpaperManager.get().refreshCatalog(mc.mcDataDir);
        }
    }

    public void draw(GuiScreen screen, Minecraft mc, int width, int height, int mouseX, int mouseY) {
        if (mc == null) return;
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;
        openAnim.update(dt);

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();

        // PASS 1: Full-bleed Kitasan Black wallpaper carousel (with cover-fit, parallax, GIF animation & petals)
        // Flushed first so Pass 2's Dual-Kawase Frosted Glass blurs the live wallpaper in real time!
        try (UiContext.Scope bgFrame = UiContext.begin(VkUiRenderer.currentViewport())) {
            MenuWallpaperManager.get().render(bgFrame.list(), mc, width, height, mouseX, mouseY);
        }

        // PASS 2: Asymmetric Frosted Glass Launcher UI + Top-Right Status Pill + Bottom-Right Wallpaper Switcher
        try (UiContext.Scope uiFrame = UiContext.begin(VkUiRenderer.currentViewport())) {
            float appear = openAnim.value();
            float slideOffset = (1f - appear) * -18f;
            uiFrame.list().pushAlpha(Math.max(0.02f, appear));

            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            // Kitasan Black festival crimson + gold accents blended harmoniously with active client theme
            int accentPrimary = 0xFFFF5A7E;
            int accentGold = 0xFFFFD374;

            // --- Left Floating Frosted Glass Launcher Card ---
            cardW = Math.min(208f, Math.max(176f, width * 0.30f));
            cardH = Math.min(height - 34f, 294f);
            cardX = Math.max(16f, width * 0.042f) + slideOffset;
            cardY = (height - cardH) * 0.5f;

            // True Vulkan Dual-Kawase frosted blur + soft shadow + dark obsidian glass tint + luminous border
            DrawUtil.drawShadow(cardX, cardY, cardW, cardH, 16f, 18f, 0f, 6f, 0x90000000);
            DrawUtil.drawBlur(cardX, cardY, cardW, cardH, 16f, 6.5f, 0x38140F1A);
            DrawUtil.roundedGradientVertical(cardX, cardY, cardW, cardH, 16f,
                    0xB4140F1A, 0xC6100C15);
            DrawUtil.drawRoundedOutline(cardX, cardY, cardW, cardH, 16f, 1.0f, 0x42FFFFFF);
            // Subtle Kitasan Crimson-Gold top signature accent bar inside card
            DrawUtil.roundedGradient(cardX + 18f, cardY + 1.2f, cardW - 36f, 2.0f, 1.0f,
                    accentPrimary, accentGold);

            // Brand Header
            float pad = 14f;
            float cursorY = cardY + 18f;
            DrawUtil.drawBloom(cardX + pad + 4f, cursorY + 4f, 12f, 12f, 6f, 10f,
                    TonalScheme.withAlpha(accentPrimary, 90));
            ClientIcons.sparkle(cardX + pad + 10f, cursorY + 10f, 6.2, accentGold);
            font.drawString(FontAtlas.TextStyle.DISPLAY, "MeowClient", cardX + pad + 22f, cursorY + 0.5f, 0xFFFFF8FA);

            // Divider below brand title
            cursorY += 23f;
            DrawUtil.roundedGradient(cardX + pad, cursorY, cardW - pad * 2f, 1.0f, 0.5f,
                    TonalScheme.withAlpha(accentPrimary, 140), 0x00FFFFFF);
            cursorY += 14f;

            // Primary 4 Menu Buttons
            String[] labels = {
                    ClientLanguage.ui("Singleplayer"),
                    ClientLanguage.ui("Multiplayer"),
                    ClientLanguage.ui("Options"),
                    ClientLanguage.ui("ClientSetting")
            };
            float btnW = cardW - pad * 2f;
            float btnH = Math.min(30f, Math.max(24f, (cardH - 160f) / 4.35f));
            float gap = 7f;
            for (int i = 0; i < 4; i++) {
                float bx = cardX + pad;
                float by = cursorY + i * (btnH + gap);
                setRect(btnRects[i], bx, by, btnW, btnH);
                boolean hov = hitRect(btnRects[i], mouseX, mouseY);
                btnHover[i].to(hov ? 1f : 0f, 140f, UiEase.EMPHASIZED_DECELERATE);
                btnHover[i].update(dt);
                float hv = btnHover[i].value();

                int bgL = TonalScheme.mix(0x52221B2B, TonalScheme.withAlpha(accentPrimary, 95), hv);
                int bgR = TonalScheme.mix(0x381A1422, TonalScheme.withAlpha(accentGold, 62), hv);
                DrawUtil.roundedGradient(bx, by, btnW, btnH, 10f, bgL, bgR);
                DrawUtil.drawRoundedOutline(bx, by, btnW, btnH, 10f, 0.85f,
                        TonalScheme.mix(0x28FFFFFF, TonalScheme.withAlpha(accentGold, 200), hv));

                // Left glowing accent indicator bar on hover
                if (hv > 0.04f) {
                    float barH = (btnH - 10f) * hv;
                    DrawUtil.drawRoundedRect(bx + 2.5f, by + (btnH - barH) * 0.5f, 2.4f, barH, 1.2f,
                            TonalScheme.mix(accentPrimary, accentGold, 0.35f));
                }

                float iconX = bx + 15f + hv * 2.5f;
                float iconY = by + btnH * 0.5f;
                int iconCol = TonalScheme.mix(0xFFCFC4D8, accentGold, hv);
                drawButtonIcon(i, iconX, iconY, iconCol);

                int textCol = TonalScheme.mix(0xFFEEE7F5, 0xFFFFFFFF, hv);
                font.drawString(FontAtlas.TextStyle.BODY, labels[i],
                        bx + 27f + hv * 3.0f, font.centeredY(FontAtlas.TextStyle.BODY, by, btnH), textCol);
                ClientIcons.chevron(bx + btnW - 12f + hv * 2f, iconY, false,
                        TonalScheme.withAlpha(iconCol, Math.round(120 + 135 * hv)));
            }

            // Secondary Row: Language + Quit side-by-side
            float secY = cursorY + 4 * (btnH + gap) + 4f;
            float secH = 24f;
            float halfW = (btnW - 6f) * 0.5f;
            setRect(btnRects[BTN_LANG], cardX + pad, secY, halfW, secH);
            setRect(btnRects[BTN_QUIT], cardX + pad + halfW + 6f, secY, halfW, secH);

            for (int b = BTN_LANG; b <= BTN_QUIT; b++) {
                float[] r = btnRects[b];
                boolean hov = hitRect(r, mouseX, mouseY);
                btnHover[b].to(hov ? 1f : 0f, 140f, UiEase.STANDARD);
                btnHover[b].update(dt);
                float hv = btnHover[b].value();
                boolean isQuit = (b == BTN_QUIT);
                int accent = isQuit ? 0xFFFF4D6D : accentGold;
                DrawUtil.drawRoundedRect(r[0], r[1], r[2], r[3], 8f,
                        TonalScheme.mix(0x461E1826, TonalScheme.withAlpha(accent, isQuit ? 105 : 68), hv));
                DrawUtil.drawRoundedOutline(r[0], r[1], r[2], r[3], 8f, 0.75f,
                        TonalScheme.mix(0x26FFFFFF, TonalScheme.withAlpha(accent, 195), hv));
                String txt = isQuit ? ClientLanguage.ui("Quit") : ClientLanguage.ui("Language");
                font.drawAligned(FontAtlas.TextStyle.CAPTION, txt,
                        r[0] + r[2] * 0.5f, font.centeredY(FontAtlas.TextStyle.CAPTION, r[1], r[3]),
                        TonalScheme.mix(0xFFDCD3E6, 0xFFFFFFFF, hv), false, FontAtlas.ALIGN_CENTER);
            }

            // Card Footer: Player identity chip + MC version
            float footY = cardY + cardH - 32f;
            DrawUtil.drawRoundedRect(cardX + pad, footY, btnW, 22f, 8f, 0x48100C16);
            DrawUtil.drawCircle(cardX + pad + 11f, footY + 11f, 3.2f, 0xFF4ADE80);
            String user = (mc.getSession() != null && mc.getSession().getUsername() != null)
                    ? mc.getSession().getUsername() : "Player";
            font.drawString(FontAtlas.TextStyle.CAPTION, font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, user, (int) (btnW - 64)),
                    cardX + pad + 19f, font.centeredY(FontAtlas.TextStyle.CAPTION, footY, 22f), 0xFFF5EEF9);
            String ver = "1.8.9";
            int vw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, ver);
            font.drawString(FontAtlas.TextStyle.CAPTION, ver,
                    cardX + pad + btnW - vw - 7f, font.centeredY(FontAtlas.TextStyle.CAPTION, footY, 22f), 0xAAFFD374);

            // --- Top-Right Live Vulkan Hardware & FPS Status Pill ---
            drawTopRightStatusPill(font, width, accentPrimary, accentGold);

            // --- Bottom-Right Compact Kitasan Wallpaper Carousel Switcher ---
            drawWallpaperDock(font, width, height, mouseX, mouseY, dt, accentPrimary, accentGold);

            // --- Bottom-Left Subtle Hint ---
            String hint = ClientLanguage.isChinese()
                    ? "壁纸/GIF 目录: MeowClient/wallpapers/"
                    : "Drop PNG/JPG/GIF in MeowClient/wallpapers/";
            font.drawString(FontAtlas.TextStyle.CAPTION, hint, 16f, height - 14f, 0xB8ECE4F2);

            uiFrame.list().popAlpha();
        }
    }

    private void drawTopRightStatusPill(UiFont font, int width, int accentPrimary, int accentGold) {
        String gpu = "GPU";
        try {
            VkEngine vk = VkEngine.get();
            if (vk != null && vk.ctx != null && vk.ctx.gpuName != null && !vk.ctx.gpuName.isEmpty()) {
                gpu = vk.ctx.gpuName.replace("NVIDIA GeForce ", "").replace(" Laptop GPU", "");
            }
        } catch (Throwable ignored) {
        }
        int fps = Minecraft.getDebugFPS();
        String text = gpu + (fps > 0 ? ("  ·  " + fps + " FPS") : "");
        int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, text);
        float pw = tw + 24f;
        float ph = 20f;
        float px = width - pw - 14f;
        float py = 12f;

        DrawUtil.drawShadow(px, py, pw, ph, 10f, 10f, 0f, 3f, 0x60000000);
        DrawUtil.drawBlur(px, py, pw, ph, 10f, 4.5f, 0x30130E1A);
        DrawUtil.drawRoundedRect(px, py, pw, ph, 10f, 0x98130E1A);
        DrawUtil.drawRoundedOutline(px, py, pw, ph, 10f, 0.75f, 0x3AFFFFFF);
        DrawUtil.drawCircle(px + 9.5f, py + ph * 0.5f, 2.4f, accentGold);
        font.drawString(FontAtlas.TextStyle.CAPTION, text,
                px + 16f, font.centeredY(FontAtlas.TextStyle.CAPTION, py, ph), 0xFFF3EBF8);
    }

    private void drawWallpaperDock(UiFont font, int width, int height, int mx, int my, float dt,
                                   int accentPrimary, int accentGold) {
        MenuWallpaperManager wm = MenuWallpaperManager.get();
        int count = Math.max(1, wm.count());
        String label = wm.currentTitle() + (wm.isCurrentAnimated() ? " [GIF]" : "")
                + "  " + (wm.currentIndex() + 1) + "/" + count;
        int labelW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, label);

        float btnSz = 18f;
        float dockH = 24f;
        float autoW = 30f;
        float fxW = 24f;
        float dirW = 24f;
        float dockW = 6f + btnSz + 6f + labelW + 8f + btnSz + 6f + autoW + 4f + fxW + 4f + dirW + 6f;
        float dockX = width - dockW - 14f;
        float dockY = height - dockH - 12f;

        DrawUtil.drawShadow(dockX, dockY, dockW, dockH, 12f, 12f, 0f, 3f, 0x68000000);
        DrawUtil.drawBlur(dockX, dockY, dockW, dockH, 12f, 5.0f, 0x30140E1A);
        DrawUtil.drawRoundedRect(dockX, dockY, dockW, dockH, 12f, 0xA8140E1A);
        DrawUtil.drawRoundedOutline(dockX, dockY, dockW, dockH, 12f, 0.8f, 0x3DFFFFFF);

        float cx = dockX + 5f;
        float cy = dockY + (dockH - btnSz) * 0.5f;

        // Prev button (<)
        setRect(prevRect, cx, cy, btnSz, btnSz);
        drawDockPill(prevRect, "<", prevHover, mx, my, dt, false, accentGold, font);
        cx += btnSz + 6f;

        // Wallpaper title + counter
        font.drawString(FontAtlas.TextStyle.CAPTION, label,
                cx, font.centeredY(FontAtlas.TextStyle.CAPTION, dockY, dockH), 0xFFFFF4FA);
        cx += labelW + 8f;

        // Next button (>)
        setRect(nextRect, cx, cy, btnSz, btnSz);
        drawDockPill(nextRect, ">", nextHover, mx, my, dt, false, accentGold, font);
        cx += btnSz + 6f;

        // Auto-slide toggle
        setRect(autoRect, cx, cy, autoW, btnSz);
        drawDockPill(autoRect, ClientLanguage.isChinese() ? "轮播" : "Auto",
                autoHover, mx, my, dt, wm.isAutoSlide(), accentPrimary, font);
        cx += autoW + 4f;

        // Ambient petals FX toggle
        setRect(fxRect, cx, cy, fxW, btnSz);
        drawDockPill(fxRect, "FX", fxHover, mx, my, dt, wm.isAmbientFx(), accentGold, font);
        cx += fxW + 4f;

        // Open Wallpapers Folder shortcut (+)
        setRect(dirRect, cx, cy, dirW, btnSz);
        drawDockPill(dirRect, "+", dirHover, mx, my, dt, false, accentGold, font);
    }

    private static void drawDockPill(float[] r, String txt, UiAnim anim, int mx, int my, float dt,
                                     boolean active, int accent, UiFont font) {
        boolean hov = hitRect(r, mx, my);
        anim.to(hov ? 1f : 0f, 130f, UiEase.STANDARD);
        anim.update(dt);
        float hv = anim.value();
        int bg = active
                ? TonalScheme.withAlpha(accent, Math.round(75 + 45 * hv))
                : TonalScheme.mix(0x36FFFFFF, TonalScheme.withAlpha(accent, 90), hv);
        int fg = active ? 0xFFFFFFFF : TonalScheme.mix(0xFFDDD2E8, 0xFFFFFFFF, hv);
        DrawUtil.drawRoundedRect(r[0], r[1], r[2], r[3], 6f, bg);
        if (active || hv > 0.1f) {
            DrawUtil.drawRoundedOutline(r[0], r[1], r[2], r[3], 6f, 0.7f,
                    TonalScheme.withAlpha(accent, Math.round(active ? 180 : 140 * hv)));
        }
        font.drawAligned(FontAtlas.TextStyle.CAPTION, txt,
                r[0] + r[2] * 0.5f, font.centeredY(FontAtlas.TextStyle.CAPTION, r[1], r[3]),
                fg, false, FontAtlas.ALIGN_CENTER);
    }

    private static void drawButtonIcon(int index, float x, float y, int color) {
        switch (index) {
            case BTN_SINGLE:
                // Play triangle / person icon
                DrawUtil.drawCircle(x, y - 2.6, 2.3, color);
                DrawUtil.drawRoundedOutline(x - 4.2, y + 0.8, 8.4, 4.6, 2.3, 1.1, color);
                break;
            case BTN_MULTI:
                // Globe / network icon
                DrawUtil.drawRoundedOutline(x - 4.6, y - 4.6, 9.2, 9.2, 4.6, 1.05, color);
                DrawUtil.line(x - 4.4, y, x + 4.4, y, 0.95, color);
                DrawUtil.line(x, y - 4.4, x, y + 4.4, 0.95, color);
                break;
            case BTN_OPTIONS:
                // Sliders icon
                DrawUtil.line(x - 4.5, y - 2.5, x + 4.5, y - 2.5, 1.05, color);
                DrawUtil.drawCircle(x + 1.5, y - 2.5, 1.5, color);
                DrawUtil.line(x - 4.5, y + 2.5, x + 4.5, y + 2.5, 1.05, color);
                DrawUtil.drawCircle(x - 1.5, y + 2.5, 1.5, color);
                break;
            case BTN_CLIENT:
                ClientIcons.sparkle(x, y, 4.4, color);
                break;
            default:
                break;
        }
    }

    public boolean mouseClicked(GuiScreen parent, Minecraft mc, int mouseX, int mouseY, int button) {
        if (button != 0 || mc == null) return false;
        if (hitRect(btnRects[BTN_SINGLE], mouseX, mouseY)) {
            mc.displayGuiScreen(new GuiSelectWorld(parent));
            return true;
        }
        if (hitRect(btnRects[BTN_MULTI], mouseX, mouseY)) {
            mc.displayGuiScreen(new GuiMultiplayer(parent));
            return true;
        }
        if (hitRect(btnRects[BTN_OPTIONS], mouseX, mouseY)) {
            mc.displayGuiScreen(new GuiOptions(parent, mc.gameSettings));
            return true;
        }
        if (hitRect(btnRects[BTN_CLIENT], mouseX, mouseY)) {
            mc.displayGuiScreen(new ClientSettingsScreen(parent));
            return true;
        }
        if (hitRect(btnRects[BTN_LANG], mouseX, mouseY)) {
            mc.displayGuiScreen(new GuiLanguage(parent, mc.gameSettings, mc.getLanguageManager()));
            return true;
        }
        if (hitRect(btnRects[BTN_QUIT], mouseX, mouseY)) {
            mc.shutdown();
            return true;
        }
        if (hitRect(prevRect, mouseX, mouseY)) {
            MenuWallpaperManager.get().previous();
            return true;
        }
        if (hitRect(nextRect, mouseX, mouseY)) {
            MenuWallpaperManager.get().next();
            return true;
        }
        if (hitRect(autoRect, mouseX, mouseY)) {
            MenuWallpaperManager.get().toggleAutoSlide();
            return true;
        }
        if (hitRect(fxRect, mouseX, mouseY)) {
            MenuWallpaperManager.get().toggleAmbientFx();
            return true;
        }
        if (hitRect(dirRect, mouseX, mouseY)) {
            openWallpaperFolder(mc);
            return true;
        }
        return false;
    }

    public boolean keyTyped(int keyCode) {
        if (keyCode == Keyboard.KEY_RIGHT || keyCode == Keyboard.KEY_D) {
            MenuWallpaperManager.get().next();
            return true;
        }
        if (keyCode == Keyboard.KEY_LEFT || keyCode == Keyboard.KEY_A) {
            MenuWallpaperManager.get().previous();
            return true;
        }
        return false;
    }

    private static void openWallpaperFolder(Minecraft mc) {
        if (mc == null || mc.mcDataDir == null) return;
        File dir = new File(mc.mcDataDir, "MeowClient/wallpapers");
        if (!dir.exists()) dir.mkdirs();
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void setRect(float[] r, float x, float y, float w, float h) {
        r[0] = x; r[1] = y; r[2] = w; r[3] = h;
    }

    private static boolean hitRect(float[] r, int mx, int my) {
        return mx >= r[0] && my >= r[1] && mx < r[0] + r[2] && my < r[1] + r[3];
    }
}
