package cn.sux1ng.client.gui;

import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiDrawList;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Multi-wallpaper & animated GIF manager for the redesigned Main Menu.
 * <ul>
 *   <li>Ships with 6 curated Full-HD Kitasan Black (北部玄驹) wallpapers in {@code assets/meowclient/wallpapers/}.</li>
 *   <li>Auto-discovers drop-in static ({@code .png}, {@code .jpg}, {@code .jpeg}) and animated ({@code .gif})
 *       wallpapers placed inside {@code MeowClient/wallpapers/}.</li>
 *   <li>Renders via native Vulkan {@link UiDrawList} with CSS cover-fit aspect preservation,
 *       mouse-tracked 2.5D parallax, gentle Ken Burns breathing, smooth crossfades, and floating festival petals.</li>
 * </ul>
 */
public final class MenuWallpaperManager {
    private static final long AUTO_SLIDE_MS = 18_000L;
    private static final long CROSSFADE_MS = 1_100L;
    private static final int MAX_GIF_FRAMES = 72;
    private static final int MAX_GIF_WIDTH = 1280;

    private static final String[][] BUNDLED_KITASAN = {
            {"kitasan_1.jpg", "Kitasan · Live Stage", "北部玄驹 · 暗金舞台"},
            {"kitasan_2.jpg", "Kitasan · Festival", "北部玄驹 · 祭典胜负服"},
            {"kitasan_3.jpg", "Kitasan · Sky Track", "北部玄驹 · 晴空赛道"},
            {"kitasan_4.jpg", "Kitasan · Floral Dream", "北部玄驹 · 花海红线"},
            {"kitasan_5.jpg", "Kitasan · Anniversary", "北部玄驹 · 庆典派对"},
            {"kitasan_6.jpg", "Kitasan · Cozy Sofa", "北部玄驹 · 暖阳午后"}
    };

    private static final MenuWallpaperManager INSTANCE = new MenuWallpaperManager();

    public static MenuWallpaperManager get() {
        return INSTANCE;
    }

    private final List<Entry> entries = new ArrayList<>();
    private TextureManager loadedManager;
    private File scannedDir;
    private int currentIndex;
    private int previousIndex = -1;
    private long switchStartMs;
    private long lastSlideMs;
    private boolean autoSlide = true;
    private boolean ambientFx = true;
    private float smoothMx = 0.5f, smoothMy = 0.5f;
    private final float[][] petals = new float[28][5]; // x, y, size, speed, phase

    private MenuWallpaperManager() {
        // Deterministic pleasant distribution for ambient floating golden/crimson festival petals
        long seed = 0x4B17A5A1L;
        for (int i = 0; i < petals.length; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            petals[i][0] = ((seed >>> 33) & 0xFFFF) / 65535f;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            petals[i][1] = ((seed >>> 33) & 0xFFFF) / 65535f;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            petals[i][2] = 1.6f + (((seed >>> 33) & 0xFFFF) / 65535f) * 3.0f;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            petals[i][3] = 0.014f + (((seed >>> 33) & 0xFFFF) / 65535f) * 0.022f;
            petals[i][4] = (i * 1.618f) % 6.283f;
        }
    }

    public boolean isAutoSlide() { return autoSlide; }
    public void toggleAutoSlide() {
        autoSlide = !autoSlide;
        lastSlideMs = System.currentTimeMillis();
    }

    public boolean isAmbientFx() { return ambientFx; }
    public void toggleAmbientFx() { ambientFx = !ambientFx; }

    public int count() { return entries.size(); }
    public int currentIndex() { return currentIndex; }

    public String currentTitle() {
        if (entries.isEmpty()) return ClientLanguage.isChinese() ? "默认背景" : "Default";
        Entry e = entries.get(Math.max(0, Math.min(entries.size() - 1, currentIndex)));
        return ClientLanguage.isChinese() ? e.titleZh : e.titleEn;
    }

    public boolean isCurrentAnimated() {
        if (entries.isEmpty()) return false;
        Entry e = entries.get(Math.max(0, Math.min(entries.size() - 1, currentIndex)));
        return e.animated;
    }

    public void next() {
        if (entries.size() <= 1) return;
        switchTo((currentIndex + 1) % entries.size());
    }

    public void previous() {
        if (entries.size() <= 1) return;
        switchTo((currentIndex - 1 + entries.size()) % entries.size());
    }

    public void switchTo(int targetIdx) {
        if (entries.isEmpty()) return;
        int next = ((targetIdx % entries.size()) + entries.size()) % entries.size();
        if (next == currentIndex) return;
        previousIndex = currentIndex;
        currentIndex = next;
        long now = System.currentTimeMillis();
        switchStartMs = now;
        lastSlideMs = now;
    }

    /** Discovers bundled Kitasan Black wallpapers + user drop-in files in MeowClient/wallpapers/. */
    public void refreshCatalog(File mcDataDir) {
        File wpDir = mcDataDir != null ? new File(mcDataDir, "MeowClient/wallpapers") : null;
        if (!entries.isEmpty() && ((scannedDir == null && wpDir == null)
                || (scannedDir != null && scannedDir.equals(wpDir)))) {
            return;
        }
        releaseAllTextures();
        entries.clear();
        scannedDir = wpDir;

        // 1. User custom drop-in wallpapers (.png / .jpg / .jpeg / .gif) first so user's custom picks shine immediately!
        if (wpDir != null && wpDir.isDirectory()) {
            File[] files = wpDir.listFiles();
            if (files != null) {
                Arrays.sort(files, Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT)));
                for (File f : files) {
                    if (!f.isFile()) continue;
                    String lower = f.getName().toLowerCase(Locale.ROOT);
                    if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".gif")) {
                        String cleanName = f.getName().replaceFirst("\\.[^.]+$", "");
                        entries.add(new Entry("local_" + entries.size(), cleanName, cleanName, null, f, lower.endsWith(".gif")));
                    }
                }
            }
        }

        // 2. Bundled curated Kitasan Black (北部玄驹) HD wallpapers
        for (String[] item : BUNDLED_KITASAN) {
            String res = "/assets/meowclient/wallpapers/" + item[0];
            if (MenuWallpaperManager.class.getResource(res) != null) {
                entries.add(new Entry("bundled_" + item[0], item[1], item[2], res, null, item[0].endsWith(".gif")));
            }
        }

        if (currentIndex >= entries.size()) currentIndex = 0;
        previousIndex = -1;
        lastSlideMs = System.currentTimeMillis();
    }

    /** Renders the live wallpaper carousel (with cover-fit, parallax, crossfade, GIF playback & ambient petals). */
    public void render(UiDrawList dl, Minecraft mc, float sw, float sh, int mouseX, int mouseY) {
        if (mc == null || mc.getTextureManager() == null) return;
        refreshCatalog(mc.mcDataDir);
        if (entries.isEmpty()) {
            DrawUtil.drawGradientVertical(0, 0, sw, sh, 0xFF141118, 0xFF0A090F);
            return;
        }

        long now = System.currentTimeMillis();
        if (autoSlide && entries.size() > 1 && lastSlideMs > 0L && now - lastSlideMs >= AUTO_SLIDE_MS) {
            next();
        }

        // Smooth mouse-tracked 2.5D parallax
        float targetMx = sw > 1f ? Math.max(0f, Math.min(1f, mouseX / sw)) : 0.5f;
        float targetMy = sh > 1f ? Math.max(0f, Math.min(1f, mouseY / sh)) : 0.5f;
        smoothMx += (targetMx - smoothMx) * 0.08f;
        smoothMy += (targetMy - smoothMy) * 0.08f;

        TextureManager tm = mc.getTextureManager();
        if (loadedManager != tm) {
            releaseAllTextures();
            loadedManager = tm;
        }

        float fade = 1f;
        if (previousIndex >= 0 && previousIndex < entries.size() && previousIndex != currentIndex) {
            long dt = now - switchStartMs;
            if (dt < CROSSFADE_MS) {
                float t = Math.max(0f, Math.min(1f, dt / (float) CROSSFADE_MS));
                fade = t * t * (3f - 2f * t);
                drawEntry(dl, tm, entries.get(previousIndex), sw, sh, now, 1f);
            } else {
                // Crossfade done -> release heavy GIF frames from old entry if any
                Entry old = entries.get(previousIndex);
                if (old.animated) old.release(tm);
                previousIndex = -1;
            }
        }

        drawEntry(dl, tm, entries.get(currentIndex), sw, sh, now, fade);

        // Subtle atmospheric gradient scrim on left side (for crisp frosted-glass launcher contrast while keeping right artwork bright!)
        DrawUtil.drawGradientHorizontal(0, 0, sw * 0.44f, sh, 0x8A0D0A12, 0x000D0A12);
        DrawUtil.drawGradientVertical(0, 0, sw, sh * 0.16f, 0x480A0810, 0x000A0810);
        DrawUtil.drawGradientVertical(0, sh * 0.80f, sw, sh * 0.20f, 0x000A0810, 0x6A0A0810);

        if (ambientFx) {
            drawAmbientPetals(dl, sw, sh, now);
        }
    }

    private void drawEntry(UiDrawList dl, TextureManager tm, Entry entry, float sw, float sh, long now, float alpha) {
        if (alpha <= 0.005f) return;
        entry.ensureLoaded(tm);
        ResourceLocation tex = entry.currentFrame(now);
        if (tex == null || entry.width <= 0 || entry.height <= 0) return;

        // CSS object-fit: cover + 4.5% overscan for smooth mouse parallax & gentle Ken Burns breathing
        float kenBurns = 1.045f + (float) Math.sin(now * 0.00035) * 0.015f;
        float imgAspect = entry.width / (float) entry.height;
        float viewAspect = sw / Math.max(1f, sh);
        float drawW, drawH;
        if (viewAspect > imgAspect) {
            drawW = sw * kenBurns;
            drawH = drawW / imgAspect;
        } else {
            drawH = sh * kenBurns;
            drawW = drawH * imgAspect;
        }
        float maxPanX = Math.max(0f, (drawW - sw) * 0.42f);
        float maxPanY = Math.max(0f, (drawH - sh) * 0.42f);
        float panX = (0.5f - smoothMx) * Math.min(18f, maxPanX);
        float panY = (0.5f - smoothMy) * Math.min(12f, maxPanY);

        float x = (sw - drawW) * 0.5f + panX;
        float y = (sh - drawH) * 0.5f + panY;

        dl.pushAlpha(alpha);
        dl.texturedQuad(tex, x, y, drawW, drawH, 0f, 0f, 1f, 1f, 0xFFFFFFFF, 0f);
        dl.popAlpha();
    }

    /** Ambient festival crimson-gold sparks & sakura light motes drifting gently across the main menu. */
    private void drawAmbientPetals(UiDrawList dl, float sw, float sh, long now) {
        double t = now * 0.001;
        for (int i = 0; i < petals.length; i++) {
            float baseX = petals[i][0];
            float baseY = petals[i][1];
            float size = petals[i][2];
            float speed = petals[i][3];
            float phase = petals[i][4];

            float fy = (float) ((baseY + t * speed) % 1.12) - 0.06f;
            float fx = (float) ((baseX + Math.sin(t * 0.55 + phase) * 0.035 + t * speed * 0.35) % 1.08) - 0.04f;
            float px = fx * sw;
            float py = fy * sh;
            float twinkle = 0.42f + 0.58f * (float) (0.5 + 0.5 * Math.sin(t * 2.4 + phase * 2.0));

            int col;
            if (i % 3 == 0) {
                col = TonalScheme.withAlpha(0xFFFFD878, Math.round(twinkle * 165)); // Kitasan festival gold spark
            } else if (i % 3 == 1) {
                col = TonalScheme.withAlpha(0xFFFF88B8, Math.round(twinkle * 145)); // Sakura pink petal
            } else {
                col = TonalScheme.withAlpha(0xFFFF4D6D, Math.round(twinkle * 135)); // Kitasan crimson accent
            }
            dl.circle(px, py, size * 1.9f, TonalScheme.withAlpha(col, Math.round(twinkle * 42)));
            dl.circle(px, py, size * 0.78f, col);
        }
    }

    private void releaseAllTextures() {
        if (loadedManager != null) {
            for (Entry e : entries) e.release(loadedManager);
        }
    }

    /** Headless helper for tests: verifies a GIF or static image decodes cleanly. */
    public static int countDecodedFrames(InputStream is, boolean isGif) {
        try {
            if (!isGif) {
                return ImageIO.read(is) != null ? 1 : 0;
            }
            List<DecodedFrame> frames = decodeGifFrames(is);
            return frames.size();
        } catch (Exception e) {
            return 0;
        }
    }

    private static List<DecodedFrame> decodeGifFrames(InputStream raw) throws Exception {
        List<DecodedFrame> out = new ArrayList<>();
        try (ImageInputStream iis = ImageIO.createImageInputStream(raw)) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) return out;
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, false);
                int num = Math.min(MAX_GIF_FRAMES, reader.getNumImages(true));
                if (num <= 0) return out;
                int canvasW = reader.getWidth(0);
                int canvasH = reader.getHeight(0);
                double scale = canvasW > MAX_GIF_WIDTH ? (MAX_GIF_WIDTH / (double) canvasW) : 1.0;
                int outW = Math.max(1, (int) Math.round(canvasW * scale));
                int outH = Math.max(1, (int) Math.round(canvasH * scale));

                BufferedImage canvas = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg = canvas.createGraphics();
                cg.setBackground(new Color(0, 0, 0, 0));

                for (int i = 0; i < num; i++) {
                    BufferedImage frame = reader.read(i);
                    int dx = 0, dy = 0, delayMs = 80;
                    String disposal = "none";
                    IIOMetadata meta = reader.getImageMetadata(i);
                    if (meta != null) {
                        Node root = meta.getAsTree("javax_imageio_gif_image_1.0");
                        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                            String name = n.getNodeName();
                            NamedNodeMap attrs = n.getAttributes();
                            if ("ImageDescriptor".equals(name) && attrs != null) {
                                dx = parseAttr(attrs, "imageLeftPosition", 0);
                                dy = parseAttr(attrs, "imageTopPosition", 0);
                            } else if ("GraphicControlExtension".equals(name) && attrs != null) {
                                delayMs = Math.max(20, parseAttr(attrs, "delayTime", 8) * 10);
                                Node disp = attrs.getNamedItem("disposalMethod");
                                if (disp != null) disposal = disp.getNodeValue();
                            }
                        }
                    }

                    cg.setComposite(AlphaComposite.SrcOver);
                    cg.drawImage(frame, dx, dy, null);

                    BufferedImage copy = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g2 = copy.createGraphics();
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g2.drawImage(canvas, 0, 0, outW, outH, null);
                    g2.dispose();
                    out.add(new DecodedFrame(copy, delayMs));

                    if ("restoreToBackgroundColor".equals(disposal)) {
                        cg.setComposite(AlphaComposite.Clear);
                        cg.fillRect(dx, dy, frame.getWidth(), frame.getHeight());
                    }
                }
                cg.dispose();
            } finally {
                reader.dispose();
            }
        }
        return out;
    }

    private static int parseAttr(NamedNodeMap attrs, String name, int fallback) {
        Node n = attrs.getNamedItem(name);
        if (n == null) return fallback;
        try { return Integer.parseInt(n.getNodeValue()); } catch (Exception ignored) { return fallback; }
    }

    private static final class DecodedFrame {
        final BufferedImage image;
        final int delayMs;

        DecodedFrame(BufferedImage image, int delayMs) {
            this.image = image;
            this.delayMs = delayMs;
        }
    }

    private static final class Entry {
        final String id;
        final String titleEn;
        final String titleZh;
        final String resourcePath;
        final File localFile;
        final boolean animated;

        ResourceLocation[] frameLocs;
        int[] frameDelaysMs;
        long totalDurationMs;
        int width, height;
        boolean loadAttempted;

        Entry(String id, String titleEn, String titleZh, String resourcePath, File localFile, boolean animated) {
            this.id = id;
            this.titleEn = titleEn;
            this.titleZh = titleZh;
            this.resourcePath = resourcePath;
            this.localFile = localFile;
            this.animated = animated;
        }

        void ensureLoaded(TextureManager tm) {
            if (frameLocs != null && frameLocs.length > 0 && tm.getTexture(frameLocs[0]) != null) return;
            if (loadAttempted) return;
            loadAttempted = true;
            try (InputStream is = openStream()) {
                if (is == null) return;
                if (animated) {
                    List<DecodedFrame> frames = decodeGifFrames(is);
                    if (frames.isEmpty()) return;
                    frameLocs = new ResourceLocation[frames.size()];
                    frameDelaysMs = new int[frames.size()];
                    totalDurationMs = 0L;
                    width = frames.get(0).image.getWidth();
                    height = frames.get(0).image.getHeight();
                    for (int i = 0; i < frames.size(); i++) {
                        ResourceLocation loc = new ResourceLocation("meowclient", "wallpapers/" + safeKey(id) + "_f" + i);
                        ITextureObject prev = tm.getTexture(loc);
                        if (prev instanceof AbstractTexture) ((AbstractTexture) prev).deleteGlTexture();
                        tm.loadTexture(loc, new DynamicTexture(frames.get(i).image));
                        frameLocs[i] = loc;
                        frameDelaysMs[i] = frames.get(i).delayMs;
                        totalDurationMs += frames.get(i).delayMs;
                    }
                } else {
                    BufferedImage img = ImageIO.read(is);
                    if (img == null) return;
                    width = img.getWidth();
                    height = img.getHeight();
                    ResourceLocation loc = new ResourceLocation("meowclient", "wallpapers/" + safeKey(id));
                    ITextureObject prev = tm.getTexture(loc);
                    if (prev instanceof AbstractTexture) ((AbstractTexture) prev).deleteGlTexture();
                    tm.loadTexture(loc, new DynamicTexture(img));
                    frameLocs = new ResourceLocation[]{loc};
                    frameDelaysMs = new int[]{1000};
                    totalDurationMs = 1000L;
                }
            } catch (Exception ignored) {
            }
        }

        ResourceLocation currentFrame(long nowMs) {
            if (frameLocs == null || frameLocs.length == 0) return null;
            if (frameLocs.length == 1 || totalDurationMs <= 0L) return frameLocs[0];
            long pos = Math.floorMod(nowMs, totalDurationMs);
            long acc = 0L;
            for (int i = 0; i < frameLocs.length; i++) {
                acc += frameDelaysMs[i];
                if (pos < acc) return frameLocs[i];
            }
            return frameLocs[frameLocs.length - 1];
        }

        void release(TextureManager tm) {
            if (frameLocs != null && tm != null) {
                for (ResourceLocation loc : frameLocs) {
                    if (loc == null) continue;
                    ITextureObject prev = tm.getTexture(loc);
                    if (prev instanceof AbstractTexture) ((AbstractTexture) prev).deleteGlTexture();
                }
            }
            frameLocs = null;
            frameDelaysMs = null;
            loadAttempted = false;
        }

        private InputStream openStream() throws Exception {
            if (localFile != null && localFile.isFile()) return new FileInputStream(localFile);
            if (resourcePath != null) return MenuWallpaperManager.class.getResourceAsStream(resourcePath);
            return null;
        }

        private static String safeKey(String raw) {
            return raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        }
    }
}
