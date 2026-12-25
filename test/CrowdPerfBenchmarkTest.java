import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.init.Bootstrap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Real Vulkan GPU crowd-stress benchmark reproducing the exact conditions when jumping into
 * a dense multiplayer crowd (60-80 players with CJK names, new skins, NameTags, ESP, Shaders).
 */
public final class CrowdPerfBenchmarkTest {

    public static void main(String[] args) throws Exception {
        boolean assertPerf = args.length > 0 && "--assert".equals(args[0]);
        Bootstrap.register();
        int w = 1280, h = 720;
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
            if (!vk.isReady()) throw new AssertionError("VkEngine not ready");
            VkUiRenderer.installDefault();

            // Generate 80 realistic multiplayer Chinese/Unicode player names (high unique glyph count!)
            String[] names = new String[80];
            String cjkPool = "夜刃狐影星辰风华绝代青龙白虎朱雀玄武苍穹破晓明月清风剑圣无双流光紫电冰霜烈焰雷霆风暴寒鸦孤鸿浮生若梦踏雪寻梅醉卧沙场君莫笑千山鸟飞绝万径人踪灭长风破浪会有时直挂云帆济沧海落霞与孤鹜齐飞秋水共长天一色春眠不觉晓处处闻啼鸟举头望明月低头思故乡红豆生南国春来发几枝海内存知己天涯若比邻山重水复疑无路柳暗花明又一村大漠孤烟直长河落日圆星垂平野阔月涌大江流会当凌绝顶一览众山小无可奈何花落去似曾相识燕归来小荷才露尖尖角早有蜻蜓立上头接天莲叶无穷碧映日荷花别样红停车坐爱枫林晚霜叶红于二月花忽如一夜春风来千树万树梨花开";
            for (int i = 0; i < names.length; i++) {
                StringBuilder sb = new StringBuilder();
                int base = (i * 5) % (cjkPool.length() - 6);
                sb.append("§b[MVP+] §f");
                for (int k = 0; k < 5; k++) sb.append(cjkPool.charAt((base + k) % cjkPool.length()));
                sb.append("_").append(i);
                names[i] = sb.toString();
            }

            // =========================================================================
            // BENCH 1: FontAtlas + VkUiRenderer Crowd NameTag burst (80 CJK players @ scale 3)
            // =========================================================================
            FontAtlas atlas = FontAtlas.shared();
            atlas.setRasterScale(3.0f);
            UiViewport vp3 = new UiViewport(w / 3f, h / 3f, w, h, 3f);

            // Warmup 1 empty frame
            vk.clear(0x4100);
            vk.flushIfRecording();

            long t0 = System.nanoTime();
            // Frame 1: cold burst (jumping straight into 80-player crowd!)
            vk.clear(0x4100);
            try (UiContext.Scope scope = UiContext.begin(vp3)) {
                for (int i = 0; i < names.length; i++) {
                    float px = (i % 8) * 52f + 4f;
                    float py = (i / 8) * 22f + 4f;
                    DrawUtil.drawBlur(px, py, 48, 16, 4, 5, 0x3010121A);
                    DrawUtil.drawRoundedRect(px, py, 48, 16, 4, 0xC014121E);
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.BODY, names[i], px + 2, py + 2, 0xFFFFFFFF, true, FontAtlas.ALIGN_LEFT);
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.CAPTION, (15 + (i % 6)) + "hp " + (12 + i) + "ms " + (2 + i % 30) + "m",
                            px + 2, py + 10, 0xFF90EE90, false, FontAtlas.ALIGN_LEFT);
                }
            }
            vk.flushIfRecording();
            double bench1ColdMs = (System.nanoTime() - t0) / 1e6;

            // Next 10 frames: break down exact ms for cached 80-player NameTags vs 360 brand-new CJK glyphs vs GPU execute/flush
            double cachedTextTotalMs = 0, newCjkTotalMs = 0, gpuExecTotalMs = 0, bench1WorstCachedMs = 0;
            for (int f = 0; f < 10; f++) {
                vk.clear(0x4100);
                long tCached0 = System.nanoTime();
                UiContext.Scope scope = UiContext.begin(vp3);
                for (int i = 0; i < names.length; i++) {
                    float px = (i % 8) * 52f + 4f;
                    float py = (i / 8) * 22f + 4f;
                    DrawUtil.drawBlur(px, py, 48, 16, 4, 5, 0x3010121A);
                    DrawUtil.drawRoundedRect(px, py, 48, 16, 4, 0xC014121E);
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.BODY, names[i], px + 2, py + 2, 0xFFFFFFFF, true, FontAtlas.ALIGN_LEFT);
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.CAPTION, (10 + ((i + f) % 11)) + "." + (f % 10) + "hp " + (20 + i + f) + "ms",
                            px + 2, py + 10, 0xFF90EE90, false, FontAtlas.ALIGN_LEFT);
                }
                long tCached1 = System.nanoTime();
                // Also test steady frame with 80 cached players alone on even frames, and +360 brand-new CJK chars on odd frames
                long tNew0 = System.nanoTime();
                if ((f & 1) == 1) {
                    StringBuilder chat = new StringBuilder();
                    for (int c = 0; c < 120; c++) {
                        chat.append((char) (0x4E00 + ((f * 260 + c * 3) % 4200)));
                    }
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.BODY, chat.toString(), 4, 210, 0xFFFFFFFF, true, FontAtlas.ALIGN_LEFT);
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.SUBTITLE, chat.toString(), 4, 222, 0xFFFFFFFF, false, FontAtlas.ALIGN_LEFT);
                    atlas.emitText(scope.list(), FontAtlas.TextStyle.TITLE, chat.toString(), 4, 236, 0xFFFFFFFF, false, FontAtlas.ALIGN_LEFT);
                }
                long tNew1 = System.nanoTime();
                scope.close();
                vk.flushIfRecording();
                long tGpu1 = System.nanoTime();
                double cMs = (tCached1 - tCached0) / 1e6;
                double nMs = (tNew1 - tNew0) / 1e6;
                double gMs = (tGpu1 - tNew1) / 1e6;
                cachedTextTotalMs += cMs;
                newCjkTotalMs += nMs;
                gpuExecTotalMs += gMs;
                if ((f & 1) == 0 && (cMs + gMs) > bench1WorstCachedMs) bench1WorstCachedMs = cMs + gMs;
            }
            System.out.printf("[CrowdBench 1 breakdown] coldBurst=%.1f ms | 80-cached-players=%.2f ms | +360-new-CJK-awt=%.1f ms | gpuExec+flush=%.2f ms | worstCachedFrame=%.2f ms | pages=%d%n",
                    bench1ColdMs, cachedTextTotalMs / 10.0, newCjkTotalMs / 5.0, gpuExecTotalMs / 10.0, bench1WorstCachedMs, atlas.pages().size());
            double bench1WorstSteadyMs = bench1WorstCachedMs;

            // =========================================================================
            // BENCH 2: 60 New Player Skins Uploaded While Shadow Pass Active + Descriptor Pressure
            // =========================================================================
            VkShaderPackManager mgr = VkShaderPackManager.get();
            mgr.selectPack(VkShaderPackManager.PACK_BSL, false);
            VkShaderPackManager.ShadowLightSnapshot snap = mgr.getShadowLightSnapshot();
            snap.shaderActive = true;
            snap.shadowsActive = true;
            snap.entityShadowsActive = true;
            VkShaderPackManager.computeShadowVP(0.42f, 0.78f, 0.46f, 0, 64, 0, 36.0f, 128.0f, snap.shadowVP);

            ByteBuffer skinPixels = ByteBuffer.allocateDirect(64 * 64 * 4).order(ByteOrder.nativeOrder());
            for (int i = 0; i < 64 * 64; i++) skinPixels.putInt(0xFF4080C0);
            skinPixels.flip();

            int[] skinIds = new int[60];
            long t2 = System.nanoTime();
            vk.beginShadowPass(snap);
            vk.beginEntityShadowSubpass();
            for (int i = 0; i < skinIds.length; i++) {
                int id = vk.textures.genTexture();
                skinIds[i] = id;
                GlStateManager.bindTexture(id);
                skinPixels.rewind();
                vk.uploadTexImage2D(0, 64, 64, 0x80E1, skinPixels);
            }
            vk.endShadowPass();
            vk.flushIfRecording();
            double bench2ShadowSkinsMs = (System.nanoTime() - t2) / 1e6;

            // Descriptor pool stress (simulate many players/frames causing > 2048 unique combos!)
            long t2b = System.nanoTime();
            vk.clear(0x4100);
            vk.beginMainRenderPassIfNeeded();
            long uboBuf = vk.ring.uboBuffer(vk.activeFrameIndex());
            for (int a = 0; a < skinIds.length; a++) {
                for (int b = 0; b < 36; b++) {
                    vk.textures.getDescriptorSet(skinIds[a], skinIds[b % skinIds.length], uboBuf, 320);
                }
            }
            vk.flushIfRecording();
            double bench2DescStressMs = (System.nanoTime() - t2b) / 1e6;
            System.out.printf("[CrowdBench 2 - Shadow Skin Burst (60 skins) + Desc Stress (2160 sets)] shadowSkins=%.1f ms | descStress=%.1f ms%n",
                    bench2ShadowSkinsMs, bench2DescStressMs);

            // =========================================================================
            // BENCH 3: ESP 2D/Corners for 80 players (Unbatched vs Batched UiContext)
            // =========================================================================
            UiViewport vp2 = new UiViewport(w / 2f, h / 2f, w, h, 2f);
            long t3a = System.nanoTime();
            vk.clear(0x4100);
            for (int i = 0; i < 80; i++) {
                double left = (i % 10) * 60 + 10;
                double top = (i / 10) * 40 + 10;
                double bw = 24, bh = 36;
                // Mirrors current ESPMod.renderBox2D Corners mode (NO UiContext.begin!)
                DrawUtil.roundedGradientVertical(left, top, bw, bh, 2.5, 0x20FF80C0, 0x1080C0FF);
                for (int k = 0; k < 24; k++) {
                    DrawUtil.line(left, top, left + 8, top, 1.5, 0xFFFF80C0);
                }
                DrawUtil.drawRoundedRect(left - 5, top, 2.2, bh, 1.1, 0xFF40FF80);
            }
            vk.flushIfRecording();
            double bench3UnbatchedMs = (System.nanoTime() - t3a) / 1e6;

            long t3b = System.nanoTime();
            vk.clear(0x4100);
            try (UiContext.Scope scope = UiContext.begin(vp2)) {
                for (int i = 0; i < 80; i++) {
                    double left = (i % 10) * 60 + 10;
                    double top = (i / 10) * 40 + 10;
                    double bw = 24, bh = 36;
                    DrawUtil.roundedGradientVertical(left, top, bw, bh, 2.5, 0x20FF80C0, 0x1080C0FF);
                    for (int k = 0; k < 24; k++) {
                        DrawUtil.line(left, top, left + 8, top, 1.5, 0xFFFF80C0);
                    }
                    DrawUtil.drawRoundedRect(left - 5, top, 2.2, bh, 1.1, 0xFF40FF80);
                }
            }
            vk.flushIfRecording();
            double bench3BatchedMs = (System.nanoTime() - t3b) / 1e6;
            System.out.printf("[CrowdBench 3 - 80-Player ESP 2D Corners] unbatched=%.1f ms | batched=%.1f ms%n",
                    bench3UnbatchedMs, bench3BatchedMs);

            for (int id : skinIds) vk.textures.deleteTexture(id);

            if (assertPerf) {
                if (bench1ColdMs > 250.0) throw new AssertionError("CrowdBench 1 coldBurst too slow: " + bench1ColdMs + " ms");
                if (bench1WorstSteadyMs > 35.0) throw new AssertionError("CrowdBench 1 steadyWorst too slow: " + bench1WorstSteadyMs + " ms");
                if (bench2ShadowSkinsMs > 40.0) throw new AssertionError("CrowdBench 2 shadowSkins too slow: " + bench2ShadowSkinsMs + " ms");
                if (bench2DescStressMs > 40.0) throw new AssertionError("CrowdBench 2 descStress too slow: " + bench2DescStressMs + " ms");
                if (bench3BatchedMs > 15.0) throw new AssertionError("CrowdBench 3 batched too slow: " + bench3BatchedMs + " ms");
                System.out.println("CrowdPerfBenchmarkTest PASSED!");
            }
        } finally {
            pbuffer.destroy();
        }
    }
}
