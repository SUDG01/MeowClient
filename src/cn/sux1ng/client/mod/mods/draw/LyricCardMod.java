package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.gui.HudEditorScreen;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.music.NetEaseModels;
import cn.sux1ng.client.music.NetEasePlayerManager;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;

import java.util.Arrays;
import java.util.List;

/**
 * Standalone draggable frosted-glass NetEase Cloud Music Lyric Card HUD adapted from NeoRaven B2.6.
 * Synchronizes directly with {@link NetEasePlayerManager}'s timed LRC lyrics and playback progress,
 * rendering smooth scrolling multi-line lyrics with a glowing active accent bar in a single Vulkan pass.
 */
public final class LyricCardMod extends Mod {
    private static final List<NetEaseModels.LyricLine> PREVIEW_LYRICS = Arrays.asList(
            new NetEaseModels.LyricLine(0L, "风吹过云端的倒影"),
            new NetEaseModels.LyricLine(4000L, "Starlight drifts across the midnight sky"),
            new NetEaseModels.LyricLine(8000L, "这一刻旋律在耳边轻轻回响"),
            new NetEaseModels.LyricLine(12000L, "Every beat carries us further tonight")
    );

    public final NumberValue x = new NumberValue("X", 12.0, 0.0, 1200.0, 1.0);
    public final NumberValue y = new NumberValue("Y", 230.0, 0.0, 900.0, 1.0);
    public final NumberValue cardWidth = new NumberValue("Width", 216.0, 140.0, 340.0, 4.0);
    public final ModeValue lineCount = new ModeValue("Lines", "3", new String[]{"1", "3", "5"});
    public final BooleanValue showHeader = new BooleanValue("ShowHeader", true);
    public final NumberValue opacity = new NumberValue("Opacity", 0.86, 0.35, 1.0, 0.05);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final BooleanValue alwaysShow = new BooleanValue("AlwaysShow", false);

    private float smoothedIndex = -1.0F;
    private long lastFrameNs;

    public LyricCardMod() {
        super("LyricCard", Category.HUD);
        addValues(x, y, cardWidth, lineCount, showHeader, opacity, outlineGlow, alwaysShow);
    }

    public int visibleLineCount() {
        if (lineCount.is("1")) return 1;
        if (lineCount.is("5")) return 5;
        return 3;
    }

    public float contentWidth() {
        return cardWidth.getValue().floatValue();
    }

    public float contentHeight() {
        int lines = visibleLineCount();
        float headerH = showHeader.getValue() ? 22.0F : 6.0F;
        return headerH + lines * 15.0F + 10.0F;
    }

    @Override
    public void draw() {
        if (mc == null) return;
        NetEasePlayerManager player = NetEasePlayerManager.get();
        NetEaseModels.Track track = player.getCurrentTrack();
        boolean inEditor = mc.currentScreen instanceof HudEditorScreen;
        boolean playingOrPaused = track != null && (player.isPlaying() || player.isPaused());

        if (!playingOrPaused && !alwaysShow.getValue() && !inEditor) {
            smoothedIndex = -1.0F;
            return;
        }

        String title;
        String artist;
        List<NetEaseModels.LyricLine> lyrics;
        long posMs;
        long durMs;
        if (playingOrPaused) {
            title = track.name;
            artist = track.artists;
            lyrics = player.getCurrentLyrics();
            posMs = player.getPositionMs();
            durMs = Math.max(1L, player.getDurationMs());
        } else {
            title = ClientLanguage.isChinese() ? "网易云音乐 · 歌词卡片" : "NetEase Music · Lyric Card";
            artist = "MeowClient";
            lyrics = PREVIEW_LYRICS;
            posMs = 5600L;
            durMs = 16000L;
        }

        int activeIdx = findActiveIndex(lyrics, posMs);
        long now = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016F : Math.min(0.15F, (now - lastFrameNs) * 1e-9F);
        lastFrameNs = now;
        if (smoothedIndex < 0.0F || Math.abs(activeIdx - smoothedIndex) > 4.0F) {
            smoothedIndex = activeIdx;
        } else {
            smoothedIndex += (activeIdx - smoothedIndex) * (1.0F - (float) Math.exp(-dt * 12.0));
        }

        drawCard(x.getValue().floatValue(), y.getValue().floatValue(),
                contentWidth(), contentHeight(), visibleLineCount(),
                showHeader.getValue(), opacity.getValue().floatValue(), outlineGlow.getValue(),
                title, artist, lyrics, activeIdx, smoothedIndex,
                Math.max(0.0F, Math.min(1.0F, posMs / (float) durMs)));
    }

    /** Binary searches active lyric index at {@code positionMs} (exposed for unit tests). */
    public static int findActiveIndex(List<NetEaseModels.LyricLine> lines, long positionMs) {
        if (lines == null || lines.isEmpty()) return -1;
        int lo = 0, hi = lines.size() - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= positionMs) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    /** Standalone single-batch renderer used both in live HUD and GPU visual tests. */
    public static void drawCard(float bx, float by, float w, float h, int visibleLines,
                                boolean header, float alphaScale, boolean glow,
                                String title, String artist,
                                List<NetEaseModels.LyricLine> lyrics, int activeIdx,
                                float smoothIdx, float progressFrac) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        int surfAlpha = Math.round(208 * alphaScale);
        int borderAlpha = Math.round(155 * alphaScale);

        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            MeowTheme.glassPanel(bx, by, w, h, 10.0, glow, s.primary, s.secondary, alphaScale);

            // Subtle left accent bar
            DrawUtil.drawRoundedRect(bx + 4.5, by + 7.0, 2.2, h - 14.0, 1.1,
                    TonalScheme.withAlpha(s.primary, Math.round(220 * alphaScale)));

            float contentTop = by + 6.0F;
            if (header) {
                String hdr = artist != null && !artist.isEmpty() ? (title + " - " + artist) : title;
                String trimmed = font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, hdr, (int) (w - 28));
                DrawUtil.drawCircle(bx + 13.0, by + 11.5, 2.2,
                        TonalScheme.withAlpha(s.primary, Math.round(240 * alphaScale)));
                font.drawString(FontAtlas.TextStyle.CAPTION, trimmed, bx + 19.0F, by + 6.5F,
                        TonalScheme.withAlpha(s.onSurfaceVariant, Math.round(225 * alphaScale)));
                contentTop = by + 22.0F;
            }

            // Lyric rows centered around active index with smooth vertical glide
            int half = visibleLines / 2;
            float rowH = 15.0F;
            float centerY = contentTop + half * rowH;
            float fracOffset = (smoothIdx - activeIdx);

            if (lyrics == null || lyrics.isEmpty()) {
                String empty = ClientLanguage.isChinese() ? "暂无同步歌词" : "No timed lyrics";
                font.drawAligned(FontAtlas.TextStyle.CAPTION, empty, bx + w * 0.5F, centerY + 2.0F,
                        TonalScheme.withAlpha(s.onSurfaceVariant, Math.round(180 * alphaScale)),
                        false, FontAtlas.ALIGN_CENTER);
            } else {
                for (int offset = -half; offset <= half; offset++) {
                    int idx = activeIdx + offset;
                    if (idx < 0 || idx >= lyrics.size()) continue;
                    String text = lyrics.get(idx).text;
                    if (text == null || text.isEmpty()) continue;

                    float rowY = centerY + (offset - fracOffset) * rowH;
                    boolean isCurrent = (offset == 0);
                    float dist = Math.abs(offset - fracOffset);
                    float rowAlpha = Math.max(0.24F, 1.0F - dist * 0.42F) * alphaScale;

                    if (isCurrent) {
                        DrawUtil.drawRoundedRect(bx + 10.0, rowY - 1.5, w - 18.0, rowH - 1.0, 5.0,
                                TonalScheme.withAlpha(s.primary, Math.round(36 * alphaScale)));
                    }

                    FontAtlas.TextStyle style = isCurrent ? FontAtlas.TextStyle.BODY : FontAtlas.TextStyle.CAPTION;
                    String line = font.trimStringToWidth(style, text, (int) (w - 26));
                    int color = TonalScheme.withAlpha(isCurrent ? s.onSurface : s.onSurfaceVariant,
                            Math.round(255 * Math.min(1.0F, rowAlpha)));
                    font.drawAligned(style, line, bx + w * 0.5F, rowY + (isCurrent ? 0.5F : 1.5F),
                            color, false, FontAtlas.ALIGN_CENTER);
                }
            }

            // Thin playback progress track at bottom
            float barX = bx + 11.0F;
            float barY = by + h - 5.0F;
            float barW = w - 22.0F;
            DrawUtil.drawRoundedRect(barX, barY, barW, 2.0, 1.0,
                    TonalScheme.withAlpha(s.surfaceHighest, Math.round(200 * alphaScale)));
            if (progressFrac > 0.002F) {
                DrawUtil.roundedGradient(barX, barY, Math.max(3.0, barW * progressFrac), 2.0, 1.0,
                        TonalScheme.withAlpha(s.primary, Math.round(240 * alphaScale)),
                        TonalScheme.withAlpha(s.secondary, Math.round(240 * alphaScale)));
            }
        }
    }
}
