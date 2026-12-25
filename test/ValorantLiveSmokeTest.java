import cn.sux1ng.client.MeowClient;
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
 * Live RTX Vulkan visual verification for the locally-extracted VALORANT KillBanners
 * (Mystbloom, DarkRose, Classic) and 3D Finishers (79-bone animated Mystbloom Giant Lotus
 * + DarkRose Black Marble & Crimson Rose Monument).
 */
public final class ValorantLiveSmokeTest {
    public static void main(String[] args) throws Exception {
        final Path outDir = Paths.get(args.length > 0 ? args[0] : "../out/valorant-live-smoke").toAbsolutePath().normalize();
        Files.createDirectories(outDir);

        Thread driver = new Thread(() -> runAutomatedDrive(outDir), "ValorantSmokeDriver");
        driver.setDaemon(true);
        driver.start();

        Start.main(new String[]{"--width", "1280", "--height", "720"});
    }

    private static void runAutomatedDrive(Path outDir) {
        try {
            Minecraft mc = waitForMinecraft(30_000);
            waitUntil(() -> mc.currentScreen instanceof GuiMainMenu && VkEngine.get().isReady(), 30_000, "GuiMainMenu");
            Thread.sleep(1600);

            File worldDir = new File(mc.mcDataDir, "saves/MCP Development World");
            if (!worldDir.isDirectory()) {
                throw new AssertionError("Missing saves/MCP Development World");
            }
            runOnMain(mc, () -> mc.launchIntegratedServer("MCP Development World", "MCP Development World", null));
            waitUntil(() -> mc.theWorld != null && mc.thePlayer != null && mc.currentScreen == null, 45_000, "WorldLoad");
            Thread.sleep(2400);

            // Position player cleanly looking slightly downward across open terrain so full 3D finisher frames beautifully
            runOnMain(mc, () -> {
                mc.gameSettings.thirdPersonView = 0;
                mc.thePlayer.rotationPitch = 14.0f;
            });
            Thread.sleep(200);

            // 1. Mystbloom (Spirit) Pink 5K ACE KillBanner + 79-Bone Animated Giant Lotus Finisher (blooming @ 1.8s)
            runOnMain(mc, () -> {
                KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                ke.sound.setValue(false);
                ke.style.setValue("Mystbloom");
                ke.palette.setValue("Pink");
                ke.setEnable(true);
                ke.triggerPreviewFinisher();
            });
            Thread.sleep(1750);
            double fpsMyst = measureFps(800);
            System.out.printf("[ValorantSmoke] Mystbloom 79-bone 3D Lotus Finisher + 5K ACE Banner: %.1f FPS%n", fpsMyst);
            capture(mc, outDir, "vk-val-mystbloom-pink.png");

            // 2. Mystbloom Blue Chroma 3K Banner + Blue Giant Lotus Finisher
            runOnMain(mc, () -> {
                KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                ke.disable();
                ke.style.setValue("Mystbloom");
                ke.palette.setValue("Blue");
                ke.setEnable(true);
                ke.triggerPreviewFinisher();
            });
            Thread.sleep(2300);
            capture(mc, outDir, "vk-val-mystbloom-blue.png");

            // 3. DarkRose (Rose) Crimson 5K ACE Banner + 10,279-tri Black Marble & Rose Monument Finisher
            runOnMain(mc, () -> {
                KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                ke.disable();
                ke.style.setValue("DarkRose");
                ke.palette.setValue("Pink");
                ke.setEnable(true);
                ke.triggerPreviewFinisher();
            });
            Thread.sleep(1100);
            double fpsRose = measureFps(800);
            System.out.printf("[ValorantSmoke] DarkRose 3D Monument Finisher + 5K ACE Banner: %.1f FPS%n", fpsRose);
            capture(mc, outDir, "vk-val-darkrose.png");

            // 4. Classic VALORANT 4K Mint-Teal KillBanner
            runOnMain(mc, () -> {
                KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                ke.disable();
                ke.style.setValue("Classic");
                ke.palette.setValue("Pink");
                ke.setEnable(true);
                ke.recordKill(System.currentTimeMillis(), -1, "Jett", false, 0, 0, 0, false, false);
                ke.recordKill(System.currentTimeMillis(), -1, "Reyna", false, 0, 0, 0, false, false);
                ke.recordKill(System.currentTimeMillis(), -1, "Omen", false, 0, 0, 0, false, false);
                ke.recordKill(System.currentTimeMillis(), -1, "Sova", false, 0, 0, 0, true, false);
            });
            Thread.sleep(360);
            capture(mc, outDir, "vk-val-classic-4k.png");

            runOnMain(mc, () -> {
                KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
                ke.sound.setValue(true);
                ke.style.setValue("Mystbloom");
                ke.palette.setValue("Pink");
            });
            System.out.println("[ValorantSmoke] SUCCESS — captured 4 live VALORANT screenshots!");
            mc.addScheduledTask(mc::shutdown);
        } catch (Throwable t) {
            t.printStackTrace();
            Runtime.getRuntime().halt(1);
        }
    }

    private static double measureFps(long durationMs) throws InterruptedException {
        VkEngine vk = VkEngine.get();
        long startFrames = vk.ctx.frameCounter;
        long t0 = System.nanoTime();
        Thread.sleep(durationMs);
        long endFrames = vk.ctx.frameCounter;
        double sec = (System.nanoTime() - t0) / 1e9;
        return (endFrames - startFrames) / Math.max(0.001, sec);
    }

    private static void capture(Minecraft mc, Path outDir, String name) throws Exception {
        runOnMain(mc, () -> ScreenShotHelper.saveScreenshot(outDir.toFile(), name, mc.displayWidth, mc.displayHeight, mc.getFramebuffer()));
        Path shot = outDir.resolve("screenshots").resolve(name);
        if (!Files.exists(shot)) {
            throw new AssertionError("Missing screenshot: " + shot);
        }
        System.out.println("[ValorantSmoke] Saved " + shot + " (" + Files.size(shot) + " bytes)");
    }

    private static Minecraft waitForMinecraft(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) return mc;
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for Minecraft");
    }

    private static void waitUntil(java.util.function.BooleanSupplier cond, long timeoutMs, String label) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for " + label);
    }

    private static void runOnMain(Minecraft mc, Runnable r) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Throwable[] err = new Throwable[1];
        mc.addScheduledTask(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err[0] = t;
            } finally {
                latch.countDown();
            }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) throw new AssertionError("Main thread task timed out");
        if (err[0] != null) throw new RuntimeException(err[0]);
    }
}
