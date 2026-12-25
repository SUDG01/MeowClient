import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.render.CustomSkyMod;
import cn.sux1ng.client.mod.mods.render.YsmMod;
import cn.sux1ng.client.render.mmd.PmxModel;
import cn.sux1ng.client.render.mmd.TgaImageReader;
import cn.sux1ng.client.render.mmd.VmdMotion;
import cn.sux1ng.client.render.vulkan.VkChunkArena;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.render.ysm.BedrockAnimSet;
import cn.sux1ng.client.render.ysm.BedrockGeoModel;
import cn.sux1ng.client.render.ysm.YsmPackManager;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.init.Bootstrap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.glu.Project;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Headless + live RTX 4060 Vulkan GPU visual verification for:
 * <ol>
 *   <li>Real-world YSM Spec 2 packs (GeckoLib coordinate/UV/rotation parity, parallel layers, recursive 1st-person arm),
 *       validated directly against {@code Mon3tr.zip} when present.</li>
 *   <li>Native MMD ({@code .pmx} + RLE/uncompressed {@code .tga} + {@code .vmd}) skeletal skinning &amp; 1st-person arm,
 *       validated directly against {@code KitasanBlack_ShiniNet} when present.</li>
 * </ol>
 */
public final class YsmAndMmdVerifyTest {
    private static final File REAL_MON3TR = new File("F:\\.minecraft\\versions\\MeowClient\\MeowClient\\ysm\\Mon3tr.zip");
    private static final File REAL_KITASAN = new File("F:\\MMD\\KitasanBlack_ShiniNet");

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        runHeadlessChecks();
        if (args.length >= 1 && "--render".equals(args[0])) {
            Path outDir = Paths.get(args.length >= 2 ? args[1] : "render-previews");
            runVulkanGpuChecks(outDir);
        }
    }

    private static void runHeadlessChecks() throws Exception {
        // 1. Pure-Java TGA decoder test (uncompressed + RLE 32-bit BGRA, bottom-left origin)
        byte[] uncompTga = makeSyntheticTga(2, 2, false);
        BufferedImage img1 = TgaImageReader.decodeTga(uncompTga);
        assertTrue(img1 != null && img1.getWidth() == 2 && img1.getHeight() == 2, "Uncompressed TGA decode failed");
        assertTrue((img1.getRGB(0, 0) & 0x00FFFFFF) == 0x00FF2040, "Top-left pixel mismatch after bottom-left flip: " + Integer.toHexString(img1.getRGB(0, 0)));

        byte[] rleTga = makeSyntheticTga(4, 2, true);
        BufferedImage img2 = TgaImageReader.decodeTga(rleTga);
        assertTrue(img2 != null && img2.getWidth() == 4 && img2.getHeight() == 2, "RLE TGA decode failed");
        assertTrue((img2.getRGB(3, 1) & 0x00FFFFFF) == 0x0030C0FF, "RLE pixel mismatch: " + Integer.toHexString(img2.getRGB(3, 1)));

        // 2. BedrockGeoModel X-negation, Per-Face negative uv_size, and recursive arm detection
        String geoSample = "{"
                + "\"format_version\":\"1.12.0\","
                + "\"minecraft:geometry\":[{\"description\":{\"identifier\":\"geometry.t\",\"texture_width\":64,\"texture_height\":64},"
                + "\"bones\":["
                + "{\"name\":\"RightArm\",\"pivot\":[-3,24,0]},"
                + "{\"name\":\"RightForeArm\",\"parent\":\"RightArm\",\"pivot\":[-3,18,0],\"cubes\":["
                + "{\"origin\":[-4,12,-1],\"size\":[2,6,2],\"uv\":{\"north\":{\"uv\":[10,10],\"uv_size\":[-2,6]},\"down\":{\"uv\":[12,18],\"uv_size\":[2,-2]}}}"
                + "]}]}]}";
        BedrockGeoModel geo = BedrockGeoModel.parse(geoSample);
        assertTrue(geo != null, "BedrockGeoModel parse failed");
        BedrockGeoModel.Bone rArm = geo.findBone("RightArm");
        assertTrue(rArm != null && Math.abs(rArm.pivotX - 3.0f) < 1e-4f, "Bone pivotX must be negated from Bedrock -3 to Java +3");
        assertTrue(rArm.cubes.isEmpty() && rArm.hasAnyCubes(), "RightArm with child cubes must report hasAnyCubes() == true");

        // 3. BedrockAnimSet Catmull-Rom + Molang variables + ysm.second_order + typo tolerance (0.0.9)
        BedrockAnimSet.MolangContext ctx = new BedrockAnimSet.MolangContext();
        ctx.setVar("WaiTao", 0f);
        ctx.setVar("ZhuaZi", 0f);
        ctx.setVar("DiKu", 0f);
        assertTrue(BedrockAnimSet.evalMolang("!v.WaiTao", ctx) == 1f, "!v.WaiTao should be 1 when v.WaiTao=0");
        assertTrue(BedrockAnimSet.evalMolang("v.DiKu==0", ctx) == 1f, "v.DiKu==0 should be 1");
        assertTrue(BedrockAnimSet.evalMolang("v.DiKu==1", ctx) == 0f, "v.DiKu==1 should be 0");
        float bv = BedrockAnimSet.evalMolang("v.bv=math.cos(0)*2", ctx);
        assertTrue(Math.abs(bv - 2f) < 1e-3f && Math.abs(ctx.getVar("bv") - 2f) < 1e-3f, "Variable assignment v.bv failed");
        float spring = BedrockAnimSet.evalMolang("ysm.second_order('胸部垂直', math.clamp(-5+v.bv,-30,0), 3, 0.0.9, 1)", ctx);
        assertTrue(Float.isFinite(spring) && Math.abs(spring - (-3f)) < 1e-3f, "ysm.second_order with typo 0.0.9 failed: " + spring);

        // 4. Real Mon3tr.zip verification (when present on disk)
        if (REAL_MON3TR.isFile()) {
            YsmPackManager.YsmPack mon3tr = YsmPackManager.loadZipPack(REAL_MON3TR);
            assertTrue(mon3tr != null && !mon3tr.isMmd(), "Mon3tr.zip failed to load");
            assertTrue(mon3tr.mainModel.allBones.size() >= 250, "Mon3tr bone count too low: " + mon3tr.mainModel.allBones.size());
            assertTrue(mon3tr.armModel != mon3tr.mainModel, "Mon3tr armModel must load models/arm.json");
            BedrockGeoModel.Bone arm = mon3tr.armModel.findBone("RightArm");
            assertTrue(arm != null && arm.hasAnyCubes(), "Mon3tr arm.json RightArm must have child cubes");
            assertTrue(mon3tr.textures.size() == 1, "Mon3tr player texture list should contain only default.png, got: " + mon3tr.textures.size());
            assertTrue(mon3tr.animations.preParallelClips.size() >= 3, "Mon3tr pre_parallel layers missing");
            assertTrue(mon3tr.animations.parallelClips.size() >= 2, "Mon3tr parallel layers missing");
            List<String> emotes = mon3tr.listEmoteNames();
            assertTrue(emotes.size() == 8, "Mon3tr should expose exactly 8 extra emotes without slashblade/tac pollution, got " + emotes.size() + ": " + emotes);
            assertTrue("诹访大舞".equals(mon3tr.emoteLabel("extra0", true)), "Mon3tr ZH lang label missing: " + mon3tr.emoteLabel("extra0", true));
            System.out.println("  [OK] Real Mon3tr.zip verified: bones=" + mon3tr.boneCount()
                    + " emotes=" + emotes.size() + " prePar=" + mon3tr.animations.preParallelClips.size()
                    + " par=" + mon3tr.animations.parallelClips.size());
        }

        // 5. Real KitasanBlack_ShiniNet MMD verification (when present on disk)
        if (REAL_KITASAN.isDirectory()) {
            YsmPackManager.YsmPack kitasan = YsmPackManager.loadFolderPack(REAL_KITASAN);
            assertTrue(kitasan != null && kitasan.isMmd(), "KitasanBlack_ShiniNet MMD failed to load");
            PmxModel pmx = kitasan.pmxModel;
            assertTrue(pmx.vertexCount > 15000 && pmx.bones.size() > 200, "KitasanBlack PMX counts unexpected: v=" + pmx.vertexCount + " b=" + pmx.bones.size());
            assertTrue(kitasan.textures.size() >= 4, "KitasanBlack textures missing: " + kitasan.textures.size());
            assertTrue(kitasan.findVmdMotion("Pose01") != null, "KitasanBlack Pose01.vmd must be discovered");
            int armVerts = 0;
            for (boolean m : pmx.rightArmVertMask) if (m) armVerts++;
            assertTrue(armVerts > 100, "KitasanBlack rightArmVertMask should cover right arm vertices, got " + armVerts);
            // Exercise both procedural pose and Pose01 VMD skinning headlessly
            kitasan.mmdAnimator.updatePose(ctx, null, 0f);
            VmdMotion pose01 = kitasan.findVmdMotion("Pose01");
            kitasan.mmdAnimator.updatePose(ctx, pose01, 0f);
            System.out.println("  [OK] Real KitasanBlack MMD verified: verts=" + pmx.vertexCount
                    + " tris=" + (pmx.indices.length / 3) + " bones=" + pmx.bones.size()
                    + " tex=" + kitasan.textures.size() + " vmds=" + kitasan.listEmoteNames() + " armVerts=" + armVerts);
        }

        System.out.println("YsmAndMmdVerifyTest HEADLESS PASSED");
    }

    private static void runVulkanGpuChecks(Path outDir) throws Exception {
        Files.createDirectories(outDir);
        int w = 1280, h = 720;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat(), null, null);
        pbuffer.makeCurrent();
        net.minecraft.client.renderer.OpenGlHelper.defaultTexUnit = 0x84C0;
        net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit = 0x84C1;
        try {
            ModManager mm = new ModManager();
            mm.load();
            MeowClient.modManager = mm;
            YsmMod ysm = mm.getByClass(YsmMod.class);

            // Render 1: Real Mon3tr.zip (Front Idle | 3/4 extra1 emote | First-Person Arm)
            if (REAL_MON3TR.isFile()) {
                YsmPackManager.YsmPack mon3tr = YsmPackManager.loadZipPack(REAL_MON3TR);
                assertTrue(mon3tr != null, "Mon3tr pack null in GPU test");
                renderThreePanelShowcase(ysm, mon3tr, "idle", "extra1", w, h, outDir.resolve("mon3tr-verify.png"));
            }

            // Render 2: Real KitasanBlack_ShiniNet MMD (Front Idle | 3/4 Pose01.vmd | First-Person Arm)
            if (REAL_KITASAN.isDirectory()) {
                YsmPackManager.YsmPack kitasan = YsmPackManager.loadFolderPack(REAL_KITASAN);
                assertTrue(kitasan != null, "KitasanBlack pack null in GPU test");
                renderThreePanelShowcase(ysm, kitasan, "idle", "Pose01", w, h, outDir.resolve("kitasan-mmd-verify.png"));
            }

            // Render 3: Built-in MeowNeko regression check
            YsmPackManager.get().ensureLoaded();
            YsmPackManager.YsmPack neko = YsmPackManager.get().getPack(YsmPackManager.BUILTIN_ID);
            if (neko != null) {
                renderThreePanelShowcase(ysm, neko, "idle", "emote.wave", w, h, outDir.resolve("meowneko-verify.png"));
            }

            // Render 4: Character Shadows + Upgraded Next-Gen Shaders Showcase (3072px shadow map + YSM/MMD cast shadows + PBR + Gerstner water + SSAO + ACES)
            YsmPackManager.YsmPack leftChar = REAL_MON3TR.isFile() ? YsmPackManager.loadZipPack(REAL_MON3TR) : neko;
            YsmPackManager.YsmPack rightChar = REAL_KITASAN.isDirectory() ? YsmPackManager.loadFolderPack(REAL_KITASAN) : neko;
            if (leftChar != null && rightChar != null) {
                CustomSkyMod sky = mm.getByClass(CustomSkyMod.class);
                renderCharacterShadowShaderShowcase(ysm, sky, leftChar, rightChar, w, h,
                        outDir.resolve("character-shadows-showcase.png"));
            }

            System.out.println("YsmAndMmdVerifyTest GPU PASSED");
        } finally {
            pbuffer.destroy();
        }
    }

    private static void renderThreePanelShowcase(YsmMod ysm, YsmPackManager.YsmPack pack,
                                                 String clipLeft, String clipCenter,
                                                 int w, int h, Path outPng) throws Exception {
        GL11.glViewport(0, 0, w, h);
        GL11.glClearColor(0.11f, 0.13f, 0.19f, 1.0f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);

        float fitScale = 1.0f;
        if (!pack.isMmd() && pack.mainModel != null) {
            float hBlocks = Math.max(1.2f, (pack.mainModel.maxY - Math.min(0f, pack.mainModel.minY)) / 16.0f);
            fitScale = Math.min(1.0f, 2.0f / hBlocks);
        }

        int panelW = w / 3;
        // Panel 1 (Left): Front view (rotate(180 - 0) = 180 deg -> character's -Z face points toward +Z camera!)
        setupPerspectiveViewport(0, 0, panelW, h, 36.0f);
        GlStateManager.translate(0.0f, -1.02f, -3.85f);
        GlStateManager.rotate(5.0f, 1f, 0f, 0f);
        ysm.renderPackWithClip(pack, clipLeft, 0, 1.2f, 0.0f, fitScale);

        // Panel 2 (Center): Front-3/4 view with emote / VMD pose (bodyYaw = 30 deg)
        setupPerspectiveViewport(panelW, 0, panelW, h, 36.0f);
        GlStateManager.translate(0.0f, -1.02f, -3.95f);
        GlStateManager.rotate(6.0f, 1f, 0f, 0f);
        ysm.renderPackWithClip(pack, clipCenter, 0, 0.8f, 30.0f, fitScale);

        // Panel 3 (Right): First-Person Arm view (wide horizontal FOV matching 16:9 Minecraft FP framing)
        setupPerspectiveViewport(panelW * 2, 0, w - panelW * 2, h, 70.0f);
        GlStateManager.translate(-0.28f, 0.08f, -0.20f);
        ysm.renderPackFirstPersonArmDirect(pack, 0, false);

        GL11.glViewport(0, 0, w, h);
        BufferedImage img = captureFramebuffer(w, h);
        ImageIO.write(img, "PNG", outPng.toFile());

        int leftNonBg = countNonBackground(img, 0, panelW, 0, h);
        int midNonBg = countNonBackground(img, panelW, panelW * 2, 0, h);
        int rightNonBg = countNonBackground(img, panelW * 2, w, 0, h);
        System.out.println("  Rendered " + outPng.getFileName() + " nonBg pixels: left=" + leftNonBg
                + " center=" + midNonBg + " right(FP arm)=" + rightNonBg);
        assertTrue(leftNonBg > 4000, outPng.getFileName() + " left panel looks empty: " + leftNonBg);
        assertTrue(midNonBg > 4000, outPng.getFileName() + " center panel looks empty: " + midNonBg);
        assertTrue(rightNonBg > 1200, outPng.getFileName() + " right FP-arm panel looks empty: " + rightNonBg);
    }

    private static void setupPerspectiveViewport(int vx, int vy, int vw, int vh, float fov) {
        GL11.glViewport(vx, vy, vw, vh);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        Project.gluPerspective(fov, vw / (float) Math.max(1, vh), 0.05f, 50.0f);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
    }

    private static int countNonBackground(BufferedImage img, int x0, int x1, int y0, int y1) {
        int bg = img.getRGB(x0 + 4, y0 + 4);
        int br = (bg >> 16) & 255, bgc = (bg >> 8) & 255, bb = bg & 255;
        int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int c = img.getRGB(x, y);
                int dr = Math.abs(((c >> 16) & 255) - br);
                int dg = Math.abs(((c >> 8) & 255) - bgc);
                int db = Math.abs((c & 255) - bb);
                if (dr + dg + db > 20) n++;
            }
        }
        return n;
    }

    private static BufferedImage captureFramebuffer(int w, int h) {
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
        GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            int row = (h - 1 - y) * w * 4;
            for (int x = 0; x < w; x++) {
                int i = row + x * 4;
                int r = buf.get(i) & 0xFF;
                int g = buf.get(i + 1) & 0xFF;
                int b = buf.get(i + 2) & 0xFF;
                int a = buf.get(i + 3) & 0xFF;
                img.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static byte[] makeSyntheticTga(int w, int h, boolean rle) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] hdr = new byte[18];
        hdr[2] = (byte) (rle ? 10 : 2);
        hdr[12] = (byte) (w & 0xFF);
        hdr[13] = (byte) ((w >> 8) & 0xFF);
        hdr[14] = (byte) (h & 0xFF);
        hdr[15] = (byte) ((h >> 8) & 0xFF);
        hdr[16] = 32; // BGRA
        hdr[17] = 0;  // bottom-left origin
        out.write(hdr, 0, 18);
        if (!rle) {
            // Row 0 in TGA = bottom row in image -> blue; Row 1 in TGA = top row in image -> 0xFF2040
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (y == h - 1 && x == 0) {
                        out.write(0x40); out.write(0x20); out.write(0xFF); out.write(0xFF);
                    } else {
                        out.write(0xFF); out.write(0xC0); out.write(0x30); out.write(0xFF);
                    }
                }
            }
        } else {
            // RLE packet: 128 | (count - 1) repeating color 0x30C0FF for all w*h pixels
            int total = w * h;
            out.write(0x80 | (total - 1));
            out.write(0xFF); out.write(0xC0); out.write(0x30); out.write(0xFF);
        }
        return out.toByteArray();
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    /**
     * Renders a full 3D sunlit stone courtyard + Gerstner water pool with BOTH Mon3tr (YSM) and
     * KitasanBlack (MMD Pose01) casting real-time 3072x3072 Vulkan silhouette shadows onto the floor,
     * with full PBR terrain relief, entity shadow-receiving/rim-lighting, SSAO, god rays, bloom & ACES.
     */
    private static void renderCharacterShadowShaderShowcase(
            YsmMod ysm, CustomSkyMod sky,
            YsmPackManager.YsmPack ysmChar, YsmPackManager.YsmPack mmdChar,
            int w, int h, Path outPng) throws Exception {
        VkEngine vk = VkEngine.get();
        VkShaderPackManager sm = VkShaderPackManager.get();
        sm.ensureLoaded();
        sm.selectPack(VkShaderPackManager.PACK_BSL, false);
        sm.realShadowsEnabled = true;
        sm.entityShadowsEnabled = true;
        sm.ssaoEnabled = true;
        sm.pbrDetailEnabled = true;
        sm.waterReflectionsEnabled = true;
        sm.volumetricMistEnabled = true;

        // Build procedural textured stone tile & water textures + white lightmap
        int stoneTex = createStoneTileTexture();
        int whiteTex = createSolidTexture(255, 255, 255, 255);
        int waterTex = createSolidTexture(62, 138, 198, 210);

        VkChunkArena.Allocation floorAlloc = buildCourtyardChunk(vk);
        VkChunkArena.Allocation waterAlloc = buildWaterPoolChunk(vk);
        try {
            // Configure warm golden late-afternoon sun shining from front-right-up (+X, +Y, +Z) -> casts long crisp shadows to back-left (-X, -Z)!
            VkShaderPackManager.FrameUniforms fu = sm.getFrameUniforms();
            fu.active = true;
            fu.timeSec = 1.6f;
            fu.sunDirX = 0.56f;
            fu.sunDirY = 0.54f;
            fu.sunDirZ = 0.63f;
            fu.sunElevation = 0.42f;
            fu.rainStrength = 0.0f;
            fu.underwater = 0.0f;
            fu.nearPlane = 0.1f;
            fu.farPlane = 120.0f;
            fu.sunFacing = 0.65f;
            fu.sunScreenX = 0.78f;
            fu.sunScreenY = 0.16f;
            fu.skyR = 0.62f; fu.skyG = 0.76f; fu.skyB = 0.96f;
            VkShaderPackManager.ShaderProfile prof = sm.getActivePack().profile;
            fu.profile.sunIntensity = prof.sunIntensity;
            fu.profile.shadowContrast = prof.shadowContrast;
            fu.profile.ambientWarmth = prof.ambientWarmth;
            fu.profile.skyBounce = prof.skyBounce;
            fu.profile.emissiveGlow = prof.emissiveGlow;
            fu.profile.waterReflect = prof.waterReflect;
            fu.profile.rainWetness = prof.rainWetness;
            fu.profile.wavingFoliage = prof.wavingFoliage;
            fu.profile.bloomStrength = prof.bloomStrength;
            fu.profile.bloomThreshold = prof.bloomThreshold;
            fu.profile.fogDensity = prof.fogDensity;
            fu.profile.godRayStrength = prof.godRayStrength;
            fu.profile.exposure = prof.exposure;
            fu.profile.vibrance = prof.vibrance;
            fu.profile.contrast = prof.contrast;
            fu.profile.warmth = prof.warmth;
            fu.profile.vignette = prof.vignette;
            fu.profile.mistR = prof.mistR; fu.profile.mistG = prof.mistG; fu.profile.mistB = prof.mistB;
            fu.profile.acesFilmic = true;

            VkShaderPackManager.ShadowLightSnapshot snap = sm.getShadowLightSnapshot();
            snap.clearLights();
            snap.shaderActive = true;
            snap.shadowsActive = true;
            snap.entityShadowsActive = true;
            snap.pbrDetailActive = true;
            snap.shadowRadius = 24.0f;
            snap.shadowStrength = 0.92f;
            snap.sunDirX = fu.sunDirX;
            snap.sunDirY = fu.sunDirY;
            snap.sunDirZ = fu.sunDirZ;
            snap.sunElevation = fu.sunElevation;
            snap.sunIntensity = prof.sunIntensity;
            snap.shadowContrast = prof.shadowContrast;
            snap.skyR = fu.skyR; snap.skyG = fu.skyG; snap.skyB = fu.skyB;
            snap.rainStrength = 0f;
            VkShaderPackManager.computeShadowVP(fu.sunDirX, fu.sunDirY, fu.sunDirZ, 0, 0, 0, 14.0f, 52.0f, snap.shadowVP);
            // Warm lantern dynamic point light on front-left side
            snap.addLight(-3.8f, -0.4f, -4.4f, 8.5f, 1.0f, 0.72f, 0.34f, 0.85f);

            // World camera transform: eye-level 3/4 view showing full characters, long shadows, sky & water pool!
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            Project.gluPerspective(46.0f, w / (float) h, 0.1f, 120.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glRotatef(17.0f, 1f, 0f, 0f);
            GL11.glRotatef(-10.0f, 0f, 1f, 0f);
            vk.captureWorldCameraViewMatrix();

            // 1. Real 3072x3072 Vulkan Shadow Pass: Courtyard + Mon3tr (YSM) + KitasanBlack (MMD)!
            assertTrue(vk.beginShadowPass(snap), "beginShadowPass failed");
            vk.drawShadowChunkAllocation(floorAlloc, 0f, -1.55f, 0f);
            vk.beginEntityShadowSubpass();
            GlStateManager.matrixMode(5888);
            GlStateManager.pushMatrix();
            GlStateManager.loadIdentity();
            // Mon3tr standing at (-1.10, -1.55, -5.1)
            GlStateManager.pushMatrix();
            GlStateManager.translate(-1.10f, -1.55f, -5.1f);
            ysm.renderPackWithClip(ysmChar, "idle", 0, 1.0f, 12.0f, 0.84f);
            GlStateManager.popMatrix();
            // KitasanBlack standing at (+1.05, -1.55, -4.9) in Pose01.vmd!
            GlStateManager.pushMatrix();
            GlStateManager.translate(1.05f, -1.55f, -4.9f);
            ysm.renderPackWithClip(mmdChar, "Pose01", 0, 0.0f, -15.0f, 1.02f);
            GlStateManager.popMatrix();
            GlStateManager.popMatrix();
            vk.endShadowPass();

            // 2. Main 3D Color Pass: Sky + PBR Courtyard + Gerstner Water + Entity-Shaded Mon3tr & KitasanBlack!
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.38f, 0.56f, 0.84f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            Project.gluPerspective(46.0f, w / (float) h, 0.1f, 120.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glRotatef(17.0f, 1f, 0f, 0f);
            GL11.glRotatef(-10.0f, 0f, 1f, 0f);

            if (sky != null) {
                sky.skyStyle.setValue("SakuraDusk");
                sky.renderSkyDome(0.4f);
            }

            // Solid terrain floor + low stone curb receiving 3072px character shadows!
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.disableBlend();
            GlStateManager.disableCull();
            GlStateManager.setActiveTexture(0x84C0);
            GlStateManager.enableTexture2D();
            GlStateManager.bindTexture(stoneTex);
            GlStateManager.setActiveTexture(0x84C1);
            GlStateManager.enableTexture2D();
            GlStateManager.bindTexture(whiteTex);
            GlStateManager.setActiveTexture(0x84C0);
            vk.beginChunkLayerBatch(0);
            vk.drawChunkAllocation(floorAlloc, 0f, -1.55f, 0f);
            vk.endChunkLayerBatch();

            // Translucent Gerstner reflective water pool on right side!
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.bindTexture(waterTex);
            vk.beginChunkLayerBatch(3);
            vk.drawChunkAllocation(waterAlloc, 0f, -1.49f, 0f);
            vk.endChunkLayerBatch();

            // Characters rendered under full Entity Shader Pass (shadow receiving + golden key light + anime rim!)
            vk.setEntityShaderPass(true);
            try {
                GlStateManager.pushMatrix();
                GlStateManager.translate(-1.10f, -1.55f, -5.1f);
                ysm.renderPackWithClip(ysmChar, "idle", 0, 1.0f, 12.0f, 0.84f);
                GlStateManager.popMatrix();

                GlStateManager.pushMatrix();
                GlStateManager.translate(1.05f, -1.55f, -4.9f);
                ysm.renderPackWithClip(mmdChar, "Pose01", 0, 0.0f, -15.0f, 1.02f);
                GlStateManager.popMatrix();
            } finally {
                vk.setEntityShaderPass(false);
            }

            // 3. Fullscreen Shader Composite Pass: 8-Dir Depth SSAO + 16-Step God Rays + HDR Bloom + ACES Grading!
            vk.applyShaderPackComposite(fu);

            BufferedImage img = captureFramebuffer(w, h);
            ImageIO.write(img, "PNG", outPng.toFile());

            // Verify cast character shadow contrast on the courtyard floor directly behind characters vs sunlit front floor
            double sunlitFront = regionAvgLuma(img, 540, 560, 740, 660);
            double charShadowArea = regionMinPatchLuma(img, 420, 260, 880, 390);
            System.out.println("  Rendered " + outPng.getFileName() + " sunlitFront=" + String.format("%.1f", sunlitFront)
                    + " minShadowPatch=" + String.format("%.1f", charShadowArea));
            assertTrue(sunlitFront > charShadowArea + 28.0,
                    "Cast character shadow must clearly darken courtyard floor: sunlit=" + sunlitFront + " shadow=" + charShadowArea);
        } finally {
            sm.selectPack(VkShaderPackManager.PACK_OFF, false);
            vk.freeChunkBuffer(floorAlloc);
            vk.freeChunkBuffer(waterAlloc);
        }
    }

    private static VkChunkArena.Allocation buildCourtyardChunk(VkEngine vk) {
        // 1 large stone courtyard floor + 1 back stone parapet wall (for wall shadow + SSAO corner contact!)
        ByteBuffer buf = ByteBuffer.allocateDirect(8 * 28).order(ByteOrder.nativeOrder());
        putChunkQuad(buf, -10f, 0f, -1.5f, 10f, 0f, -1.5f, 10f, 0f, -13.5f, -10f, 0f, -13.5f, 0xFFCCD2DA, 0f, 0f, 6f, 4f);
        putChunkQuad(buf, -6f, 0f, -9.2f, 5.5f, 0f, -9.2f, 5.5f, 2.4f, -9.2f, -6f, 2.4f, -9.2f, 0xFFB8C0CC, 0f, 0f, 4f, 1f);
        buf.flip();
        return vk.uploadChunkBuffer(null, buf, 28);
    }

    private static VkChunkArena.Allocation buildWaterPoolChunk(VkEngine vk) {
        ByteBuffer buf = ByteBuffer.allocateDirect(4 * 28).order(ByteOrder.nativeOrder());
        putChunkQuad(buf, 2.5f, 0f, -2.5f, 9.5f, 0f, -2.5f, 9.5f, 0f, -9.0f, 2.5f, 0f, -9.0f, 0xD2C89040, 0f, 0f, 3f, 3f);
        buf.flip();
        return vk.uploadChunkBuffer(null, buf, 28);
    }

    private static void putChunkQuad(ByteBuffer b,
                                     float x0, float y0, float z0,
                                     float x1, float y1, float z1,
                                     float x2, float y2, float z2,
                                     float x3, float y3, float z3,
                                     int abgr, float u0, float v0, float u1, float v1) {
        putChunkVert(b, x0, y0, z0, abgr, u0, v0);
        putChunkVert(b, x1, y1, z1, abgr, u1, v0);
        putChunkVert(b, x2, y2, z2, abgr, u1, v1);
        putChunkVert(b, x3, y3, z3, abgr, u0, v1);
    }

    private static void putChunkVert(ByteBuffer b, float x, float y, float z, int abgr, float u, float v) {
        b.putFloat(x).putFloat(y).putFloat(z);
        b.putInt(abgr);
        b.putFloat(u).putFloat(v);
        b.putShort((short) 0).putShort((short) 240); // Full sky light (240), zero block light
    }

    private static int createStoneTileTexture() {
        int sz = 64;
        ByteBuffer rgba = BufferUtils.createByteBuffer(sz * sz * 4);
        for (int y = 0; y < sz; y++) {
            for (int x = 0; x < sz; x++) {
                boolean mortar = (x % 16 == 0) || (y % 16 == 0);
                int grain = ((x * 37 + y * 91) ^ (x * y)) & 15;
                int base = mortar ? 142 : (196 + grain);
                rgba.put((byte) Math.min(255, base));
                rgba.put((byte) Math.min(255, base - 2));
                rgba.put((byte) Math.min(255, base - 5));
                rgba.put((byte) 255);
            }
        }
        rgba.flip();
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, sz, sz, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
        return id;
    }

    private static int createSolidTexture(int r, int g, int b, int a) {
        ByteBuffer rgba = BufferUtils.createByteBuffer(4);
        rgba.put((byte) r).put((byte) g).put((byte) b).put((byte) a).flip();
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, 1, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
        return id;
    }

    private static double regionAvgLuma(BufferedImage img, int x0, int y0, int x1, int y1) {
        double sum = 0; int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int c = img.getRGB(x, y);
                sum += ((c >> 16) & 255) * 0.299 + ((c >> 8) & 255) * 0.587 + (c & 255) * 0.114;
                n++;
            }
        }
        return n > 0 ? sum / n : 0;
    }

    private static double regionMinPatchLuma(BufferedImage img, int x0, int y0, int x1, int y1) {
        double min = 255.0;
        for (int y = y0; y + 12 <= y1; y += 6) {
            for (int x = x0; x + 12 <= x1; x += 6) {
                double l = regionAvgLuma(img, x, y, x + 12, y + 12);
                if (l < min) min = l;
            }
        }
        return min;
    }
}
