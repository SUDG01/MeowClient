package cn.sux1ng.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Resolves styles on the render thread; texture lookups share local and remote resources. */
public final class CapeManager {
    private static final Logger LOGGER = LogManager.getLogger();
    private static final ResourceLocation MEOW = new ResourceLocation("meowclient", "capes/meow");
    private static final ResourceLocation LOCAL = new ResourceLocation("meowclient", "capes/local");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final long RELOAD_CHECK_INTERVAL_NANOS = 1_000_000_000L;
    private static final String[] CAPE_SEARCH_DIRS = {
            "MeowClient/config",
            "MeowClient/config/capes",
            "MeowClient/capes",
            "MeowClient"
    };
    private static final String[] DEFAULT_CAPE_NAMES = {"cape.png", "cape.jpg", "cape.jpeg"};

    public static ResourceLocation localCape;
    public static boolean ENABLED;
    public static boolean OPTIFINE_MODE;
    private static String style = "Meow";
    private static String preferredFile = "";
    private static int color = 0xffff69b4, renderedColor;
    private static TextureManager meowTextures;
    private static String loadedPreferredFile = "";
    private static String loadedFilePath;
    private static long loadedFileModified = -1L;
    private static long loadedFileLength = -1L;
    private static long lastCheckNanos;

    private CapeManager() {}

    public static void configure(String selectedStyle, boolean showOthers, int argb) {
        configure(selectedStyle, showOthers, argb, preferredFile);
    }

    public static void configure(String selectedStyle, boolean showOthers, int argb, String selectedFile) {
        style = selectedStyle;
        OPTIFINE_MODE = showOthers;
        color = argb;
        preferredFile = selectedFile == null ? "" : selectedFile.trim();
    }

    public static String getLoadedLocalCapeName() {
        if (loadedFilePath == null) return "";
        return new File(loadedFilePath).getName();
    }

    public static ResourceLocation resolve(AbstractClientPlayer player, NetworkPlayerInfo info) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!ENABLED || mc == null || mc.thePlayer == null) return original(info);
        boolean self = player == mc.thePlayer || mc.thePlayer.getUniqueID().equals(player.getUniqueID());
        if (self && ("Meow".equals(style) || "Custom".equals(style))) {
            return localCape != null ? localCape : getMeowCape();
        }
        if (self && "Minecon".equals(style)) return original(info);
        if ((self && "OptiFine".equals(style)) || (!self && OPTIFINE_MODE)) {
            ResourceLocation optifine = info == null ? null : info.getLocationOptifineCape();
            if (optifine != null) return optifine;
        }
        return original(info);
    }

    private static ResourceLocation original(NetworkPlayerInfo info) {
        return info == null ? null : info.getLocationCape();
    }

    public static ResourceLocation getOptiFineCape(String username) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!ENABLED || mc == null || mc.getTextureManager() == null || username == null || !USERNAME.matcher(username).matches()) return null;
        String key = username.toLowerCase(Locale.ROOT);
        ResourceLocation location = new ResourceLocation("meowclient", "capes/optifine/" + key);
        TextureManager textures = mc.getTextureManager();
        ITextureObject existing = textures.getTexture(location);
        CapeTexture texture;
        if (existing instanceof CapeTexture) {
            texture = (CapeTexture) existing;
            if (texture.shouldRetry()) textures.loadTexture(location, texture);
        } else {
            File cache = mc.mcDataDir == null ? null : new File(mc.mcDataDir, "MeowClient/cache/capes/" + key + ".png");
            texture = new CapeTexture(username, cache);
            textures.loadTexture(location, texture);
        }
        return texture.isReady() ? location : null;
    }

    public static String getOptiFineCapeUrl(String username) {
        return "http://s.optifine.net/capes/" + username + ".png";
    }

    /**
     * Resolves a custom PNG/JPG cape from MeowClient/config (or MeowClient/capes / MeowClient).
     * When {@code preferredName} is blank, checks cape.png/cape.jpg first and otherwise picks
     * the first PNG/JPG image found in MeowClient/config (and cape folders).
     */
    public static File resolveLocalCapeFile(File mcDataDir, String preferredName) {
        if (mcDataDir == null) return null;
        String raw = preferredName == null ? "" : preferredName.trim();
        if (!raw.isEmpty()) {
            String cleaned = sanitizeFileName(raw);
            if (cleaned.isEmpty()) return null;
            boolean hasExt = isSupportedCapeImage(cleaned);
            for (String relDir : CAPE_SEARCH_DIRS) {
                File dir = new File(mcDataDir, relDir);
                if (!dir.isDirectory()) continue;
                File exact = new File(dir, cleaned);
                if (exact.isFile() && isSupportedCapeImage(exact.getName())) return exact;
                if (!hasExt) {
                    for (String ext : new String[]{".png", ".jpg", ".jpeg"}) {
                        File candidate = new File(dir, cleaned + ext);
                        if (candidate.isFile()) return candidate;
                    }
                }
            }
            return null;
        }
        for (String relDir : CAPE_SEARCH_DIRS) {
            File dir = new File(mcDataDir, relDir);
            if (!dir.isDirectory()) continue;
            for (String defName : DEFAULT_CAPE_NAMES) {
                File candidate = new File(dir, defName);
                if (candidate.isFile()) return candidate;
            }
        }
        for (String relDir : CAPE_SEARCH_DIRS) {
            File dir = new File(mcDataDir, relDir);
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) continue;
            Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : files) {
                if (f.isFile() && isSupportedCapeImage(f.getName())) {
                    return f;
                }
            }
        }
        return null;
    }

    public static List<String> listLocalCapeNames(File mcDataDir) {
        List<String> names = new ArrayList<>();
        if (mcDataDir == null) return names;
        for (String relDir : CAPE_SEARCH_DIRS) {
            File dir = new File(mcDataDir, relDir);
            File[] files = dir.listFiles();
            if (files == null) continue;
            Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : files) {
                if (f.isFile() && isSupportedCapeImage(f.getName()) && !names.contains(f.getName())) {
                    names.add(f.getName());
                }
            }
        }
        return names;
    }

    private static String sanitizeFileName(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
            return "";
        }
        return trimmed;
    }

    private static boolean isSupportedCapeImage(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    }

    /** Hot-reloads local cape if the configured filename or file on disk changed. */
    public static void refreshLocalCapeIfChanged() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.mcDataDir == null || mc.getTextureManager() == null) return;
        boolean prefChanged = !preferredFile.equals(loadedPreferredFile);
        long now = System.nanoTime();
        if (!prefChanged && now - lastCheckNanos < RELOAD_CHECK_INTERVAL_NANOS) return;
        lastCheckNanos = now;

        File file = resolveLocalCapeFile(mc.mcDataDir, preferredFile);
        if (file == null) {
            if (prefChanged || loadedFilePath != null) {
                loadLocalCape();
            }
            return;
        }
        String path = file.getAbsolutePath();
        long mtime = file.lastModified();
        long len = file.length();
        if (prefChanged || !path.equals(loadedFilePath) || mtime != loadedFileModified || len != loadedFileLength) {
            loadLocalCape();
        }
    }

    public static void loadLocalCape() {
        localCape = null;
        loadedPreferredFile = preferredFile;
        loadedFilePath = null;
        loadedFileModified = -1L;
        loadedFileLength = -1L;
        lastCheckNanos = System.nanoTime();

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.mcDataDir == null || mc.getTextureManager() == null) return;
        File file = resolveLocalCapeFile(mc.mcDataDir, preferredFile);
        if (file == null || !file.isFile()) return;
        try {
            BufferedImage raw = ImageIO.read(file);
            BufferedImage image = normalizeCape(raw);
            if (image == null) throw new IOException("unsupported cape image");
            if (replace(mc.getTextureManager(), LOCAL, image)) {
                localCape = LOCAL;
                loadedFilePath = file.getAbsolutePath();
                loadedFileModified = file.lastModified();
                loadedFileLength = file.length();
            }
        } catch (IOException | IllegalArgumentException failure) {
            LOGGER.warn("Local cape unavailable ({}): {}", file.getName(), failure.getMessage());
        }
    }

    private static ResourceLocation getMeowCape() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager textures = mc.getTextureManager();
        if (meowTextures != textures || renderedColor != color || textures.getTexture(MEOW) == null) {
            if (!replace(textures, MEOW, createMeowCape(color))) return null;
            meowTextures = textures;
            renderedColor = color;
        }
        return MEOW;
    }

    private static boolean replace(TextureManager textures, ResourceLocation location, BufferedImage image) {
        DynamicTexture replacement = new DynamicTexture(image);
        ITextureObject previous = textures.getTexture(location);
        if (previous instanceof AbstractTexture) ((AbstractTexture) previous).deleteGlTexture();
        return textures.loadTexture(location, replacement);
    }

    /**
     * Normalizes a loaded PNG/JPG cape into a vanilla 2:1 cape UV atlas:
     * - Preserves 64x32 / 2:1 atlases and 22x17 OptiFine capes pixel-for-pixel (padded to power-of-two).
     * - Automatically frames arbitrary custom PNG/JPG artwork into a crisp 512x256 cape atlas.
     */
    public static BufferedImage normalizeCape(BufferedImage image) {
        if (image == null || image.getWidth() < 1 || image.getHeight() < 1
                || image.getWidth() > 4096 || image.getHeight() > 4096) {
            return null;
        }
        int iw = image.getWidth();
        int ih = image.getHeight();
        double ratio = iw / (double) ih;
        boolean standardAtlas = (iw == ih * 2) || (iw <= 64 && ih <= 32);
        boolean optifineAtlas = Math.abs(ratio - (22.0 / 17.0)) < 0.08 && iw <= 1024 && ih <= 792;

        if (standardAtlas || optifineAtlas) {
            if (iw <= 1024 && ih <= 512) {
                int width = 64, height = 32;
                while (width < iw || height < ih) {
                    width *= 2;
                    height *= 2;
                }
                BufferedImage atlas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                Graphics2D graphics = atlas.createGraphics();
                try {
                    graphics.drawImage(image, 0, 0, null);
                } finally {
                    graphics.dispose();
                }
                return atlas;
            }
            BufferedImage atlas = new BufferedImage(1024, 512, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = atlas.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                if (iw == ih * 2) {
                    g.drawImage(image, 0, 0, 1024, 512, null);
                } else {
                    g.drawImage(image, 0, 0, 352, 272, null);
                }
            } finally {
                g.dispose();
            }
            return atlas;
        }

        // Arbitrary standalone PNG/JPG artwork: map cleanly onto front & inner cape faces of a 512x256 (8x) atlas.
        final int scale = 8;
        BufferedImage atlas = new BufferedImage(64 * scale, 32 * scale, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = atlas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Color edgeColor = sampleEdgeColor(image);
            g.setColor(edgeColor);
            g.fillRect(0, 0, 22 * scale, 17 * scale);

            double targetAspect = 10.0 / 16.0;
            int sx = 0, sy = 0, sw = iw, sh = ih;
            if (ratio > targetAspect) {
                sw = Math.max(1, (int) Math.round(ih * targetAspect));
                sx = (iw - sw) / 2;
            } else {
                sh = Math.max(1, (int) Math.round(iw / targetAspect));
                sy = (ih - sh) / 2;
            }

            // Outer visible cape face: vanilla (1..11, 1..17)
            g.drawImage(image, 1 * scale, 1 * scale, 11 * scale, 17 * scale, sx, sy, sx + sw, sy + sh, null);
            // Inner cape face (mirrored horizontally): vanilla (12..22, 1..17)
            g.drawImage(image, 22 * scale, 1 * scale, 12 * scale, 17 * scale, sx, sy, sx + sw, sy + sh, null);
        } finally {
            g.dispose();
        }
        return atlas;
    }

    private static Color sampleEdgeColor(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        long r = 0, g = 0, b = 0, count = 0;
        int stepX = Math.max(1, w / 16);
        int stepY = Math.max(1, h / 16);
        for (int x = 0; x < w; x += stepX) {
            int top = image.getRGB(x, 0);
            int bot = image.getRGB(x, h - 1);
            r += ((top >> 16) & 255) + ((bot >> 16) & 255);
            g += ((top >> 8) & 255) + ((bot >> 8) & 255);
            b += (top & 255) + (bot & 255);
            count += 2;
        }
        for (int y = 0; y < h; y += stepY) {
            int left = image.getRGB(0, y);
            int right = image.getRGB(w - 1, y);
            r += ((left >> 16) & 255) + ((right >> 16) & 255);
            g += ((left >> 8) & 255) + ((right >> 8) & 255);
            b += (left & 255) + (right & 255);
            count += 2;
        }
        if (count == 0) return new Color(24, 21, 32, 255);
        int rr = (int) Math.round((r / (double) count) * 0.72);
        int gg = (int) Math.round((g / (double) count) * 0.72);
        int bb = (int) Math.round((b / (double) count) * 0.72);
        return new Color(Math.max(0, Math.min(255, rr)), Math.max(0, Math.min(255, gg)), Math.max(0, Math.min(255, bb)), 255);
    }

    /** A refined NeoRaven-accented Meow cape laid out for the vanilla cape model. */
    public static BufferedImage createMeowCape(int argb) {
        BufferedImage image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        Color accent = new Color(argb, true);
        for (int y = 0; y <= 16; y++) {
            for (int x = 0; x <= 21; x++) {
                double blend = 0.14 + (y / 16.0) * 0.62;
                int r = (int) (accent.getRed() * (1 - blend) + 26 * blend);
                int g = (int) (accent.getGreen() * (1 - blend) + 21 * blend);
                int b = (int) (accent.getBlue() * (1 - blend) + 38 * blend);
                image.setRGB(x, y, new Color(r, g, b, accent.getAlpha()).getRGB());
            }
        }
        int cream = 0xfff8eef6, ink = 0xff2b2236;
        int trim = new Color(
                Math.min(255, (accent.getRed() + 255) / 2),
                Math.min(255, (accent.getGreen() + 245) / 2),
                Math.min(255, (accent.getBlue() + 255) / 2),
                accent.getAlpha()).getRGB();
        for (int face : new int[]{1, 12}) {
            for (int y = 5; y <= 9; y++) for (int x = 2; x <= 7; x++) image.setRGB(face + x, y, cream);
            image.setRGB(face + 2, 3, cream); image.setRGB(face + 2, 4, cream); image.setRGB(face + 3, 4, cream);
            image.setRGB(face + 7, 3, cream); image.setRGB(face + 6, 4, cream); image.setRGB(face + 7, 4, cream);
            image.setRGB(face + 3, 6, ink); image.setRGB(face + 6, 6, ink);
            image.setRGB(face + 2, 7, argb); image.setRGB(face + 7, 7, argb);
            image.setRGB(face + 1, 7, cream); image.setRGB(face + 8, 7, cream);
            image.setRGB(face + 4, 8, ink); image.setRGB(face + 5, 8, ink);
            for (int x = 1; x <= 8; x++) image.setRGB(face + x, 13, cream);
            for (int x = 0; x <= 9; x++) image.setRGB(face + x, 15, trim);
        }
        return image;
    }
}
