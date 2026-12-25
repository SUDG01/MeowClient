import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.command.CommandManager;
import cn.sux1ng.client.gui.BlockAnimationChatEditor;
import cn.sux1ng.client.gui.FloatingChestHud;
import cn.sux1ng.client.gui.SmoothScroll;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.draw.LyricCardMod;
import cn.sux1ng.client.mod.mods.player.ChestStealerMod;
import cn.sux1ng.client.mod.mods.render.AnimationsMod;
import cn.sux1ng.client.mod.mods.render.FloatingChestMod;
import cn.sux1ng.client.mod.mods.render.IndicatorsMod;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.mod.mods.render.ModelModifierMod;
import cn.sux1ng.client.mod.mods.render.WarpTransitionMod;
import cn.sux1ng.client.mod.mods.render.WhiteDrizzleMod;
import cn.sux1ng.client.mod.mods.world.BedNukerMod;
import cn.sux1ng.client.music.NetEaseModels;
import cn.sux1ng.client.render.model.VictoryEffectRenderer;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.util.FakePlayer;
import cn.sux1ng.client.util.SoundUtil;
import net.minecraft.init.Bootstrap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.glu.Project;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

/**
 * End-to-end headless &amp; live RTX Vulkan GPU verification suite for all 5 NeoRaven B2.6/B2.6.5
 * feature groups ported into MeowClient-Reborn:
 * 1. VictoryEffect (Champions 2023 Trophy Stage + Champions 2021 Orb &amp; Blood-Moon Eclipse + Giant Player + 5 genuine WAVs) &amp; FakePlayer (.fp).
 * 2. BlockAnimationChatEditor &amp; FloatingChestHud.
 * 3. NetEase LyricCard HUD module.
 * 4. BedNuker (Moon BedAura2 upgrade + BedAura2 alias) &amp; Orbital Indicators.
 * 5. WhiteDrizzle, WarpTransition, ModelModifier (+ FireScale), &amp; SmoothScroll.
 */
public final class NeoRavenB26SuiteTest {

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        runHeadlessChecks();
        if (args.length >= 1 && "--render".equals(args[0])) {
            Path outDir = Paths.get(args.length >= 2 ? args[1] : "render-previews");
            runVulkanGpuChecks(outDir);
        }
    }

    private static void runHeadlessChecks() throws Exception {
        ModManager mm = new ModManager();
        mm.load();
        MeowClient.modManager = mm;

        CommandManager cm = new CommandManager();
        cm.load();

        // 1. Module & command registration + merged KillEffect/Victory + standalone FloatingChest + removed HandOverlay
        KillEffectMod ke = mm.getByClass(KillEffectMod.class);
        FloatingChestMod fc = mm.getByClass(FloatingChestMod.class);
        LyricCardMod lc = mm.getByClass(LyricCardMod.class);
        IndicatorsMod ind = mm.getByClass(IndicatorsMod.class);
        WhiteDrizzleMod wd = mm.getByClass(WhiteDrizzleMod.class);
        WarpTransitionMod wt = mm.getByClass(WarpTransitionMod.class);
        ModelModifierMod modM = mm.getByClass(ModelModifierMod.class);
        BedNukerMod bed = mm.getByClass(BedNukerMod.class);
        ChestStealerMod cs = mm.getByClass(ChestStealerMod.class);
        AnimationsMod anim = mm.getByClass(AnimationsMod.class);

        assertTrue(mm.getByName("HandOverlay") == null, "HandOverlay must be completely removed");
        assertTrue(ke != null && ke.getCategory() == Category.RENDER && ke.victoryEffect.getValue(),
                "KillEffectMod must include merged Champions VictoryEffect");
        assertTrue(mm.getByName("VictoryEffect") == ke, "VictoryEffect alias must resolve to merged KillEffectMod");
        assertTrue(fc != null && fc.getCategory() == Category.RENDER && fc.isEnable(),
                "FloatingChestMod must register standalone in RENDER");
        assertTrue(fc.chests.getValue() && fc.inventory.getValue() && fc.otherContainers.getValue(),
                "FloatingChestMod must cover Chests, Inventory, and OtherContainers by default");
        assertTrue(lc != null && lc.getCategory() == Category.HUD, "LyricCardMod must register in HUD");
        assertTrue(HudLayout.WIDGETS.contains("LyricCard"), "LyricCard must be draggable in HudLayout");
        assertTrue(ind != null && ind.getCategory() == Category.RENDER, "IndicatorsMod must register in RENDER");
        assertTrue(wd != null && wd.getCategory() == Category.RENDER, "WhiteDrizzleMod must register in RENDER");
        assertTrue(wt != null && wt.getCategory() == Category.RENDER, "WarpTransitionMod must register in RENDER");
        assertTrue(modM != null && modM.getCategory() == Category.RENDER, "ModelModifierMod must register in RENDER");
        assertTrue(mm.getByName("BedAura2") == bed, "BedAura2 alias must resolve to BedNukerMod");
        assertTrue(cs != null, "ChestStealerMod must register cleanly");
        assertTrue(cm.getCommand("fp") != null && cm.getCommand("fakeplayer") != null, ".fp/.fakeplayer must register");
        assertTrue(cm.getCommand("victory") != null && cm.getCommand("ve") != null && cm.getCommand("warp") != null,
                ".victory/.ve/.warp must register");

        // 2. Victory audio assets decode check (all 5 converted WAVs)
        for (String track : new String[]{"victory/champions_intro.wav", "victory/champions_center.wav",
                "victory/champions_burst.wav", "victory/victory.wav", "victory/victory_eclipse.wav"}) {
            int bytes = SoundUtil.verifyDecodePcmBytes(track);
            assertTrue(bytes > 32_000, "Victory WAV must decode cleanly: " + track + " (bytes=" + bytes + ")");
        }

        // 3. Victory text detection (merged into KillEffectMod) & FakePlayer damage math
        assertTrue(KillEffectMod.isVictoryText("\u00a76\u00a7lVICTORY!"), "VICTORY! title must match");
        assertTrue(KillEffectMod.isVictoryText("  Winner - Sakura  "), "Winner chat must match");
        assertTrue(KillEffectMod.isVictoryText("\u00a7e游戏胜利"), "Chinese victory text must match");
        assertTrue(!KillEffectMod.isVictoryText("Player joined the game"), "Normal chat must not match victory");

        float dmgNorm = FakePlayer.computeTestDamage(7.0F, 0, false);
        float dmgCrit = FakePlayer.computeTestDamage(7.0F, 0, true);
        float dmgArmor = FakePlayer.computeTestDamage(7.0F, 15, false);
        assertTrue(Math.abs(dmgNorm - 7.0F) < 0.01F && Math.abs(dmgCrit - 10.5F) < 0.01F,
                "FakePlayer crit multiplier must be 1.5x");
        assertTrue(dmgArmor < dmgNorm && dmgArmor > 2.0F, "FakePlayer armor must reduce damage");

        // 4. BlockAnimationChatEditor drag & wheel math
        anim.x.setValue(0.0);
        anim.y.setValue(0.0);
        anim.z.setValue(0.0);
        anim.scale.setValue(1.0);
        float[] h0 = BlockAnimationChatEditor.handlePos(640, 360, anim);
        BlockAnimationChatEditor.applyDrag(640, 360, 60.0F, -40.0F, 0.0, 0.0, anim);
        assertTrue(anim.x.getValue() > 0.1 && anim.y.getValue() > 0.05, "Chat editor drag must update X/Y");
        BlockAnimationChatEditor.applyWheel(anim, 120, false);
        assertTrue(anim.scale.getValue() > 1.03, "Wheel without Shift must increase Scale");
        BlockAnimationChatEditor.applyWheel(anim, -120, true);
        assertTrue(anim.z.getValue() < -0.03, "Shift+Wheel must adjust Z depth");

        // 5. LyricCard binary search sync
        List<NetEaseModels.LyricLine> lyrics = Arrays.asList(
                new NetEaseModels.LyricLine(1000L, "Line 1"),
                new NetEaseModels.LyricLine(4500L, "Line 2"),
                new NetEaseModels.LyricLine(9000L, "Line 3"));
        assertTrue(LyricCardMod.findActiveIndex(lyrics, 500L) == 0, "Before first stamp -> idx 0");
        assertTrue(LyricCardMod.findActiveIndex(lyrics, 5000L) == 1, "Mid song -> idx 1");
        assertTrue(LyricCardMod.findActiveIndex(lyrics, 12000L) == 2, "End song -> idx 2");

        // 6. BedNuker progress color ramp & Indicators threat trajectory math
        int cStart = BedNukerMod.progressColorArgb(0.0);
        int cMid = BedNukerMod.progressColorArgb(0.5);
        int cEnd = BedNukerMod.progressColorArgb(1.0);
        assertTrue(cStart != cMid && cMid != cEnd, "BedNuker progress colors must transition green->amber->red");
        assertTrue(IndicatorsMod.isTrajectoryThreat(0, 64, 20, 0, 0, -1, 0, 64, 0, 7.5),
                "Incoming fireball must register as threat");
        assertTrue(!IndicatorsMod.isTrajectoryThreat(0, 64, 20, 0, 0, 1, 0, 64, 0, 7.5),
                "Outgoing fireball must be ignored by OnlyThreats");

        // 7. WarpTransition suppression (login / pearl / short teleport vs real warp)
        long now = 100_000L;
        assertTrue(!WarpTransitionMod.shouldTriggerTeleport(25.0, 8.0, now, 50_000L, 0L), "5m teleport < 8m ignored");
        assertTrue(!WarpTransitionMod.shouldTriggerTeleport(400.0, 8.0, now, now - 1000L, 0L), "Login grace ignored");
        assertTrue(!WarpTransitionMod.shouldTriggerTeleport(400.0, 8.0, now, 50_000L, now - 800L), "Pearl grace ignored");
        assertTrue(WarpTransitionMod.shouldTriggerTeleport(400.0, 8.0, now, 50_000L, 0L), "20m real warp must trigger");

        // 8. ModelModifier FireScale & SmoothScroll exponential convergence
        assertTrue(Math.abs(ModelModifierMod.fireOverlayScale() - 1.0F) < 0.001F, "Disabled ModelModifier -> 1.0 fire");
        modM.setEnable(true);
        modM.fireScale.setValue(0.45);
        assertTrue(Math.abs(ModelModifierMod.fireOverlayScale() - 0.45F) < 0.001F, "Enabled ModelModifier -> 0.45 fire");
        modM.setEnable(false);

        SmoothScroll sc = new SmoothScroll();
        sc.snapAt(0.0F, 1_000_000_000L);
        float mid = sc.updateAt(100.0F, 1_045_000_000L);
        assertTrue(mid > 50.0F && mid < 75.0F, "SmoothScroll must ease ~63% in 1 tau: " + mid);
        float near = sc.updateAt(100.0F, 1_300_000_000L);
        assertTrue(near > 99.0F, "SmoothScroll must settle cleanly near target: " + near);

        // 9. Bilingual EN/ZH check
        ClientLanguage.setChinese(true);
        assertTrue("击杀与胜利特效".equals(ClientLanguage.module(ke)), "Missing merged KillEffect ZH");
        assertTrue("悬浮容器界面".equals(ClientLanguage.module(fc)), "Missing standalone FloatingChest ZH");
        assertTrue("歌词卡片".equals(ClientLanguage.module(lc)), "Missing LyricCard ZH");
        assertTrue("威胁方位指示".equals(ClientLanguage.module(ind)), "Missing Indicators ZH");
        assertTrue("微风白雨".equals(ClientLanguage.module(wd)), "Missing WhiteDrizzle ZH");
        assertTrue("空间跃迁转场".equals(ClientLanguage.module(wt)), "Missing WarpTransition ZH");
        assertTrue("角色模型修改".equals(ClientLanguage.module(modM)), "Missing ModelModifier ZH");
        ClientLanguage.setChinese(false);

        System.out.println("NeoRavenB26SuiteTest HEADLESS PASSED (all 5 groups + 5 WAVs verified)");
    }

    private static void runVulkanGpuChecks(Path outDir) throws Exception {
        Files.createDirectories(outDir);
        int w = 1280, h = 720;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat(), null, null);
        pbuffer.makeCurrent();
        net.minecraft.client.renderer.OpenGlHelper.defaultTexUnit = 0x84C0;
        net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit = 0x84C1;
        try {
            VkEngine vk = VkEngine.get();
            VkUiRenderer.installDefault();
            ClientLanguage.setChinese(true);
            UiViewport uiVp = new UiViewport(640, 360, w, h, 2.0f);

            // ==================== GPU Render 1: Champions 2023 Trophy Stage + Golden Aurora Sky ====================
            setup3DCamera(w, h, 66.0F, -10.0F, 0.0F);
            GL11.glClearColor(0.05f, 0.04f, 0.10f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            VictoryEffectRenderer.renderChampions2023(0.0, -2.1, -8.2, 1.62, 3.6, 21.0, 0.72, 18.0, null);
            BufferedImage c23 = readFramebuffer(vk, w, h);
            ImageIO.write(c23, "png", outDir.resolve("neoraven-champions2023-verify.png").toFile());
            int c23Warm = countBrightOrColorful(c23, 200, 80, 1080, 680);
            assertTrue(c23Warm > 25_000, "Champions 2023 trophy stage must render brightly (px=" + c23Warm + ")");

            // ==================== GPU Render 2: Champions 2021 Blood-Moon Eclipse + Giant Player ====================
            setup3DCamera(w, h, 68.0F, -18.0F, 0.0F);
            GL11.glClearColor(0.04f, 0.01f, 0.03f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            VictoryEffectRenderer.renderChampions2021Eclipse(3.2, 37.0, 180.0F, true, null);
            BufferedImage c21Eclipse = readFramebuffer(vk, w, h);
            ImageIO.write(c21Eclipse, "png", outDir.resolve("neoraven-champions2021-eclipse-verify.png").toFile());
            int redPx = countCrimson(c21Eclipse, 120, 40, 1160, 680);
            assertTrue(redPx > 40_000, "Champions 2021 Eclipse sky + Giant Player must render crimson corona (px=" + redPx + ")");

            // ==================== GPU Render 3: Champions 2021 Orb + Sky Lightning + WhiteDrizzle ====================
            setup3DCamera(w, h, 66.0F, -16.0F, 0.0F);
            GL11.glClearColor(0.04f, 0.06f, 0.12f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            WhiteDrizzleMod.renderPreviewDrizzle(4.2, 1.4, 0.90, 1.5, 1.2);
            VictoryEffectRenderer.renderChampions2021Orb(0.0, -1.5, -10.5, 1.62, 1.02, 19.0, 20.0);
            BufferedImage orbRain = readFramebuffer(vk, w, h);
            ImageIO.write(orbRain, "png", outDir.resolve("neoraven-orb-drizzle-verify.png").toFile());
            int orbPx = countBrightOrColorful(orbRain, 240, 40, 1040, 680);
            assertTrue(orbPx > 15_000, "Champions 2021 Orb + Lightning + WhiteDrizzle must render visibly (px=" + orbPx + ")");

            // ==================== GPU Render 4: 2D HUD Showcase (LyricCard + Indicators + FloatingChest + BedNuker + WarpTransition) ====================
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.07f, 0.09f, 0.16f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, 640, 360, 0, -100, 100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();

            try (UiContext.Scope scope = UiContext.begin(uiVp)) {
                // WarpTransition glowing radial wave-front in background
                WarpTransitionMod.drawTransitionFrame(640, 360, 0.36F, 0xFF7AE8FF);

                // NetEase LyricCard HUD (top-left)
                List<NetEaseModels.LyricLine> demoLyrics = Arrays.asList(
                        new NetEaseModels.LyricLine(0L, "风吹过云端的倒影"),
                        new NetEaseModels.LyricLine(4000L, "Starlight drifts across the midnight sky"),
                        new NetEaseModels.LyricLine(8000L, "这一刻旋律在耳边轻轻回响")
                );
                LyricCardMod.drawCard(14F, 18F, 218F, 78F, 3, true, 0.90F, true,
                        "夜航星 (Night Voyager)", "不才 / 网易云音乐", demoLyrics, 1, 1.0F, 0.62F);

                // FloatingChest standalone frosted Inventory / Backpack card (bottom-left)
                FloatingChestMod.renderInventoryPreview(16F, 148F, 0.90F, true);

                // FloatingChest frosted 3D-projected loot card (right side)
                long nowNs = System.nanoTime();
                long[] taken = new long[27];
                taken[1] = nowNs - 90_000_000L;
                taken[4] = nowNs - 160_000_000L;
                FloatingChestHud.drawCardAt(null, 640, 360, 0.78F, 0.68F,
                        "SkyWars Chest", 27, null, taken, 6, 4, 9,
                        nowNs - 300_000_000L, true, nowNs + 5_000_000_000L);

                // Orbital Indicators radar around center crosshair
                List<IndicatorsMod.IndicatorDot> dots = Arrays.asList(
                        new IndicatorsMod.IndicatorDot(-0.65F, 14, IndicatorsMod.ThreatKind.FIREBALL),
                        new IndicatorsMod.IndicatorDot(1.15F, 23, IndicatorsMod.ThreatKind.ENDER_PEARL),
                        new IndicatorsMod.IndicatorDot(2.65F, 19, IndicatorsMod.ThreatKind.ARROW),
                        new IndicatorsMod.IndicatorDot(-2.25F, 9, IndicatorsMod.ThreatKind.PLAYER)
                );
                IndicatorsMod.drawOrbitalOverlay(640, 360, 68F, "Caret", true, true, dots);

                // BedNuker frosted mining progress pill below center
                BedNukerMod.drawProgressPill(640, 360, "正在挖床", 0.74F, 1.0F, true);
            }

            BufferedImage hudShowcase = readFramebuffer(vk, w, h);
            ImageIO.write(hudShowcase, "png", outDir.resolve("neoraven-b26-hud-verify.png").toFile());
            int hudPx = countBrightOrColorful(hudShowcase, 20, 20, 1260, 700);
            assertTrue(hudPx > 35_000, "NeoRaven B2.6 HUD showcase must render vividly (px=" + hudPx + ")");

            ClientLanguage.setChinese(false);
            System.out.println("NeoRavenB26SuiteTest GPU PASSED (c23=" + c23Warm
                    + ", eclipseRed=" + redPx + ", orbDrizzle=" + orbPx + ", hud=" + hudPx + ")");
        } finally {
            pbuffer.destroy();
        }
    }

    private static void setup3DCamera(int w, int h, float fov, float pitchDeg, float yawDeg) {
        GL11.glViewport(0, 0, w, h);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        Project.gluPerspective(fov, w / (float) h, 0.1f, 200.0f);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glRotatef(pitchDeg, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(yawDeg, 0.0F, 1.0F, 0.0F);
    }

    private static BufferedImage readFramebuffer(VkEngine vk, int w, int h) {
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        vk.readPixels(0, 0, w, h, GL11.GL_RGBA, buf, null, null);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            int srcRow = (h - 1 - y) * w * 4;
            for (int x = 0; x < w; x++) {
                int i = srcRow + x * 4;
                int r = buf.get(i) & 0xFF;
                int g = buf.get(i + 1) & 0xFF;
                int b = buf.get(i + 2) & 0xFF;
                img.setRGB(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static int countBrightOrColorful(BufferedImage img, int x0, int y0, int x1, int y1) {
        int count = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if (r + g + b > 140) count++;
            }
        }
        return count;
    }

    private static int countCrimson(BufferedImage img, int x0, int y0, int x1, int y1) {
        int count = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if (r > 95 && r > g + 35 && r > b + 25) count++;
            }
        }
        return count;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
