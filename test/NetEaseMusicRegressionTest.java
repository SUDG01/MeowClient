import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.ClientSettingsScreen;
import cn.sux1ng.client.gui.NetEaseMusicScreen;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.music.NetEaseApi;
import cn.sux1ng.client.music.NetEaseCrypto;
import cn.sux1ng.client.music.NetEaseModels;
import cn.sux1ng.client.music.NetEasePlayerManager;
import cn.sux1ng.client.music.QrMatrix;
import cn.sux1ng.client.music.WinMciAudioBackend;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.init.Bootstrap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Comprehensive verification suite for the built-in NetEase Cloud Music player:
 * 1. Pure-Java ISO/IEC 18004 QR Code matrix generation (finder & timing pattern checks).
 * 2. NetEase {@code weapi} AES-CBC + RSA-1024 encryption & Cookie normalization.
 * 3. LRC lyric parsing and ORDER / SHUFFLE / REPEAT_ONE queue progression.
 * 4. Windows native WinMM MCI audio engine & ID3v2 header stripping.
 * 5. Live NetEase Cloud Music official API smoke check (QR key creation + song search).
 * 6. Live RTX Vulkan GPU visual verification of ClientSettingsScreen music button,
 *    NetEaseMusicScreen workspace, and scannable QR login modal (--render <outDir>).
 */
public final class NetEaseMusicRegressionTest {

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

        // 1. Pure-Java QR code matrix checks
        String sampleQrUrl = NetEaseApi.qrLoginUrl("3d2a1b4c-5e6f-4a7b-8c9d-0e1f2a3b4c5d");
        QrMatrix qr = QrMatrix.encode(sampleQrUrl);
        assertTrue(qr.size >= 29 && qr.size <= 41, "Unexpected QR size: " + qr.size);
        // Verify top-left, top-right, bottom-left 7x7 finder cores
        assertTrue(qr.get(0, 0) && qr.get(3, 3) && !qr.get(1, 1) && !qr.get(7, 0), "Top-left finder invalid");
        assertTrue(qr.get(qr.size - 1, 0) && qr.get(qr.size - 4, 3) && !qr.get(qr.size - 2, 1), "Top-right finder invalid");
        assertTrue(qr.get(0, qr.size - 1) && qr.get(3, qr.size - 4) && !qr.get(1, qr.size - 2), "Bottom-left finder invalid");
        assertTrue(qr.get(8, qr.size - 8), "QR dark module must be set");

        // 2. NetEase weapi crypto checks
        NetEaseCrypto.WeapiPayload wp = NetEaseCrypto.encryptWeapi("{\"type\":1,\"csrf_token\":\"\"}");
        assertTrue(wp.params != null && wp.params.length() > 20, "weapi params must be non-empty base64");
        assertTrue(wp.encSecKey != null && wp.encSecKey.length() == 256,
                "weapi encSecKey must be 256 hex chars, got " + (wp.encSecKey == null ? 0 : wp.encSecKey.length()));

        // 3. Cookie import normalization checks
        NetEaseApi api = new NetEaseApi();
        assertTrue(!api.hasAuthCookie(), "Fresh API must not have auth cookie");
        api.importCookieString("00B41234567890ABCDEF");
        assertTrue(api.hasAuthCookie(), "Bare MUSIC_U token must be accepted");
        api.importCookieString("MUSIC_U=TOKEN_VAL; __csrf=CSRF_123; os=pc");
        assertTrue(api.hasAuthCookie() && "CSRF_123".equals(api.csrfToken()), "Full Cookie header must extract MUSIC_U and __csrf");
        api.clearSession();
        assertTrue(!api.hasAuthCookie() && api.csrfToken().isEmpty(), "clearSession must clear auth cookies");

        // 4. LRC lyrics parser check
        List<NetEaseModels.LyricLine> lrc = NetEaseModels.parseLrc(
                "[00:01.00]作词 : 周杰伦\n[00:12.50]故事的小黄花\n[00:18.20][01:02.00]从出生那年就飘着\n");
        assertTrue(lrc.size() == 4, "Expected 4 timed LRC entries, got " + lrc.size());
        assertTrue("".equals(NetEaseModels.activeLyric(lrc, 500L)), "Before first lyric must be empty");
        assertTrue("故事的小黄花".equals(NetEaseModels.activeLyric(lrc, 14_000L)), "Lyric lookup at 14s failed");
        assertTrue("从出生那年就飘着".equals(NetEaseModels.activeLyric(lrc, 63_000L)), "Repeated timestamp lyric lookup failed");

        // 5. PlayMode (ORDER / SHUFFLE / REPEAT_ONE) queue progression checks
        Path tempCfg = Files.createTempDirectory("meow_ncm_test");
        NetEasePlayerManager mgr = NetEasePlayerManager.get();
        try {
            mgr.setConfigDirOverrideForTest(tempCfg.toFile());
            List<NetEaseModels.Track> tracks = Arrays.asList(
                    new NetEaseModels.Track(101L, "Track A", "Artist 1", "Album 1", "", 210_000L, false),
                    new NetEaseModels.Track(102L, "Track B", "Artist 2", "Album 2", "", 220_000L, true),
                    new NetEaseModels.Track(103L, "Track C", "Artist 3", "Album 3", "", 195_000L, false),
                    new NetEaseModels.Track(104L, "Track D", "Artist 4", "Album 4", "", 240_000L, false));
            mgr.setQueueForTest(tracks, 0);

            // ORDER mode
            mgr.setPlayMode(NetEaseModels.PlayMode.ORDER);
            assertTrue(mgr.computeNextTrack(true).id == 102L, "ORDER next 0->1 failed");
            assertTrue(mgr.computeNextTrack(true).id == 103L, "ORDER next 1->2 failed");
            assertTrue(mgr.computeNextTrack(true).id == 104L, "ORDER next 2->3 failed");
            assertTrue(mgr.computeNextTrack(true).id == 101L, "ORDER wrap 3->0 failed");
            assertTrue(mgr.computePrevTrack().id == 104L, "ORDER prev wrap 0->3 failed");

            // REPEAT_ONE mode
            mgr.setQueueForTest(tracks, 1);
            mgr.setPlayMode(NetEaseModels.PlayMode.REPEAT_ONE);
            assertTrue(mgr.computeNextTrack(true).id == 102L, "REPEAT_ONE auto-advance must repeat same track");
            assertTrue(mgr.computeNextTrack(false).id == 103L, "REPEAT_ONE manual Next must step forward");

            // SHUFFLE mode: must visit all 4 unique tracks in a full cycle
            mgr.setQueueForTest(tracks, 0);
            mgr.setPlayMode(NetEaseModels.PlayMode.SHUFFLE);
            Set<Long> seen = new HashSet<>();
            seen.add(mgr.getCurrentTrack().id);
            for (int i = 0; i < 3; i++) {
                seen.add(mgr.computeNextTrack(true).id);
            }
            assertTrue(seen.size() == 4, "SHUFFLE must visit all 4 tracks without repeats in one cycle, got " + seen.size());

            // 6. ID3v2 header stripping + Windows WinMM MCI live smoke test
            byte[] fakeMp3 = new byte[10 + 32 + 8];
            fakeMp3[0] = 'I'; fakeMp3[1] = 'D'; fakeMp3[2] = '3';
            fakeMp3[3] = 3; fakeMp3[4] = 0; fakeMp3[5] = 0;
            fakeMp3[9] = 32; // synchsafe length = 32
            fakeMp3[42] = (byte) 0xFF; fakeMp3[43] = (byte) 0xFB;
            fakeMp3[44] = (byte) 0x90; fakeMp3[45] = 0x64;
            byte[] stripped = WinMciAudioBackend.stripId3v2(fakeMp3);
            assertTrue(stripped.length == 8 && (stripped[0] & 0xFF) == 0xFF && (stripped[1] & 0xFF) == 0xFB,
                    "stripId3v2 must strip ID3 header and align on MPEG sync 0xFF 0xFB");

            if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                assertTrue(WinMciAudioBackend.isWindowsAvailable(), "winmm.dll must load via JNA on Windows");
                File silentWav = tempCfg.resolve("test_silent.wav").toFile();
                writeSilentWav(silentWav, 200);
                WinMciAudioBackend backend = new WinMciAudioBackend();
                try {
                    backend.setVolume(0.0f);
                    backend.playFile(silentWav, 200L);
                    Thread.sleep(320L);
                    assertTrue(backend.getLastError().isEmpty(), "WinMM MCI playback error: " + backend.getLastError());
                } finally {
                    backend.dispose();
                }
            }

            // 7. Live NetEase official API smoke check (QR unikey + real song search)
            try {
                NetEaseApi liveApi = new NetEaseApi();
                String liveKey = liveApi.createQrKey();
                assertTrue(liveKey != null && liveKey.length() >= 16, "Live QR unikey invalid: " + liveKey);
                QrMatrix liveQr = QrMatrix.encode(NetEaseApi.qrLoginUrl(liveKey));
                assertTrue(liveQr.size >= 29, "Live QR encode failed");

                List<NetEaseModels.Track> liveSearch = liveApi.searchSongs("晴天", 5);
                assertTrue(!liveSearch.isEmpty(), "Live NetEase search for '晴天' returned empty list");
                System.out.println("Live NetEase API verified: unikey=" + liveKey.substring(0, 8)
                        + "..., topSearch=" + liveSearch.get(0).name + " - " + liveSearch.get(0).artists);
            } catch (java.io.IOException netOffline) {
                System.out.println("Live NetEase API skipped (offline): " + netOffline.getMessage());
            }

            // 8. Bilingual UI translations check & LogoMod Dynamic Island music settings
            cn.sux1ng.client.mod.mods.draw.LogoMod logo = mm.getByClass(cn.sux1ng.client.mod.mods.draw.LogoMod.class);
            assertTrue(logo != null && logo.musicIsland.getValue() && logo.islandLyrics.getValue(),
                    "LogoMod must default musicIsland and islandLyrics to true");
            logo.setEnable(true);
            logo.mode.setValue("DynamicIsland");
            assertTrue(cn.sux1ng.client.mod.mods.draw.LogoMod.isMusicIslandActive(),
                    "isMusicIslandActive must be true when Logo is enabled in DynamicIsland mode");
            logo.musicIsland.setValue(false);
            assertTrue(!cn.sux1ng.client.mod.mods.draw.LogoMod.isMusicIslandActive(),
                    "isMusicIslandActive must respect musicIsland toggle");
            logo.musicIsland.setValue(true);

            ClientLanguage.setChinese(true);
            assertTrue("网易云音乐".equals(ClientLanguage.ui("NetEase Music")), "Missing NetEase Music ZH");
            assertTrue("扫码登录".equals(ClientLanguage.ui("QR Login")), "Missing QR Login ZH");
            assertTrue("顺序播放".equals(ClientLanguage.ui("Order")), "Missing Order ZH");
            assertTrue("随机播放".equals(ClientLanguage.ui("Shuffle")), "Missing Shuffle ZH");
            assertTrue("单曲循环".equals(ClientLanguage.ui("RepeatOne")), "Missing RepeatOne ZH");
            assertTrue("音乐灵动岛".equals(ClientLanguage.value("MusicIsland")), "Missing MusicIsland ZH");
            assertTrue("灵动岛歌词".equals(ClientLanguage.value("IslandLyrics")), "Missing IslandLyrics ZH");
            ClientLanguage.setChinese(false);
        } finally {
            mgr.setConfigDirOverrideForTest(null);
            deleteRecursive(tempCfg.toFile());
        }

        System.out.println("NetEaseMusicRegressionTest HEADLESS PASSED");
    }

    private static void runVulkanGpuChecks(Path outDir) throws Exception {
        Files.createDirectories(outDir);
        int w = 1280, h = 720;
        Pbuffer pbuffer = new Pbuffer(w, h, new PixelFormat().withDepthBits(24), null, null);
        try {
            pbuffer.makeCurrent();
            VkEngine vk = VkEngine.get();
            assertTrue(vk.isReady(), "VkEngine must be ready for music UI GPU test");
            VkUiRenderer.installDefault();

            ClientLanguage.setChinese(true);
            UiViewport vp = new UiViewport(640, 360, w, h, 2f);

            // Seed rich realistic player state without hitting disk
            NetEasePlayerManager mgr = NetEasePlayerManager.get();
            setField(mgr, "initialized", true);
            setField(mgr, "currentUser", new NetEaseModels.UserProfile(10086L, "SUX1NG", "", 11));
            List<NetEaseModels.Playlist> samplePlaylists = Arrays.asList(
                    new NetEaseModels.Playlist(1L, "我喜欢的音乐", "", 128, "SUX1NG", true),
                    new NetEaseModels.Playlist(2L, "深夜轻音乐 · Focus", "", 42, "SUX1NG", true),
                    new NetEaseModels.Playlist(3L, "SkyWars 燃曲精选", "", 65, "SUX1NG", false));
            List<NetEaseModels.Track> sampleTracks = Arrays.asList(
                    new NetEaseModels.Track(186016L, "晴天", "周杰伦", "叶惠美", "", 269_000L, true),
                    new NetEaseModels.Track(185809L, "稻香", "周杰伦", "魔杰座", "", 223_000L, true),
                    new NetEaseModels.Track(1901371647L, "孤勇者", "陈奕迅", "英雄联盟：双城之战", "", 256_000L, false),
                    new NetEaseModels.Track(28949444L, "夜曲", "周杰伦", "十一月的萧邦", "", 226_000L, true),
                    new NetEaseModels.Track(29759733L, "打上花火", "DAOKO / 米津玄師", "打上花火", "", 290_000L, false));
            setField(mgr, "userPlaylists", samplePlaylists);
            setField(mgr, "activePlaylistId", 1L);
            setField(mgr, "activePlaylistName", "我喜欢的音乐");
            setField(mgr, "activePlaylistTracks", sampleTracks);
            setField(mgr, "currentTrack", sampleTracks.get(0));
            setField(mgr, "currentLyrics", NetEaseModels.parseLrc("[00:00.00]故事的小黄花 从出生那年就飘着\n"));

            // 1. Render ClientSettingsScreen showing the new Music toolbar icon button
            GL11.glViewport(0, 0, w, h);
            GL11.glClearColor(0.08f, 0.10f, 0.16f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            ClientSettingsScreen settings = new ClientSettingsScreen(null);
            settings.width = 640;
            settings.height = 360;
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                settings.drawScreen(386, 266, 0f); // hover music icon
            }
            BufferedImage csImg = readFramebuffer(vk, w, h);
            ImageIO.write(csImg, "png", outDir.resolve("client-settings-music-btn-verify.png").toFile());

            // 2. Render NetEaseMusicScreen full workspace (playlists + tracks + lyrics + dock)
            GL11.glClearColor(0.08f, 0.10f, 0.16f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            NetEaseMusicScreen playerScreen = new NetEaseMusicScreen(settings);
            playerScreen.width = 640;
            playerScreen.height = 360;
            playerScreen.initGui();
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                playerScreen.drawScreen(320, 180, 0f);
            }
            BufferedImage playerImg = readFramebuffer(vk, w, h);
            ImageIO.write(playerImg, "png", outDir.resolve("netease-player-verify.png").toFile());
            int nonBg = countNonBackgroundPixels(playerImg, 20, 26, 41, 24);
            assertTrue(nonBg > 200_000, "NetEaseMusicScreen rendered too few UI pixels: " + nonBg);

            // 3. Render NetEaseMusicScreen with QR Code Login Modal open
            GL11.glClearColor(0.08f, 0.10f, 0.16f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            QrMatrix demoQr = QrMatrix.encode(NetEaseApi.qrLoginUrl("3d2a1b4c-5e6f-4a7b-8c9d-0e1f2a3b4c5d"));
            playerScreen.openLoginModalForPreview(demoQr);
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                playerScreen.drawScreen(320, 180, 0f);
            }
            BufferedImage qrImg = readFramebuffer(vk, w, h);
            ImageIO.write(qrImg, "png", outDir.resolve("netease-qr-login-verify.png").toFile());

            // Verify high-contrast white QR card + black QR modules in center of screen
            int qrWhite = 0, qrBlack = 0;
            for (int y = 260; y < 480; y++) {
                for (int x = 520; x < 760; x++) {
                    int rgb = qrImg.getRGB(x, y);
                    int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
                    if (r > 235 && g > 235 && b > 235) qrWhite++;
                    else if (r < 32 && g < 32 && b < 40) qrBlack++;
                }
            }
            assertTrue(qrWhite > 15000 && qrBlack > 12000,
                    "QR login card must have sharp white background & dark QR modules (white=" + qrWhite + ", black=" + qrBlack + ")");

            // 4. Render Dynamic Island Music Pill (Compact Gameplay Mode + Hover-Expanded Interactive Mode)
            Object audioBackend = getField(mgr, "audio");
            setField(audioBackend, "playing", true);
            setField(audioBackend, "paused", false);
            setField(audioBackend, "positionMs", 78_000L);
            setField(audioBackend, "durationMs", 269_000L);

            cn.sux1ng.client.mod.mods.draw.LogoMod logo = MeowClient.modManager.getByClass(cn.sux1ng.client.mod.mods.draw.LogoMod.class);
            logo.setEnable(true);
            logo.mode.setValue("DynamicIsland");
            logo.musicIsland.setValue(true);
            logo.islandLyrics.setValue(true);

            // 4. Render Ultra-Compact 24px Dynamic Island Music Pill (lyrics + slim progress hairline only)
            GL11.glClearColor(0.24f, 0.42f, 0.68f, 1.0f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            logo.setPreviewHoverForTest(Boolean.FALSE);
            logo.snapIslandAnimationsForTest();
            try (UiContext.Scope scope = UiContext.begin(vp)) {
                logo.draw();
            }
            BufferedImage islandCompactImg = readFramebuffer(vk, w, h);
            ImageIO.write(islandCompactImg, "png", outDir.resolve("dynamic-island-music-compact.png").toFile());
            int compactPx = countNonBackgroundPixels(islandCompactImg, 61, 107, 173, 28);
            assertTrue(compactPx > 9000 && compactPx < 35000,
                    "Ultra-compact Music Dynamic Island size out of expected bounds: " + compactPx);

            logo.setPreviewHoverForTest(null);
            setField(audioBackend, "playing", false);

            ClientLanguage.setChinese(false);
            System.out.println("NetEaseMusicRegressionTest GPU RENDER PASSED (playerPixels=" + nonBg
                    + ", qrWhite=" + qrWhite + ", qrBlack=" + qrBlack
                    + ", islandCompact=" + compactPx + ")");
        } finally {
            pbuffer.destroy();
        }
    }

    private static void writeSilentWav(File file, int durationMs) throws Exception {
        int sampleRate = 22050;
        int samples = sampleRate * durationMs / 1000;
        int dataBytes = samples * 2;
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + dataBytes);
        out.write("RIFF".getBytes("ASCII"));
        writeIntLE(out, 36 + dataBytes);
        out.write("WAVEfmt ".getBytes("ASCII"));
        writeIntLE(out, 16);
        writeShortLE(out, 1); // PCM
        writeShortLE(out, 1); // mono
        writeIntLE(out, sampleRate);
        writeIntLE(out, sampleRate * 2);
        writeShortLE(out, 2);
        writeShortLE(out, 16);
        out.write("data".getBytes("ASCII"));
        writeIntLE(out, dataBytes);
        out.write(new byte[dataBytes]);
        Files.write(file.toPath(), out.toByteArray());
    }

    private static void writeIntLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static void writeShortLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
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
                int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
                if (Math.abs(r - bgR) + Math.abs(g - bgG) + Math.abs(b - bgB) > tol) count++;
            }
        }
        return count;
    }

    private static void setField(Object target, String name, Object val) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, val);
    }

    private static Object getField(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) deleteRecursive(c);
        f.delete();
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
