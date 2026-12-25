import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.draw.ArrayListMod;
import cn.sux1ng.client.mod.mods.draw.InfoHUDMod;
import cn.sux1ng.client.mod.mods.draw.KeystrokesMod;
import cn.sux1ng.client.mod.mods.draw.LogoMod;
import cn.sux1ng.client.mod.mods.draw.PotionHUDMod;
import cn.sux1ng.client.mod.mods.render.ArmorHUDMod;
import cn.sux1ng.client.mod.mods.render.BlockOverlayMod;
import cn.sux1ng.client.mod.mods.render.ESPMod;
import cn.sux1ng.client.mod.mods.render.HandOutlineMod;
import cn.sux1ng.client.mod.mods.render.Cs2KnifeMod;
import cn.sux1ng.client.mod.mods.render.ItemESPMod;
import cn.sux1ng.client.mod.mods.render.ValorantKnifeMod;
import cn.sux1ng.client.mod.mods.render.NameTagMod;
import cn.sux1ng.client.mod.mods.render.SelfTagMod;
import cn.sux1ng.client.mod.mods.render.StorageESPMod;
import cn.sux1ng.client.mod.mods.render.TargetHUDMod;
import cn.sux1ng.client.render.model.ButterflyModel;
import cn.sux1ng.client.render.model.Champions2024Model;
import cn.sux1ng.client.render.model.KarambitArmsModel;
import cn.sux1ng.client.render.model.KarambitModel;
import cn.sux1ng.client.render.model.KogitsuneModel;
import cn.sux1ng.client.render.model.ValArmsModel;
import cn.sux1ng.client.render.model.ValorantFinisherModel;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Regression suite covering:
 * 1. Optional OutlineGlow settings & defaults across HandOutline, Karambit, ESP, StorageESP,
 *    ItemESP, BlockOverlay, TargetHUD, NameTag, SelfTag, and HUD cards.
 * 2. Karambit visual block-hit suppression while preserving actual blocking.
 * 3. NeoRaven 2D NameTag 8-corner AABB projection (straight, steep pitch-down, behind-camera culling).
 * 4. Optional live headless Vulkan GPU silhouette outline glow & 2D neon glow pixel verification (--render).
 */
public final class OutlineGlowAndNameTagRegressionTest {

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        runHeadlessChecks();
        if (args.length >= 1 && "--render".equals(args[0])) {
            Path outDir = Paths.get(args.length >= 2 ? args[1] : "render-previews");
            runVulkanGpuChecks(outDir);
        }
    }

    private static void runHeadlessChecks() {
        ModManager mm = new ModManager();
        mm.load();
        MeowClient.modManager = mm;

        // 1. HandOutlineMod registered and defaults verified
        HandOutlineMod hand = mm.getByClass(HandOutlineMod.class);
        assertTrue(hand != null, "HandOutlineMod must be registered in ModManager");
        assertTrue(hand.getCategory() == Category.RENDER, "HandOutlineMod must be in Category.RENDER");
        assertTrue(!hand.isEnable(), "HandOutlineMod should default to disabled (opt-in)");
        assertTrue(hand.includeKarambit.getValue(), "HandOutlineMod.includeKarambit should default to true");

        // 2. All OutlineGlow options exist and default to false (zero perf cost when unused)
        Cs2KnifeMod cs2Knife = mm.getByClass(Cs2KnifeMod.class);
        ValorantKnifeMod valKnife = mm.getByClass(ValorantKnifeMod.class);
        ESPMod esp = mm.getByClass(ESPMod.class);
        StorageESPMod storage = mm.getByClass(StorageESPMod.class);
        ItemESPMod itemEsp = mm.getByClass(ItemESPMod.class);
        BlockOverlayMod blockOverlay = mm.getByClass(BlockOverlayMod.class);
        TargetHUDMod targetHud = mm.getByClass(TargetHUDMod.class);
        NameTagMod nameTag = mm.getByClass(NameTagMod.class);
        SelfTagMod selfTag = mm.getByClass(SelfTagMod.class);
        ArmorHUDMod armorHud = mm.getByClass(ArmorHUDMod.class);
        LogoMod logo = mm.getByClass(LogoMod.class);
        InfoHUDMod infoHud = mm.getByClass(InfoHUDMod.class);
        KeystrokesMod keystrokes = mm.getByClass(KeystrokesMod.class);
        PotionHUDMod potionHud = mm.getByClass(PotionHUDMod.class);
        ArrayListMod arrayList = mm.getByClass(ArrayListMod.class);

        assertTrue(!cs2Knife.outlineGlow.getValue(), "Cs2Knife.outlineGlow must default false");
        assertTrue(!valKnife.outlineGlow.getValue(), "ValorantKnife.outlineGlow must default false");
        assertTrue(!esp.outlineGlow.getValue(), "ESP.outlineGlow must default false");
        assertTrue(!storage.outlineGlow.getValue(), "StorageESP.outlineGlow must default false");
        assertTrue(!itemEsp.outlineGlow.getValue(), "ItemESP.outlineGlow must default false");
        assertTrue(!blockOverlay.outlineGlow.getValue(), "BlockOverlay.outlineGlow must default false");
        assertTrue(!targetHud.outlineGlow.getValue(), "TargetHUD.outlineGlow must default false");
        assertTrue(!nameTag.outlineGlow.getValue(), "NameTag.outlineGlow must default false");
        assertTrue(!selfTag.outlineGlow.getValue(), "SelfTag.outlineGlow must default false");
        assertTrue(!armorHud.outlineGlow.getValue(), "ArmorHUD.outlineGlow must default false");
        assertTrue(!logo.outlineGlow.getValue(), "Logo.outlineGlow must default false");
        assertTrue(!infoHud.outlineGlow.getValue(), "InfoHUD.outlineGlow must default false");
        assertTrue(!keystrokes.outlineGlow.getValue(), "Keystrokes.outlineGlow must default false");
        assertTrue(!potionHud.outlineGlow.getValue(), "PotionHUD.outlineGlow must default false");
        assertTrue(!arrayList.outlineGlow.getValue(), "ArrayList.outlineGlow must default false");

        // Sub-option visibility follows outlineGlow toggle cleanly
        assertTrue(!cs2Knife.glowWidth.isVisible(), "Cs2Knife.glowWidth hidden when outlineGlow is off");
        cs2Knife.outlineGlow.setValue(true);
        assertTrue(cs2Knife.glowWidth.isVisible(), "Cs2Knife.glowWidth visible when outlineGlow is on");
        cs2Knife.outlineGlow.setValue(false);

        assertTrue(!valKnife.glowWidth.isVisible(), "ValorantKnife.glowWidth hidden when outlineGlow is off");
        valKnife.outlineGlow.setValue(true);
        assertTrue(valKnife.glowWidth.isVisible(), "ValorantKnife.glowWidth visible when outlineGlow is on");
        valKnife.outlineGlow.setValue(false);

        assertTrue(!targetHud.glowStrength.isVisible(), "TargetHUD.glowStrength hidden when outlineGlow is off");
        targetHud.outlineGlow.setValue(true);
        assertTrue(targetHud.glowStrength.isVisible(), "TargetHUD.glowStrength visible when outlineGlow is on");
        targetHud.outlineGlow.setValue(false);

        // 3. Cs2Knife & Kogitsune visual block-hit suppression check
        ItemStack sword = new ItemStack(Items.diamond_sword);
        ItemStack stick = new ItemStack(Items.stick);
        EntityPlayerSP localPlayerStub = allocateStub(EntityPlayerSP.class);
        cs2Knife.setEnable(true);
        cs2Knife.items.setValue("SwordsOnly");
        assertTrue(!Cs2KnifeMod.shouldSuppressBlockAnimation(null, sword),
                "Null entity must safely return false");
        assertTrue(Cs2KnifeMod.shouldSuppressBlockAnimation(localPlayerStub, sword),
                "Cs2Knife must suppress visual block-hit pose when enabled and holding matching sword");
        assertTrue(!Cs2KnifeMod.shouldSuppressBlockAnimation(localPlayerStub, stick),
                "Cs2Knife must NOT suppress block pose for non-matching item");
        cs2Knife.setEnable(false);
        assertTrue(!Cs2KnifeMod.shouldSuppressBlockAnimation(localPlayerStub, sword),
                "Cs2Knife must NOT suppress block pose when disabled");
        valKnife.setEnable(true);
        valKnife.items.setValue("SwordsOnly");
        assertTrue(ValorantKnifeMod.shouldSuppressBlockAnimation(localPlayerStub, sword),
                "ValorantKnife must suppress visual block-hit pose when enabled and holding matching sword");
        assertTrue(!ValorantKnifeMod.shouldSuppressBlockAnimation(localPlayerStub, stick),
                "ValorantKnife must NOT suppress block pose for non-matching item");
        valKnife.setEnable(false);
        cs2Knife.setEnable(true);

        // 4. NameTag NeoRaven defaults & 8-corner AABB 2D projection checks
        assertTrue("NeoRaven".equals(nameTag.style.getValue()), "NameTag default style should be NeoRaven");
        assertTrue(nameTag.autoScale.getValue() && nameTag.frosted.getValue() && nameTag.showItems.getValue(),
                "NameTag NeoRaven features should default enabled");

        int[] vp = new int[]{0, 0, 1280, 720};
        int scaleFactor = 2; // 640x360 GUI
        float[] proj = perspective(70.0, 1280.0 / 720.0, 0.05, 256.0);
        float[] identityMv = identity();

        // 4a. Entity straight ahead at z = -8, y = -1..+0.8 (head top at +0.8)
        double[] headCenterStraight = NameTagMod.projectPoint(0.0, 0.8, -8.0, identityMv, proj, vp, scaleFactor);
        double[] anchorStraight = NameTagMod.projectEntityAnchor(
                -0.3, -1.0, -8.3, 0.3, 0.8, -7.7, identityMv, proj, vp, scaleFactor);
        assertTrue(headCenterStraight != null && anchorStraight != null, "Straight-ahead entity must project");
        assertTrue(Math.abs(anchorStraight[0] - 320.0) < 0.5,
                "Straight-ahead anchor X must be screen center 320, got " + anchorStraight[0]);
        assertTrue(anchorStraight[1] <= headCenterStraight[1] - NameTagMod.HEAD_GAP_PX + 0.01,
                "Anchor Y must sit strictly above projected head top (anchorY=" + anchorStraight[1]
                        + ", headY=" + headCenterStraight[1] + ")");

        // 4b. Entity behind camera at z = +8 must return null
        double[] anchorBehind = NameTagMod.projectEntityAnchor(
                -0.3, -1.0, 7.7, 0.3, 0.8, 8.3, identityMv, proj, vp, scaleFactor);
        assertTrue(anchorBehind == null, "Entity behind camera must cull to null");

        // 4c. Looking steeply downward (pitch = +45 deg) at entity below-front (0, -4, -4)
        float[] pitchDownMv = rotateX(45.0);
        double[] headCenterDown = NameTagMod.projectPoint(0.0, -2.2, -4.0, pitchDownMv, proj, vp, scaleFactor);
        double[] anchorDown = NameTagMod.projectEntityAnchor(
                -0.3, -4.0, -4.3, 0.3, -2.2, -3.7, pitchDownMv, proj, vp, scaleFactor);
        assertTrue(headCenterDown != null && anchorDown != null,
                "Steep downward pitch entity must still project cleanly (no broken look-dot culling)");
        assertTrue(anchorDown[1] <= headCenterDown[1] - NameTagMod.HEAD_GAP_PX + 0.01,
                "Steep pitch-down anchor Y must stay strictly above entity head top");

        // 5. Bilingual translations check
        ClientLanguage.setChinese(true);
        assertTrue("手部轮廓发光".equals(ClientLanguage.module(hand)), "Missing HandOutline Chinese name");
        assertTrue("轮廓发光".equals(ClientLanguage.value("OutlineGlow")), "Missing OutlineGlow Chinese label");
        assertTrue("NeoRaven 极简".equals(ClientLanguage.option("Style", "NeoRaven")), "Missing NeoRaven style translation");
        ClientLanguage.setChinese(false);

        System.out.println("OutlineGlowAndNameTagRegressionTest HEADLESS PASSED");
    }

    private static void runVulkanGpuChecks(Path outDir) throws Exception {
        Files.createDirectories(outDir);
        int w = 1280, h = 720;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat().withDepthBits(24), null, null);
        try {
            pbuffer.makeCurrent();
            VkEngine vk = VkEngine.get();
            assertTrue(vk.isReady(), "VkEngine must be initialized for GPU glow test");
            VkUiRenderer.installDefault();

            // Setup 2D pixel ortho projection (0..w, 0..h)
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.06f, 0.08f, 0.14f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, w, h, 0, -100, 100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);

            // 1. Draw neutral gray silhouette shape into main scene (simulating hand / entity / chest)
            int qx = 240, qy = 200, qw = 220, qh = 260;
            GL11.glColor4f(0.32f, 0.34f, 0.40f, 1.0f);
            drawQuad(qx, qy, qw, qh);

            // 2. Capture exact same silhouette into Vulkan mask target & composite Neon Aurora Outline Glow
            assertTrue(vk.beginSilhouetteMask(0.96f, 0.48f, 0.80f, true), "beginSilhouetteMask failed");
            try {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glDepthMask(true);
                GL11.glColor4f(1f, 1f, 1f, 1f);
                drawQuad(qx, qy, qw, qh);
            } finally {
                vk.endSilhouetteMask();
            }
            vk.compositeSilhouetteGlow(3.2f, 1.8f, 1.35f, 0.0f, true, 0.42f, 0.78f, 1.0f, 1.25f);

            // 3. Draw 2D SDF OutlineGlow showcase (NeoRaven NameTag + TargetHUD) on right half
            UiViewport uiVp = new UiViewport(640, 360, w, h, 2f);
            TonalScheme s = MeowTheme.scheme();
            try (UiContext.Scope scope = UiContext.begin(uiVp)) {
                // TargetHUD preview card with OutlineGlow ON
                MeowTheme.glassPanel(340, 120, 180, 62, 14, true, s.primary, s.secondary, 1.2f);
                UiFont.get().drawString(FontAtlas.TextStyle.SUBTITLE, "TargetHUD · Glow", 356, 134, s.onSurface);
                DrawUtil.roundedGradient(356, 158, 140, 7, 3.5, 0xFF8CE3C0, s.secondary);

                // NeoRaven NameTag pill preview with OutlineGlow ON + equipment tile wells above
                double tagX = 355, tagY = 250, tagW = 152, tagH = 19;
                for (int i = 0; i < 4; i++) {
                    double tx = tagX + 34 + i * 21;
                    double ty = tagY - 22;
                    MeowTheme.outlineGlowBackdrop(tx, ty, 18, 18, 4.5, s.primary, s.secondary, 0.65f);
                    DrawUtil.drawBlur(tx, ty, 18, 18, 4.5, 4.0, s.frostTint);
                    DrawUtil.drawRoundedRect(tx, ty, 18, 18, 4.5, TonalScheme.withAlpha(s.surfaceLow, 215));
                    DrawUtil.drawRoundedOutline(tx, ty, 18, 18, 4.5, 0.75, TonalScheme.withAlpha(s.primary, 210));
                }
                MeowTheme.glassPanel(tagX, tagY, tagW, tagH, 7.5, true, s.primary, s.secondary, 1.05f);
                DrawUtil.drawCircle(tagX + 9, tagY + 8, 2.2, s.primary);
                UiFont.get().drawString(FontAtlas.TextStyle.BODY, "Player0  20hp  18ms", (float) (tagX + 16), (float) (tagY + 4), s.onSurface);
                DrawUtil.roundedGradient(tagX + 7, tagY + tagH - 3.2, tagW - 14, 1.9, 0.95, 0xFF8CE3C0, s.secondary);
            }

            // 4. Read back pixels and verify silhouette glow pixels mathematically!
            IntBuffer pixels = BufferUtils.createIntBuffer(w * h);
            vk.readPixels(0, 0, w, h, 0x80E1 /* GL_BGRA */, null, pixels, null);

            // Save visual preview PNG
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                int srcRow = (h - 1 - y) * w;
                for (int x = 0; x < w; x++) {
                    img.setRGB(x, y, 0xFF000000 | (pixels.get(srcRow + x) & 0x00FFFFFF));
                }
            }
            Path outPng = outDir.resolve("outline-glow-verify.png");
            ImageIO.write(img, "PNG", outPng.toFile());

            // Sample top-down coordinates in img
            int bgPx = img.getRGB(20, 20);
            int insidePx = img.getRGB(qx + qw / 2, qy + qh / 2);
            int rimPx = img.getRGB(qx - 2, qy + qh / 2);
            int bloomPx = img.getRGB(qx - 10, qy + qh / 2);

            int bgLum = luma(bgPx);
            int rimLum = luma(rimPx);
            int bloomLum = luma(bloomPx);
            int insideR = (insidePx >> 16) & 255;
            int insideG = (insidePx >> 8) & 255;
            int insideB = insidePx & 255;

            assertTrue(bgLum < 40, "Background corner must stay dark navy, got lum=" + bgLum);
            assertTrue(Math.abs(insideR - 82) < 16 && Math.abs(insideG - 87) < 16 && Math.abs(insideB - 102) < 16,
                    "Interior must stay crisp unwashed gray (fillAlpha=0), got RGB=" + insideR + "," + insideG + "," + insideB);
            assertTrue(rimLum > bgLum + 100,
                    "Silhouette rim 2px outside edge must glow brightly (rimLum=" + rimLum + ", bgLum=" + bgLum + ")");
            assertTrue(bloomLum > bgLum + 8 && bloomLum < rimLum,
                    "Wide Dual-Kawase bloom halo must fall off smoothly (bloomLum=" + bloomLum + ", rimLum=" + rimLum + ", bgLum=" + bgLum + ")");

            System.out.printf("OutlineGlowAndNameTagRegressionTest GPU PASSED (bgLum=%d, bloomLum=%d, rimLum=%d, saved=%s)%n",
                    bgLum, bloomLum, rimLum, outPng.toAbsolutePath());

            // 5. Render real 3D CS2 Karambit + 52-bone CS2 Sport Gloves Arms with native Vulkan OutlineGlow
            java.lang.reflect.Method setupFixture = Class.forName("R6RenderRegressionTest").getDeclaredMethod("setupFixture");
            setupFixture.setAccessible(true);
            setupFixture.invoke(null);
            net.minecraft.client.Minecraft mcInst = net.minecraft.client.Minecraft.getMinecraft();
            Field texturesField = mcInst.getClass().getDeclaredField("textures");
            texturesField.setAccessible(true);
            texturesField.set(mcInst, new net.minecraft.client.renderer.texture.TextureManager(null));
            assertTrue(KarambitModel.get().ensureAssetsLoaded() && KarambitArmsModel.get().ensureAssetsLoaded(),
                    "Karambit assets must load for 3D GPU glow verification");
            net.minecraft.client.renderer.GlStateManager.viewport(0, 0, w, h);
            net.minecraft.client.renderer.GlStateManager.clearColor(0.08f, 0.10f, 0.16f, 1.0f);
            net.minecraft.client.renderer.GlStateManager.depthMask(true);
            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_PROJECTION);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            org.lwjgl.util.glu.Project.gluPerspective(70.0f, (float) w / (float) h, 0.05f, 128.0f);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            net.minecraft.client.renderer.GlStateManager.enableDepth();
            net.minecraft.client.renderer.GlStateManager.depthFunc(GL11.GL_LEQUAL);
            net.minecraft.client.renderer.GlStateManager.enableTexture2D();
            GL11.glEnable(GL11.GL_TEXTURE_2D);

            KarambitModel.get().renderFirstPerson(
                    null, KarambitModel.Skin.DOPPLER_RUBY, KarambitArmsModel.GloveSkin.VICE,
                    "idle1", 0f, "idle1", 0f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, false, false);

            assertTrue(vk.beginSilhouetteMask(0.98f, 0.45f, 0.80f, true), "Karambit beginSilhouetteMask failed");
            try {
                net.minecraft.client.renderer.GlStateManager.enableDepth();
                net.minecraft.client.renderer.GlStateManager.depthMask(true);
                net.minecraft.client.renderer.GlStateManager.depthFunc(GL11.GL_LEQUAL);
                net.minecraft.client.renderer.GlStateManager.enableAlpha();
                net.minecraft.client.renderer.GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
                KarambitModel.get().renderFirstPerson(
                        null, KarambitModel.Skin.DOPPLER_RUBY, KarambitArmsModel.GloveSkin.VICE,
                        "idle1", 0f, "idle1", 0f, 1f,
                        1.0f, 0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                        true, false, false);
            } finally {
                vk.endSilhouetteMask();
            }
            vk.compositeSilhouetteGlow(2.4f, 1.7f, 1.25f, 0.0f, true, 0.40f, 0.80f, 1.0f, 0.8f);

            pixels.clear();
            vk.readPixels(0, 0, w, h, 0x80E1, null, pixels, null);
            BufferedImage kImg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            int glowingPixels = 0;
            int maxLum = 0;
            for (int y = 0; y < h; y++) {
                int srcRow = (h - 1 - y) * w;
                for (int x = 0; x < w; x++) {
                    int argb = 0xFF000000 | (pixels.get(srcRow + x) & 0x00FFFFFF);
                    kImg.setRGB(x, y, argb);
                    int l = luma(argb);
                    if (l > maxLum) maxLum = l;
                    if (l > 150) glowingPixels++;
                }
            }
            Path karambitPng = outDir.resolve("karambit-outline-glow-verify.png");
            ImageIO.write(kImg, "PNG", karambitPng.toFile());
            assertTrue(glowingPixels > 2500,
                    "Expected glowing silhouette pixels around 3D Karambit + CS2 Arms, got " + glowingPixels + " (maxLum=" + maxLum + ")");
            System.out.printf("Karambit + CS2 Arms 3D Silhouette Glow GPU PASSED (brightPixels=%d, maxLum=%d, saved=%s)%n",
                    glowingPixels, maxLum, karambitPng.toAbsolutePath());

            // 6. Render 7-bone CS2 Butterfly Knife (Fade) + 52-bone Vice Gloves mid-inspect flip
            assertTrue(ButterflyModel.get().ensureAssetsLoaded(), "ButterflyModel failed to load");
            net.minecraft.client.renderer.GlStateManager.clearColor(0.08f, 0.10f, 0.16f, 1.0f);
            net.minecraft.client.renderer.GlStateManager.depthMask(true);
            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            ButterflyModel.get().renderFirstPerson(
                    null, KarambitModel.Skin.FADE, KarambitArmsModel.GloveSkin.VICE,
                    "inspect", 1.35f, "inspect", 1.35f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, false, false);
            int bfBright = saveAndCountBright(vk, pixels, w, h, outDir.resolve("butterfly-preview.png"), 90);
            assertTrue(bfBright > 3000, "Butterfly Knife GPU render empty, brightPixels=" + bfBright);
            System.out.printf("CS2 Butterfly Knife 7-bone GPU PASSED (brightPixels=%d, saved=%s)%n",
                    bfBright, outDir.resolve("butterfly-preview.png").toAbsolutePath());

            // 7a. Render VALORANT Champions 2024 Blade (24冠军直刀) Idle + Inspect (GoldAura + JettArms) & Attack1 (Crystal + OmenArms)
            assertTrue(Champions2024Model.get().ensureAssetsLoaded(), "Champions2024Model failed to load");
            assertTrue(ValArmsModel.get().ensureAssetsLoaded(), "ValArmsModel failed to load");
            net.minecraft.client.renderer.GlStateManager.clearColor(0.06f, 0.06f, 0.12f, 1.0f);
            net.minecraft.client.renderer.GlStateManager.depthMask(true);
            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            Champions2024Model.get().renderFirstPerson(
                    null, Champions2024Model.AuraStyle.GOLD_AURA, ValArmsModel.HandStyle.JETT_ARMS,
                    "idle", 0.3f, "idle", 0.3f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, 1.0f, 1.2f);
            int c24IdleBright = saveAndCountBright(vk, pixels, w, h, outDir.resolve("champ2024-idle-preview.png"), 70);
            assertTrue(c24IdleBright > 2500, "Champions 2024 Idle GPU render empty, brightPixels=" + c24IdleBright);
            System.out.printf("VALORANT Champions 2024 Idle GPU PASSED (brightPixels=%d, saved=%s)%n",
                    c24IdleBright, outDir.resolve("champ2024-idle-preview.png").toAbsolutePath());

            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            Champions2024Model.get().renderFirstPerson(
                    null, Champions2024Model.AuraStyle.GOLD_AURA, ValArmsModel.HandStyle.JETT_ARMS,
                    "inspect", 1.85f, "inspect", 1.85f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, 1.0f, 1.85f);
            int c24InspBright = saveAndCountBright(vk, pixels, w, h, outDir.resolve("champ2024-inspect-preview.png"), 70);
            assertTrue(c24InspBright > 2500, "Champions 2024 Inspect GPU render empty, brightPixels=" + c24InspBright);
            System.out.printf("VALORANT Champions 2024 Inspect GPU PASSED (brightPixels=%d, saved=%s)%n",
                    c24InspBright, outDir.resolve("champ2024-inspect-preview.png").toAbsolutePath());

            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            Champions2024Model.get().renderFirstPerson(
                    null, Champions2024Model.AuraStyle.CRYSTAL, ValArmsModel.HandStyle.OMEN_ARMS,
                    "attack1", 0.34f, "attack1", 0.34f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, 0.0f, 0.8f);
            int c24AtkBright = saveAndCountBright(vk, pixels, w, h, outDir.resolve("champ2024-crystal-omen-preview.png"), 70);
            assertTrue(c24AtkBright > 2000, "Champions 2024 Crystal/Omen Attack1 GPU render empty, brightPixels=" + c24AtkBright);

            // 7b. Render upgraded VALORANT Kogitsune (稚狐夜刃) Dual Fox-Blades + JettArms/OmenArms + Foxfire Inspect VFX
            assertTrue(KogitsuneModel.get().ensureAssetsLoaded(), "KogitsuneModel failed to load");
            net.minecraft.client.renderer.GlStateManager.clearColor(0.06f, 0.06f, 0.12f, 1.0f);
            net.minecraft.client.renderer.GlStateManager.depthMask(true);
            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            KogitsuneModel.get().renderFirstPerson(
                    null, KogitsuneModel.Chroma.STANDARD, ValArmsModel.HandStyle.JETT_ARMS,
                    "idle", 0.3f, "idle", 0.3f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, 1.2f);
            int kogBright = saveAndCountBright(vk, pixels, w, h, outDir.resolve("kogitsune-preview.png"), 70);
            assertTrue(kogBright > 2500, "Kogitsune Dual Blades GPU render empty, brightPixels=" + kogBright);
            System.out.printf("VALORANT Kogitsune Idle GPU PASSED (brightPixels=%d, saved=%s)%n",
                    kogBright, outDir.resolve("kogitsune-preview.png").toAbsolutePath());

            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            KogitsuneModel.get().renderFirstPerson(
                    null, KogitsuneModel.Chroma.STANDARD, ValArmsModel.HandStyle.OMEN_ARMS,
                    "inspect", 1.75f, "inspect", 1.75f, 1f,
                    1.0f, 0f, 0f, 0f, 0f, 0f, 1.0f,
                    true, 1.75f);
            int kogInspBright = saveAndCountBright(vk, pixels, w, h, outDir.resolve("kogitsune-inspect-preview.png"), 70);
            assertTrue(kogInspBright > 2500, "Kogitsune Inspect GPU render empty, brightPixels=" + kogInspBright);
            System.out.printf("VALORANT Kogitsune Inspect GPU PASSED (brightPixels=%d, saved=%s)%n",
                    kogInspBright, outDir.resolve("kogitsune-inspect-preview.png").toAbsolutePath());

            // 8. Render all 5 new VALORANT 3D Finishers (Ayakashi, Kuronami, Reaver, Singularity, Elderflame)
            ValorantFinisherModel vfm = ValorantFinisherModel.get();
            assertTrue(vfm.ensureAssetsLoaded(), "ValorantFinisherModel failed to load");
            String[] finNames = {"ayakashi", "kuronami", "reaver", "singularity", "elderflame"};
            for (int fi = 0; fi < finNames.length; fi++) {
                net.minecraft.client.renderer.GlStateManager.clearColor(0.04f, 0.05f, 0.10f, 1.0f);
                net.minecraft.client.renderer.GlStateManager.depthMask(true);
                net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
                net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_MODELVIEW);
                net.minecraft.client.renderer.GlStateManager.loadIdentity();
                org.lwjgl.util.glu.GLU.gluLookAt(0f, 3.2f, 9.2f, 0f, 2.2f, 0f, 0f, 1f, 0f);
                switch (fi) {
                    case 0: vfm.renderAyakashi(0, 0, 0, 1.8f, 6.2f, "pink", false, 0xFFB86BFF, 0xFFE2C4FF, 0xFFFFE09A); break;
                    case 1: vfm.renderKuronami(0, 0, 0, 1.6f, 6.2f, 0xFF38C8FF, 0xFFB8F0FF, 0xFFFFFFFF); break;
                    case 2: vfm.renderReaver(0, 0, 0, 1.6f, 6.2f, 0xFF9A48FF, 0xFFE2B8FF, 0xFFFF5278); break;
                    case 3: vfm.renderSingularity(0, 0, 0, 1.7f, 6.2f, 0xFFB04CFF, 0xFFFF88E8, 0xFF56E4FF); break;
                    default: vfm.renderElderflame(0, 0, 0, 1.5f, 6.2f, 0xFFFF6622, 0xFFFFBA68, 0xFFFFEA8A); break;
                }
                Path fp = outDir.resolve("finisher-" + finNames[fi] + ".png");
                int fBright = saveAndCountBright(vk, pixels, w, h, fp, 55);
                assertTrue(fBright > 1500, "3D Finisher GPU render empty for " + finNames[fi] + ", brightPixels=" + fBright);
                System.out.printf("VALORANT 3D Finisher [%s] GPU PASSED (brightPixels=%d, saved=%s)%n",
                        finNames[fi], fBright, fp.toAbsolutePath());
            }

            // 9. Verify 1.7 HitColor entity overlay tint natively on Vulkan (GL_TEXTURE_ENV GL_INTERPOLATE -> uOverlayColor)
            cn.sux1ng.client.mod.mods.render.AnimationsMod animMod =
                    MeowClient.modManager.getByClass(cn.sux1ng.client.mod.mods.render.AnimationsMod.class);
            assertTrue(animMod != null, "AnimationsMod must be registered");
            animMod.setEnable(true);
            animMod.hitColor.setValue(true);
            animMod.hitColorMode.setValue("Custom");
            animMod.hitColorRgb.setColor(new java.awt.Color(20, 220, 255));
            animMod.hitAlpha.setValue(0.65);
            animMod.hitFade.setValue(false);
            float[] hitRgba = cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveHitColor(null, 0f);
            java.nio.FloatBuffer envBuf = BufferUtils.createFloatBuffer(4);
            envBuf.put(hitRgba[0]).put(hitRgba[1]).put(hitRgba[2]).put(hitRgba[3]).flip();

            net.minecraft.client.renderer.GlStateManager.clearColor(0.05f, 0.05f, 0.08f, 1.0f);
            net.minecraft.client.renderer.GlStateManager.depthMask(true);
            net.minecraft.client.renderer.GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_PROJECTION);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            GL11.glOrtho(0, w, h, 0, -1, 1);
            net.minecraft.client.renderer.GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            net.minecraft.client.renderer.GlStateManager.loadIdentity();
            net.minecraft.client.renderer.GlStateManager.disableTexture2D();
            net.minecraft.client.renderer.GlStateManager.disableDepth();
            net.minecraft.client.renderer.GlStateManager.disableBlend();
            net.minecraft.client.renderer.GlStateManager.setActiveTexture(net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, net.minecraft.client.renderer.OpenGlHelper.GL_COMBINE);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, net.minecraft.client.renderer.OpenGlHelper.GL_COMBINE_RGB, net.minecraft.client.renderer.OpenGlHelper.GL_INTERPOLATE);
            GL11.glTexEnv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, envBuf);
            net.minecraft.client.renderer.GlStateManager.setActiveTexture(net.minecraft.client.renderer.OpenGlHelper.defaultTexUnit);
            net.minecraft.client.renderer.GlStateManager.color(0.75f, 0.75f, 0.75f, 1.0f);
            drawQuad(w / 4, h / 4, w / 2, h / 2);
            net.minecraft.client.renderer.GlStateManager.setActiveTexture(net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, net.minecraft.client.renderer.OpenGlHelper.GL_COMBINE_RGB, GL11.GL_MODULATE);
            net.minecraft.client.renderer.GlStateManager.setActiveTexture(net.minecraft.client.renderer.OpenGlHelper.defaultTexUnit);

            pixels.clear();
            vk.readPixels(0, 0, w, h, 0x80E1, null, pixels, null);
            int centerHit = pixels.get((h / 2) * w + (w / 2));
            int hr = (centerHit >> 16) & 255;
            int hg = (centerHit >> 8) & 255;
            int hb = centerHit & 255;
            assertTrue(hb > 190 && hg > 170 && hr < 110,
                    "Vulkan HitColor overlay tint failed! Expected vivid cyan, got RGB=(" + hr + "," + hg + "," + hb + ")");
            animMod.setEnable(false);
            System.out.printf("1.7 HitColor Vulkan GPU PASSED (centerRGB=(%d,%d,%d))%n", hr, hg, hb);
        } finally {
            pbuffer.destroy();
        }
    }

    private static int saveAndCountBright(VkEngine vk, IntBuffer pixels, int w, int h, Path outPng, int lumaThresh) throws Exception {
        pixels.clear();
        vk.readPixels(0, 0, w, h, 0x80E1, null, pixels, null);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int bright = 0;
        for (int y = 0; y < h; y++) {
            int srcRow = (h - 1 - y) * w;
            for (int x = 0; x < w; x++) {
                int argb = 0xFF000000 | (pixels.get(srcRow + x) & 0x00FFFFFF);
                img.setRGB(x, y, argb);
                if (luma(argb) > lumaThresh) bright++;
            }
        }
        ImageIO.write(img, "PNG", outPng.toFile());
        return bright;
    }

    private static void drawQuad(int x, int y, int w, int h) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3f(x, y, 0f);
        GL11.glVertex3f(x, y + h, 0f);
        GL11.glVertex3f(x + w, y + h, 0f);
        GL11.glVertex3f(x + w, y, 0f);
        GL11.glEnd();
    }

    private static int luma(int argb) {
        int r = (argb >> 16) & 255;
        int g = (argb >> 8) & 255;
        int b = argb & 255;
        return (r * 30 + g * 59 + b * 11) / 100;
    }

    private static float[] identity() {
        return new float[]{
                1, 0, 0, 0,
                0, 1, 0, 0,
                0, 0, 1, 0,
                0, 0, 0, 1
        };
    }

    private static float[] rotateX(double deg) {
        double rad = Math.toRadians(deg);
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        // Column-major rotation around +X (positive pitch looks down in OpenGL)
        return new float[]{
                1, 0, 0, 0,
                0, c, s, 0,
                0, -s, c, 0,
                0, 0, 0, 1
        };
    }

    private static float[] perspective(double fovYDeg, double aspect, double zNear, double zFar) {
        double f = 1.0 / Math.tan(Math.toRadians(fovYDeg) * 0.5);
        float[] m = new float[16];
        m[0] = (float) (f / aspect);
        m[5] = (float) f;
        m[10] = (float) ((zFar + zNear) / (zNear - zFar));
        m[11] = -1f;
        m[14] = (float) ((2.0 * zFar * zNear) / (zNear - zFar));
        return m;
    }

    @SuppressWarnings("unchecked")
    private static <T> T allocateStub(Class<T> type) {
        try {
            Field f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            Unsafe unsafe = (Unsafe) f.get(null);
            return (T) unsafe.allocateInstance(type);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
