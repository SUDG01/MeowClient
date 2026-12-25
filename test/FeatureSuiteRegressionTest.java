import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.HitSoundMod;
import cn.sux1ng.client.mod.mods.draw.NotificationsMod;
import cn.sux1ng.client.mod.mods.render.ChunkAnimationMod;
import cn.sux1ng.client.mod.mods.render.HandOutlineMod;
import cn.sux1ng.client.mod.mods.render.MeteorsMod;
import cn.sux1ng.client.mod.mods.render.ShadersMod;
import cn.sux1ng.client.mod.mods.render.TargetESPMod;
import cn.sux1ng.client.mod.mods.render.YsmMod;
import cn.sux1ng.client.mod.mods.render.ZoomMod;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ysm.BedrockAnimSet;
import cn.sux1ng.client.render.ysm.BedrockGeoModel;
import cn.sux1ng.client.render.ysm.YsmPackManager;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.notification.Notification;
import cn.sux1ng.client.ui.notification.NotificationManager;
import cn.sux1ng.client.ui.notification.NotificationType;
import cn.sux1ng.client.util.SoundUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.init.Bootstrap;
import net.minecraft.src.Config;
import net.minecraft.util.MouseFilter;
import net.optifine.shaders.Shaders;
import net.optifine.shaders.gui.GuiShaders;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Comprehensive verification suite covering:
 * 1. OptiFine C-key Zoom vs ZoomMod smoothCamera conflict & immediate sensitivity restore.
 * 2. NeoRaven OGG audio decoding (toggle + hit sounds) & toggleable Pill Notifications.
 * 3. TargetESPMod (Crystals/Ring/Box), ChunkAnimationMod, MeteorsMod, HandOutlineMod (SkyGlass).
 * 4. Native Vulkan PBR Shader Engine, GuiShaders, native MeowVulkan external packs, and OptiFine zip adaptation.
 * 5. Yes Steve Model (YSM) Bedrock 1.12.0 parser, Molang animation evaluator, open zip loading, and encrypted .ysm notice.
 * 6. Optional live RTX Vulkan GPU visual verification (--render <outDir>).
 */
public final class FeatureSuiteRegressionTest {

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

        // 1. Verify all 6 new modules are registered with expected defaults
        NotificationsMod notifMod = mm.getByClass(NotificationsMod.class);
        TargetESPMod targetEsp = mm.getByClass(TargetESPMod.class);
        ChunkAnimationMod chunkAnim = mm.getByClass(ChunkAnimationMod.class);
        MeteorsMod meteors = mm.getByClass(MeteorsMod.class);
        ShadersMod shadersMod = mm.getByClass(ShadersMod.class);
        YsmMod ysmMod = mm.getByClass(YsmMod.class);
        HandOutlineMod handOutline = mm.getByClass(HandOutlineMod.class);
        HitSoundMod hitSound = mm.getByClass(HitSoundMod.class);
        ZoomMod zoomMod = mm.getByClass(ZoomMod.class);

        assertTrue(notifMod != null && notifMod.getCategory() == Category.HUD, "NotificationsMod must be in HUD");
        assertTrue(notifMod.isEnable(), "NotificationsMod should default enabled");
        assertTrue("Pill".equals(notifMod.style.getValue()), "NotificationsMod default style must be Pill");
        assertTrue(targetEsp != null && targetEsp.getCategory() == Category.RENDER, "TargetESPMod must be in RENDER");
        assertTrue("Crystals".equals(targetEsp.style.getValue()), "TargetESPMod default style must be Crystals");
        assertTrue(chunkAnim != null && chunkAnim.getCategory() == Category.RENDER, "ChunkAnimationMod must be in RENDER");
        assertTrue(meteors != null && meteors.getCategory() == Category.RENDER, "MeteorsMod must be in RENDER");
        assertTrue(shadersMod != null && shadersMod.getCategory() == Category.RENDER, "ShadersMod must be in RENDER");
        assertTrue(ysmMod != null && ysmMod.getCategory() == Category.RENDER, "YsmMod must be in RENDER");
        assertTrue(handOutline != null && handOutline.style.getModes() != null, "HandOutlineMod must have styles");
        handOutline.style.setValue("SkyGlass");
        assertTrue("SkyGlass".equals(handOutline.style.getValue()), "HandOutlineMod must support SkyGlass style");
        handOutline.style.setValue("Outline");

        // 2. OptiFine C-key Zoom vs ZoomMod conflict & smoothCamera recovery test
        assertTrue(zoomMod != null && zoomMod.ownsKey(Keyboard.KEY_C), "ZoomMod must own Keyboard.KEY_C");
        testZoomSmoothCameraFix();

        // 3. NeoRaven OGG Vorbis audio decode checks (toggle sounds + modern hit sounds)
        String[] neoRavenSamples = {
                "neoraven/toggle_celestial_on.ogg", "neoraven/toggle_celestial_off.ogg",
                "neoraven/toggle_nursultan_on.ogg", "neoraven/toggle_nursultan_off.ogg",
                "neoraven/toggle_smooth_on.ogg", "neoraven/toggle_smooth_off.ogg",
                "neoraven/toggle_on.ogg", "neoraven/toggle_off.ogg",
                "neoraven/crit1.ogg", "neoraven/strong1.ogg",
                "neoraven/sweep1.ogg", "neoraven/knockback1.ogg"
        };
        for (String sample : neoRavenSamples) {
            int pcmBytes = SoundUtil.verifyDecodePcmBytes(sample);
            assertTrue(pcmBytes > 2000, "NeoRaven OGG sample failed Vorbis decode: " + sample + " (" + pcmBytes + "B)");
        }
        assertTrue(hitSound != null, "HitSoundMod must be registered");
        hitSound.sound.setValue("Crit");
        assertTrue("Crit".equals(hitSound.sound.getValue()), "HitSoundMod must support Crit");
        hitSound.sound.setValue("Nursultan");
        assertTrue("Nursultan".equals(hitSound.sound.getValue()), "HitSoundMod must support Nursultan");

        // 4. Toggleable NotificationManager check
        NotificationManager.clear();
        notifMod.setEnable(true);
        NotificationManager.show("Zoom", "Disabled", NotificationType.INFO);
        assertTrue(NotificationManager.activeCount() == 1, "Enabled NotificationsMod should show toast");
        notifMod.setEnable(false);
        assertTrue(NotificationManager.activeCount() == 0, "Disabling NotificationsMod must clear active toasts");
        NotificationManager.show("Zoom", "Enabled", NotificationType.SUCCESS);
        assertTrue(NotificationManager.activeCount() == 0, "Disabled NotificationsMod must suppress new toasts");
        notifMod.setEnable(true);
        NotificationManager.clear();

        // 5. Native Vulkan ShaderPack Manager & GuiShaders checks
        testShaderPackManager();

        // 6. YSM Bedrock 1.12.0 model, Molang evaluator, external zip & encrypted .ysm check
        testYsmEngine();

        // 7. Chinese localization checks
        ClientLanguage.setChinese(true);
        assertTrue("提示通知".equals(ClientLanguage.module(notifMod)), "Missing Notifications ZH");
        assertTrue("索敌特效".equals(ClientLanguage.module(targetEsp)), "Missing TargetESP ZH");
        assertTrue("地形加载动画".equals(ClientLanguage.module(chunkAnim)), "Missing ChunkAnimation ZH");
        assertTrue("流星轨迹".equals(ClientLanguage.module(meteors)), "Missing Meteors ZH");
        assertTrue("Vulkan 光影".equals(ClientLanguage.module(shadersMod)), "Missing Shaders ZH");
        assertTrue("YSM 角色模型".equals(ClientLanguage.module(ysmMod)), "Missing YSM ZH");
        assertTrue("天镜玻璃反射".equals(ClientLanguage.option("Style", "SkyGlass")), "Missing SkyGlass ZH");
        ClientLanguage.setChinese(false);

        System.out.println("FeatureSuiteRegressionTest HEADLESS PASSED");
    }

    private static void testZoomSmoothCameraFix() throws Exception {
        Minecraft stubMc = allocateStub(Minecraft.class);
        GameSettings stubGs = allocateStub(GameSettings.class);
        EntityRenderer stubEr = allocateStub(EntityRenderer.class);
        setField(stubEr, "mouseFilterXAxis", new MouseFilter());
        setField(stubEr, "mouseFilterYAxis", new MouseFilter());
        stubMc.gameSettings = stubGs;
        stubMc.entityRenderer = stubEr;
        stubGs.fovSetting = 90.0f;
        stubGs.smoothCamera = true; // Simulate OptiFine having forced smoothCamera=true on frame 1!

        // Simulate OptiFine frame-1 race condition: Config.zoomMode=true with pre-zoom zoomSmoothCamera=false
        boolean prevZoomMode = Config.zoomMode;
        boolean prevZoomSmooth = Config.zoomSmoothCamera;
        try {
            Config.zoomMode = true;
            Config.zoomSmoothCamera = false;

            ZoomMod zoom = new ZoomMod();
            setField(zoom, "mc", stubMc);

            zoom.enable();
            assertTrue(!Config.zoomMode, "ZoomMod.enable must clear OptiFine Config.zoomMode");
            assertTrue(stubGs.smoothCamera, "ZoomMod should enable smoothCamera while held");

            zoom.disable();
            // CRITICAL: Must restore smoothCamera to FALSE immediately on release (not wait for close animation!)
            assertTrue(!stubGs.smoothCamera,
                    "ZoomMod.disable MUST restore smoothCamera=false IMMEDIATELY even after OptiFine race");
        } finally {
            Config.zoomMode = prevZoomMode;
            Config.zoomSmoothCamera = prevZoomSmooth;
        }
    }

    private static void testShaderPackManager() throws Exception {
        Path tempDir = Files.createTempDirectory("meow_vk_shaderpacks_test");
        VkShaderPackManager mgr = VkShaderPackManager.get();
        try {
            // Create native MeowVulkan external folder pack with custom GLSL 450 composite
            Path nativePack = tempDir.resolve("AuroraCustomVulkan");
            Files.createDirectories(nativePack.resolve("shaders"));
            Files.write(nativePack.resolve("meow_shader.json"),
                    ("{\"name\":\"Aurora Custom Vulkan\",\"summary\":\"Test native pack\",\"exposure\":1.12,\"bloomStrength\":0.42}").getBytes(StandardCharsets.UTF_8));
            Files.write(nativePack.resolve("shaders/composite.frag"),
                    ("#version 450\n"
                            + "layout(location = 0) in vec2 vUv;\n"
                            + "layout(location = 0) out vec4 fragColor;\n"
                            + "layout(set = 0, binding = 0) uniform sampler2D uScene;\n"
                            + "layout(set = 0, binding = 1) uniform sampler2D uBloom;\n"
                            + "layout(set = 0, binding = 2) uniform sampler2D uDepth;\n"
                            + "layout(push_constant) uniform ShaderPC {\n"
                            + "    vec4 uTone; vec4 uGrading; vec4 uFog; vec4 uSun; vec4 uFogColor;\n"
                            + "} pc;\n"
                            + "void main() {\n"
                            + "    vec3 c = texture(uScene, vUv).rgb + texture(uBloom, vUv).rgb * pc.uTone.y;\n"
                            + "    fragColor = vec4(c * 1.02, 1.0);\n"
                            + "}\n").getBytes(StandardCharsets.UTF_8));

            // Create sample OptiFine zip pack to verify automatic adaptation
            Path optifineZip = tempDir.resolve("BSL_v8.2_Sample.zip");
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(optifineZip.toFile()))) {
                zos.putNextEntry(new ZipEntry("shaders/shaders.properties"));
                zos.write("profile.HIGH=SHADOWRES:2048\n".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("shaders/final.fsh"));
                zos.write("#version 120\nvoid main(){}\n".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }

            mgr.setShaderPacksDirOverrideForTest(tempDir.toFile());
            mgr.ensureLoaded();
            List<VkShaderPackManager.PackEntry> list = mgr.listPacks();
            assertTrue(list.size() >= 7, "Expected 5 built-ins + 2 external shader packs, got " + list.size());

            boolean foundNative = false;
            boolean foundOptiFine = false;
            for (VkShaderPackManager.PackEntry e : list) {
                if (e.kind == VkShaderPackManager.PackKind.MEOW_VULKAN_EXTERNAL
                        && e.customCompositeGlsl != null && e.customCompositeGlsl.contains("fragColor")) {
                    foundNative = true;
                }
                if (e.kind == VkShaderPackManager.PackKind.OPTIFINE_ADAPTED
                        && e.displayName.contains("BSL_v8.2_Sample")) {
                    foundOptiFine = true;
                }
            }
            assertTrue(foundNative, "VkShaderPackManager must load external native MeowVulkan pack + composite.frag");
            assertTrue(foundOptiFine, "VkShaderPackManager must detect & adapt external OptiFine zip shaderpack");

            assertTrue(mgr.selectPack(VkShaderPackManager.PACK_BSL, false), "Selecting BSL preset must activate shaders");
            assertTrue(mgr.isShaderActive(), "isShaderActive must be true for BSL");
            assertTrue(!Shaders.shaderPackLoaded, "Legacy OpenGL Shaders.shaderPackLoaded must stay false");

            // GuiShaders must instantiate safely
            GuiShaders gui = new GuiShaders(null, null);
            assertTrue(gui != null, "GuiShaders must instantiate cleanly");

            mgr.selectPack(VkShaderPackManager.PACK_OFF, false);
        } finally {
            mgr.setShaderPacksDirOverrideForTest(null);
            deleteRecursive(tempDir.toFile());
        }
    }

    private static void testYsmEngine() throws Exception {
        // Molang evaluator checks
        BedrockAnimSet.MolangContext ctx = new BedrockAnimSet.MolangContext();
        ctx.animTime = 1.5f;
        ctx.sneaking = true;
        assertNear(BedrockAnimSet.evalMolang("math.sin(90)", ctx), 1.0f, 1e-3f, "math.sin(90)");
        assertNear(BedrockAnimSet.evalMolang("math.cos(0)", ctx), 1.0f, 1e-3f, "math.cos(0)");
        assertNear(BedrockAnimSet.evalMolang("2 + 3 * 4", ctx), 14.0f, 1e-3f, "operator precedence");
        assertNear(BedrockAnimSet.evalMolang("math.clamp(5, 0, 2)", ctx), 2.0f, 1e-3f, "math.clamp");
        assertNear(BedrockAnimSet.evalMolang("query.is_sneaking ? 18 : -10", ctx), 18.0f, 1e-3f, "ternary true");
        ctx.sneaking = false;
        assertNear(BedrockAnimSet.evalMolang("query.is_sneaking ? 18 : -10", ctx), -10.0f, 1e-3f, "ternary false");

        // Built-in MeowNeko + external .zip open-YSM pack + encrypted .ysm graceful notice
        Path tempYsmDir = Files.createTempDirectory("meow_ysm_test");
        YsmPackManager mgr = YsmPackManager.get();
        try {
            // Create a dummy encrypted .ysm archive (should be gracefully counted, never crash)
            Files.write(tempYsmDir.resolve("proprietary_encrypted.ysm"),
                    new byte[]{0x59, 0x53, 0x4D, 0x00, 0x01, 0x02});

            // Create a valid open-YSM .zip pack
            Path openZip = tempYsmDir.resolve("OpenTestNeko.zip");
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(openZip.toFile()))) {
                zos.putNextEntry(new ZipEntry("ysm.json"));
                zos.write(("{\"metadata\":{\"name\":\"OpenTestNeko\"},\"properties\":{\"height_scale\":1.05},"
                        + "\"files\":{\"player\":{\"model\":{\"main\":\"main.geo.json\"},\"texture\":[\"tex.png\"]}}}")
                        .getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("main.geo.json"));
                zos.write(("{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":"
                        + "{\"identifier\":\"geometry.test\",\"texture_width\":64,\"texture_height\":64},"
                        + "\"bones\":[{\"name\":\"Head\",\"pivot\":[0,24,0],\"cubes\":[{\"origin\":[-4,24,-4],\"size\":[8,8,8],\"uv\":[0,0]}]},"
                        + "{\"name\":\"RightArm\",\"pivot\":[-5,22,0],\"cubes\":[{\"origin\":[-7,12,-2],\"size\":[4,12,4],\"uv\":[40,16]}]}]}]}")
                        .getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("tex.png"));
                BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
                img.setRGB(10, 10, 0xFFFF88CC);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(img, "png", baos);
                zos.write(baos.toByteArray());
                zos.closeEntry();
            }

            mgr.setDirectoryOverrideForTest(tempYsmDir.toFile());
            mgr.reload();

            assertTrue(mgr.getEncryptedYsmCount() == 1, "Encrypted .ysm file must be detected safely");
            YsmPackManager.YsmPack builtin = mgr.getPack(YsmPackManager.BUILTIN_ID);
            assertTrue(builtin != null && builtin.mainModel != null, "Built-in MeowNeko pack must load");
            assertTrue(builtin.mainModel.allBones.size() >= 12,
                    "MeowNeko must have >= 12 bones, got " + builtin.mainModel.allBones.size());
            assertTrue(builtin.animations.findClip("idle") != null && builtin.animations.findClip("walk") != null,
                    "MeowNeko must have idle and walk Bedrock animations");

            YsmPackManager.YsmPack zipPack = mgr.getPack("OpenTestNeko");
            assertTrue(zipPack != null && "OpenTestNeko".equals(zipPack.displayName),
                    "External open-YSM .zip pack must load cleanly");
            assertTrue(zipPack.mainModel.findBone("Head") != null && zipPack.mainModel.findBone("RightArm") != null,
                    "External .zip pack bones must parse cleanly");
        } finally {
            mgr.setDirectoryOverrideForTest(null);
            mgr.reload();
            deleteRecursive(tempYsmDir.toFile());
        }
    }

    private static void runVulkanGpuChecks(Path outDir) throws Exception {
        Files.createDirectories(outDir);
        int w = 1280, h = 720;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat().withDepthBits(24), null, null);
        try {
            pbuffer.makeCurrent();
            VkEngine vk = VkEngine.get();
            assertTrue(vk.isReady(), "VkEngine must be ready for live GPU feature checks");
            VkUiRenderer.installDefault();

            // ==================== RENDER 1: YSM MeowNeko 3D Character + OutlineGlow ====================
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.08f, 0.10f, 0.17f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            org.lwjgl.util.glu.Project.gluPerspective(40.0f, (float) w / (float) h, 0.1f, 64.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glTranslatef(0.0f, -1.05f, -3.5f);
            GL11.glRotatef(10.0f, 1.0f, 0.0f, 0.0f);

            YsmPackManager.YsmPack neko = YsmPackManager.get().getPack(YsmPackManager.BUILTIN_ID);
            assertTrue(neko != null, "MeowNeko pack must exist for GPU render test");
            YsmMod ysmMod = new YsmMod();

            // Draw YSM MeowNeko character in 3/4 FRONT view (facing +Z toward camera)
            ysmMod.renderPackDirect(neko, 1.25f, -24.0f, 1.0f);

            // Capture silhouette + composite Vulkan 3D OutlineGlow around MeowNeko
            assertTrue(vk.beginSilhouetteMask(0.96f, 0.56f, 0.82f, true), "beginSilhouetteMask failed for YSM");
            try {
                ysmMod.renderPackDirect(neko, 1.25f, -24.0f, 1.0f);
            } finally {
                vk.endSilhouetteMask();
            }
            vk.compositeSilhouetteGlow(2.4f, 1.6f, 1.15f, 0.0f, true, 0.54f, 0.80f, 1.0f, 1.0f);

            BufferedImage ysmImg = readFramebuffer(vk, w, h);
            ImageIO.write(ysmImg, "png", outDir.resolve("ysm-meow-neko-verify.png").toFile());
            int ysmNonBg = countNonBackgroundPixels(ysmImg, 20, 26, 43, 28);
            assertTrue(ysmNonBg > 18000, "YSM MeowNeko GPU render produced too few pixels: " + ysmNonBg);

            // ==================== RENDER 2: Vulkan Shader Composite + SkyGlass Hand + NeoRaven Pill ====================
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.20f, 0.34f, 0.54f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);

            // Draw a simple lit 3D ground + warm glowing block into main scene with depth
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            org.lwjgl.util.glu.Project.gluPerspective(65.0f, (float) w / (float) h, 0.05f, 128.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_CULL_FACE);

            // Ground plane + distant silhouette tower + warm lantern core
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glColor4f(0.32f, 0.44f, 0.28f, 1.0f);
            GL11.glVertex3f(-25f, -1.6f, -2f);
            GL11.glVertex3f(25f, -1.6f, -2f);
            GL11.glVertex3f(25f, -1.6f, -45f);
            GL11.glVertex3f(-25f, -1.6f, -45f);

            GL11.glColor4f(0.24f, 0.28f, 0.36f, 1.0f);
            GL11.glVertex3f(-4f, -1.6f, -18f);
            GL11.glVertex3f(4f, -1.6f, -18f);
            GL11.glVertex3f(4f, 6.5f, -18f);
            GL11.glVertex3f(-4f, 6.5f, -18f);

            GL11.glColor4f(1.0f, 0.92f, 0.70f, 1.0f);
            GL11.glVertex3f(-1.2f, 0.4f, -10f);
            GL11.glVertex3f(1.2f, 0.4f, -10f);
            GL11.glVertex3f(1.2f, 2.8f, -10f);
            GL11.glVertex3f(-1.2f, 2.8f, -10f);
            GL11.glEnd();

            // Run native Vulkan PBR ShaderPack atmospheric composite (Misty Cinema: depth fog + bloom + ACES)
            VkShaderPackManager sm = VkShaderPackManager.get();
            sm.selectPack(VkShaderPackManager.PACK_MISTY, false);
            VkShaderPackManager.FrameUniforms fu = sm.getFrameUniforms();
            fu.active = true;
            fu.timeSec = 3.5f;
            fu.sunScreenX = 0.72f;
            fu.sunScreenY = 0.22f;
            fu.sunFacing = 0.85f;
            fu.nearPlane = 0.05f;
            fu.farPlane = 96.0f;
            fu.skyR = 0.62f; fu.skyG = 0.76f; fu.skyB = 0.96f;
            VkShaderPackManager.ShaderProfile prof = sm.getActivePack().profile;
            fu.profile.bloomStrength = prof.bloomStrength;
            fu.profile.bloomThreshold = prof.bloomThreshold;
            fu.profile.fogDensity = prof.fogDensity;
            fu.profile.godRayStrength = prof.godRayStrength;
            fu.profile.exposure = prof.exposure;
            fu.profile.vibrance = prof.vibrance;
            fu.profile.contrast = prof.contrast;
            fu.profile.warmth = prof.warmth;
            fu.profile.vignette = prof.vignette;
            fu.profile.mistR = prof.mistR;
            fu.profile.mistG = prof.mistG;
            fu.profile.mistB = prof.mistB;
            fu.profile.acesFilmic = true;
            vk.applyShaderPackComposite(fu);

            // Draw SkyGlass reflective first-person hand silhouette on lower-right!
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, w, h, 0, -100, 100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            assertTrue(vk.beginSilhouetteMask(0.95f, 0.97f, 1.0f, true), "beginSilhouetteMask failed for SkyGlass");
            try {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glColor4f(1f, 1f, 1f, 1f);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glVertex2f(880, 560);
                GL11.glVertex2f(980, 480);
                GL11.glVertex2f(1140, 720);
                GL11.glVertex2f(960, 720);
                GL11.glEnd();
            } finally {
                vk.endSilhouetteMask();
            }
            // fillAlpha >= 2.0 encodes SkyGlass mirror-sky/cloud reflection + crisp white glowing rim!
            vk.compositeSilhouetteGlow(2.8f, 1.5f, 1.25f, 2.55f, false, 0.72f, 0.86f, 1.0f, 2.0f);

            // Draw NeoRaven dark frosted Pill notifications in bottom-right corner
            UiViewport uiVp = new UiViewport(640, 360, w, h, 2f);
            try (UiContext.Scope scope = UiContext.begin(uiVp)) {
                Notification n1 = new Notification("Zoom", "Disabled", NotificationType.INFO, 3000L);
                n1.renderAt(505f, 314f, 0.72f);
                Notification n2 = new Notification("Shaders", "Misty Cinema", NotificationType.SUCCESS, 3000L);
                n2.renderAt(505f, 274f, 0.88f);
            }

            BufferedImage shaderImg = readFramebuffer(vk, w, h);
            ImageIO.write(shaderImg, "png", outDir.resolve("vulkan-shaders-and-pill-verify.png").toFile());

            // Verify SkyGlass hand region has bright sky reflection & edge glow
            int skyGlassBright = countBrightPixels(shaderImg, 880, 480, 1140, 718, 175);
            assertTrue(skyGlassBright > 4000, "SkyGlass reflective hand should produce bright reflection/rim pixels: " + skyGlassBright);

            // Verify bottom-right NeoRaven pill rendered crisp dark glass + white badge
            int pillPixels = countDarkGlassPixels(shaderImg, 1020, 632, 1220, 690);
            assertTrue(pillPixels > 1200, "NeoRaven frosted pill should render dark glass body: " + pillPixels);

            // Cleanly reset shader selection
            sm.selectPack(VkShaderPackManager.PACK_OFF, false);
            System.out.println("FeatureSuiteRegressionTest GPU RENDER PASSED (ysmPixels=" + ysmNonBg
                    + ", skyGlassBright=" + skyGlassBright + ", pillPixels=" + pillPixels + ")");
        } finally {
            pbuffer.destroy();
        }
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

    private static int countNonBackgroundPixels(BufferedImage img, int bgR, int bgG, int bgB, int tol) {
        int count = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                if (Math.abs(r - bgR) + Math.abs(g - bgG) + Math.abs(b - bgB) > tol) count++;
            }
        }
        return count;
    }

    private static int countBrightPixels(BufferedImage img, int x0, int y0, int x1, int y1, int minLuma) {
        int count = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                if ((r + g + b) / 3 >= minLuma) count++;
            }
        }
        return count;
    }

    private static int countDarkGlassPixels(BufferedImage img, int x0, int y0, int x1, int y1) {
        int count = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                if (r < 65 && g < 65 && b < 80) count++;
            }
        }
        return count;
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursive(c);
        }
        f.delete();
    }

    @SuppressWarnings("unchecked")
    private static <T> T allocateStub(Class<T> clazz) throws Exception {
        Field f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Unsafe u = (Unsafe) f.get(null);
        return (T) u.allocateInstance(clazz);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name + " on " + target.getClass().getName());
    }

    private static void assertNear(float actual, float expected, float eps, String label) {
        if (Math.abs(actual - expected) > eps) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
