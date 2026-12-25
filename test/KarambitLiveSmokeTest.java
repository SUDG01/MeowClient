import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.mods.render.Cs2KnifeMod;
import cn.sux1ng.client.render.vulkan.VkEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ScreenShotHelper;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Live RTX 4060 Vulkan visual verification test for CS2 Karambit (1st-person idle, inspect spin,
 * draw whip, slash, and 3rd-person held model across multiple official CS2 skins).
 */
public final class KarambitLiveSmokeTest {

    public static void main(String[] args) throws Exception {
        final Path outDir = Paths.get(args.length > 0 ? args[0] : "../out/karambit-smoke").toAbsolutePath().normalize();
        Files.createDirectories(outDir);

        Thread driver = new Thread(() -> runDrive(outDir), "KarambitSmokeDriver");
        driver.setDaemon(true);
        driver.start();

        Start.main(new String[]{"--width", "1280", "--height", "720"});
    }

    private static void runDrive(Path outDir) {
        try {
            Minecraft mc = waitForMinecraft(30_000);
            waitUntil(() -> mc.currentScreen instanceof GuiMainMenu && VkEngine.get().isReady(), 30_000, "GuiMainMenu");
            Thread.sleep(1600);

            File worldDir = new File(mc.mcDataDir, "saves/MCP Development World");
            if (!worldDir.isDirectory()) {
                throw new IllegalStateException("Expected local test world at " + worldDir);
            }
            runOnMain(mc, () -> mc.launchIntegratedServer("MCP Development World", "MCP Development World", null));
            waitUntil(() -> mc.theWorld != null && mc.thePlayer != null && mc.currentScreen == null, 45_000, "WorldLoad");
            Thread.sleep(2200);

            // Ensure player is holding a sword
            runOnMain(mc, () -> {
                mc.thePlayer.inventory.currentItem = 0;
                mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
                Cs2KnifeMod km = MeowClient.modManager.getByClass(Cs2KnifeMod.class);
                km.setEnable(true);
                km.hands.setValue("CS2Arms");
                km.gloves.setValue("Vice");
                km.thirdPerson.setValue(true);
                km.thirdPersonAnim.setValue(true);
                km.sound.setValue(false);
                km.items.setValue("Always");
                km.scale.setValue(1.0);
                km.offsetX.setValue(0.0);
                km.offsetY.setValue(0.0);
                km.offsetZ.setValue(0.0);
                mc.gameSettings.thirdPersonView = 0;
            });

            // Shot 1: Vice Gloves + Karambit Fade (idle1)
            setPose(mc, "Fade", "Vice", "idle1", 0.0f);
            capture(mc, outDir, "cs2-1-vice-fade-idle.png");

            // Shot 2: Pandora's Box Gloves + Karambit DopplerRuby (inspect finger spin!)
            setPose(mc, "DopplerRuby", "Pandora", "inspect", 1.55f);
            capture(mc, outDir, "cs2-2-pandora-ruby-inspect.png");

            // Shot 3: Hedge Maze Gloves + Karambit Emerald (draw whip!)
            setPose(mc, "Emerald", "HedgeMaze", "draw", 0.42f);
            capture(mc, outDir, "cs2-3-hedgemaze-emerald-draw.png");

            // Shot 4: Slingshot Gloves + Karambit Lore (light_hit1 slash!)
            setPose(mc, "Lore", "Slingshot", "light_hit1", 0.16f);
            capture(mc, outDir, "cs2-4-slingshot-lore-slash.png");

            // Shot 5: Third-Person Front View — CS2 Karambit Combat Idle Stance!
            runOnMain(mc, () -> mc.gameSettings.thirdPersonView = 2);
            setPose(mc, "Lore", "Vice", "idle1", 0.0f);
            capture(mc, outDir, "cs2-5-3p-combat-idle.png");

            // Shot 6: Third-Person Front View — CS2 Wide Slash Sweep!
            setPose(mc, "DopplerRuby", "Vice", "light_hit1", 0.46f);
            capture(mc, outDir, "cs2-6-3p-slash.png");

            // Shot 7: Third-Person Front View — CS2 F-Inspect Raising & Spinning Karambit!
            setPose(mc, "Fade", "Vice", "inspect", 1.55f);
            capture(mc, outDir, "cs2-7-3p-inspect.png");

            // Restore defaults & shutdown cleanly
            runOnMain(mc, () -> {
                Cs2KnifeMod km = MeowClient.modManager.getByClass(Cs2KnifeMod.class);
                km.hands.setValue("CS2Arms");
                km.gloves.setValue("Vice");
                km.skin.setValue("Vanilla");
                km.items.setValue("SwordsOnly");
                km.sound.setValue(true);
                km.setPreviewOverride(null, -1f);
                mc.gameSettings.thirdPersonView = 0;
                VkEngine vk = VkEngine.get();
                System.out.printf("[KarambitSmoke] Done! GPU=%s | Draws=%d | Mode=%s%n",
                        vk.ctx.gpuName, vk.lastFrameDraws, vk.ctx.presentModeName);
                mc.shutdown();
            });
        } catch (Throwable t) {
            t.printStackTrace();
            Runtime.getRuntime().halt(2);
        }
    }

    private static void setPose(Minecraft mc, String skin, String gloves, String clip, float timeSec) throws Exception {
        runOnMain(mc, () -> {
            Cs2KnifeMod km = MeowClient.modManager.getByClass(Cs2KnifeMod.class);
            km.skin.setValue(skin);
            km.gloves.setValue(gloves);
            km.setPreviewOverride(clip, timeSec);
        });
        Thread.sleep(260);
    }

    private static void capture(Minecraft mc, Path outDir, String fileName) throws Exception {
        runOnMain(mc, () -> ScreenShotHelper.saveScreenshot(outDir.toFile(), fileName, mc.displayWidth, mc.displayHeight, mc.getFramebuffer()));
        Path saved = outDir.resolve("screenshots").resolve(fileName);
        if (!Files.exists(saved)) {
            throw new AssertionError("Expected screenshot missing: " + saved);
        }
        System.out.println("[KarambitSmoke] Saved " + saved + " (" + Files.size(saved) + " bytes)");
    }

    private static Minecraft waitForMinecraft(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) return mc;
            Thread.sleep(50);
        }
        throw new IllegalStateException("Timed out waiting for Minecraft");
    }

    private static void waitUntil(java.util.function.BooleanSupplier cond, long timeoutMs, String label) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new IllegalStateException("Timed out waiting for " + label);
    }

    private static void runOnMain(Minecraft mc, Runnable task) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        final Throwable[] err = new Throwable[1];
        mc.addScheduledTask(() -> {
            try { task.run(); } catch (Throwable t) { err[0] = t; } finally { latch.countDown(); }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Main thread task timed out");
        if (err[0] != null) throw new RuntimeException(err[0]);
    }
}
