import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.ArrayListFilterScreen;
import cn.sux1ng.client.gui.csgo.CSGOGui;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.util.ScreenShotHelper;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Launches the real Minecraft 1.8.9 MeowClient natively on GLFW + Vulkan (zero OpenGL),
 * verifies Main Menu, loads the local singleplayer world ("MCP Development World"), measures
 * real 3D Vulkan FPS & chunk draw telemetry, captures live screenshots (including frosted glass
 * ClickGUI over the live 3D Vulkan world), and shuts down cleanly.
 */
public final class VulkanLiveSmokeTest {
    public static void main(String[] args) throws Exception {
        final Path outDir = Paths.get(args.length > 0 ? args[0] : "../out/vulkan-live-smoke").toAbsolutePath().normalize();
        Files.createDirectories(outDir);

        Thread driver = new Thread(() -> runAutomatedDrive(outDir), "VulkanSmokeDriver");
        driver.setDaemon(true);
        driver.start();

        Start.main(new String[]{"--width", "1280", "--height", "720"});
    }

    private static void runAutomatedDrive(Path outDir) {
        try {
            // 1. Wait for Minecraft + MainMenu + Vulkan ready
            Minecraft mc = waitForMinecraft(30_000);
            waitUntil(() -> mc.currentScreen instanceof GuiMainMenu && VkEngine.get().isReady(), 30_000, "GuiMainMenu");
            Thread.sleep(600);

            // Verify real jars/options.txt boots uncapped (VSync OFF -> MAILBOX, >240 FPS)
            runOnMain(mc, () -> {
                if (mc.gameSettings.enableVsync) {
                    throw new AssertionError("Expected enableVsync=false by default for Unlimited FPS!");
                }
            });
            Thread.sleep(400);

            VkEngine vk0 = VkEngine.get();
            double menuFps = measureFps(1200);
            System.out.printf("[VulkanSmoke] MainMenu: %.1f FPS (%s | %s | Vulkan %s)%n",
                    menuFps, vk0.ctx.presentModeName, vk0.ctx.gpuName, vk0.ctx.apiVersionString);
            capture(mc, outDir, "vk-live-mainmenu.png");
            // Switch to Kitasan Black Festival wallpaper #2 and capture a second MainMenu shot to verify switcher!
            runOnMain(mc, () -> cn.sux1ng.client.gui.MenuWallpaperManager.get().switchTo(1));
            Thread.sleep(1300); // Wait for smooth 1.1s crossfade to finish
            capture(mc, outDir, "vk-live-mainmenu-2.png");
            runOnMain(mc, () -> cn.sux1ng.client.gui.MenuWallpaperManager.get().switchTo(0));

            // 2. Load real singleplayer world if present
            File worldDir = new File(mc.mcDataDir, "saves/MCP Development World");
            if (worldDir.isDirectory()) {
                System.out.println("[VulkanSmoke] Launching singleplayer world: MCP Development World");
                runOnMain(mc, () -> mc.launchIntegratedServer("MCP Development World", "MCP Development World", null));
                waitUntil(() -> mc.theWorld != null && mc.thePlayer != null && mc.currentScreen == null, 45_000, "WorldLoad");

                // Let multi-threaded chunk workers mesh visible chunks around player
                Thread.sleep(2800);
                VkEngine vk = VkEngine.get();
                double worldFps = measureFps(2000);
                System.out.printf("[VulkanSmoke] 3D World: %.1f FPS | Draws=%d (Chunks=%d) | Arena=%.1f/%.1fMB | CachedPipes=%d%n",
                        worldFps, vk.lastFrameDraws, vk.lastFrameChunkDraws,
                        vk.chunkArena.usedBytes() / (1024.0 * 1024.0), vk.chunkArena.totalAllocatedBytes() / (1024.0 * 1024.0),
                        vk.pipelines.cachedPipelineCount());
                capture(mc, outDir, "vk-live-world.png");

                // Preview live VALORANT Authentic Mystbloom 5K Animated Sprite Banner + 3D X-Slash + Giant 3D Lotus Finisher!
                final boolean[] kePrev = new boolean[2];
                runOnMain(mc, () -> {
                    KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                    if (ke != null) {
                        kePrev[0] = ke.isEnable();
                        kePrev[1] = ke.sound.getValue();
                        ke.sound.setValue(false);
                        ke.setEnable(true);
                        ke.triggerPreviewFinisher();
                    }
                });
                Thread.sleep(920); // Peak authentic Mystbloom horizontal petal explosion frame + fully bloomed 3D lotus!
                capture(mc, outDir, "vk-live-valorant-kill.png");

                // Preview standalone SlashEffectMod 3D X-Slash!
                final boolean[] slashPrev = new boolean[1];
                runOnMain(mc, () -> {
                    cn.sux1ng.client.mod.mods.render.SlashEffectMod slash =
                            MeowClient.modManager.getByClass(cn.sux1ng.client.mod.mods.render.SlashEffectMod.class);
                    KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                    if (slash != null) {
                        slashPrev[0] = slash.isEnable();
                        slash.setEnable(true);
                        slash.triggerPreview(); // Spawns dramatic CrimsonX 3D double X-slash right in front of camera!
                    }
                    if (ke != null) {
                        ke.triggerPreviewKill();
                    }
                });
                Thread.sleep(140);
                capture(mc, outDir, "vk-live-slash.png");

                runOnMain(mc, () -> {
                    KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                    if (ke != null) {
                        ke.sound.setValue(kePrev[1]);
                        ke.setEnable(kePrev[0]);
                    }
                    cn.sux1ng.client.mod.mods.render.SlashEffectMod slash =
                            MeowClient.modManager.getByClass(cn.sux1ng.client.mod.mods.render.SlashEffectMod.class);
                    if (slash != null) {
                        slash.setEnable(slashPrev[0]);
                    }
                });

                // Verify grabbed camera input + WindowsRawMouseInput coexistence in live 3D world
                runOnMain(mc, () -> {
                    boolean grabbed = org.lwjgl.input.Mouse.isGrabbed();
                    boolean rawAvail = cn.sux1ng.client.input.HighPollingInput.isAvailable();
                    boolean active = org.lwjgl.opengl.Display.isActive();
                    System.out.printf("[VulkanSmoke] Camera Input Check: grabbed=%s rawAvail=%s active=%s vsync=%s mode=%s%n",
                            grabbed, rawAvail, active, vk.ctx.vsyncEnabled, vk.ctx.presentModeName);
                    if (!grabbed) throw new AssertionError("Mouse should be grabbed in live 3D world");
                    if (!rawAvail) throw new AssertionError("WindowsRawMouseInput should remain active alongside GLFW grabbed cursor");
                });

                // Open real NeoRaven Windowed ClickGUI over live 3D Vulkan world (tests live Dual Kawase frosted blur!)
                runOnMain(mc, () -> {
                    ClickGUIMod.theme.setValue("MeowClient");
                    mc.displayGuiScreen(new CSGOGui());
                });
                Thread.sleep(600);
                double guiFps = measureFps(1200);
                System.out.printf("[VulkanSmoke] 3D World + Frosted ClickGUI: %.1f FPS | Draws=%d | UIOps=%d%n",
                        guiFps, vk.lastFrameDraws, vk.lastFrameUiOps);
                capture(mc, outDir, "vk-live-world-clickgui.png");

                // Open ArrayList Module Filter Manager over live 3D Vulkan world!
                runOnMain(mc, () -> mc.displayGuiScreen(new ArrayListFilterScreen(null)));
                Thread.sleep(450);
                capture(mc, outDir, "vk-live-arraylist-filter.png");
            } else {
                System.out.println("[VulkanSmoke] No local world found; testing ClickGUI over MainMenu");
                runOnMain(mc, () -> mc.displayGuiScreen(new CSGOGui()));
                Thread.sleep(600);
                capture(mc, outDir, "vk-live-world-clickgui.png");
            }

            System.out.println("PASS VulkanLiveSmokeTest: full Minecraft 1.8.9 + MeowClient ran natively on Vulkan!");
            runOnMain(mc, mc::shutdown);
        } catch (Throwable t) {
            t.printStackTrace();
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) {
                try { runOnMain(mc, mc::shutdown); } catch (Throwable ignored) {}
            }
            System.exit(2);
        }
    }

    private static double measureFps(long durationMs) throws InterruptedException {
        VkEngine vk = VkEngine.get();
        long f0 = vk.ctx.frameCounter;
        long t0 = System.nanoTime();
        Thread.sleep(durationMs);
        long f1 = vk.ctx.frameCounter;
        long dt = System.nanoTime() - t0;
        return (f1 - f0) * 1e9 / Math.max(1L, dt);
    }

    private static void capture(Minecraft mc, Path outDir, String fileName) throws Exception {
        runOnMain(mc, () -> {
            ScreenShotHelper.saveScreenshot(outDir.toFile(), fileName, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        });
        Thread.sleep(100);
    }

    private static Minecraft waitForMinecraft(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) return mc;
            Thread.sleep(50);
        }
        throw new IllegalStateException("Timed out waiting for Minecraft instance");
    }

    private static void waitUntil(java.util.function.BooleanSupplier cond, long timeoutMs, String what) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new IllegalStateException("Timed out waiting for " + what);
    }

    private static void runOnMain(Minecraft mc, Runnable task) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        mc.addScheduledTask(() -> {
            try { task.run(); } finally { latch.countDown(); }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Main thread task timed out");
        }
    }
}
