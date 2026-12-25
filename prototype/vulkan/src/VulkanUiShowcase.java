import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiDrawList;
import cn.sux1ng.client.render.ui.UiViewport;
import org.lwjgl.glfw.Callbacks;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.system.MemoryStack;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.GLFWVulkan.glfwVulkanSupported;
import static org.lwjgl.system.MemoryStack.stackPush;

/**
 * Interactive Vulkan 2D UI showcase + automated offscreen pixel verification harness.
 *
 * <p>Drives {@link VulkanUiBackend} purely through the shared {@link UiDrawList}, {@link FontAtlas},
 * and {@link TonalScheme} — verifying SDF shapes, Dual Kawase frosted blur, CJK/Latin font atlas
 * uploads, rounded avatar clipping, dynamic scissor clipping, and swapchain resizing.</p>
 */
public final class VulkanUiShowcase {
    private static final String AVATAR_KEY = "demo_avatar";

    public static void main(String[] args) throws IOException {
        boolean verifyUi = false;
        boolean smoke = false;
        Path previewDir = Paths.get("../../out/vulkan-prototype/previews");
        for (int i = 0; i < args.length; i++) {
            if ("--verify-ui".equals(args[i])) verifyUi = true;
            else if ("--smoke".equals(args[i])) smoke = true;
            else if ("--out".equals(args[i]) && i + 1 < args.length) previewDir = Paths.get(args[++i]);
        }

        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        glfwSetErrorCallback(errors);
        if (!glfwInit()) throw new IllegalStateException("GLFW init failed");
        if (!glfwVulkanSupported()) throw new IllegalStateException("Vulkan loader/driver unavailable");

        glfwWindowHint(GLFW_CLIENT_API, GLFW_NO_API);
        if (verifyUi && !smoke) {
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        }
        long window = glfwCreateWindow(1280, 720, "MeowClient - Vulkan UI Showcase (1/2/3 Theme, Esc Quit)", 0, 0);
        if (window == 0) throw new IllegalStateException("GLFW window creation failed");

        final int[] themeIdx = {0};
        try (VulkanUiBackend backend = new VulkanUiBackend(window, Paths.get("shaders"))) {
            backend.registerArgbTexture(AVATAR_KEY, 32, 32, makeDemoAvatar(32));
            glfwSetFramebufferSizeCallback(window, (h, w, ht) -> backend.markSwapchainDirty());
            glfwSetKeyCallback(window, (h, key, scancode, action, mods) -> {
                if (action != GLFW_PRESS) return;
                if (key == GLFW_KEY_ESCAPE) glfwSetWindowShouldClose(h, true);
                else if (key == GLFW_KEY_1) themeIdx[0] = 0;
                else if (key == GLFW_KEY_2) themeIdx[0] = 1;
                else if (key == GLFW_KEY_3) themeIdx[0] = 2;
            });

            if (verifyUi) {
                runOffscreenVerification(backend, previewDir);
            }
            if (smoke || !verifyUi) {
                runInteractiveOrSmokeLoop(window, backend, themeIdx, smoke);
            }
        } finally {
            Callbacks.glfwFreeCallbacks(window);
            glfwDestroyWindow(window);
            glfwTerminate();
            glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void runOffscreenVerification(VulkanUiBackend backend, Path previewDir) throws IOException {
        Files.createDirectories(previewDir);
        UiViewport vp = new UiViewport(640f, 360f, 1280, 720, 2.0f);
        String[] names = {"sakura", "twilight", "cream"};
        TonalScheme[] schemes = {TonalScheme.SAKURA, TonalScheme.TWILIGHT, TonalScheme.CREAM};
        UiDrawList list = new UiDrawList();

        for (int i = 0; i < schemes.length; i++) {
            backend.setBackdrop(1.2f + i * 0.7f, i);
            list.clear();
            buildShowcaseUi(list, schemes[i], vp, 1.2f);
            BufferedImage img = backend.renderOffscreenReadback(list, vp);
            Path out = previewDir.resolve("vk-ui-" + names[i] + ".png");
            ImageIO.write(img, "png", out.toFile());
            verifyPixels(img, names[i]);
        }

        // Dedicated scissor & blur verification test
        backend.setBackdrop(0.5f, 0);
        list.clear();
        BufferedImage rawBackdrop = backend.renderOffscreenReadback(list, vp);
        list.clear();
        list.blurRect(80, 60, 480, 240, 18, 6.0f, TonalScheme.withAlpha(0xFF14111D, 0.25f));
        list.pushClip(100, 100, 60, 40);
        list.roundedRect(80, 80, 200, 120, 4, 0xFFFF00FF);
        list.popClip();
        BufferedImage blurredAndClipped = backend.renderOffscreenReadback(list, vp);

        // Verify scissor: pixel (120,115) logical -> (240,230) physical is inside clip (magenta),
        // while (180,115) logical -> (360,230) physical is outside clip (must NOT be magenta).
        int inside = blurredAndClipped.getRGB(240, 230);
        int outside = blurredAndClipped.getRGB(360, 230);
        require(((inside >> 16) & 0xFF) > 220 && (inside & 0xFF) > 220 && ((inside >> 8) & 0xFF) < 40,
                "Clipped inside pixel not magenta: " + Integer.toHexString(inside));
        require(!(((outside >> 16) & 0xFF) > 220 && (outside & 0xFF) > 220 && ((outside >> 8) & 0xFF) < 40),
                "Scissor clip leaked outside bounds: " + Integer.toHexString(outside));

        // Verify Kawase blur actually samples the aurora (non-black!) and softens high-frequency grid contrast.
        double rawContrast = gridEdgeContrast(rawBackdrop, 400, 260, 860, 520);
        double blurContrast = gridEdgeContrast(blurredAndClipped, 400, 260, 860, 520);
        double blurLuma = meanLuminance(blurredAndClipped, 400, 260, 860, 520);
        require(blurLuma > 12.0, "Kawase blur sampled black/unbound texture: luma=" + blurLuma);
        require(blurContrast > 0.01 && blurContrast < rawContrast * 0.85,
                "Kawase blur did not soften backdrop contrast cleanly: raw=" + rawContrast + " blur=" + blurContrast);

        System.out.println("PASS Vulkan UI verification: 3 themes rendered to " + previewDir.toAbsolutePath()
                + ", scissor clipping verified, Kawase blur softened contrast ("
                + String.format("%.2f -> %.2f, luma=%.1f", rawContrast, blurContrast, blurLuma) + ")");
    }

    private static void verifyPixels(BufferedImage img, String name) {
        int w = img.getWidth(), h = img.getHeight();
        long sumR = 0, sumG = 0, sumB = 0;
        int distinct = 0;
        int prev = img.getRGB(0, 0);
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int c = img.getRGB(x, y);
                if (c != prev) { distinct++; prev = c; }
                sumR += (c >> 16) & 0xFF;
                sumG += (c >> 8) & 0xFF;
                sumB += c & 0xFF;
            }
        }
        require(distinct > 2000, "Vulkan render for " + name + " has too little visual variation: " + distinct);
        require(sumR + sumG + sumB > 100000, "Vulkan render for " + name + " looks blank");
    }

    private static double meanLuminance(BufferedImage img, int x0, int y0, int x1, int y1) {
        double sum = 0;
        int count = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                int c = img.getRGB(x, y);
                sum += ((c >> 16) & 0xFF) * 0.299 + ((c >> 8) & 0xFF) * 0.587 + (c & 0xFF) * 0.114;
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    private static double gridEdgeContrast(BufferedImage img, int x0, int y0, int x1, int y1) {
        double sum = 0;
        int count = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1 - 1; x += 2) {
                int a = img.getRGB(x, y);
                int b = img.getRGB(x + 1, y);
                int dr = Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF));
                int dg = Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF));
                int db = Math.abs((a & 0xFF) - (b & 0xFF));
                sum += dr + dg + db;
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    private static void runInteractiveOrSmokeLoop(long window, VulkanUiBackend backend, int[] themeIdx, boolean smoke) {
        UiDrawList list = new UiDrawList();
        double start = glfwGetTime();
        int frames = 0;
        int initialW = 0, initialH = 0;
        boolean sawResize = false;

        while (!glfwWindowShouldClose(window)) {
            glfwPollEvents();
            float time = (float) (glfwGetTime() - start);
            if (smoke && time > 20f) throw new IllegalStateException("Vulkan UI smoke test timed out");

            int fbW, fbH;
            try (MemoryStack s = stackPush()) {
                IntBuffer w = s.mallocInt(1), h = s.mallocInt(1);
                glfwGetFramebufferSize(window, w, h);
                fbW = w.get(0);
                fbH = h.get(0);
            }
            if (fbW <= 0 || fbH <= 0) {
                glfwWaitEventsTimeout(0.05);
                continue;
            }

            float scale = fbW >= 960 ? 2.0f : 1.5f;
            UiViewport vp = new UiViewport(fbW / scale, fbH / scale, fbW, fbH, scale);
            TonalScheme scheme = themeIdx[0] == 1 ? TonalScheme.TWILIGHT
                    : (themeIdx[0] == 2 ? TonalScheme.CREAM : TonalScheme.SAKURA);
            backend.setBackdrop(time, themeIdx[0]);
            list.clear();
            buildShowcaseUi(list, scheme, vp, time);

            if (!backend.presentFrame(list, vp)) continue;
            frames++;
            if (smoke && frames == 1) {
                initialW = backend.swapchainWidth();
                initialH = backend.swapchainHeight();
            }
            if (smoke && frames == 15) {
                glfwSetWindowSize(window, 960, 560);
            }
            if (smoke && backend.swapchainGenerations() >= 2
                    && (backend.swapchainWidth() != initialW || backend.swapchainHeight() != initialH)) {
                sawResize = true;
            }
            if (smoke && frames >= 50 && sawResize) {
                System.out.println("PASS Vulkan UI smoke: " + frames + " presented frames, "
                        + backend.swapchainGenerations() + " swapchains, resized cleanly");
                return;
            }
        }
        if (smoke) throw new IllegalStateException("Window closed before smoke completed");
    }

    /** Builds a NeoRaven-inspired ClickGUI + DynamicIsland + TargetHUD + ArrayList purely via UiDrawList. */
    private static void buildShowcaseUi(UiDrawList ui, TonalScheme s, UiViewport vp, float time) {
        FontAtlas font = FontAtlas.shared();
        float w = vp.logicalWidth;
        float h = vp.logicalHeight;

        // 1. Dynamic Island (top center, frosted pill + accent glow)
        float islandW = 196f, islandH = 24f;
        float islandX = (w - islandW) * 0.5f, islandY = 8f;
        ui.bloom(islandX, islandY, islandW, islandH, 12f, 10f, TonalScheme.withAlpha(s.primary, s.dark ? 45 : 30));
        ui.shadow(islandX, islandY, islandW, islandH, 12f, 10f, 1f, 3f, s.shadow);
        ui.blurRect(islandX, islandY, islandW, islandH, 12f, 6.0f, s.frostTint);
        ui.roundedOutline(islandX, islandY, islandW, islandH, 12f, 1.0f, s.frostBorder);
        ui.circle(islandX + 14f, islandY + islandH * 0.5f, 3.2f, s.primary);
        font.emitText(ui, FontAtlas.TextStyle.BODY, "MeowClient", islandX + 24f,
                FontAtlas.centeredY(FontAtlas.TextStyle.BODY, islandY, islandH), s.onSurface, false, FontAtlas.ALIGN_LEFT);
        ui.roundedRect(islandX + 88f, islandY + 5f, 32f, 14f, 7f, s.primaryContainer);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, "Vulkan", islandX + 104f,
                FontAtlas.centeredY(FontAtlas.TextStyle.CAPTION, islandY + 5f, 14f), s.onPrimaryContainer, false, FontAtlas.ALIGN_CENTER);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, "240 FPS", islandX + islandW - 10f,
                FontAtlas.centeredY(FontAtlas.TextStyle.CAPTION, islandY, islandH), s.primary, false, FontAtlas.ALIGN_RIGHT);

        // 2. NeoRaven-inspired Frosted ClickGUI Shell (centered)
        float winW = Math.min(480f, w - 40f), winH = Math.min(270f, h - 76f);
        float winX = (w - winW) * 0.5f, winY = 44f;
        ui.shadow(winX, winY, winW, winH, 18f, 16f, 2f, 6f, s.shadow);
        ui.blurRect(winX, winY, winW, winH, 18f, 6.5f, s.frostTint);
        ui.roundedGradientV(winX, winY, winW, winH, 18f,
                TonalScheme.withAlpha(s.surfaceLow, s.dark ? 185 : 210),
                TonalScheme.withAlpha(s.surfaceDim, s.dark ? 210 : 225));
        ui.roundedOutline(winX, winY, winW, winH, 18f, 1.0f, s.frostBorder);

        // Sidebar rail
        float railW = 86f;
        ui.roundedRect(winX + 6f, winY + 6f, railW, winH - 12f, 14f, 10f, 10f, 14f,
                TonalScheme.withAlpha(s.surfaceLowest, s.dark ? 190 : 220));
        font.emitText(ui, FontAtlas.TextStyle.TITLE, "Meow", winX + 16f, winY + 14f, s.onSurface, false, FontAtlas.ALIGN_LEFT);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, "R9 · Vulkan", winX + 16f, winY + 30f, s.primary, false, FontAtlas.ALIGN_LEFT);

        String[] cats = {"战斗", "移动", "玩家", "视觉", "世界", "信息"};
        for (int i = 0; i < cats.length; i++) {
            float cy = winY + 50f + i * 26f;
            boolean active = i == 3;
            if (active) {
                ui.roundedRect(winX + 11f, cy, railW - 10f, 22f, 11f, s.primaryContainer);
                ui.roundedRect(winX + 12f, cy + 5f, 2.5f, 12f, 1.25f, s.primary);
            }
            font.emitText(ui, FontAtlas.TextStyle.BODY, cats[i], winX + 22f,
                    FontAtlas.centeredY(FontAtlas.TextStyle.BODY, cy, 22f),
                    active ? s.onPrimaryContainer : s.onSurfaceVariant, false, FontAtlas.ALIGN_LEFT);
        }
        // Circular avatar in sidebar bottom
        ui.circle(winX + 6f + railW * 0.5f, winY + winH - 26f, 14f, s.primary);
        ui.texturedQuad(AVATAR_KEY, winX + 6f + railW * 0.5f - 12f, winY + winH - 38f, 24f, 24f,
                0f, 0f, 1f, 1f, 0xFFFFFFFF, 12f);

        // Module column
        float listX = winX + railW + 14f;
        float listW = 148f;
        ui.roundedRect(listX, winY + 12f, listW, 24f, 12f, TonalScheme.withAlpha(s.surface, 220));
        ui.roundedOutline(listX, winY + 12f, listW, 24f, 12f, 0.8f, s.outlineVariant);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, "搜索功能 / 参数...", listX + 12f,
                FontAtlas.centeredY(FontAtlas.TextStyle.CAPTION, winY + 12f, 24f), s.onSurfaceVariant, false, FontAtlas.ALIGN_LEFT);

        String[] mods = {"实体高亮 ESP", "姓名标签 NameTag", "移动轨迹 Trail", "跳跃光环 Ring", "命中特效 Petals", "弹道预览 Arc"};
        boolean[] enabled = {true, true, false, true, true, false};
        ui.pushClip(listX, winY + 42f, listW, winH - 52f);
        for (int i = 0; i < mods.length; i++) {
            float my = winY + 44f + i * 34f;
            boolean sel = i == 0;
            ui.roundedRect(listX, my, listW, 30f, 10f, sel ? s.primaryContainer : TonalScheme.withAlpha(s.surface, 210));
            if (sel) ui.roundedOutline(listX, my, listW, 30f, 10f, 0.9f, TonalScheme.withAlpha(s.primary, 150));
            font.emitText(ui, FontAtlas.TextStyle.BODY, mods[i], listX + 10f,
                    FontAtlas.centeredY(FontAtlas.TextStyle.BODY, my, 30f),
                    sel ? s.onPrimaryContainer : s.onSurface, false, FontAtlas.ALIGN_LEFT);
            ui.circle(listX + listW - 12f, my + 15f, 3.2f, enabled[i] ? s.primary : s.outline);
        }
        ui.popClip();

        // Detail inspector column
        float detX = listX + listW + 12f;
        float detW = winX + winW - detX - 12f;
        font.emitText(ui, FontAtlas.TextStyle.SUBTITLE, "实体高亮 ESP", detX, winY + 14f, s.onSurface, false, FontAtlas.ALIGN_LEFT);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, "视觉 · Material 3 SDF 渲染", detX, winY + 28f, s.onSurfaceVariant, false, FontAtlas.ALIGN_LEFT);
        ui.rect(detX, winY + 42f, detW, 0.75f, s.outlineVariant);

        // Setting cards with M3 switch & slider
        float sy = winY + 50f;
        ui.roundedRect(detX, sy, detW, 32f, 10f, TonalScheme.withAlpha(s.surface, 225));
        font.emitText(ui, FontAtlas.TextStyle.BODY, "跟随主题配色", detX + 10f,
                FontAtlas.centeredY(FontAtlas.TextStyle.BODY, sy, 32f), s.onSurface, false, FontAtlas.ALIGN_LEFT);
        drawM3Switch(ui, s, detX + detW - 38f, sy + 9f, 28f, 14f, 1.0f);

        sy += 38f;
        ui.roundedRect(detX, sy, detW, 42f, 10f, TonalScheme.withAlpha(s.surface, 225));
        font.emitText(ui, FontAtlas.TextStyle.BODY, "线条柔和度", detX + 10f, sy + 7f, s.onSurface, false, FontAtlas.ALIGN_LEFT);
        float pulse = 0.55f + 0.25f * (float) Math.sin(time * 1.4f);
        ui.roundedRect(detX + detW - 36f, sy + 6f, 28f, 14f, 7f, s.surfaceHighest);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, String.format("%.1f", 1.0f + pulse * 3.0f),
                detX + detW - 22f, FontAtlas.centeredY(FontAtlas.TextStyle.CAPTION, sy + 6f, 14f),
                s.primary, false, FontAtlas.ALIGN_CENTER);
        float trackW = detW - 20f;
        ui.roundedRect(detX + 10f, sy + 28f, trackW, 4f, 2f, s.surfaceHighest);
        ui.roundedGradientH(detX + 10f, sy + 28f, trackW * pulse, 4f, 2f, s.primary, s.secondary);
        ui.circle(detX + 10f + trackW * pulse, sy + 30f, 4.5f, s.primary);

        // 3. TargetHUD preview (bottom-left)
        float thX = 16f, thY = h - 64f, thW = 164f, thH = 48f;
        ui.shadow(thX, thY, thW, thH, 14f, 10f, 1f, 3f, s.shadow);
        ui.blurRect(thX, thY, thW, thH, 14f, 5.5f, s.frostTint);
        ui.roundedOutline(thX, thY, thW, thH, 14f, 0.9f, s.frostBorder);
        ui.texturedQuad(AVATAR_KEY, thX + 9f, thY + 9f, 30f, 30f, 0f, 0f, 1f, 1f, 0xFFFFFFFF, 9f);
        font.emitText(ui, FontAtlas.TextStyle.BODY, "Sux1ng", thX + 47f, thY + 9f, s.onSurface, false, FontAtlas.ALIGN_LEFT);
        font.emitText(ui, FontAtlas.TextStyle.CAPTION, "16.4 HP · WIN", thX + 47f, thY + 21f, s.success, false, FontAtlas.ALIGN_LEFT);
        ui.roundedRect(thX + 47f, thY + 34f, 104f, 5f, 2.5f, s.surfaceHighest);
        ui.roundedGradientH(thX + 47f, thY + 34f, 84f, 5f, 2.5f, s.primary, s.tertiary);

        // 4. ArrayList preview (top-right)
        String[] activeMods = {"KillAura  Switch", "Velocity  60%", "Scaffold  Expand"};
        for (int i = 0; i < activeMods.length; i++) {
            float tw = font.measureWidth(FontAtlas.TextStyle.BODY, activeMods[i]);
            float ax = w - tw - 22f;
            float ay = 10f + i * 20f;
            ui.blurRect(ax, ay, tw + 14f, 17f, 6f, 4.5f, s.frostTint);
            ui.roundedRect(w - 10f, ay + 4f, 2.5f, 9f, 1.25f, TonalScheme.mix(s.primary, s.secondary, i * 0.45f));
            font.emitText(ui, FontAtlas.TextStyle.BODY, activeMods[i], ax + 6f,
                    FontAtlas.centeredY(FontAtlas.TextStyle.BODY, ay, 17f), s.onSurface, false, FontAtlas.ALIGN_LEFT);
        }
    }

    private static void drawM3Switch(UiDrawList ui, TonalScheme s, float x, float y, float w, float h, float t) {
        float r = h * 0.5f;
        ui.roundedRect(x, y, w, h, r, TonalScheme.mix(s.surfaceHighest, s.primary, t));
        ui.circle(x + r + (w - h) * t, y + r, h * (0.28f + 0.11f * t), TonalScheme.mix(s.outline, s.onPrimary, t));
    }

    private static int[] makeDemoAvatar(int size) {
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                // Stylized pixel Steve/cat avatar for offline Vulkan preview
                int bg = (y < size / 4) ? 0xFF3E2949 : 0xFFF3C7AE;
                if (y >= size * 3 / 8 && y < size / 2 && ((x >= size / 4 && x < size * 3 / 8) || (x >= size * 5 / 8 && x < size * 3 / 4))) {
                    bg = 0xFF3A2859;
                } else if (y >= size * 5 / 8 && y < size * 3 / 4 && x >= size * 3 / 8 && x < size * 5 / 8) {
                    bg = 0xFFD9879F;
                }
                pixels[y * size + x] = bg;
            }
        }
        return pixels;
    }

    private static void require(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
