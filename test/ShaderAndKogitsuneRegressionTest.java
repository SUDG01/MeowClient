import cn.sux1ng.client.render.model.Champions2024Model;
import cn.sux1ng.client.render.model.KogitsuneModel;
import cn.sux1ng.client.render.vulkan.VkChunkArena;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.init.Bootstrap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.glu.GLU;
import org.lwjgl.util.glu.Project;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Deterministic Vulkan GPU reproducer & regression test for:
 * 1. Bug #1: Shadow pass entity rendering corrupting bound tex0/state for subsequent SOLID terrain chunks,
 *    plus multi-angle camera sweep verifying MC_CHUNK_FRAG + shader composite stay consistent at all yaw/pitch angles.
 * 2. Bug #2: Enabling VALORANT Kogitsune while Shaders/Shadows are active causing nested render pass +
 *    mid-shadow-pass DynamicTexture upload -> nvoglv64.dll access violation in issueClearAttachments.
 */
public final class ShaderAndKogitsuneRegressionTest {

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        Path outDir = Paths.get(args.length > 0 ? args[0] : "out/bug-repro").toAbsolutePath().normalize();
        Files.createDirectories(outDir);

        int w = 640, h = 360;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat().withDepthBits(24), null, null);
        try {
            pbuffer.makeCurrent();
            java.lang.reflect.Method setupFixture = Class.forName("R6RenderRegressionTest").getDeclaredMethod("setupFixture");
            setupFixture.setAccessible(true);
            setupFixture.invoke(null);
            Minecraft mc = Minecraft.getMinecraft();
            Field texturesField = mc.getClass().getDeclaredField("textures");
            texturesField.setAccessible(true);
            texturesField.set(mc, new TextureManager(null));

            VkEngine vk = VkEngine.get();
            assertTrue(vk.isReady(), "VkEngine must be ready");
            VkUiRenderer.installDefault();

            Field rpActiveField = VkEngine.class.getDeclaredField("renderPassActive");
            rpActiveField.setAccessible(true);

            // Test 1: Kogitsune third-person render during active Vulkan shadow pass (Bug #2 exact crash trigger!)
            System.out.println("[Repro] Running Bug #2 check: KogitsuneModel.renderThirdPerson during shadowPassActive...");
            VkShaderPackManager mgr = VkShaderPackManager.get();
            mgr.selectPack(VkShaderPackManager.PACK_BSL, false);
            VkShaderPackManager.ShadowLightSnapshot snap = mgr.getShadowLightSnapshot();
            snap.shaderActive = true;
            snap.shadowsActive = true;
            snap.entityShadowsActive = true;
            snap.pbrDetailActive = true;
            VkShaderPackManager.computeShadowVP(0.42f, 0.78f, 0.46f, 0, 64, 0, 36.0f, 128.0f, snap.shadowVP);

            assertTrue(KogitsuneModel.get().ensureAssetsLoaded(), "Kogitsune assets failed to load");
            assertTrue(Champions2024Model.get().ensureAssetsLoaded(), "Champions2024 assets failed to load");
            assertTrue(vk.beginShadowPass(snap), "beginShadowPass failed");
            vk.beginEntityShadowSubpass();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.loadIdentity();
            GlStateManager.translate(0f, 1.0f, -3.0f);
            // Triggers lazy DynamicTexture upload + uploadStaticPacked48Mesh + drawStaticPacked48Mesh while shadowPassActive!
            KogitsuneModel.get().renderThirdPerson(KogitsuneModel.Chroma.STANDARD, 1.0f, true, 1.0f, 0.5f);
            Champions2024Model.get().renderThirdPerson(Champions2024Model.AuraStyle.GOLD_AURA, 1.0f, true, 1.0f, 0.5f);
            boolean nestedDuringShadow = rpActiveField.getBoolean(vk);
            vk.endShadowPass();
            boolean leakedAfterShadow = rpActiveField.getBoolean(vk);
            System.out.printf("  [Bug #2] nestedDuringShadow=%s, leakedAfterShadow=%s, shadowActive=%s%n",
                    nestedDuringShadow, leakedAfterShadow, vk.isShadowPassActive());
            boolean bug2Failed = nestedDuringShadow || leakedAfterShadow;
            if (!bug2Failed) {
                // Safe to issue clear & flush (would segfault nvoglv64 if renderPassActive leaked!)
                GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
                vk.flushIfRecording();
                System.out.println("[Repro] Bug #2 check PASSED (zero nested renderPass, zero clear crash!)");
            } else {
                System.out.println("[Repro] BUG #2 REPRODUCED RED! Stopping before nvoglv64 segfault on clear().");
                // Re-init clean state to also run Bug #1 check
                rpActiveField.setBoolean(vk, false);
                vk.flushIfRecording();
            }

            // Test 2: Multi-angle Shader SOLID chunk sweep (checks for any angle-dependent color/black/green corruption)
            System.out.println("[Repro] Running Bug #1 multi-angle shader sweep (16 yaw/pitch angles)...");
            int blocksTex = createSolidTexture(196, 138, 78, 255); // Warm oak/cobble brown
            int lightmapTex = createSolidTexture(240, 240, 240, 255);
            int creeperTex = createSolidTexture(35, 168, 42, 255); // Creeper green

            // Build a 4x4x4 cube chunk at origin in 28-byte DefaultVertexFormats.BLOCK layout (6 faces)
            ByteBuffer chunkBuf = buildCubeChunk28(-2f, -2f, -2f, 2f, 2f, 2f);
            VkChunkArena.Allocation cubeAlloc = vk.uploadChunkBuffer(null, chunkBuf, 28);
            assertTrue(cubeAlloc != null, "Failed to upload test cube chunk");

            VkShaderPackManager.FrameUniforms fu = mgr.getFrameUniforms();
            fu.active = true;
            fu.sunDirX = 0.42f; fu.sunDirY = 0.78f; fu.sunDirZ = 0.46f; fu.sunElevation = 0.78f;
            fu.skyR = 0.55f; fu.skyG = 0.74f; fu.skyB = 0.98f;
            fu.profile.sunIntensity = 1.15f;
            fu.profile.shadowContrast = 0.55f;
            fu.profile.ambientWarmth = 0.25f;
            fu.profile.skyBounce = 0.55f;
            fu.profile.exposure = 1.05f;
            fu.profile.vibrance = 1.12f;
            fu.profile.contrast = 1.04f;
            fu.profile.acesFilmic = true;

            IntBuffer px = BufferUtils.createIntBuffer(w * h);
            float[] yaws = {0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f};
            float[] pitches = {-20f, 20f};
            int failAngles = 0;
            for (float pitch : pitches) {
                for (float yaw : yaws) {
                    GlStateManager.viewport(0, 0, w, h);
                    GlStateManager.clearColor(0.25f, 0.45f, 0.85f, 1.0f);
                    GlStateManager.depthMask(true);
                    GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);

                    // Camera orbiting at distance 7 looking at cube at (0,0,0)
                    double yr = Math.toRadians(yaw);
                    double pr = Math.toRadians(pitch);
                    float camX = (float) (Math.cos(pr) * Math.sin(yr) * 7.0);
                    float camY = (float) (Math.sin(pr) * 7.0);
                    float camZ = (float) (Math.cos(pr) * Math.cos(yr) * 7.0);

                    GlStateManager.matrixMode(GL11.GL_PROJECTION);
                    GlStateManager.loadIdentity();
                    Project.gluPerspective(60.0f, (float) w / (float) h, 0.1f, 128.0f);
                    GlStateManager.matrixMode(GL11.GL_MODELVIEW);
                    GlStateManager.loadIdentity();
                    GLU.gluLookAt(camX, camY, camZ, 0f, 0f, 0f, 0f, 1f, 0f);
                    vk.captureWorldCameraViewMatrix();

                    // Bind blocksTex on unit 0, lightmapTex on unit 1 (exact EntityRenderer:1737!)
                    GlStateManager.setActiveTexture(0x84C1);
                    GlStateManager.enableTexture2D();
                    GlStateManager.bindTexture(lightmapTex);
                    GlStateManager.setActiveTexture(0x84C0);
                    GlStateManager.enableTexture2D();
                    GlStateManager.bindTexture(blocksTex);

                    // Shadow pass renders cube + a Creeper entity binding creeperTex!
                    vk.beginShadowPass(snap);
                    vk.drawShadowChunkAllocation(cubeAlloc, -camX, -camY, -camZ);
                    vk.beginEntityShadowSubpass();
                    GlStateManager.bindTexture(creeperTex);
                    vk.endShadowPass();

                    // NOTE: Does NOT re-bind blocksTex here on purpose to verify whether shadow pass restores it!
                    // Draw SOLID chunk cube at camera-relative (-camX, -camY, -camZ)
                    GlStateManager.enableDepth();
                    GlStateManager.depthFunc(GL11.GL_LEQUAL);
                    GlStateManager.depthMask(true);
                    GlStateManager.disableBlend();
                    GlStateManager.disableAlpha();
                    GlStateManager.color(1f, 1f, 1f, 1f);
                    // Wait: MC_CHUNK_VERT expects uMV = rotation-only camera matrix (no translation) and chunkOffset = world - cam!
                    GlStateManager.loadIdentity();
                    GLU.gluLookAt(0f, 0f, 0f, -camX, -camY, -camZ, 0f, 1f, 0f);
                    vk.beginChunkLayerBatch(0);
                    vk.drawChunkAllocation(cubeAlloc, -camX, -camY, -camZ);
                    vk.endChunkLayerBatch();

                    px.clear();
                    vk.readPixels(0, 0, w, h, 0x80E1, null, px, null);
                    int centerArgb = px.get((h / 2) * w + (w / 2));
                    int r = (centerArgb >> 16) & 255;
                    int g = (centerArgb >> 8) & 255;
                    int b = centerArgb & 255;
                    boolean warmBrown = (r > 70 && r > g + 10 && g > b - 25);
                    if (!warmBrown) {
                        failAngles++;
                        System.out.printf("  [ANGLE FAIL] yaw=%.0f pitch=%.0f centerRGB=(%d,%d,%d) — expected warm brown!%n",
                                yaw, pitch, r, g, b);
                    }
                    if (yaw == 45f && pitch == 20f) {
                        saveImg(px, w, h, outDir.resolve("solid-chunk-after-shadow.png"));
                    }
                }
            }
            assertTrue(!bug2Failed, "BUG #2 REPRODUCED: KogitsuneModel.renderThirdPerson nested mainRenderPass inside shadowPass!");
            assertTrue(failAngles == 0, "BUG #1 REPRODUCED: " + failAngles + "/16 angles rendered corrupted SOLID chunk color after shadow pass!");
            System.out.println("[Repro] BOTH Bug #1 and Bug #2 checks PASSED!");
        } finally {
            pbuffer.destroy();
        }
    }

    private static int createSolidTexture(int r, int g, int b, int a) {
        int id = GL11.glGenTextures();
        GlStateManager.bindTexture(id);
        ByteBuffer buf = BufferUtils.createByteBuffer(16 * 16 * 4);
        for (int i = 0; i < 16 * 16; i++) {
            buf.put((byte) r).put((byte) g).put((byte) b).put((byte) a);
        }
        buf.flip();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, 16, 16, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        return id;
    }

    private static ByteBuffer buildCubeChunk28(float x0, float y0, float z0, float x1, float y1, float z1) {
        // 6 faces * 4 verts * 28 bytes = 672 bytes
        ByteBuffer bb = ByteBuffer.allocateDirect(6 * 4 * 28).order(ByteOrder.nativeOrder());
        float[][][] faces = {
                {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}}, // +Z
                {{x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}}, // -Z
                {{x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}}, // +X
                {{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}}, // -X
                {{x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}, {x0, y1, z0}}, // +Y
                {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}}, // -Y
        };
        float[][] uvs = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
        for (float[][] f : faces) {
            for (int i = 0; i < 4; i++) {
                bb.putFloat(f[i][0]).putFloat(f[i][1]).putFloat(f[i][2]);
                bb.putInt(0xFFFFFFFF);
                bb.putFloat(uvs[i][0]).putFloat(uvs[i][1]);
                bb.putShort((short) 240).putShort((short) 240);
            }
        }
        bb.flip();
        return bb;
    }

    private static void saveImg(IntBuffer px, int w, int h, Path out) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            int row = (h - 1 - y) * w;
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, 0xFF000000 | (px.get(row + x) & 0x00FFFFFF));
            }
        }
        ImageIO.write(img, "PNG", out.toFile());
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
