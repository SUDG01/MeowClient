package cn.sux1ng.client.music;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bounded asynchronous LRU image cache for NetEase album covers and user avatars.
 * Downloads pre-scaled {@code ?param=160y160} thumbnails off-thread, uploads on the render thread
 * via {@link DynamicTexture}, and evicts oldest textures past {@link #MAX_GPU_ENTRIES} to keep
 * Vulkan descriptor usage bounded.
 */
public final class NetEaseCoverCache {
    private static final int MAX_GPU_ENTRIES = 24;
    private static final int TARGET_SIZE = 128;

    private static final NetEaseCoverCache INSTANCE = new NetEaseCoverCache();

    public static NetEaseCoverCache get() {
        return INSTANCE;
    }

    private final ExecutorService loader = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "MeowMusic-Cover");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, BufferedImage> decodedQueue = new ConcurrentHashMap<>();
    private final Set<String> inflight = ConcurrentHashMap.newKeySet();
    private final Set<String> failed = ConcurrentHashMap.newKeySet();
    private final LinkedHashMap<String, ResourceLocation> uploaded = new LinkedHashMap<>(32, 0.75f, true);
    private TextureManager boundManager;
    private int seq;

    private NetEaseCoverCache() {
    }

    /**
     * Returns the ready GPU {@link ResourceLocation} for {@code rawUrl}, or {@code null} while loading.
     * Must be called from the render thread.
     */
    public ResourceLocation getOrRequest(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return null;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (tm != boundManager) {
            uploaded.clear();
            boundManager = tm;
        }

        String key = normalizeUrl(rawUrl);
        ResourceLocation ready = uploaded.get(key);
        if (ready != null) return ready;

        BufferedImage img = decodedQueue.remove(key);
        if (img != null) {
            try {
                evictIfNeeded(tm);
                DynamicTexture dyn = new DynamicTexture(img);
                ResourceLocation loc = tm.getDynamicTextureLocation("meow_ncm_art_" + (++seq), dyn);
                uploaded.put(key, loc);
                return loc;
            } catch (Throwable ignored) {
                failed.add(key);
                return null;
            }
        }

        if (!failed.contains(key) && inflight.add(key)) {
            loader.submit(() -> downloadAndScale(key));
        }
        return null;
    }

    private void evictIfNeeded(TextureManager tm) {
        while (uploaded.size() >= MAX_GPU_ENTRIES) {
            Iterator<Map.Entry<String, ResourceLocation>> it = uploaded.entrySet().iterator();
            if (!it.hasNext()) break;
            Map.Entry<String, ResourceLocation> oldest = it.next();
            it.remove();
            try {
                tm.deleteTexture(oldest.getValue());
            } catch (Throwable ignored) {
            }
        }
    }

    private void downloadAndScale(String urlStr) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setRequestProperty("Referer", "https://music.163.com/");
            try (InputStream is = conn.getInputStream()) {
                BufferedImage src = ImageIO.read(is);
                if (src == null) {
                    failed.add(urlStr);
                    return;
                }
                BufferedImage scaled = new BufferedImage(TARGET_SIZE, TARGET_SIZE, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = scaled.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(src, 0, 0, TARGET_SIZE, TARGET_SIZE, null);
                g.dispose();
                decodedQueue.put(urlStr, scaled);
            } finally {
                conn.disconnect();
            }
        } catch (Throwable ignored) {
            failed.add(urlStr);
        } finally {
            inflight.remove(urlStr);
        }
    }

    private static String normalizeUrl(String raw) {
        String u = raw.startsWith("http://") ? ("https://" + raw.substring(7)) : raw;
        if (u.contains("music.126.net") && !u.contains("param=")) {
            u += (u.contains("?") ? "&" : "?") + "param=160y160";
        }
        return u;
    }
}
