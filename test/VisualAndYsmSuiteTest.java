import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.YsmBrowserScreen;
import cn.sux1ng.client.gui.YsmEmoteWheelScreen;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.draw.BetterChatMod;
import cn.sux1ng.client.mod.mods.draw.HotbarMod;
import cn.sux1ng.client.mod.mods.draw.ScoreboardHUDMod;
import cn.sux1ng.client.mod.mods.render.CrosshairMod;
import cn.sux1ng.client.mod.mods.render.CustomSkyMod;
import cn.sux1ng.client.mod.mods.render.MotionBlurMod;
import cn.sux1ng.client.mod.mods.render.ShadersMod;
import cn.sux1ng.client.mod.mods.render.YsmMod;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkChunkArena;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ysm.BedrockAnimSet;
import cn.sux1ng.client.render.ysm.YsmPackManager;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.HudLayout;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.glu.Project;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * End-to-end headless & live RTX Vulkan GPU verification suite for:
 * 1. Frosted Hotbar (+ Modern EXP Bar), Frosted ScoreboardHUD, Frosted BetterChat (+ duplicate folding), Dynamic Crosshair.
 * 2. Native Vulkan 2048x2048 Sun Shadow Map (4-tap PCF), Dynamic Point Lights, Motion Blur, and Procedural Aurora/Sakura Sky.
 * 3. YSM Emotes (6 built-in clips), Radial Emote Wheel, and Live Interactive 3D Model Studio Browser.
 */
public final class VisualAndYsmSuiteTest {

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

        HotbarMod hotbar = mm.getByClass(HotbarMod.class);
        ScoreboardHUDMod sb = mm.getByClass(ScoreboardHUDMod.class);
        BetterChatMod chat = mm.getByClass(BetterChatMod.class);
        CrosshairMod cross = mm.getByClass(CrosshairMod.class);
        MotionBlurMod mb = mm.getByClass(MotionBlurMod.class);
        CustomSkyMod sky = mm.getByClass(CustomSkyMod.class);
        ShadersMod sh = mm.getByClass(ShadersMod.class);
        YsmMod ysm = mm.getByClass(YsmMod.class);

        assertTrue(hotbar != null && hotbar.getCategory() == Category.HUD && hotbar.isEnable(), "HotbarMod must default enabled in HUD");
        assertTrue(sb != null && sb.getCategory() == Category.HUD && sb.isEnable(), "ScoreboardHUDMod must default enabled in HUD");
        assertTrue(HudLayout.WIDGETS.contains("ScoreboardHUD"), "ScoreboardHUD must be draggable in HudLayout");
        assertTrue(chat != null && chat.getCategory() == Category.HUD && chat.isEnable(), "BetterChatMod must default enabled in HUD");
        assertTrue(cross != null && cross.getCategory() == Category.RENDER, "CrosshairMod must be in RENDER");
        assertTrue(mb != null && mb.getCategory() == Category.RENDER, "MotionBlurMod must be in RENDER");
        assertTrue(sky != null && sky.getCategory() == Category.RENDER, "CustomSkyMod must be in RENDER");
        assertTrue(sh != null && sh.realShadows.getValue() && sh.dynamicLights.getValue(), "ShadersMod must enable RealShadows & DynamicLights");

        // BetterChat duplicate folding
        String folded = BetterChatMod.foldDuplicate("§aGG!", "§aGG!", 2);
        assertTrue(folded.contains("(x3)"), "Duplicate chat message must fold to (x3): " + folded);
        String distinct = BetterChatMod.foldDuplicate("§aGG!", "§eNext game!", 2);
        assertTrue("§eNext game!".equals(distinct), "Distinct chat message must not fold");

        // Crosshair hit feedback intensity
        cross.setEnable(true);
        cross.triggerHitFeedback();
        float hi = cross.hitIntensity(System.nanoTime());
        assertTrue(hi > 0.85f && hi <= 1.0f, "Crosshair hit intensity should peak right after trigger: " + hi);
        cross.setEnable(false);

        // Vulkan Shadow VP matrix sign & dynamic light classification
        float[] shadowVP = new float[16];
        VkShaderPackManager.computeShadowVP(0.45f, 0.78f, 0.42f, 12.3, 64.0, -7.8, 48.0f, 136.0f, shadowVP);
        // Point closer to the sun (+sunDir * 10) must have SMALLER NDC z than origin (0,0,0)
        float zOrigin = shadowVP[14];
        float zCloserToSun = shadowVP[2] * 4.5f + shadowVP[6] * 7.8f + shadowVP[10] * 4.2f + shadowVP[14];
        assertTrue(zCloserToSun < zOrigin - 0.02f, "Point toward sun must have smaller shadow depth than ground: "
                + zCloserToSun + " vs " + zOrigin);

        assertTrue(VkShaderPackManager.classifyItemLight(new ItemStack(Blocks.torch)) != null, "Torch must emit dynamic light");
        assertTrue(VkShaderPackManager.classifyItemLight(new ItemStack(Blocks.glowstone)) != null, "Glowstone must emit dynamic light");
        assertTrue(VkShaderPackManager.classifyItemLight(new ItemStack(Items.lava_bucket)) != null, "Lava bucket must emit dynamic light");
        assertTrue(VkShaderPackManager.classifyItemLight(new ItemStack(Blocks.dirt)) == null, "Dirt must not emit dynamic light");

        // YSM 6 built-in emotes + animation merge + playback/stop
        YsmPackManager.get().ensureLoaded();
        YsmPackManager.YsmPack neko = YsmPackManager.get().getPack(YsmPackManager.BUILTIN_ID);
        assertTrue(neko != null && neko.animations != null, "MeowNeko pack must load");
        List<String> emotes = ysm.listEmotes(neko);
        assertTrue(emotes.size() >= 6, "MeowNeko must expose >= 6 built-in emotes, got: " + emotes);
        assertTrue(neko.animations.findClip("emote.wave") != null, "Missing emote.wave");
        assertTrue(neko.animations.findClip("emote.heart") != null, "Missing emote.heart");
        assertTrue(neko.animations.findClip("emote.sit") != null, "Missing emote.sit");
        assertTrue(neko.animations.findClip("emote.dance") != null, "Missing emote.dance");
        assertTrue(neko.animations.findClip("emote.cheer") != null, "Missing emote.cheer");
        assertTrue(neko.animations.findClip("emote.spin") != null, "Missing emote.spin");

        BedrockAnimSet extra = BedrockAnimSet.parse("{\"format_version\":\"1.8.0\",\"animations\":{\"emote.custom_bow\":{\"loop\":false,\"bones\":{\"Body\":{\"rotation\":[30,0,0]}}}}}");
        BedrockAnimSet merged = BedrockAnimSet.merge(neko.animations, extra);
        assertTrue(merged.findClip("emote.custom_bow") != null && merged.findClip("emote.wave") != null, "BedrockAnimSet.merge must preserve both clips");

        ysm.playEmote("emote.heart");
        assertTrue(ysm.isEmotePlaying() && "emote.heart".equals(ysm.getActiveEmoteName()), "YsmMod.playEmote failed");
        ysm.stopEmote();
        assertTrue(!ysm.isEmotePlaying(), "YsmMod.stopEmote failed");

        // Localization verification
        ClientLanguage.setChinese(true);
        assertTrue("底部物品栏".equals(ClientLanguage.module(hotbar)), "Missing Hotbar ZH");
        assertTrue("计分板美化".equals(ClientLanguage.module(sb)), "Missing ScoreboardHUD ZH");
        assertTrue("聊天栏美化".equals(ClientLanguage.module(chat)), "Missing BetterChat ZH");
        assertTrue("自定义准星".equals(ClientLanguage.module(cross)), "Missing Crosshair ZH");
        assertTrue("动态模糊".equals(ClientLanguage.module(mb)), "Missing MotionBlur ZH");
        assertTrue("极光天穹".equals(ClientLanguage.module(sky)), "Missing CustomSky ZH");
        assertTrue("比心".equals(YsmMod.emoteDisplayName("emote.heart")), "Missing emote.heart ZH");
        ClientLanguage.setChinese(false);

        System.out.println("VisualAndYsmSuiteTest HEADLESS PASSED (emotes=" + emotes.size() + ")");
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
            ModManager mm = MeowClient.modManager;
            HotbarMod hotbar = mm.getByClass(HotbarMod.class);
            ScoreboardHUDMod sb = mm.getByClass(ScoreboardHUDMod.class);
            BetterChatMod chat = mm.getByClass(BetterChatMod.class);
            CrosshairMod cross = mm.getByClass(CrosshairMod.class);
            CustomSkyMod sky = mm.getByClass(CustomSkyMod.class);
            YsmMod ysm = mm.getByClass(YsmMod.class);

            ClientLanguage.setChinese(true);
            UiViewport uiVp = new UiViewport(640, 360, w, h, 2.0f);

            // ==================== GPU Render 1: HUD Overhaul (Hotbar + Scoreboard + Chat + Crosshair + Aurora Sky) ====================
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.08f, 0.11f, 0.22f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            Project.gluPerspective(68.0f, w / (float) h, 0.1f, 200.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glRotatef(8.0f, 1f, 0f, 0f);
            sky.skyStyle.setValue("Aurora");
            sky.renderSkyDome(0.5f);

            // Switch to 2D ortho projection (matches Minecraft setupOverlayRendering) before 2D HUD pass
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, 640, 360, 0, -100, 100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();

            hotbar.outlineGlow.setValue(true);
            sb.outlineGlow.setValue(false);
            cross.setEnable(true);
            try (UiContext.Scope scope = UiContext.begin(uiVp)) {
                hotbar.renderDockPreview(640f, 360f, 3, 0.72f, 42);
                sb.renderSample(640f, 360f);
                chat.renderChatPreview(8f, 322f, new String[]{
                        "§d[MeowClient] §fVulkan 实时阴影与动态光源已开启",
                        "§b[MVP+] Sakura §fjoined the lobby! §7(x3)",
                        "§a[击杀] §f你使用 §d千灵华绽 §f击败了 §ePlayer0"
                });
                cross.renderAt(320f, 180f, 1.8f, 0.85f);
            }
            BufferedImage hudImg = readFramebuffer(vk, w, h);
            ImageIO.write(hudImg, "png", outDir.resolve("hud-overhaul-verify.png").toFile());
            int hotbarPixels = countBrightOrColorful(hudImg, 440, 668, 840, 718);
            int sbPixels = countBrightOrColorful(hudImg, 1020, 220, 1268, 500);
            int chatPixels = countBrightOrColorful(hudImg, 14, 540, 480, 648);
            assertTrue(hotbarPixels > 3000, "Beautified hotbar must render clearly: " + hotbarPixels);
            assertTrue(sbPixels > 3000, "Frosted scoreboard must render clearly: " + sbPixels);
            assertTrue(chatPixels > 2500, "Frosted chat must render clearly: " + chatPixels);
            hotbar.outlineGlow.setValue(false);
            cross.setEnable(false);

            // ==================== GPU Render 2: Real Vulkan 2048x2048 Sun Shadow Map + Dynamic Light + Motion Blur ====================
            // Create 1x1 white block atlas + lightmap textures in Vulkan
            int whiteTex = uploadWhiteTexture();
            VkChunkArena.Allocation terrainAlloc = buildShadowDemoChunk(vk);
            try {
                VkShaderPackManager sm = VkShaderPackManager.get();
                sm.selectPack(VkShaderPackManager.PACK_BSL, false);
                VkShaderPackManager.FrameUniforms fu = sm.getFrameUniforms();
                fu.active = true;
                fu.sunDirX = 0.62f; fu.sunDirY = 0.68f; fu.sunDirZ = 0.39f;
                fu.sunElevation = 0.68f;
                fu.rainStrength = 0f;
                fu.timeSec = 1.5f;
                fu.profile.shadowContrast = 0.78f;
                fu.profile.sunIntensity = 1.25f;

                VkShaderPackManager.ShadowLightSnapshot snap = sm.getShadowLightSnapshot();
                snap.clearLights();
                snap.shadowsActive = true;
                snap.shadowStrength = 0.94f;
                snap.shadowRadius = 46.0f;
                VkShaderPackManager.computeShadowVP(fu.sunDirX, fu.sunDirY, fu.sunDirZ, 0.0, 6.5, 0.0, 24.0f, 80.0f, snap.shadowVP);
                // Place a vivid warm dynamic torch light on the right side (camera-relative: x=+4.5, y=-5.1, z=-10)
                snap.addLight(4.5f, -5.1f, -10.0f, 11.0f, 1.0f, 0.68f, 0.24f, 1.25f);

                // Run 2 frames to also exercise Native Vulkan Motion Blur temporal blend!
                vk.resetMotionBlurHistory();
                for (int frame = 0; frame < 2; frame++) {
                    // 1. Real 2048x2048 Vulkan depth-only Sun Shadow Pass (camera-relative offsetY = -6.5f)!
                    assertTrue(vk.beginShadowPass(snap), "beginShadowPass must succeed");
                    vk.drawShadowChunkAllocation(terrainAlloc, 0f, -6.5f, 0f);
                    vk.endShadowPass();

                    // 2. Main 3D scene pass: sky dome + shadow-mapped & dynamic-lit terrain chunk
                    GL11.glViewport(0, 0, w, h);
                    GL11.glClearColor(0.06f, 0.10f, 0.20f, 1.0f);
                    GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
                    GL11.glMatrixMode(GL11.GL_PROJECTION);
                    GL11.glLoadIdentity();
                    Project.gluPerspective(58.0f, w / (float) h, 0.1f, 120.0f);
                    GL11.glMatrixMode(GL11.GL_MODELVIEW);
                    GL11.glLoadIdentity();
                    GL11.glRotatef(26.0f, 1f, 0f, 0f);
                    GL11.glRotatef(frame * 0.35f, 0f, 1f, 0f);

                    sky.skyStyle.setValue("SakuraDusk");
                    sky.renderSkyDome(0.5f);

                    GlStateManager.enableDepth();
                    GlStateManager.depthMask(true);
                    GlStateManager.disableBlend();
                    GlStateManager.disableCull();
                    GlStateManager.setActiveTexture(0x84C0); // GL_TEXTURE0
                    GlStateManager.enableTexture2D();
                    GlStateManager.bindTexture(whiteTex);
                    GlStateManager.setActiveTexture(0x84C1); // GL_TEXTURE1
                    GlStateManager.enableTexture2D();
                    GlStateManager.bindTexture(whiteTex);
                    GlStateManager.setActiveTexture(0x84C0);

                    vk.beginChunkLayerBatch(0);
                    vk.drawChunkAllocation(terrainAlloc, 0f, -6.5f, 0f);
                    vk.endChunkLayerBatch();

                    // 3. Apply Native Vulkan Motion Blur (frame 0 seeds history, frame 1 blends)
                    vk.applyMotionBlur(0.32f, 0.0018f, 0.0f);
                }

                BufferedImage shadowImg = readFramebuffer(vk, w, h);
                ImageIO.write(shadowImg, "png", outDir.resolve("vulkan-shadows-dynlights-verify.png").toFile());

                // Verify BOTH real cast pillar shadow on left-back floor AND sunlit + dynamic-lit floor contrast!
                double shadowCastLuma = avgLuma(shadowImg, 360, 315, 510, 395);
                double sunlitFloorLuma = avgLuma(shadowImg, 200, 490, 340, 580);
                double rightWarmLuma = avgLuma(shadowImg, 780, 440, 980, 560);
                assertTrue(sunlitFloorLuma > shadowCastLuma + 22.0,
                        "Sunlit floor (" + sunlitFloorLuma + ") must be clearly brighter than pillar cast shadow (" + shadowCastLuma + ")");
                assertTrue(rightWarmLuma > shadowCastLuma + 35.0,
                        "Dynamic light + sunlit right side (" + rightWarmLuma + ") must be brighter than cast shadow (" + shadowCastLuma + ")");
                sm.selectPack(VkShaderPackManager.PACK_OFF, false);
            } finally {
                vk.freeChunkBuffer(terrainAlloc);
            }

            // ==================== GPU Render 3: YSM Emote Wheel + Live 3D Model Studio ====================
            // 3A. Frosted YSM Emote Wheel
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.09f, 0.10f, 0.18f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            Project.gluPerspective(62.0f, w / (float) h, 0.1f, 200.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            sky.skyStyle.setValue("Aurora");
            sky.renderSkyDome(1.2f);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, 640, 360, 0, -100, 100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            YsmEmoteWheelScreen wheel = new YsmEmoteWheelScreen();
            wheel.setOpenInstant();
            try (UiContext.Scope scope = UiContext.begin(uiVp)) {
                wheel.renderWheel(640, 360, 392, 130);
            }
            BufferedImage wheelImg = readFramebuffer(vk, w, h);
            ImageIO.write(wheelImg, "png", outDir.resolve("ysm-emote-wheel-verify.png").toFile());
            int wheelPixels = countBrightOrColorful(wheelImg, 400, 140, 880, 580);
            assertTrue(wheelPixels > 25000, "YSM Emote Wheel must render visibly: " + wheelPixels);

            // 3B. Live 3D YSM Studio Browser with MeowNeko performing emote.heart!
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.07f, 0.08f, 0.14f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            YsmBrowserScreen browser = new YsmBrowserScreen(null);
            browser.setPreviewClip("emote.heart");
            // Drive UI viewport for UiContext.frame() inside renderStudio
            UiContext.configure(vk.uiRenderer, () -> uiVp);
            browser.renderStudio(640, 360, w, h, 500, 140);
            UiContext.configure(vk.uiRenderer, VkUiRenderer::currentViewport);

            BufferedImage studioImg = readFramebuffer(vk, w, h);
            ImageIO.write(studioImg, "png", outDir.resolve("ysm-3d-studio-verify.png").toFile());
            int studioCharPixels = countBrightOrColorful(studioImg, 500, 180, 780, 560);
            assertTrue(studioCharPixels > 8000, "YSM 3D Studio must render MeowNeko in stage: " + studioCharPixels);

            ClientLanguage.setChinese(false);
            System.out.println("VisualAndYsmSuiteTest GPU RENDER PASSED (hotbar=" + hotbarPixels
                    + ", wheel=" + wheelPixels + ", studio=" + studioCharPixels + ")");
        } finally {
            pbuffer.destroy();
        }
    }

    /** Builds a 28-byte DefaultVertexFormats.BLOCK terrain slab: large floor + tall shadow-casting pillar. */
    private static VkChunkArena.Allocation buildShadowDemoChunk(VkEngine vk) {
        // 1 floor quad + 5 pillar quads = 6 quads = 24 vertices * 28 bytes = 672 bytes
        ByteBuffer buf = ByteBuffer.allocateDirect(24 * 28).order(ByteOrder.nativeOrder());
        // Floor at y = 0 spanning x=[-14..14], z=[-22..-2]
        putBlockQuad(buf,
                -14f, 0f, -2f,   14f, 0f, -2f,   14f, 0f, -22f,   -14f, 0f, -22f,
                0xFFD4DCE4);
        // Shadow-casting stone pillar centered around x=0, z=-10, height 6.5 blocks (casts long shadow to -X,-Z!)
        float x0 = -1.2f, x1 = 1.2f, z0 = -11.2f, z1 = -8.8f, y0 = 0f, y1 = 6.5f;
        putBlockQuad(buf, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0xFFC0B6CC); // front (+Z)
        putBlockQuad(buf, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0xFFC0B6CC); // back (-Z)
        putBlockQuad(buf, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, 0xFFB8AEC6); // left (-X)
        putBlockQuad(buf, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 0xFFD0C6DC); // right (+X)
        putBlockQuad(buf, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0xFFE6DCE8); // top (+Y)
        buf.flip();
        return vk.uploadChunkBuffer(null, buf, 28);
    }

    private static void putBlockQuad(ByteBuffer b,
                                     float x0, float y0, float z0,
                                     float x1, float y1, float z1,
                                     float x2, float y2, float z2,
                                     float x3, float y3, float z3,
                                     int abgr) {
        putBlockVert(b, x0, y0, z0, abgr, 0f, 0f);
        putBlockVert(b, x1, y1, z1, abgr, 1f, 0f);
        putBlockVert(b, x2, y2, z2, abgr, 1f, 1f);
        putBlockVert(b, x3, y3, z3, abgr, 0f, 1f);
    }

    private static void putBlockVert(ByteBuffer b, float x, float y, float z, int abgr, float u, float v) {
        b.putFloat(x).putFloat(y).putFloat(z);
        b.putInt(abgr);
        b.putFloat(u).putFloat(v);
        b.putShort((short) 0).putShort((short) 240); // blockLight=0, skyLight=240 (exposed to sun!)
    }

    private static int uploadWhiteTexture() {
        ByteBuffer px = ByteBuffer.allocateDirect(4);
        px.put((byte) 255).put((byte) 255).put((byte) 255).put((byte) 255).flip();
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, 1, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, px);
        return id;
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

    private static int countBrightOrColorful(BufferedImage img, int x0, int y0, int x1, int y1) {
        int count = 0;
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                if (r + g + b > 140) count++;
            }
        }
        return count;
    }

    private static double avgLuma(BufferedImage img, int x0, int y0, int x1, int y1) {
        double sum = 0.0;
        int n = 0;
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                sum += 0.2126 * r + 0.7152 * g + 0.0722 * b;
                n++;
            }
        }
        return n == 0 ? 0.0 : sum / n;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
