import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkTextureManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiVideoSettings;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.src.Config;
import net.minecraft.util.ScreenShotHelper;
import net.optifine.DynamicLights;
import net.optifine.gui.GuiQualitySettingsOF;
import net.optifine.shaders.gui.GuiShaders;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Live RTX 4060 Vulkan + OptiFine 1.8.9 HD U M5 end-to-end visual & performance verification:
 *  - Boots real Minecraft on pure Vulkan (zero OpenGL)
 *  - Loads "MCP Development World", measures real 3D FPS & VkChunkArena telemetry
 *  - Enables 16x Vulkan Hardware Anisotropic Filtering and verifies VkTextureManager.maxAnisotropy == 16
 *  - Enables Fancy Dynamic Lights while holding a Torch and verifies DynamicLights.getCount() > 0
 *  - Captures real live screenshots of 3D world, Dynamic Lights, Video Settings, Quality Settings, and Vulkan Shaders Notice
 */
public final class OptiFineLiveSmokeTest {
    public static void main(String[] args) throws Exception {
        final Path outDir = Paths.get(args.length > 0 ? args[0] : "../out/optifine-live-smoke").toAbsolutePath().normalize();
        Files.createDirectories(outDir);

        Thread driver = new Thread(() -> runDrive(outDir), "OptiFineLiveDriver");
        driver.setDaemon(true);
        driver.start();

        Start.main(new String[]{"--width", "1280", "--height", "720"});
    }

    private static void runDrive(Path outDir) {
        try {
            Minecraft mc = waitForMinecraft(30_000);
            waitUntil(() -> mc.currentScreen instanceof GuiMainMenu && VkEngine.get().isReady(), 30_000, "GuiMainMenu");
            Thread.sleep(600);

            runOnMain(mc, () -> {
                System.out.printf("[OptiFineLive] Version=%s | Shaders=%s | MultiTex=%s | VBO=%s | MaxRenderDist=%.0f%n",
                        Config.getVersion(), Config.isShaders(), Config.isMultiTexture(),
                        Config.isVbo(), net.minecraft.client.settings.GameSettings.Options.RENDER_DISTANCE.getValueMax());
                if (Config.isShaders() || Config.isMultiTexture() || !Config.isVbo()) {
                    throw new AssertionError("Vulkan safety invariants violated at runtime!");
                }
            });

            File worldDir = new File(mc.mcDataDir, "saves/MCP Development World");
            if (!worldDir.isDirectory()) {
                throw new AssertionError("Missing test world: " + worldDir.getAbsolutePath());
            }

            System.out.println("[OptiFineLive] Launching MCP Development World...");
            runOnMain(mc, () -> mc.launchIntegratedServer("MCP Development World", "MCP Development World", null));
            waitUntil(() -> mc.theWorld != null && mc.thePlayer != null && mc.currentScreen == null, 45_000, "WorldLoad");

            // Wait for chunks to finish meshing
            Thread.sleep(3000);

            // Apply 16x Hardware Vulkan Anisotropic Filtering directly on block atlas & verify VkTextureManager
            final int[] savedOpts = new int[2];
            runOnMain(mc, () -> {
                savedOpts[0] = mc.gameSettings.ofAfLevel;
                savedOpts[1] = mc.gameSettings.ofDynamicLights;
                mc.gameSettings.ofAfLevel = 16;
                mc.getTextureManager().bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
                net.optifine.util.TextureUtils.applyAnisotropicLevel();
                int atlasId = mc.getTextureMapBlocks().getGlTextureId();
                VkTextureManager.Texture tex = VkEngine.get().textures.getTexture(atlasId);
                System.out.printf("[OptiFineLive] BlockAtlas texId=%d size=%dx%d mips=%d maxAnisotropy=%.1f%n",
                        atlasId, tex.width, tex.height, tex.mipLevels, tex.maxAnisotropy);
                if (tex.maxAnisotropy < 15.5f) {
                    throw new AssertionError("Expected Vulkan block atlas maxAnisotropy=16.0, got " + tex.maxAnisotropy);
                }
            });

            Thread.sleep(400);
            VkEngine vk = VkEngine.get();
            double worldFps = measureFps(2000);
            System.out.printf("[OptiFineLive] 3D World (OptiFine M5 + 16x Vulkan AF): %.1f FPS | Draws=%d (Chunks=%d) | Arena=%.1f/%.1fMB%n",
                    worldFps, vk.lastFrameDraws, vk.lastFrameChunkDraws,
                    vk.chunkArena.usedBytes() / (1024.0 * 1024.0), vk.chunkArena.totalAllocatedBytes() / (1024.0 * 1024.0));
            capture(mc, outDir, "of-live-world-16xaf.png");

            // Test Fancy Dynamic Lights live with Torch held in hand!
            final ItemStack[] savedHeld = new ItemStack[1];
            runOnMain(mc, () -> {
                mc.gameSettings.ofDynamicLights = 2; // Fancy
                savedHeld[0] = mc.thePlayer.inventory.mainInventory[mc.thePlayer.inventory.currentItem];
                mc.thePlayer.inventory.mainInventory[mc.thePlayer.inventory.currentItem] = new ItemStack(Blocks.torch, 1);
            });
            Thread.sleep(700);
            runOnMain(mc, () -> {
                int dlCount = DynamicLights.getCount();
                System.out.printf("[OptiFineLive] DynamicLights active count=%d (isDynamicLights=%s)%n",
                        dlCount, Config.isDynamicLights());
                if (dlCount <= 0) {
                    throw new AssertionError("Expected DynamicLights.getCount() > 0 while holding torch!");
                }
            });
            capture(mc, outDir, "of-live-dynamiclights.png");

            // Restore held item & capture OptiFine Video Settings screens
            runOnMain(mc, () -> {
                mc.thePlayer.inventory.mainInventory[mc.thePlayer.inventory.currentItem] = savedHeld[0];
                mc.displayGuiScreen(new GuiVideoSettings(null, mc.gameSettings));
            });
            Thread.sleep(450);
            capture(mc, outDir, "of-live-videosettings.png");

            runOnMain(mc, () -> mc.displayGuiScreen(new GuiQualitySettingsOF(null, mc.gameSettings)));
            Thread.sleep(450);
            capture(mc, outDir, "of-live-quality.png");

            runOnMain(mc, () -> mc.displayGuiScreen(new GuiShaders(null, mc.gameSettings)));
            Thread.sleep(450);
            capture(mc, outDir, "of-live-shaders-notice.png");

            // Restore options & quit cleanly
            runOnMain(mc, () -> {
                mc.gameSettings.ofAfLevel = savedOpts[0];
                mc.gameSettings.ofDynamicLights = savedOpts[1];
                mc.loadWorld(null);
                mc.displayGuiScreen(new GuiMainMenu());
            });
            Thread.sleep(500);
            System.out.println("[OptiFineLive] ALL LIVE CHECKS PASSED!");
            runOnMain(mc, mc::shutdown);
        } catch (Throwable t) {
            t.printStackTrace();
            Runtime.getRuntime().halt(2);
        }
    }

    private static Minecraft waitForMinecraft(long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.gameSettings != null) return mc;
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for Minecraft");
    }

    private static void waitUntil(java.util.function.BooleanSupplier cond, long timeoutMs, String label) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for " + label);
    }

    private static void runOnMain(Minecraft mc, Runnable task) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        final Throwable[] err = new Throwable[1];
        mc.addScheduledTask(() -> {
            try { task.run(); } catch (Throwable t) { err[0] = t; } finally { latch.countDown(); }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) throw new AssertionError("Timed out running on main thread");
        if (err[0] != null) throw new RuntimeException(err[0]);
    }

    private static double measureFps(long durationMs) throws Exception {
        VkEngine vk = VkEngine.get();
        long startFrames = vk.ctx.frameCounter;
        long t0 = System.nanoTime();
        Thread.sleep(durationMs);
        long dtNs = System.nanoTime() - t0;
        long dFrames = vk.ctx.frameCounter - startFrames;
        return dFrames * 1_000_000_000.0 / Math.max(1L, dtNs);
    }

    private static void capture(Minecraft mc, Path outDir, String fileName) throws Exception {
        runOnMain(mc, () -> {
            ScreenShotHelper.saveScreenshot(outDir.toFile(), fileName, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        });
        Path shot = outDir.resolve("screenshots").resolve(fileName);
        if (!Files.isRegularFile(shot)) {
            throw new AssertionError("Screenshot not created: " + shot);
        }
        System.out.println("[OptiFineLive] Captured " + shot + " (" + Files.size(shot) + " bytes)");
    }
}
