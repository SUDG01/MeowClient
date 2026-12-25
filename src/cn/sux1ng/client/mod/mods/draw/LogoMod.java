package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.music.NetEaseCoverCache;
import cn.sux1ng.client.music.NetEaseModels;
import cn.sux1ng.client.music.NetEasePlayerManager;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import cn.sux1ng.client.value.TextValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Watermark & reactive Dynamic Island pill HUD with live NetEase Cloud Music integration.
 * Smoothly morphs between idle watermark, compact live music activity (cover art, synced LRC lyrics,
 * dancing audio waveform, slim progress hairline), hover-expanded progress/lyric view, and brief
 * module-toggle announcements.
 */
public class LogoMod extends Mod {
    private static final String DYNAMIC_ISLAND = "DynamicIsland";
    private static final int CLOUD_RED = 0xFFEC4141;
    private static final int ISLAND_TOP = 6;
    private static final float ISLAND_BASE_HEIGHT = 24f;
    private static final float ISLAND_EXPANDED_EXTRA = 15f;
    private static final float ISLAND_MUSIC_COMPACT_H = 24f;

    public NumberValue x = new NumberValue("X", 6.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 6.0, 0.0, 1000.0, 1.0);
    public ModeValue mode = new ModeValue("Mode", "Normal",
            new String[]{"Normal", "Sense", "CSGO(Gamesense)", "Simple", DYNAMIC_ISLAND});
    public final TextValue title = new TextValue("Title", MeowClient.NAME);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final BooleanValue musicIsland = new BooleanValue("MusicIsland", true);
    public final BooleanValue islandLyrics = new BooleanValue("IslandLyrics", true);

    // Reactive island state shared with NotificationManager & NetEasePlayerManager
    private static volatile String eventTitle = "";
    private static volatile String eventBadge = "";
    private static volatile boolean eventPositive = true;
    private static volatile long eventUntilMs = 0L;
    private static volatile long musicSwitchUntilMs = 0L;

    private final UiAnim islandWidthAnim = new UiAnim(156f);
    private final UiAnim islandHeightAnim = new UiAnim(ISLAND_BASE_HEIGHT);
    private final UiAnim expandAnim = new UiAnim(0f);
    private final UiAnim pulseAnim = new UiAnim(0f);
    private long lastFrameNanos;
    private Boolean previewHoverOverride;

    public LogoMod() {
        super("Logo", Category.HUD);
        x.setVisibility(() -> !mode.is(DYNAMIC_ISLAND));
        y.setVisibility(() -> !mode.is(DYNAMIC_ISLAND));
        musicIsland.setVisibility(() -> mode.is(DYNAMIC_ISLAND));
        islandLyrics.setVisibility(() -> mode.is(DYNAMIC_ISLAND) && musicIsland.getValue());
        addValues(x, y, mode, title, outlineGlow, musicIsland, islandLyrics);
    }

    public boolean isDynamicIsland() {
        return mode.is(DYNAMIC_ISLAND);
    }

    /** Returns true when Dynamic Island is enabled and currently displaying music integration. */
    public static boolean isMusicIslandActive() {
        if (MeowClient.modManager == null) return false;
        LogoMod mod = MeowClient.modManager.getByClass(LogoMod.class);
        return mod != null && mod.isEnable() && mod.isDynamicIsland() && mod.musicIsland.getValue();
    }

    /** Pushes a brief module-toggle or client alert onto the Dynamic Island. */
    public static void notifyIsland(String title, String badge, boolean positive) {
        if (title == null || title.isEmpty()) return;
        eventTitle = title;
        eventBadge = badge == null ? "" : badge;
        eventPositive = positive;
        eventUntilMs = System.currentTimeMillis() + 1650L;
    }

    /** Triggers a subtle luminous halo pulse and brief song-title banner when a new song starts. */
    public static void pulseMusicSwitch() {
        musicSwitchUntilMs = System.currentTimeMillis() + 2400L;
    }

    /** Deterministic preview helper for GPU verification tests (null = live mouse hover). */
    public void setPreviewHoverForTest(Boolean forceHover) {
        this.previewHoverOverride = forceHover;
        if (forceHover != null) {
            this.expandAnim.set(forceHover ? 1f : 0f);
        }
    }

    /** Snaps island dimensions immediately to current target (for crisp single-frame GPU tests). */
    public void snapIslandAnimationsForTest() {
        this.lastFrameNanos = 0L;
    }

    public HudLayout.Bounds islandBounds(int screenWidth) {
        float w = Math.min(Math.max(120f, islandWidthAnim.value()), Math.max(80f, screenWidth - 12f));
        float h = Math.max(ISLAND_BASE_HEIGHT, islandHeightAnim.value());
        return new HudLayout.Bounds((screenWidth - w) * 0.5f, ISLAND_TOP, w, h);
    }

    @Override
    public void draw() {
        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            UiFont font = UiFont.get();
            TonalScheme s = MeowTheme.scheme();
            String logoTitle = title.getValue();
            logoTitle = logoTitle == null ? "" : logoTitle.replace('\r', ' ').replace('\n', ' ').trim();
            if (logoTitle.isEmpty()) logoTitle = MeowClient.NAME;

            if (mode.is(DYNAMIC_ISLAND)) {
                drawIsland(font, s, logoTitle);
                return;
            }
            lastFrameNanos = 0L;
            float left = x.getValue().floatValue();
            float top = y.getValue().floatValue();

            if (mode.is("Normal")) {
                int titleW = font.getStringWidth(FontAtlas.TextStyle.SUBTITLE, logoTitle);
                float width = titleW + 32f;
                MeowTheme.glassPanel(left, top, width, 26, 11, outlineGlow.getValue());
                DrawUtil.drawCircle(left + 12, top + 13, 3.0, s.primary);
                font.drawString(FontAtlas.TextStyle.SUBTITLE, logoTitle, left + 20,
                        font.centeredY(FontAtlas.TextStyle.SUBTITLE, top, 26), s.onSurface);
            } else if (mode.is("Sense")) {
                int firstEnd = logoTitle.offsetByCodePoints(0, 1);
                String first = logoTitle.substring(0, firstEnd);
                font.drawStringWithShadow(FontAtlas.TextStyle.SUBTITLE, first, left, top, s.primary);
                font.drawStringWithShadow(FontAtlas.TextStyle.SUBTITLE,
                        logoTitle.substring(firstEnd),
                        left + font.getStringWidth(FontAtlas.TextStyle.SUBTITLE, first), top, s.onSurface);
            } else if (mode.is("CSGO(Gamesense)")) {
                String time = new SimpleDateFormat("HH:mm:ss").format(new Date());
                String text = logoTitle + "  |  " + Minecraft.getDebugFPS() + " FPS  |  " + time;
                float width = font.getStringWidth(text) + 18f;
                MeowTheme.glassPanel(left, top, width, 22, 9, outlineGlow.getValue());
                DrawUtil.roundedGradient(left + 8, top + 2, width - 16, 2, 1, s.primary, s.secondary);
                font.drawString(text, left + 9, font.centeredY(top + 2, 20), s.onSurface);
            } else {
                font.drawStringWithShadow(FontAtlas.TextStyle.SUBTITLE,
                        logoTitle, left, top, s.onSurface);
            }
        }
    }

    private void drawIsland(UiFont font, TonalScheme s, String logoTitle) {
        int screenWidth;
        int screenHeight;
        if (mc != null && mc.gameSettings != null) {
            ScaledResolution resolution = new ScaledResolution(mc);
            screenWidth = resolution.getScaledWidth();
            screenHeight = resolution.getScaledHeight();
        } else {
            UiViewport vp = UiContext.activeViewport();
            screenWidth = Math.round(vp.logicalWidth);
            screenHeight = Math.round(vp.logicalHeight);
        }

        float maxIdleWidth = Math.min(236f, screenWidth - 12f);
        float maxMusicWidth = Math.min(208f, screenWidth - 12f);
        if (maxIdleWidth < 48f || screenHeight < ISLAND_TOP + ISLAND_BASE_HEIGHT) return;

        long nowNanos = System.nanoTime();
        boolean snapInstant = (lastFrameNanos == 0L && previewHoverOverride != null);
        float dt = UiAnim.deltaMs(lastFrameNanos, nowNanos);
        lastFrameNanos = nowNanos;

        long nowMs = System.currentTimeMillis();
        boolean hasEvent = nowMs < eventUntilMs && !eventTitle.isEmpty();

        NetEasePlayerManager musicMgr = NetEasePlayerManager.get();
        NetEaseModels.Track track = musicIsland.getValue() ? musicMgr.getCurrentTrack() : null;
        boolean musicLive = track != null && (musicMgr.isPlaying() || musicMgr.isPaused() || musicMgr.isTrackLoading());
        boolean musicMode = !hasEvent && musicLive;
        boolean musicSwitchPulse = musicMode && nowMs < musicSwitchUntilMs;

        String fps = Minecraft.getDebugFPS() + " FPS";
        int fpsW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, fps);

        float curW = islandWidthAnim.value();
        float curH = islandHeightAnim.value();
        float curLeft = (screenWidth - curW) * 0.5f;

        float[] mouseXY = queryMouseLogical(screenWidth, screenHeight);
        boolean hovered;
        if (previewHoverOverride != null) {
            hovered = !hasEvent && previewHoverOverride;
        } else {
            hovered = !hasEvent && mouseXY != null
                    && mouseXY[0] >= curLeft - 4f && mouseXY[0] < curLeft + curW + 4f
                    && mouseXY[1] >= ISLAND_TOP && mouseXY[1] < ISLAND_TOP + curH + 6f;
        }

        float targetW;
        float targetH;
        if (hasEvent) {
            int evTitleW = font.getStringWidth(eventTitle);
            int evBadgeW = eventBadge.isEmpty() ? 0 : font.getStringWidth(FontAtlas.TextStyle.CAPTION, eventBadge) + 16;
            targetW = Math.min(maxIdleWidth, Math.max(126f, 34f + evTitleW + evBadgeW));
            targetH = ISLAND_BASE_HEIGHT;
        } else if (musicMode) {
            String displayLine = resolveCompactMusicLine(musicMgr, track, musicSwitchPulse);
            int textW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, displayLine);
            targetW = Math.min(maxMusicWidth, Math.max(116f, 46f + textW));
            targetH = ISLAND_MUSIC_COMPACT_H;
        } else {
            boolean showFps = maxIdleWidth >= fpsW + 70f;
            int titleW = font.getStringWidth(logoTitle);
            targetW = Math.min(maxIdleWidth, Math.max(showFps ? 114f : 68f,
                    26f + titleW + (showFps ? fpsW + 18f : 12f)));
            float extraAvailable = Math.min(ISLAND_EXPANDED_EXTRA, screenHeight - ISLAND_TOP - ISLAND_BASE_HEIGHT);
            targetH = ISLAND_BASE_HEIGHT + (hovered && extraAvailable >= ISLAND_EXPANDED_EXTRA ? extraAvailable : 0f);
        }

        if (snapInstant) {
            expandAnim.set(hovered ? 1f : 0f);
            pulseAnim.set((hasEvent || musicSwitchPulse) ? 1f : 0f);
            islandWidthAnim.set(targetW);
            islandHeightAnim.set(targetH);
        } else {
            expandAnim.to(hovered ? 1f : 0f, 200f, UiEase.EMPHASIZED_DECELERATE);
            expandAnim.update(dt);
            pulseAnim.to((hasEvent || musicSwitchPulse) ? 1f : 0f, 180f, UiEase.EMPHASIZED_DECELERATE);
            pulseAnim.update(dt);
            islandWidthAnim.to(targetW, 220f, UiEase.EMPHASIZED_DECELERATE);
            islandHeightAnim.to(targetH, 210f, UiEase.EMPHASIZED_DECELERATE);
            islandWidthAnim.update(dt);
            islandHeightAnim.update(dt);
        }

        float width = islandWidthAnim.value();
        float height = islandHeightAnim.value();
        float left = (screenWidth - width) * 0.5f;
        float radius = Math.min(height * 0.5f, 16f);
        float pulse = pulseAnim.value();

        // Ambient glow behind pill (Cloud-Red/Sakura blend in live music mode)
        int glowCol = hasEvent ? (eventPositive ? s.success : s.error)
                : (musicMode ? (musicMgr.isPlaying() ? TonalScheme.mix(CLOUD_RED, s.primary, 0.35f) : s.primary) : s.primary);
        if (outlineGlow.getValue()) {
            MeowTheme.glassPanel(left, ISLAND_TOP, width, height, radius, true, glowCol, s.secondary, 1.0f + 0.35f * pulse);
        } else {
            float musicAmbient = musicMode && musicMgr.isPlaying() ? 0.45f : 0f;
            DrawUtil.drawBloom(left, ISLAND_TOP, width, height, radius, 9 + 4 * Math.max(pulse, musicAmbient),
                    TonalScheme.withAlpha(glowCol, Math.round((s.dark ? 42 : 28) + 34 * Math.max(pulse, musicAmbient))));
            MeowTheme.glassPanel(left, ISLAND_TOP, width, height, radius);
        }

        if (pulse > 0.05f || (musicMode && musicMgr.isPlaying())) {
            int rimAlpha = Math.round(Math.max(165 * pulse, (musicMode && musicMgr.isPlaying()) ? 78 : 0));
            DrawUtil.drawRoundedOutline(left, ISLAND_TOP, width, height, radius, 1.0,
                    TonalScheme.withAlpha(glowCol, rimAlpha));
        }

        try (UiClip clip = new UiClip(left + 2, ISLAND_TOP + 1, width - 4, height - 2)) {
            if (hasEvent) {
                drawEventContent(font, s, left, width);
            } else if (musicMode) {
                drawMusicIslandContent(font, s, musicMgr, track, left, width, height, musicSwitchPulse);
            } else {
                drawIdleContent(font, s, logoTitle, fps, fpsW, left, width);
            }
        }
    }

    private void drawEventContent(UiFont font, TonalScheme s, float left, float width) {
        int dotCol = eventPositive ? s.success : s.error;
        DrawUtil.drawCircle(left + 13, ISLAND_TOP + ISLAND_BASE_HEIGHT * 0.5f, 4.5, TonalScheme.withAlpha(dotCol, 55));
        DrawUtil.drawCircle(left + 13, ISLAND_TOP + ISLAND_BASE_HEIGHT * 0.5f, 2.6, dotCol);
        int badgeW = eventBadge.isEmpty() ? 0 : Math.min(64, font.getStringWidth(FontAtlas.TextStyle.CAPTION, eventBadge) + 12);
        String trimmed = font.trimStringToWidth(eventTitle, Math.max(16, (int) width - 34 - badgeW));
        font.drawString(trimmed, left + 23, font.centeredY(ISLAND_TOP, ISLAND_BASE_HEIGHT), s.onSurface);
        if (badgeW > 0) {
            UiControls.pill(left + width - badgeW - 7, ISLAND_TOP + (ISLAND_BASE_HEIGHT - 13) * 0.5f,
                    badgeW, 13, eventBadge,
                    TonalScheme.withAlpha(dotCol, 55), dotCol, 0);
        }
    }

    private void drawIdleContent(UiFont font, TonalScheme s, String logoTitle, String fps, int fpsW, float left, float width) {
        DrawUtil.drawCircle(left + 13, ISLAND_TOP + ISLAND_BASE_HEIGHT * 0.5f, 4.2, TonalScheme.withAlpha(s.primary, 48));
        DrawUtil.drawCircle(left + 13, ISLAND_TOP + ISLAND_BASE_HEIGHT * 0.5f, 2.5, s.primary);

        boolean showFps = width >= fpsW + 74f;
        int titleReserve = showFps ? fpsW + 40 : 30;
        String shownTitle = font.trimStringToWidth(logoTitle, Math.max(20, (int) width - titleReserve));
        font.drawString(shownTitle, left + 23, font.centeredY(ISLAND_TOP, ISLAND_BASE_HEIGHT), s.onSurface);

        if (showFps) {
            font.drawAligned(FontAtlas.TextStyle.CAPTION, fps, left + width - 10,
                    font.centeredY(FontAtlas.TextStyle.CAPTION, ISLAND_TOP, ISLAND_BASE_HEIGHT),
                    s.primary, false, FontAtlas.ALIGN_RIGHT);
        }

        // Hover-expanded second line: ping / mode status
        float exp = expandAnim.value();
        if (exp > 0.25f) {
            String status = font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, islandStatus(), (int) width - 24);
            int alpha = Math.round(255 * Math.min(1f, (exp - 0.25f) / 0.75f));
            if (alpha >= 16) {
                font.drawAligned(FontAtlas.TextStyle.CAPTION, status, left + width * 0.5f,
                        ISLAND_TOP + ISLAND_BASE_HEIGHT + 1,
                        TonalScheme.withAlpha(s.onSurfaceVariant, alpha), false, FontAtlas.ALIGN_CENTER);
            }
        }
    }

    private void drawMusicIslandContent(
            UiFont font, TonalScheme s, NetEasePlayerManager mgr, NetEaseModels.Track track,
            float left, float width, float height, boolean trackSwitchBanner) {
        boolean playing = mgr.isPlaying();
        long posMs = mgr.getPositionMs();
        long durMs = mgr.getDurationMs();
        float progress = durMs > 0L ? Math.max(0f, Math.min(1f, (float) posMs / (float) durMs)) : 0f;

        // Ultra-compact 24px live pill: mini cover + single-line lyric/title + 3-bar wave + slim progress hairline
        float artSize = 15f;
        float artX = left + 5.5f;
        float artY = ISLAND_TOP + (height - artSize) * 0.5f - 0.5f;
        drawIslandCoverArt(track.coverUrl, artX, artY, artSize, 5f, playing);

        drawWaveform(left + width - 17f, ISLAND_TOP + height * 0.5f - 0.5f, 3, playing, s);

        String line = resolveCompactMusicLine(mgr, track, trackSwitchBanner);
        boolean showingLyric = !trackSwitchBanner && islandLyrics.getValue() && !mgr.getCurrentLyricLine().isEmpty();
        float textX = artX + artSize + 5.5f;
        int textW = Math.max(20, (int) (width - (artSize + 32f)));
        font.drawString(FontAtlas.TextStyle.CAPTION,
                font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, line, textW),
                textX, font.centeredY(FontAtlas.TextStyle.CAPTION, ISLAND_TOP, height - 1.5f),
                showingLyric ? s.onSurface : TonalScheme.mix(s.onSurface, s.primary, 0.2f));

        // Ultra-slim bottom playback progress hairline (no numeric timestamps)
        float barX = left + 12f;
        float barW = Math.max(10f, width - 24f);
        float barY = ISLAND_TOP + height - 2.3f;
        DrawUtil.drawRoundedRect(barX, barY, barW, 1.3, 0.65, TonalScheme.withAlpha(s.onSurface, 26));
        if (progress > 0.004f) {
            DrawUtil.roundedGradient(barX, barY, Math.max(2.2f, barW * progress), 1.3, 0.65, CLOUD_RED, s.primary);
        }
    }

    private void drawIslandCoverArt(String url, float ax, float ay, float size, float radius, boolean playing) {
        if (playing) {
            DrawUtil.drawRoundedOutline(ax - 0.8f, ay - 0.8f, size + 1.6f, size + 1.6f, radius + 0.8f, 0.9f,
                    TonalScheme.withAlpha(CLOUD_RED, 165));
        }
        ResourceLocation tex = NetEaseCoverCache.get().getOrRequest(url);
        if (tex != null) {
            UiContext.emit(list -> list.texturedQuad(tex, ax, ay, size, size, 0f, 0f, 1f, 1f, 0xFFFFFFFF, radius));
            return;
        }
        DrawUtil.drawRoundedRect(ax, ay, size, size, radius, TonalScheme.withAlpha(CLOUD_RED, 58));
        ClientIcons.music(ax + size * 0.5, ay + size * 0.5, CLOUD_RED);
    }

    private void drawWaveform(float startX, float midY, int bars, boolean playing, TonalScheme s) {
        double t = System.currentTimeMillis() * 0.0075;
        for (int i = 0; i < bars; i++) {
            double h;
            if (playing) {
                double wave = 0.5 + 0.5 * Math.sin(t * (1.0 + i * 0.17) + i * 1.35);
                double wave2 = 0.5 + 0.5 * Math.cos(t * 0.65 - i * 0.9);
                h = 2.6 + 6.4 * (0.65 * wave + 0.35 * wave2);
            } else {
                h = 2.4;
            }
            float frac = bars <= 1 ? 0f : (float) i / (float) (bars - 1);
            int col = playing
                    ? TonalScheme.mix(CLOUD_RED, TonalScheme.mix(s.primary, s.secondary, frac), 0.35f + 0.55f * frac)
                    : TonalScheme.withAlpha(s.onSurfaceVariant, 130);
            DrawUtil.drawRoundedRect(startX + i * 3.1, midY - h * 0.5, 1.7, h, 0.85, col);
        }
    }

    private String resolveCompactMusicLine(NetEasePlayerManager mgr, NetEaseModels.Track track, boolean preferTitle) {
        if (mgr.isTrackLoading()) {
            return ClientLanguage.ui("Loading...");
        }
        if (!preferTitle && islandLyrics.getValue()) {
            String lrc = mgr.getCurrentLyricLine();
            if (lrc != null && !lrc.isEmpty()) return lrc;
        }
        return track.artists.isEmpty() ? track.name : (track.name + " · " + track.artists);
    }

    private float[] queryMouseLogical(int screenWidth, int screenHeight) {
        if (mc == null || mc.currentScreen == null || !Mouse.isCreated() || Mouse.isGrabbed()
                || mc.displayWidth <= 0 || mc.displayHeight <= 0) {
            return null;
        }
        float mouseX = Mouse.getX() * (float) screenWidth / mc.displayWidth;
        float mouseY = screenHeight - Mouse.getY() * (float) screenHeight / mc.displayHeight - 1;
        return new float[]{mouseX, mouseY};
    }

    private String islandStatus() {
        if (mc == null || mc.isSingleplayer()) return "Singleplayer · Local";
        NetHandlerPlayClient connection = mc.getNetHandler();
        NetworkPlayerInfo playerInfo = connection == null || mc.thePlayer == null
                ? null : connection.getPlayerInfo(mc.thePlayer.getUniqueID());
        return playerInfo == null ? "Ping unavailable" : playerInfo.getResponseTime() + " ms ping";
    }
}
