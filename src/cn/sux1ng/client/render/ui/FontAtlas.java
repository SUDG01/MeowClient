package cn.sux1ng.client.render.ui;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Backend-agnostic multi-size typography rasterizer & shelf-packed 512x512 glyph atlas.
 *
 * <p>Uses 2x oversampled AWT glyph rasterization with CJK fallback and emits pure
 * {@link UiDrawList#OP_TEXTURE_QUAD} commands referencing {@link Page} objects. OpenGL and Vulkan
 * backends each listen for eviction and lazily upload dirty pages to GPU textures.</p>
 */
public final class FontAtlas {
    public static final int ATLAS_SIZE = 2048;
    public static final int MAX_PAGES = 8;

    public static final int ALIGN_LEFT = 0;
    public static final int ALIGN_CENTER = 1;
    public static final int ALIGN_RIGHT = 2;

    /** Logical typographic scale (all rendered at 2x oversampling into the shared atlas). */
    public enum TextStyle {
        CAPTION(7.5f, 15, 6.4f),
        BODY(9.0f, 18, 7.6f),
        SUBTITLE(10.5f, 21, 8.8f),
        TITLE(13.0f, 26, 10.8f),
        DISPLAY(16.0f, 32, 13.4f);

        public final float lineHeight;
        public final int fontSizePx;
        public final float baselineOffset;

        TextStyle(float lineHeight, int fontSizePx, float baselineOffset) {
            this.lineHeight = lineHeight;
            this.fontSizePx = fontSizePx;
            this.baselineOffset = baselineOffset;
        }
    }

    public interface EvictionListener {
        void onPageEvicted(int pageId);
    }

    public static final class Page {
        public final int id;
        public final BufferedImage image = new BufferedImage(ATLAS_SIZE, ATLAS_SIZE, BufferedImage.TYPE_INT_ARGB);
        public final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        final Graphics2D g2d;
        public boolean dirty = true;
        public int revision = 1;
        public int dirtyMinY = 0;
        public int dirtyMaxY = 1;
        public int lastSyncY0 = 0;
        public int lastSyncY1 = 1;
        public int maxUsedY = 1;
        int cursorX = 1;
        int cursorY = 1;
        int shelfHeight = 0;

        Page(int id) {
            this.id = id;
            Arrays.fill(pixels, 0x00FFFFFF);
            // Reserve bottom-right texel as opaque white for underline/strikethrough solid quads.
            pixels[ATLAS_SIZE * ATLAS_SIZE - 1] = 0xFFFFFFFF;
            Graphics2D g = image.createGraphics();
            g.setComposite(AlphaComposite.SrcOver);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_NORMALIZE);
            g.setColor(Color.WHITE);
            this.g2d = g;
        }

        void markDirtyRows(int y0, int y1) {
            int cy0 = Math.max(0, Math.min(ATLAS_SIZE - 1, y0));
            int cy1 = Math.max(cy0 + 1, Math.min(ATLAS_SIZE, y1));
            if (!dirty) {
                dirtyMinY = cy0;
                dirtyMaxY = cy1;
                dirty = true;
            } else {
                if (cy0 < dirtyMinY) dirtyMinY = cy0;
                if (cy1 > dirtyMaxY) dirtyMaxY = cy1;
            }
            if (cy1 > maxUsedY) maxUsedY = cy1;
        }

        void dispose() {
            if (g2d != null) g2d.dispose();
        }

        /**
         * Publishes pending glyph raster updates in O(1) without scanning the full atlas.
         * Individual glyph cells are normalized to pure white RGB (0x00FFFFFF) at raster time.
         */
        public void syncPixels() {
            if (!dirty) return;
            pixels[ATLAS_SIZE * ATLAS_SIZE - 1] = 0xFFFFFFFF;
            lastSyncY0 = Math.max(0, Math.min(ATLAS_SIZE - 1, dirtyMinY));
            lastSyncY1 = Math.max(lastSyncY0 + 1, Math.min(ATLAS_SIZE, dirtyMaxY));
            revision++;
            dirty = false;
        }
    }

    private static final class Glyph {
        final int pageId;
        final float u0, v0, u1, v1;
        final float drawOffsetX, drawOffsetY;
        final float quadW, quadH;
        final float advance;

        Glyph(int pageId, float u0, float v0, float u1, float v1,
              float drawOffsetX, float drawOffsetY, float quadW, float quadH, float advance) {
            this.pageId = pageId;
            this.u0 = u0;
            this.v0 = v0;
            this.u1 = u1;
            this.v1 = v1;
            this.drawOffsetX = drawOffsetX;
            this.drawOffsetY = drawOffsetY;
            this.quadW = quadW;
            this.quadH = quadH;
            this.advance = advance;
        }
    }

    private static final FontAtlas SHARED = new FontAtlas();

    private final Font[][] fonts = new Font[TextStyle.values().length][4];
    private final FontMetrics[][] metrics = new FontMetrics[TextStyle.values().length][4];
    private final float[][][] asciiAdvance = new float[TextStyle.values().length][4][128];
    private final Map<Long, Float> extraAdvanceCache = new HashMap<>(1024);
    private final LinkedHashMap<Integer, Page> pages = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<Long, Glyph> glyphs = new HashMap<>();
    private final CopyOnWriteArrayList<EvictionListener> listeners = new CopyOnWriteArrayList<>();
    private final String fontFamily;
    private float rasterScale = 2.0f;
    private int nextPageId = 1;

    private FontAtlas() {
        Set<String> available = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        String family = "Dialog";
        for (String candidate : new String[]{
                "Microsoft YaHei UI", "Segoe UI", "Microsoft YaHei",
                "Noto Sans CJK SC", "Noto Sans SC", "PingFang SC", "WenQuanYi Zen Hei"}) {
            if (available.contains(candidate)) {
                family = candidate;
                break;
            }
        }
        this.fontFamily = family;
        rebuildFonts(2.0f);
    }

    private void rebuildFonts(float scale) {
        this.rasterScale = scale;
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = probe.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_NORMALIZE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        extraAdvanceCache.clear();
        TextStyle[] styles = TextStyle.values();
        for (int s = 0; s < styles.length; s++) {
            int px = Math.max(8, Math.round(styles[s].lineHeight * scale));
            for (int f = 0; f < 4; f++) {
                fonts[s][f] = new Font(fontFamily, f, px);
                metrics[s][f] = g.getFontMetrics(fonts[s][f]);
                for (int ch = 0; ch < 128; ch++) {
                    asciiAdvance[s][f][ch] = metrics[s][f].charWidth((char) ch) / scale;
                }
            }
        }
        g.dispose();
    }

    /**
     * Matches glyph rasterization 1:1 to exact integer physical scale (1x, 2x, 3x, or 4x)
     * so glyphs map directly onto native physical screen pixels without bilinear upscale/downscale blur.
     */
    public synchronized void setRasterScale(float desiredScale) {
        if (!Float.isFinite(desiredScale) || desiredScale <= 0f) return;
        float target = Math.max(1, Math.min(4, Math.round(desiredScale)));
        if (Math.abs(target - rasterScale) < 0.01f) return;
        for (Page p : pages.values()) {
            p.dispose();
        }
        for (Integer pageId : new java.util.ArrayList<>(pages.keySet())) {
            for (EvictionListener listener : listeners) {
                listener.onPageEvicted(pageId);
            }
        }
        pages.clear();
        glyphs.clear();
        rebuildFonts(target);
    }

    public synchronized float rasterScale() {
        return rasterScale;
    }

    public static FontAtlas shared() {
        return SHARED;
    }

    public void addEvictionListener(EvictionListener listener) {
        if (listener != null) listeners.addIfAbsent(listener);
    }

    public void removeEvictionListener(EvictionListener listener) {
        listeners.remove(listener);
    }

    /** Exposed for regression tests verifying bounded atlas page count. */
    public Map<Integer, Page> pages() {
        return pages;
    }

    public synchronized float measureWidth(TextStyle textStyle, String text) {
        if (text == null || text.isEmpty()) return 0f;
        int sizeIdx = textStyle.ordinal();
        float width = 0f;
        int fontStyle = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length()) {
                fontStyle = nextStyle(fontStyle, text.charAt(++i));
                continue;
            }
            width += advance(sizeIdx, fontStyle, c);
        }
        return width;
    }

    public synchronized String trimToWidth(TextStyle textStyle, String text, float maxWidth) {
        if (text == null || maxWidth <= 0f) return "";
        int sizeIdx = textStyle.ordinal();
        float used = 0f;
        int fontStyle = 0;
        int i = 0;
        for (; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length()) {
                fontStyle = nextStyle(fontStyle, text.charAt(++i));
                continue;
            }
            used += advance(sizeIdx, fontStyle, c);
            if (used > maxWidth) break;
        }
        return text.substring(0, i);
    }

    public static float centeredY(TextStyle style, float top, float height) {
        return top + (height - style.lineHeight) * 0.5f;
    }

    /**
     * Ensures all glyphs are packed into pages, syncs dirty pixel arrays, and emits
     * {@link UiDrawList#OP_TEXTURE_QUAD} commands into {@code list}.
     */
    public synchronized float emitText(UiDrawList list, TextStyle textStyle, String text,
                                       float x, float y, int color, boolean shadow, int align) {
        if (list == null || text == null || text.isEmpty()) return x;
        if ((color & 0xFF000000) == 0) color |= 0xFF000000;
        float startX = x;
        float totalWidth = -1f;
        if (align == ALIGN_CENTER) {
            totalWidth = measureWidth(textStyle, text);
            startX = x - totalWidth * 0.5f;
        } else if (align == ALIGN_RIGHT) {
            totalWidth = measureWidth(textStyle, text);
            startX = x - totalWidth;
        }
        startX = snapPixel(startX);
        float snappedY = snapPixel(y);

        int sizeIdx = textStyle.ordinal();
        int fontStyle = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length()) {
                fontStyle = nextStyle(fontStyle, text.charAt(++i));
                continue;
            }
            ensureGlyph(sizeIdx, fontStyle, c);
        }
        if (shadow) {
            int shadowAlpha = Math.round(((color >>> 24) & 0xFF) * 0.55f);
            int shadowColor = (shadowAlpha << 24) | 0x0B0812;
            float shadowStep = Math.max(1f / rasterScale, snapPixel(0.6f));
            emitRun(list, textStyle, text, startX + shadowStep, snappedY + shadowStep, shadowColor, true);
        }
        float endX = emitRun(list, textStyle, text, startX, snappedY, color, false);
        return totalWidth >= 0f ? (startX + totalWidth) : endX;
    }

    private float snapPixel(float logicalCoord) {
        return Math.round(logicalCoord * rasterScale) / rasterScale;
    }

    private float emitRun(UiDrawList list, TextStyle textStyle, String text,
                          float x, float y, int initialColor, boolean isShadow) {
        int sizeIdx = textStyle.ordinal();
        int fontStyle = 0;
        int color = initialColor;
        boolean underline = false, strike = false;
        float penX = snapPixel(x);
        float baselineY = snapPixel(y + textStyle.baselineOffset);
        float solid = (ATLAS_SIZE - 0.5f) / (float) ATLAS_SIZE;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(++i));
                fontStyle = nextStyle(fontStyle, code);
                int idx = "0123456789abcdef".indexOf(code);
                if (idx >= 0 || code == 'r') {
                    underline = false;
                    strike = false;
                    color = (idx >= 0 && !isShadow)
                            ? (initialColor & 0xFF000000) | formatColor(idx)
                            : initialColor;
                } else if (code == 'n') {
                    underline = true;
                } else if (code == 'm') {
                    strike = true;
                }
                continue;
            }
            Glyph glyph = glyphs.get(glyphKey(sizeIdx, fontStyle, c));
            if (glyph == null) {
                penX += advance(sizeIdx, fontStyle, c);
                continue;
            }
            Page page = pages.get(glyph.pageId);
            if (page == null) {
                penX += glyph.advance;
                continue;
            }
            float gx = snapPixel(penX + glyph.drawOffsetX);
            float gy = snapPixel(baselineY + glyph.drawOffsetY);
            list.texturedQuad(page,
                    gx, gy,
                    glyph.quadW, glyph.quadH,
                    glyph.u0, glyph.v0, glyph.u1, glyph.v1,
                    color, 0f);
            if (underline) {
                list.texturedQuad(page, penX, snapPixel(y + textStyle.lineHeight), glyph.advance, Math.max(1f / rasterScale, 0.7f),
                        solid, solid, solid, solid, color, 0f);
            }
            if (strike) {
                list.texturedQuad(page, penX, snapPixel(y + textStyle.lineHeight * 0.52f), glyph.advance, Math.max(1f / rasterScale, 0.7f),
                        solid, solid, solid, solid, color, 0f);
            }
            penX = snapPixel(penX + glyph.advance);
        }
        return penX;
    }

    private Glyph ensureGlyph(int sizeIdx, int fontStyle, char c) {
        long key = glyphKey(sizeIdx, fontStyle, c);
        Glyph existing = glyphs.get(key);
        if (existing != null && pages.containsKey(existing.pageId)) {
            pages.get(existing.pageId); // Refresh LRU access order
            return existing;
        }
        FontMetrics fm = metrics[sizeIdx][fontStyle];
        int charAdvPx = Math.max(1, fm.charWidth(c));
        int ascent = Math.max(1, fm.getAscent());
        int descent = Math.max(1, fm.getDescent());
        int padLeft = 2;
        int padRight = (fontStyle & Font.ITALIC) != 0 ? 5 : 3;
        int padTop = 2;
        int padBottom = 2;
        int cellW = Math.min(ATLAS_SIZE - 4, charAdvPx + padLeft + padRight);
        int cellH = Math.min(ATLAS_SIZE - 4, ascent + descent + padTop + padBottom);

        Page page = findPageWithSpace(cellW, cellH);
        if (page == null) {
            if (pages.size() >= MAX_PAGES) {
                int evictId = pages.keySet().iterator().next();
                Page evicted = pages.remove(evictId);
                if (evicted != null) evicted.dispose();
                glyphs.values().removeIf(g -> g.pageId == evictId);
                for (EvictionListener listener : listeners) {
                    listener.onPageEvicted(evictId);
                }
            }
            page = new Page(nextPageId++);
            pages.put(page.id, page);
        }

        if (page.cursorX + cellW + 1 >= ATLAS_SIZE) {
            page.cursorX = 1;
            page.cursorY += page.shelfHeight + 1;
            page.shelfHeight = 0;
        }
        int px = page.cursorX;
        int py = page.cursorY;
        page.cursorX += cellW + 1;
        if (cellH > page.shelfHeight) page.shelfHeight = cellH;

        Graphics2D g = page.g2d;
        g.setFont(fonts[sizeIdx][fontStyle]);
        g.drawString(String.valueOf(c), px + padLeft, py + padTop + ascent);
        // Normalize RGB to pure white (0x00FFFFFF) ONLY inside this newly rasterized glyph cell (O(cellW*cellH))
        int xEnd = Math.min(ATLAS_SIZE, px + cellW);
        int yEnd = Math.min(ATLAS_SIZE, py + cellH);
        int[] pix = page.pixels;
        for (int row = py; row < yEnd; row++) {
            int rowOff = row * ATLAS_SIZE;
            for (int col = px; col < xEnd; col++) {
                pix[rowOff + col] = (pix[rowOff + col] & 0xFF000000) | 0x00FFFFFF;
            }
        }
        page.markDirtyRows(py, yEnd);

        float inv = 1f / ATLAS_SIZE;
        float invScale = 1f / rasterScale;
        Glyph created = new Glyph(
                page.id,
                px * inv, py * inv,
                (px + cellW) * inv, (py + cellH) * inv,
                -padLeft * invScale,
                -(padTop + ascent) * invScale,
                cellW * invScale,
                cellH * invScale,
                charAdvPx * invScale);
        glyphs.put(key, created);
        return created;
    }

    private Page findPageWithSpace(int cellW, int cellH) {
        // Reserve bottom-most 2px for the solid white texel at (511, 511).
        int usableHeight = ATLAS_SIZE - 2;
        for (Page candidate : pages.values()) {
            if (candidate.cursorX + cellW + 1 < ATLAS_SIZE
                    && candidate.cursorY + Math.max(candidate.shelfHeight, cellH) <= usableHeight) {
                return candidate;
            }
            if (candidate.cursorY + candidate.shelfHeight + 1 + cellH <= usableHeight) {
                return candidate;
            }
        }
        return null;
    }

    private float advance(int sizeIdx, int fontStyle, char c) {
        if (c < 128) {
            return asciiAdvance[sizeIdx][fontStyle][c];
        }
        long key = glyphKey(sizeIdx, fontStyle, c);
        Glyph existing = glyphs.get(key);
        if (existing != null) {
            return existing.advance;
        }
        Float cached = extraAdvanceCache.get(key);
        if (cached != null) {
            return cached;
        }
        float adv = metrics[sizeIdx][fontStyle].charWidth(c) / rasterScale;
        if (extraAdvanceCache.size() < 8192) {
            extraAdvanceCache.put(key, adv);
        }
        return adv;
    }

    private static long glyphKey(int sizeIdx, int fontStyle, char c) {
        return (((long) sizeIdx) << 20) | (((long) fontStyle) << 16) | (c & 0xFFFFL);
    }

    private static int nextStyle(int previous, char code) {
        code = Character.toLowerCase(code);
        if (code == 'l') return previous | Font.BOLD;
        if (code == 'o') return previous | Font.ITALIC;
        if (code == 'r' || "0123456789abcdef".indexOf(code) >= 0) return 0;
        return previous;
    }

    private static int formatColor(int n) {
        int j = ((n >> 3) & 1) * 85;
        int r = ((n >> 2) & 1) * 170 + j;
        int g = ((n >> 1) & 1) * 170 + j;
        int b = (n & 1) * 170 + j;
        if (n == 6) r += 85;
        return (r << 16) | (g << 8) | b;
    }
}
