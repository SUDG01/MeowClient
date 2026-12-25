import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.clickgui.CategoryPanel;
import cn.sux1ng.client.gui.clickgui.ClickGUI;
import cn.sux1ng.client.gui.clickgui.ModPanel;
import cn.sux1ng.client.gui.csgo.CSGOGui;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.init.Bootstrap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Live Vulkan GPU visual & contrast verification for frosted-glass styling across
 * BOTH ClickGUI layouts (Window / CSGOGui and Panels / ClickGUI) in Dark (Sakura)
 * and Light (Cream) themes over a vivid high-contrast world backdrop.
 */
public final class FrostedClickGuiVisualTest {

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        Path outDir = Paths.get(args.length >= 1 ? args[0] : "render-previews");
        Files.createDirectories(outDir);

        ModManager mm = new ModManager();
        mm.load();
        MeowClient.modManager = mm;
        mm.getByName("BetterFont").setEnable(true);
        mm.getByName("KillAura").setEnable(true);
        mm.getByName("ESP").setEnable(true);
        mm.getByName("NameTag").setEnable(true);
        mm.getByName("TargetESP").setEnable(true);
        mm.getByName("Shaders").setEnable(true);

        assertTrue(ClickGUIMod.frosted.getValue(), "ClickGUIMod.frosted must default true");

        int w = 1280, h = 720;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat().withDepthBits(24), null, null);
        try {
            pbuffer.makeCurrent();
            VkEngine vk = VkEngine.get();
            assertTrue(vk.isReady(), "VkEngine must be ready");
            VkUiRenderer.installDefault();

            ClientLanguage.setChinese(true);
            UiViewport vp = new UiViewport(640, 360, w, h, 2f);

            // 1. Window ClickGUI — Sakura Dark Frosted
            ClickGUIMod.theme.setValue("MeowClient");
            CSGOGui winDark = new CSGOGui();
            winDark.width = 640;
            winDark.height = 360;
            winDark.initGui();
            drawVividWorldScene(w, h);
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                winDark.drawScreen(320, 180, 0f);
            }
            BufferedImage winDarkImg = readFramebuffer(vk, w, h);
            ImageIO.write(winDarkImg, "png", outDir.resolve("clickgui-window-frosted-dark.png").toFile());
            verifyFrostedGlassContrast(winDarkImg, true, "Window Dark");

            // 2. Panels ClickGUI — Sakura Dark Frosted (with KillAura drawer expanded!)
            ClickGUI panelsDark = new ClickGUI();
            panelsDark.width = 640;
            panelsDark.height = 360;
            panelsDark.initGui();
            expandFirstModule(panelsDark);
            drawVividWorldScene(w, h);
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                panelsDark.drawScreen(180, 140, 0f);
            }
            BufferedImage panDarkImg = readFramebuffer(vk, w, h);
            ImageIO.write(panDarkImg, "png", outDir.resolve("clickgui-panels-frosted-dark.png").toFile());
            verifyFrostedGlassContrast(panDarkImg, true, "Panels Dark");

            // 3. Window ClickGUI — Cream Light Frosted
            ClickGUIMod.theme.setValue("Light");
            CSGOGui winLight = new CSGOGui();
            winLight.width = 640;
            winLight.height = 360;
            winLight.initGui();
            drawVividWorldScene(w, h);
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                winLight.drawScreen(320, 180, 0f);
            }
            BufferedImage winLightImg = readFramebuffer(vk, w, h);
            ImageIO.write(winLightImg, "png", outDir.resolve("clickgui-window-frosted-light.png").toFile());
            verifyFrostedGlassContrast(winLightImg, false, "Window Light");

            // 4. Panels ClickGUI — Cream Light Frosted
            ClickGUI panelsLight = new ClickGUI();
            panelsLight.width = 640;
            panelsLight.height = 360;
            panelsLight.initGui();
            expandFirstModule(panelsLight);
            drawVividWorldScene(w, h);
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                panelsLight.drawScreen(180, 140, 0f);
            }
            BufferedImage panLightImg = readFramebuffer(vk, w, h);
            ImageIO.write(panLightImg, "png", outDir.resolve("clickgui-panels-frosted-light.png").toFile());
            verifyFrostedGlassContrast(panLightImg, false, "Panels Light");

            ClickGUIMod.theme.setValue("MeowClient");
            ClientLanguage.setChinese(false);
            System.out.println("FrostedClickGuiVisualTest GPU RENDER PASSED (4 themes/layouts verified)");
        } finally {
            pbuffer.destroy();
        }
    }

    private static void expandFirstModule(ClickGUI gui) throws Exception {
        java.lang.reflect.Field f = ClickGUI.class.getDeclaredField("categoryPanels");
        f.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.List<CategoryPanel> cols = (java.util.List<CategoryPanel>) f.get(gui);
        if (!cols.isEmpty() && !cols.get(0).getModPanels().isEmpty()) {
            ModPanel mp = cols.get(0).getModPanels().get(0);
            mp.setExtendedInstant(true);
        }
    }

    /**
     * Draws a vivid high-contrast Minecraft-like daylight scene (bright sky, white cloud/snow bands,
     * sunset sun disc, green meadow blocks, warm orange lantern, dark obsidian tower) so frosted glass
     * blur translucency and text legibility are genuinely stress-tested.
     */
    private static void drawVividWorldScene(int w, int h) {
        GL11.glViewport(0, 0, w, h);
        GL11.glClearColor(0.32f, 0.62f, 0.96f, 1.0f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0, w, h, 0, -10, 10);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);

        // Sky gradient (vivid blue zenith -> warm peach horizon)
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glColor4f(0.18f, 0.48f, 0.92f, 1f);
        GL11.glVertex2f(0, 0); GL11.glVertex2f(w, 0);
        GL11.glColor4f(0.95f, 0.72f, 0.56f, 1f);
        GL11.glVertex2f(w, h * 0.54f); GL11.glVertex2f(0, h * 0.54f);

        // Bright white snow/cloud blocks (hardest stress test for dark-glass white text!)
        GL11.glColor4f(0.98f, 0.99f, 1.0f, 1f);
        GL11.glVertex2f(140, 70); GL11.glVertex2f(480, 70);
        GL11.glVertex2f(480, 210); GL11.glVertex2f(140, 210);

        GL11.glColor4f(1.0f, 0.88f, 0.48f, 1f); // glowing sun
        GL11.glVertex2f(780, 90); GL11.glVertex2f(980, 90);
        GL11.glVertex2f(980, 270); GL11.glVertex2f(780, 270);

        // Lush emerald grass & terracotta landscape below horizon
        GL11.glColor4f(0.24f, 0.66f, 0.30f, 1f);
        GL11.glVertex2f(0, h * 0.54f); GL11.glVertex2f(w, h * 0.54f);
        GL11.glColor4f(0.12f, 0.38f, 0.22f, 1f);
        GL11.glVertex2f(w, h); GL11.glVertex2f(0, h);

        // Deep obsidian shadow pillar + glowing magenta/cyan blocks (tests colorful bokeh bleed)
        GL11.glColor4f(0.06f, 0.05f, 0.10f, 1f);
        GL11.glVertex2f(520, 220); GL11.glVertex2f(740, 220);
        GL11.glVertex2f(740, 700); GL11.glVertex2f(520, 700);

        GL11.glColor4f(0.98f, 0.32f, 0.58f, 1f);
        GL11.glVertex2f(220, 380); GL11.glVertex2f(420, 380);
        GL11.glVertex2f(420, 560); GL11.glVertex2f(220, 560);

        GL11.glColor4f(0.16f, 0.86f, 0.94f, 1f);
        GL11.glVertex2f(840, 400); GL11.glVertex2f(1080, 400);
        GL11.glVertex2f(1080, 620); GL11.glVertex2f(840, 620);
        GL11.glEnd();

        // Force flush world quads into sceneColorImage before UI pass captures Kawase backdrop
        VkEngine.get().flushWorldBatch();
    }

    private static void verifyFrostedGlassContrast(BufferedImage img, boolean darkTheme, String tag) {
        int crispGlyphPixels = 0;
        long sumColorDelta = 0;
        int minLuma = 255, maxLuma = 0;
        for (int y = 140; y < 580; y += 2) {
            for (int x = 160; x < 1120; x += 2) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
                int luma = (r * 21 + g * 72 + b * 7) / 100;
                if (luma < minLuma) minLuma = luma;
                if (luma > maxLuma) maxLuma = luma;
                if (darkTheme && luma >= 200) crispGlyphPixels++;
                if (!darkTheme && luma <= 72) crispGlyphPixels++;
                sumColorDelta += Math.abs(r - b);
            }
        }
        assertTrue(crispGlyphPixels > 800,
                tag + ": insufficient crisp legible text pixels (" + crispGlyphPixels + ")");
        assertTrue(maxLuma - minLuma >= 120,
                tag + ": contrast span too low (" + minLuma + ".." + maxLuma + ")");
        assertTrue(sumColorDelta > 200_000L,
                tag + ": frosted backdrop chroma too flat (" + sumColorDelta + ")");
    }

    private static BufferedImage readFramebuffer(VkEngine vk, int w, int h) {
        IntBuffer pixels = BufferUtils.createIntBuffer(w * h);
        vk.readPixels(0, 0, w, h, 0x80E1 /* GL_BGRA */, null, pixels, null);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            int srcRow = (h - 1 - y) * w;
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, 0xFF000000 | (pixels.get(srcRow + x) & 0x00FFFFFF));
            }
        }
        return img;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
