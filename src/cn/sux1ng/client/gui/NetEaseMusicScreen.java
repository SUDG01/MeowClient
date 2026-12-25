package cn.sux1ng.client.gui;

import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiScrollController;
import cn.sux1ng.client.gui.component.UiTextField;
import cn.sux1ng.client.music.NetEaseCoverCache;
import cn.sux1ng.client.music.NetEaseModels;
import cn.sux1ng.client.music.NetEasePlayerManager;
import cn.sux1ng.client.music.QrMatrix;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Built-in NetEase Cloud Music player modal launched from {@link ClientSettingsScreen}.
 * Features QR code & Cookie account login, user playlists, daily recommendations, catalog search,
 * live LRC lyrics, album art thumbnails, draggable seek/volume bars, and Order / Shuffle / Repeat-One modes.
 */
public class NetEaseMusicScreen extends GuiScreen {
    private static final int CLOUD_RED = 0xFFEC4141;
    private static final int HEADER_H = 38;
    private static final int DOCK_H = 58;
    private static final int ROW_H = 34;

    private enum ViewTab { SEARCH, DAILY, PLAYLIST }

    private final GuiScreen parent;
    private final NetEasePlayerManager mgr = NetEasePlayerManager.get();

    private int x, y, w, h, sideW;
    private boolean hasCustomPos;
    private boolean draggingWindow;
    private int dragOffX, dragOffY;

    private ViewTab activeTab = ViewTab.SEARCH;
    private boolean showLoginModal;
    private boolean cookieLoginTab;
    private QrMatrix previewQrOverride;

    private final UiTextField searchField = new UiTextField("", true);
    private final UiTextField cookieField = new UiTextField("", false);
    private final UiScrollController playlistScroll = new UiScrollController();
    private final UiScrollController trackScroll = new UiScrollController();
    private final UiAnim openAnim = new UiAnim(0f);

    private boolean draggingSeek;
    private float dragSeekFraction;
    private boolean draggingVolume;
    private float savedVolumeBeforeMute = 0.65f;
    private long lastFrameNanos;
    private boolean initialized;

    public NetEaseMusicScreen(GuiScreen parent) {
        this.parent = parent;
        this.searchField.setMaxLength(80);
        this.cookieField.setMaxLength(4096);
    }

    /** Test/preview helper to render the QR login modal deterministically in GPU visual checks. */
    public void openLoginModalForPreview(QrMatrix overrideQr) {
        this.showLoginModal = true;
        this.cookieLoginTab = false;
        this.previewQrOverride = overrideQr;
    }

    @Override
    public void initGui() {
        mgr.ensureInitialized();
        if (mgr.isLoggedIn() && activeTab == ViewTab.SEARCH && mgr.getLastSearchQuery().isEmpty()) {
            if (!mgr.getUserPlaylists().isEmpty()) {
                activeTab = ViewTab.PLAYLIST;
                if (mgr.getActivePlaylistId() < 0L) {
                    mgr.openPlaylist(mgr.getUserPlaylists().get(0));
                }
            }
        }
        w = Math.min(616, width - 16);
        h = Math.min(372, height - 16);
        sideW = w < 460 ? 124 : 150;
        if (hasCustomPos) {
            x = Math.max(6, Math.min(Math.max(6, width - w - 6), x));
            y = Math.max(6, Math.min(Math.max(6, height - h - 6), y));
        } else {
            x = (width - w) / 2;
            y = (height - h) / 2;
        }
        if (searchField.getText().isEmpty() && !mgr.getLastSearchQuery().isEmpty()) {
            searchField.setText(mgr.getLastSearchQuery());
        }
        if (!initialized) {
            initialized = true;
            if (Mouse.isCreated()) {
                openAnim.set(0.12f);
                openAnim.to(1f, 180f, UiEase.EMPHASIZED_DECELERATE);
            } else {
                openAnim.set(1f);
            }
        }
        lastFrameNanos = System.nanoTime();
    }

    @Override
    public void onGuiClosed() {
        mgr.stopQrPolling();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || showLoginModal) return;
        int mx = Mouse.getEventX() * this.width / Math.max(1, this.mc.displayWidth);
        int my = this.height - Mouse.getEventY() * this.height / Math.max(1, this.mc.displayHeight) - 1;
        if (mx >= x && mx < x + sideW && my >= y + HEADER_H && my < y + h - DOCK_H) {
            playlistScroll.wheel(wheel, 30f);
        } else if (mx >= x + sideW && mx < x + w && my >= y + HEADER_H && my < y + h - DOCK_H) {
            trackScroll.wheel(wheel, 34f);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;
        openAnim.update(dt);
        playlistScroll.update(dt);
        trackScroll.update(dt);

        if (draggingWindow) {
            x = Math.max(6, Math.min(Math.max(6, width - w - 6), mouseX - dragOffX));
            y = Math.max(6, Math.min(Math.max(6, height - h - 6), mouseY - dragOffY));
            hasCustomPos = true;
        }
        if (draggingSeek) {
            dragSeekFraction = seekFractionFromMouse(mouseX);
        }
        if (draggingVolume) {
            mgr.setVolume(volumeFractionFromMouse(mouseX));
        }

        // Auto-close QR login modal when authentication succeeds
        if (showLoginModal && previewQrOverride == null && mgr.isLoggedIn() && mgr.getQrStatusCode() == 803) {
            showLoginModal = false;
            activeTab = ViewTab.PLAYLIST;
        }

        searchField.setPlaceholder(ClientLanguage.ui("Search song, artist or album..."));
        cookieField.setPlaceholder(ClientLanguage.ui("Paste MUSIC_U or browser Cookie (Ctrl+V)"));

        int effMx = showLoginModal ? -9999 : mouseX;
        int effMy = showLoginModal ? -9999 : mouseY;

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            MeowTheme.backdrop(width, height);

            float open = Math.max(0.01f, openAnim.value());
            float scale = 0.96f + 0.04f * open;
            float cx = x + w * 0.5f;
            float cy = y + h * 0.5f;

            UiContext.emit(list -> {
                list.pushAlpha(open);
                list.pushTransform(cx - cx * scale, cy - cy * scale, scale, scale);
            });

            MeowTheme.glassPanel(x, y, w, h, 16);

            // Subtle cloud-red top accent highlight
            DrawUtil.roundedGradient(x + 24, y + 0.6, w - 48, 1.4, 0.7,
                    TonalScheme.withAlpha(CLOUD_RED, 160), TonalScheme.withAlpha(s.primary, 130));

            drawHeader(font, s, effMx, effMy);
            drawSidebar(font, s, effMx, effMy);
            drawMainPane(font, s, dt, effMx, effMy);
            drawBottomDock(font, s, effMx, effMy);

            if (showLoginModal) {
                drawLoginModal(font, s, dt, mouseX, mouseY);
            }

            UiContext.emit(list -> {
                list.popTransform();
                list.popAlpha();
            });
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawHeader(UiFont font, TonalScheme s, int mx, int my) {
        // Brand badge
        DrawUtil.drawCircle(x + 20, y + 19, 8.5, TonalScheme.withAlpha(CLOUD_RED, 42));
        DrawUtil.drawCircle(x + 20, y + 19, 6.2, CLOUD_RED);
        ClientIcons.music(x + 19.8, y + 19.3, 0xFFFFFFFF);

        font.drawString(FontAtlas.TextStyle.TITLE, ClientLanguage.ui("NetEase Music"),
                x + 34, font.centeredY(FontAtlas.TextStyle.TITLE, y, HEADER_H), s.onSurface);

        // Status pill in header center-right (loading / error / preview info)
        String status = mgr.isTrackLoading()
                ? ClientLanguage.ui("Loading...")
                : mgr.getStatusBanner();
        if (status != null && !status.isEmpty()) {
            int maxSw = Math.max(60, w - 220);
            String trimmed = font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, status, maxSw);
            int pillW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, trimmed) + 16;
            UiControls.pill(x + w - 66 - pillW, y + 11, pillW, 16, trimmed,
                    TonalScheme.withAlpha(s.surfaceHigh, 230), s.onSurfaceVariant, s.outlineVariant);
        }

        // Refresh library button
        int refX = x + w - 48, btnY = y + 19;
        boolean refHover = ClientIcons.hit(mx, my, refX, btnY, 11);
        DrawUtil.drawCircle(refX, btnY, 11, refHover ? s.surfaceHigh : s.surface);
        ClientIcons.refresh(refX, btnY, refHover ? s.primary : s.onSurfaceVariant);

        // Close button
        int closeX = x + w - 22;
        boolean closeHover = ClientIcons.hit(mx, my, closeX, btnY, 11);
        DrawUtil.drawCircle(closeX, btnY, 11, closeHover ? TonalScheme.withAlpha(CLOUD_RED, 190) : s.surface);
        int xc = closeHover ? 0xFFFFFFFF : s.onSurfaceVariant;
        DrawUtil.line(closeX - 3.2, btnY - 3.2, closeX + 3.2, btnY + 3.2, 1.25, xc);
        DrawUtil.line(closeX + 3.2, btnY - 3.2, closeX - 3.2, btnY + 3.2, 1.25, xc);

        MeowTheme.divider(x + 12, y + HEADER_H, w - 24);
    }

    private void drawSidebar(UiFont font, TonalScheme s, int mx, int my) {
        int top = y + HEADER_H + 8;
        int bottom = y + h - DOCK_H - 6;
        int sx = x + 10;
        int sw = sideW - 18;

        // Vertical divider between sidebar and main area
        DrawUtil.drawRect(x + sideW - 1, y + HEADER_H + 6, 1, h - HEADER_H - DOCK_H - 12, s.outlineVariant);

        // 1. Account Card
        int cardH = 44;
        boolean cardHover = hit(mx, my, sx, top, sw, cardH);
        DrawUtil.drawRoundedRect(sx, top, sw, cardH, 10, cardHover ? s.surfaceHigh : s.surface);
        DrawUtil.drawRoundedOutline(sx, top, sw, cardH, 10, 0.8, s.outlineVariant);

        NetEaseModels.UserProfile user = mgr.getCurrentUser();
        if (user != null) {
            drawRoundedImageOrGlyph(user.avatarUrl, sx + 7, top + 8, 28, 14, CLOUD_RED,
                    user.nickname.isEmpty() ? "U" : user.nickname.substring(0, 1));
            int nameMaxW = Math.max(24, sw - 42);
            font.drawString(FontAtlas.TextStyle.BODY,
                    font.trimStringToWidth(FontAtlas.TextStyle.BODY, user.nickname, nameMaxW),
                    sx + 40, top + 8, s.onSurface);

            // VIP badge or Sign out trigger
            if (user.vipType > 0) {
                UiControls.pill(sx + 40, top + 24, 24, 12, "VIP",
                        TonalScheme.withAlpha(CLOUD_RED, 215), 0xFFFFFFFF, 0);
            }
            int outX = sx + sw - 34, outY = top + 23;
            boolean outHover = hit(mx, my, outX, outY, 28, 14);
            UiControls.pill(outX, outY, 28, 14, ClientLanguage.isChinese() ? "退出" : "Out",
                    outHover ? TonalScheme.withAlpha(CLOUD_RED, 180) : s.surfaceHighest,
                    outHover ? 0xFFFFFFFF : s.onSurfaceVariant, 0);
        } else {
            DrawUtil.drawCircle(sx + 20, top + 22, 12, TonalScheme.withAlpha(CLOUD_RED, 38));
            ClientIcons.music(sx + 19.8, top + 22.2, CLOUD_RED);
            font.drawString(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Sign in"), sx + 37, top + 10, s.onSurface);
            font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Guest mode"), sx + 37, top + 24, s.onSurfaceVariant);
        }

        // 2. Navigation items (Search, Daily 30)
        int navY = top + cardH + 8;
        drawNavItem(font, s, sx, navY, sw, 24, ClientLanguage.ui("Search music"), activeTab == ViewTab.SEARCH, mx, my);
        drawNavItem(font, s, sx, navY + 27, sw, 24, ClientLanguage.ui("Daily 30"), activeTab == ViewTab.DAILY, mx, my);

        int plHeaderY = navY + 58;
        MeowTheme.divider(sx + 2, plHeaderY - 3, sw - 4);
        font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("My Playlists"), sx + 4, plHeaderY + 2, s.onSurfaceVariant);

        // 3. Scrollable User Playlists
        int listTop = plHeaderY + 16;
        int listH = Math.max(24, bottom - listTop);
        List<NetEaseModels.Playlist> pls = mgr.getUserPlaylists();
        float contentH = pls.size() * 25f;
        playlistScroll.setBounds(listH, contentH);

        try (UiClip clip = new UiClip(sx, listTop, sw, listH)) {
            if (!mgr.isLoggedIn()) {
                font.drawString(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Sign in"), sw - 8),
                        sx + 4, listTop + 8, s.onSurfaceVariant);
            } else if (mgr.isPlaylistsLoading() && pls.isEmpty()) {
                font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Loading..."), sx + 4, listTop + 8, s.onSurfaceVariant);
            } else {
                float scrollOff = playlistScroll.value();
                for (int i = 0; i < pls.size(); i++) {
                    float ry = listTop + i * 25f - scrollOff;
                    if (ry + 25f < listTop || ry > listTop + listH) continue;
                    NetEaseModels.Playlist pl = pls.get(i);
                    boolean sel = activeTab == ViewTab.PLAYLIST && mgr.getActivePlaylistId() == pl.id;
                    boolean hov = hit(mx, my, sx, (int) ry, sw, 23);
                    if (sel) {
                        DrawUtil.drawRoundedRect(sx, ry, sw, 23, 7, s.primaryContainer);
                        DrawUtil.drawRoundedRect(sx + 2, ry + 5, 2.2, 13, 1.1, CLOUD_RED);
                    } else if (hov) {
                        DrawUtil.drawRoundedRect(sx, ry, sw, 23, 7, TonalScheme.withAlpha(s.onSurface, 18));
                    }
                    String countTxt = String.valueOf(pl.trackCount);
                    int cw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, countTxt);
                    font.drawString(FontAtlas.TextStyle.CAPTION, countTxt,
                            sx + sw - cw - 6, font.centeredY(FontAtlas.TextStyle.CAPTION, ry, 23), s.onSurfaceVariant);
                    font.drawString(FontAtlas.TextStyle.BODY,
                            font.trimStringToWidth(FontAtlas.TextStyle.BODY, pl.name, sw - cw - 18),
                            sx + 8, font.centeredY(FontAtlas.TextStyle.BODY, ry, 23),
                            sel ? s.onPrimaryContainer : s.onSurface);
                }
            }
        }
        playlistScroll.drawScrollbar(sx + sw - 2.5f, listTop, 2.2f, hit(mx, my, sx, listTop, sw, listH));
    }

    private void drawNavItem(UiFont font, TonalScheme s, int nx, int ny, int nw, int nh,
                             String label, boolean active, int mx, int my) {
        boolean hov = hit(mx, my, nx, ny, nw, nh);
        if (active) {
            DrawUtil.drawRoundedRect(nx, ny, nw, nh, 8, s.primaryContainer);
            DrawUtil.drawRoundedRect(nx + 2, ny + 5, 2.4, nh - 10, 1.2, CLOUD_RED);
        } else if (hov) {
            DrawUtil.drawRoundedRect(nx, ny, nw, nh, 8, TonalScheme.withAlpha(s.onSurface, 18));
        }
        font.drawString(FontAtlas.TextStyle.BODY, label,
                nx + 10, font.centeredY(FontAtlas.TextStyle.BODY, ny, nh),
                active ? s.onPrimaryContainer : s.onSurface);
    }

    private void drawMainPane(UiFont font, TonalScheme s, float dt, int mx, int my) {
        int px = x + sideW + 10;
        int pw = w - sideW - 20;
        int top = y + HEADER_H + 8;
        int bottom = y + h - DOCK_H - 6;

        int listTop;
        List<NetEaseModels.Track> tracks;
        boolean loading;

        if (activeTab == ViewTab.SEARCH) {
            // Search box + Search CTA button
            int btnW = 54;
            int fieldW = pw - btnW - 8;
            searchField.update(dt, mx, my, px, top, fieldW, 24);
            searchField.draw(px, top, fieldW, 24, mx, my);

            int bx = px + fieldW + 8;
            boolean btnHover = hit(mx, my, bx, top, btnW, 24);
            DrawUtil.drawRoundedRect(bx, top, btnW, 24, 10,
                    btnHover ? TonalScheme.mix(CLOUD_RED, 0xFFFFFFFF, 0.14f) : CLOUD_RED);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Search"),
                    bx + btnW * 0.5f, font.centeredY(FontAtlas.TextStyle.BODY, top, 24),
                    0xFFFFFFFF, false, FontAtlas.ALIGN_CENTER);

            listTop = top + 32;
            tracks = mgr.getSearchResults();
            loading = mgr.isSearchLoading();
        } else {
            // Playlist / Daily hero banner
            int bannerH = 48;
            DrawUtil.drawRoundedRect(px, top, pw, bannerH, 10, s.surface);
            DrawUtil.drawRoundedOutline(px, top, pw, bannerH, 10, 0.75, s.outlineVariant);

            boolean isDaily = activeTab == ViewTab.DAILY;
            String title = isDaily ? ClientLanguage.ui("Daily 30")
                    : (mgr.getActivePlaylistName().isEmpty() ? ClientLanguage.ui("My Playlists") : mgr.getActivePlaylistName());
            String coverUrl = isDaily ? "" : mgr.getActivePlaylistCover();
            tracks = isDaily ? mgr.getDailyTracks() : mgr.getActivePlaylistTracks();
            loading = isDaily ? mgr.isDailyLoading() : mgr.isPlaylistTracksLoading();

            drawRoundedImageOrGlyph(coverUrl, px + 7, top + 6, 36, 8, CLOUD_RED, isDaily ? "30" : "♪");
            font.drawString(FontAtlas.TextStyle.SUBTITLE,
                    font.trimStringToWidth(FontAtlas.TextStyle.SUBTITLE, title, pw - 190),
                    px + 50, top + 8, s.onSurface);
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    tracks.size() + (ClientLanguage.isChinese() ? " 首歌曲" : " tracks"),
                    px + 50, top + 27, s.onSurfaceVariant);

            // Play All + Shuffle Play buttons
            int shufX = px + pw - 68, playAllX = px + pw - 138, by = top + 13;
            boolean playHover = hit(mx, my, playAllX, by, 64, 22);
            boolean shufHover = hit(mx, my, shufX, by, 62, 22);
            DrawUtil.drawRoundedRect(playAllX, by, 64, 22, 11,
                    playHover ? TonalScheme.mix(CLOUD_RED, 0xFFFFFFFF, 0.14f) : CLOUD_RED);
            font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Play all"),
                    playAllX + 32, font.centeredY(FontAtlas.TextStyle.CAPTION, by, 22),
                    0xFFFFFFFF, false, FontAtlas.ALIGN_CENTER);

            DrawUtil.drawRoundedRect(shufX, by, 62, 22, 11, shufHover ? s.primaryContainer : s.surfaceHigh);
            DrawUtil.drawRoundedOutline(shufX, by, 62, 22, 11, 0.75, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Shuffle play"),
                    shufX + 31, font.centeredY(FontAtlas.TextStyle.CAPTION, by, 22),
                    shufHover ? s.onPrimaryContainer : s.onSurface, false, FontAtlas.ALIGN_CENTER);

            listTop = top + bannerH + 8;
        }

        // Scrollable track list
        int listH = Math.max(40, bottom - listTop);
        trackScroll.setBounds(listH, tracks.size() * (float) ROW_H);

        try (UiClip clip = new UiClip(px, listTop, pw, listH)) {
            if (loading && tracks.isEmpty()) {
                font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Loading..."),
                        px + pw * 0.5f, listTop + listH * 0.42f, s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);
            } else if (tracks.isEmpty()) {
                String emptyMsg = (activeTab != ViewTab.SEARCH && !mgr.isLoggedIn())
                        ? ClientLanguage.ui("Sign in to load your playlists & VIP audio")
                        : ClientLanguage.ui("Search song, artist or album...");
                font.drawAligned(FontAtlas.TextStyle.BODY, emptyMsg,
                        px + pw * 0.5f, listTop + listH * 0.42f, s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);
            } else {
                NetEaseModels.Track cur = mgr.getCurrentTrack();
                float scrollOff = trackScroll.value();
                for (int i = 0; i < tracks.size(); i++) {
                    float ry = listTop + i * ROW_H - scrollOff;
                    if (ry + ROW_H < listTop || ry > listTop + listH) continue;
                    NetEaseModels.Track tr = tracks.get(i);
                    boolean isCurrent = cur != null && cur.id == tr.id;
                    boolean hov = hit(mx, my, px, (int) ry, pw, ROW_H - 2);
                    if (isCurrent) {
                        DrawUtil.drawRoundedRect(px, ry, pw, ROW_H - 2, 8, TonalScheme.withAlpha(CLOUD_RED, 34));
                        DrawUtil.drawRoundedOutline(px, ry, pw, ROW_H - 2, 8, 0.8, TonalScheme.withAlpha(CLOUD_RED, 130));
                    } else if (hov) {
                        DrawUtil.drawRoundedRect(px, ry, pw, ROW_H - 2, 8, TonalScheme.withAlpha(s.onSurface, 18));
                    }

                    // Left index or animated equalizer bars
                    if (isCurrent && mgr.isPlaying()) {
                        double t = System.currentTimeMillis() * 0.008;
                        for (int b = 0; b < 3; b++) {
                            double bh = 4.0 + 7.5 * Math.abs(Math.sin(t + b * 1.4));
                            DrawUtil.drawRoundedRect(px + 8 + b * 3.4, ry + 22 - bh, 2.0, bh, 1.0, CLOUD_RED);
                        }
                    } else {
                        font.drawAligned(FontAtlas.TextStyle.CAPTION, String.format("%02d", i + 1),
                                px + 13, font.centeredY(FontAtlas.TextStyle.CAPTION, ry, ROW_H - 2),
                                isCurrent ? CLOUD_RED : s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);
                    }

                    // Album art thumbnail
                    drawRoundedImageOrGlyph(tr.coverUrl, px + 26, ry + 4, 24, 5, s.primary, "♪");

                    // Duration on right
                    String dur = tr.formattedDuration();
                    int dw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, dur);
                    font.drawString(FontAtlas.TextStyle.CAPTION, dur,
                            px + pw - dw - 8, font.centeredY(FontAtlas.TextStyle.CAPTION, ry, ROW_H - 2), s.onSurfaceVariant);

                    // Title + optional VIP tag
                    int titleMaxW = Math.max(40, pw - dw - 76 - (tr.vipOnly ? 28 : 0));
                    String titleStr = font.trimStringToWidth(FontAtlas.TextStyle.BODY, tr.name, titleMaxW);
                    font.drawString(FontAtlas.TextStyle.BODY, titleStr, px + 56, ry + 4,
                            isCurrent ? CLOUD_RED : s.onSurface);
                    if (tr.vipOnly) {
                        int tw = font.getStringWidth(FontAtlas.TextStyle.BODY, titleStr);
                        UiControls.pill(px + 60 + tw, ry + 5, 22, 11, "VIP",
                                TonalScheme.withAlpha(CLOUD_RED, 40), CLOUD_RED, TonalScheme.withAlpha(CLOUD_RED, 140));
                    }

                    // Artist — Album subtitle
                    String sub = tr.album.isEmpty() ? tr.artists : (tr.artists + "  ·  " + tr.album);
                    font.drawString(FontAtlas.TextStyle.CAPTION,
                            font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, sub, Math.max(40, pw - dw - 74)),
                            px + 56, ry + 18, s.onSurfaceVariant);
                }
            }
        }
        trackScroll.drawScrollbar(px + pw - 3f, listTop, 2.5f, hit(mx, my, px, listTop, pw, listH));
    }

    private void drawBottomDock(UiFont font, TonalScheme s, int mx, int my) {
        int dy = y + h - DOCK_H;
        DrawUtil.drawRoundedRect(x + 6, dy, w - 12, DOCK_H - 6, 0, 0, 13, 13,
                TonalScheme.withAlpha(s.surfaceLow, 232));
        MeowTheme.divider(x + 12, dy, w - 24);

        NetEaseModels.Track cur = mgr.getCurrentTrack();
        int leftW = Math.min(198, w / 3);

        // 1. Left: Cover art + Title + Artist / live LRC lyric
        if (cur != null) {
            if (mgr.isPlaying()) {
                DrawUtil.drawRoundedOutline(x + 13, dy + 7, 40, 40, 9, 1.0, TonalScheme.withAlpha(CLOUD_RED, 160));
            }
            drawRoundedImageOrGlyph(cur.coverUrl, x + 14, dy + 8, 38, 8, CLOUD_RED, "♪");
            int metaW = Math.max(40, leftW - 60);
            font.drawString(FontAtlas.TextStyle.BODY,
                    font.trimStringToWidth(FontAtlas.TextStyle.BODY, cur.name, metaW),
                    x + 58, dy + 8, s.onSurface);
            String lrc = mgr.getCurrentLyricLine();
            if (lrc != null && !lrc.isEmpty()) {
                font.drawString(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, lrc, metaW),
                        x + 58, dy + 22, s.primary);
                font.drawString(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, cur.artists, metaW),
                        x + 58, dy + 35, s.onSurfaceVariant);
            } else {
                font.drawString(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, cur.artists, metaW),
                        x + 58, dy + 24, s.onSurfaceVariant);
            }
        } else {
            DrawUtil.drawRoundedRect(x + 14, dy + 8, 38, 38, 8, s.surface);
            ClientIcons.music(x + 33, dy + 27, s.onSurfaceVariant);
            font.drawString(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Not playing"), x + 58, dy + 13, s.onSurfaceVariant);
            font.drawString(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Select a song to play"), x + 58, dy + 28, s.onSurfaceVariant);
        }

        // 2. Center: Transport buttons + Interactive Seek Bar
        int centerX = x + w / 2 + 8;
        int ctrlY = dy + 17;
        int modeX = centerX - 66;
        int prevX = centerX - 34;
        int playX = centerX;
        int nextX = centerX + 34;

        boolean modeHover = ClientIcons.hit(mx, my, modeX, ctrlY, 11);
        boolean prevHover = ClientIcons.hit(mx, my, prevX, ctrlY, 11);
        boolean playHover = ClientIcons.hit(mx, my, playX, ctrlY, 13);
        boolean nextHover = ClientIcons.hit(mx, my, nextX, ctrlY, 11);

        DrawUtil.drawCircle(modeX, ctrlY, 10.5, modeHover ? s.primaryContainer : s.surface);
        ClientIcons.playMode(modeX, ctrlY, mgr.getPlayMode(), modeHover ? s.primary : s.onSurfaceVariant);

        DrawUtil.drawCircle(prevX, ctrlY, 10.5, prevHover ? s.surfaceHigh : 0);
        ClientIcons.prevTrack(prevX, ctrlY, prevHover ? s.onSurface : s.onSurfaceVariant);

        DrawUtil.drawCircle(playX, ctrlY, 13.5, TonalScheme.withAlpha(CLOUD_RED, playHover ? 60 : 34));
        DrawUtil.drawCircle(playX, ctrlY, 11.5, playHover ? TonalScheme.mix(CLOUD_RED, 0xFFFFFFFF, 0.14f) : CLOUD_RED);
        if (mgr.isPlaying()) {
            ClientIcons.pauseBars(playX, ctrlY, 8.5, 0xFFFFFFFF);
        } else {
            ClientIcons.playTriangle(playX + 0.6, ctrlY, 4.6, 0xFFFFFFFF);
        }

        DrawUtil.drawCircle(nextX, ctrlY, 10.5, nextHover ? s.surfaceHigh : 0);
        ClientIcons.nextTrack(nextX, ctrlY, nextHover ? s.onSurface : s.onSurfaceVariant);

        if (modeHover) {
            String ml = ClientLanguage.ui(mgr.getPlayMode().uiKey);
            int mw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, ml) + 12;
            UiControls.pill(modeX - mw * 0.5f, dy - 16, mw, 14, ml, s.surfaceHigh, s.onSurface, s.outlineVariant);
        }

        // Seek bar + timestamps
        int barW = seekBarWidth();
        int barX = seekBarLeft();
        int barY = dy + 37;
        long dur = mgr.getDurationMs();
        long pos = draggingSeek ? (long) (dragSeekFraction * dur) : mgr.getPositionMs();
        float frac = dur > 0 ? Math.max(0f, Math.min(1f, (float) pos / (float) dur)) : 0f;
        boolean seekHover = hit(mx, my, barX - 4, barY - 6, barW + 8, 14);
        UiControls.slider(barX, barY, barW, frac, seekHover ? 1f : 0f, draggingSeek);

        font.drawAligned(FontAtlas.TextStyle.CAPTION, NetEaseModels.formatTime(pos),
                barX - 6, barY - 3, s.onSurfaceVariant, false, FontAtlas.ALIGN_RIGHT);
        font.drawString(FontAtlas.TextStyle.CAPTION, NetEaseModels.formatTime(dur),
                barX + barW + 6, barY - 3, s.onSurfaceVariant);

        // 3. Right: Mute icon + Volume slider
        int volIconX = volumeBarLeft() - 16;
        int volY = dy + 28;
        boolean volIconHover = ClientIcons.hit(mx, my, volIconX, volY, 10);
        ClientIcons.volume(volIconX, volY, mgr.getVolume(), volIconHover ? s.primary : s.onSurfaceVariant);
        boolean volHover = hit(mx, my, volumeBarLeft() - 4, volY - 6, volumeBarWidth() + 8, 14);
        UiControls.slider(volumeBarLeft(), volY - 2, volumeBarWidth(), mgr.getVolume(), volHover ? 1f : 0f, draggingVolume);
        font.drawString(FontAtlas.TextStyle.CAPTION, Math.round(mgr.getVolume() * 100f) + "%",
                volumeBarLeft() + volumeBarWidth() + 6, volY - 5, s.onSurfaceVariant);
    }

    private void drawLoginModal(UiFont font, TonalScheme s, float dt, int mx, int my) {
        // Dim behind modal
        DrawUtil.drawRoundedRect(x, y, w, h, 16, 0x9A080A10);

        int mw = 286, mh = 256;
        int lx = x + (w - mw) / 2;
        int ly = y + (h - mh) / 2;
        MeowTheme.glassPanel(lx, ly, mw, mh, 14);

        font.drawString(FontAtlas.TextStyle.TITLE, ClientLanguage.ui("NetEase Music"), lx + 18, ly + 14, s.onSurface);
        int closeX = lx + mw - 20, closeY = ly + 20;
        boolean closeHov = ClientIcons.hit(mx, my, closeX, closeY, 10);
        DrawUtil.drawCircle(closeX, closeY, 10, closeHov ? TonalScheme.withAlpha(CLOUD_RED, 180) : s.surface);
        DrawUtil.line(closeX - 3, closeY - 3, closeX + 3, closeY + 3, 1.2, closeHov ? 0xFFFFFFFF : s.onSurfaceVariant);
        DrawUtil.line(closeX + 3, closeY - 3, closeX - 3, closeY + 3, 1.2, closeHov ? 0xFFFFFFFF : s.onSurfaceVariant);

        // Segmented tabs: QR Login | Cookie Login
        int tabY = ly + 38, tabW = (mw - 40) / 2;
        DrawUtil.drawRoundedRect(lx + 18, tabY, mw - 36, 24, 8, s.surface);
        DrawUtil.drawRoundedRect(lx + 20 + (cookieLoginTab ? tabW : 0), tabY + 2, tabW - 2, 20, 6.5, CLOUD_RED);
        font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("QR Login"),
                lx + 20 + tabW * 0.5f, font.centeredY(FontAtlas.TextStyle.CAPTION, tabY, 24),
                !cookieLoginTab ? 0xFFFFFFFF : s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);
        font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Cookie Login"),
                lx + 20 + tabW * 1.5f, font.centeredY(FontAtlas.TextStyle.CAPTION, tabY, 24),
                cookieLoginTab ? 0xFFFFFFFF : s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);

        if (!cookieLoginTab) {
            // QR code crisp white card
            int cardSz = 128;
            int qx = lx + (mw - cardSz) / 2;
            int qy = ly + 72;
            DrawUtil.drawRoundedRect(qx, qy, cardSz, cardSz, 10, 0xFFFFFFFF);
            DrawUtil.drawRoundedOutline(qx, qy, cardSz, cardSz, 10, 1.0, s.outlineVariant);

            QrMatrix qr = previewQrOverride != null ? previewQrOverride : mgr.getQrMatrix();
            if (qr != null) {
                // Snap cell size cleanly so adjacent dark QR modules fuse seamlessly with zero subpixel hairlines
                float pad = 9f;
                float cell = (cardSz - pad * 2f) / qr.size;
                for (int r = 0; r < qr.size; r++) {
                    float y0 = qy + pad + r * cell;
                    float y1 = qy + pad + (r + 1) * cell;
                    for (int c = 0; c < qr.size; c++) {
                        if (qr.get(c, r)) {
                            float x0 = qx + pad + c * cell;
                            float x1 = qx + pad + (c + 1) * cell;
                            DrawUtil.drawRect(x0 - 0.15f, y0 - 0.15f, (x1 - x0) + 0.30f, (y1 - y0) + 0.30f, 0xFF0A0C10);
                        }
                    }
                }
            } else {
                font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Loading..."),
                        qx + cardSz * 0.5f, qy + cardSz * 0.5f - 4, 0xFF404452, false, FontAtlas.ALIGN_CENTER);
            }

            String st = previewQrOverride != null
                    ? ClientLanguage.ui("Scan with NetEase Cloud Music app")
                    : mgr.getQrStatusMessage();
            font.drawAligned(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, st, mw - 28),
                    lx + mw * 0.5f, qy + cardSz + 9, s.onSurface, false, FontAtlas.ALIGN_CENTER);

            int refBtnW = 92, refBtnX = lx + (mw - refBtnW) / 2, refBtnY = ly + mh - 32;
            boolean refHov = hit(mx, my, refBtnX, refBtnY, refBtnW, 22);
            DrawUtil.drawRoundedRect(refBtnX, refBtnY, refBtnW, 22, 11, refHov ? s.primaryContainer : s.surface);
            DrawUtil.drawRoundedOutline(refBtnX, refBtnY, refBtnW, 22, 11, 0.8, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Refresh QR"),
                    refBtnX + refBtnW * 0.5f, font.centeredY(FontAtlas.TextStyle.CAPTION, refBtnY, 22),
                    refHov ? s.onPrimaryContainer : s.onSurface, false, FontAtlas.ALIGN_CENTER);
        } else {
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION,
                            ClientLanguage.ui("Paste MUSIC_U or browser Cookie (Ctrl+V)"), mw - 36),
                    lx + 18, ly + 82, s.onSurfaceVariant);

            cookieField.update(dt, mx, my, lx + 18, ly + 100, mw - 36, 26);
            cookieField.draw(lx + 18, ly + 100, mw - 36, 26, mx, my);

            String st = mgr.getQrStatusMessage();
            if (!st.isEmpty()) {
                font.drawAligned(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, st, mw - 36),
                        lx + mw * 0.5f, ly + 142, s.primary, false, FontAtlas.ALIGN_CENTER);
            }

            int btnW = 128, bx = lx + (mw - btnW) / 2, by = ly + 174;
            boolean btnHov = hit(mx, my, bx, by, btnW, 26);
            DrawUtil.drawRoundedRect(bx, by, btnW, 26, 13,
                    btnHov ? TonalScheme.mix(CLOUD_RED, 0xFFFFFFFF, 0.14f) : CLOUD_RED);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Verify & Login"),
                    bx + btnW * 0.5f, font.centeredY(FontAtlas.TextStyle.BODY, by, 26),
                    0xFFFFFFFF, false, FontAtlas.ALIGN_CENTER);
        }
    }

    private void drawRoundedImageOrGlyph(String url, float ix, float iy, float size, float radius, int fallbackBg, String glyph) {
        ResourceLocation tex = NetEaseCoverCache.get().getOrRequest(url);
        if (tex != null) {
            UiContext.emit(list -> list.texturedQuad(tex, ix, iy, size, size, 0f, 0f, 1f, 1f, 0xFFFFFFFF, radius));
            return;
        }
        DrawUtil.drawRoundedRect(ix, iy, size, size, radius, TonalScheme.withAlpha(fallbackBg, 52));
        DrawUtil.drawRoundedOutline(ix, iy, size, size, radius, 0.75, TonalScheme.withAlpha(fallbackBg, 130));
        if (glyph == null || glyph.isEmpty() || "\u266A".equals(glyph)) {
            ClientIcons.music(ix + size * 0.5, iy + size * 0.5, fallbackBg);
        } else {
            UiFont.get().drawAligned(FontAtlas.TextStyle.CAPTION, glyph,
                    ix + size * 0.5f, UiFont.get().centeredY(FontAtlas.TextStyle.CAPTION, iy, size),
                    fallbackBg, false, FontAtlas.ALIGN_CENTER);
        }
    }

    // ==================== Input Handling ====================

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton != 0) {
            super.mouseClicked(mouseX, mouseY, mouseButton);
            return;
        }

        if (showLoginModal) {
            handleLoginModalClick(mouseX, mouseY);
            return;
        }

        // Header close / refresh / drag
        int btnY = y + 19;
        if (ClientIcons.hit(mouseX, mouseY, x + w - 22, btnY, 12)) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (ClientIcons.hit(mouseX, mouseY, x + w - 48, btnY, 12)) {
            if (mgr.isLoggedIn()) mgr.refreshUserLibrary();
            else if (!searchField.getText().trim().isEmpty()) mgr.search(searchField.getText());
            return;
        }
        if (hit(mouseX, mouseY, x, y, w, HEADER_H)) {
            draggingWindow = true;
            dragOffX = mouseX - x;
            dragOffY = mouseY - y;
            return;
        }

        // Bottom dock transport, seek, volume
        int dy = y + h - DOCK_H;
        if (mouseY >= dy && mouseY < y + h && mouseX >= x && mouseX < x + w) {
            int centerX = x + w / 2 + 8;
            int ctrlY = dy + 17;
            if (ClientIcons.hit(mouseX, mouseY, centerX - 66, ctrlY, 12)) {
                mgr.cyclePlayMode();
                return;
            }
            if (ClientIcons.hit(mouseX, mouseY, centerX - 34, ctrlY, 12)) {
                mgr.prevTrack();
                return;
            }
            if (ClientIcons.hit(mouseX, mouseY, centerX, ctrlY, 14)) {
                mgr.togglePlayPause();
                return;
            }
            if (ClientIcons.hit(mouseX, mouseY, centerX + 34, ctrlY, 12)) {
                mgr.nextTrack();
                return;
            }
            int barX = seekBarLeft(), barW = seekBarWidth(), barY = dy + 37;
            if (hit(mouseX, mouseY, barX - 4, barY - 7, barW + 8, 16)) {
                draggingSeek = true;
                dragSeekFraction = seekFractionFromMouse(mouseX);
                return;
            }
            int volIconX = volumeBarLeft() - 16, volY = dy + 28;
            if (ClientIcons.hit(mouseX, mouseY, volIconX, volY, 11)) {
                if (mgr.getVolume() > 0.01f) {
                    savedVolumeBeforeMute = mgr.getVolume();
                    mgr.setVolume(0f);
                } else {
                    mgr.setVolume(savedVolumeBeforeMute > 0.05f ? savedVolumeBeforeMute : 0.65f);
                }
                return;
            }
            if (hit(mouseX, mouseY, volumeBarLeft() - 4, volY - 7, volumeBarWidth() + 8, 16)) {
                draggingVolume = true;
                mgr.setVolume(volumeFractionFromMouse(mouseX));
                return;
            }
            return;
        }

        // Sidebar clicks
        int sx = x + 10, sw = sideW - 18, top = y + HEADER_H + 8, bottom = dy - 6;
        if (mouseX >= x && mouseX < x + sideW && mouseY >= y + HEADER_H && mouseY < dy) {
            // Account card
            if (hit(mouseX, mouseY, sx, top, sw, 44)) {
                if (mgr.isLoggedIn()) {
                    if (hit(mouseX, mouseY, sx + sw - 38, top + 20, 34, 20)) {
                        mgr.logout();
                        activeTab = ViewTab.SEARCH;
                        return;
                    }
                } else {
                    openLoginModal();
                    return;
                }
            }
            int navY = top + 52;
            if (hit(mouseX, mouseY, sx, navY, sw, 24)) {
                activeTab = ViewTab.SEARCH;
                trackScroll.reset();
                return;
            }
            if (hit(mouseX, mouseY, sx, navY + 27, sw, 24)) {
                if (!mgr.isLoggedIn()) {
                    openLoginModal();
                } else {
                    activeTab = ViewTab.DAILY;
                    trackScroll.reset();
                }
                return;
            }
            int listTop = navY + 74;
            int listH = Math.max(24, bottom - listTop);
            if (hit(mouseX, mouseY, sx, listTop, sw, listH) && mgr.isLoggedIn()) {
                int idx = (int) ((mouseY - listTop + playlistScroll.value()) / 25f);
                List<NetEaseModels.Playlist> pls = mgr.getUserPlaylists();
                if (idx >= 0 && idx < pls.size()) {
                    activeTab = ViewTab.PLAYLIST;
                    trackScroll.reset();
                    mgr.openPlaylist(pls.get(idx));
                    return;
                }
            }
            return;
        }

        // Main pane clicks
        int px = x + sideW + 10, pw = w - sideW - 20;
        int listTop;
        List<NetEaseModels.Track> tracks;
        if (activeTab == ViewTab.SEARCH) {
            int btnW = 54, fieldW = pw - btnW - 8;
            if (searchField.mouseClicked(mouseX, mouseY, mouseButton, px, top, fieldW, 24)) {
                return;
            }
            if (hit(mouseX, mouseY, px + fieldW + 8, top, btnW, 24)) {
                mgr.search(searchField.getText());
                return;
            }
            listTop = top + 32;
            tracks = mgr.getSearchResults();
        } else {
            searchField.setFocused(false);
            tracks = activeTab == ViewTab.DAILY ? mgr.getDailyTracks() : mgr.getActivePlaylistTracks();
            int shufX = px + pw - 68, playAllX = px + pw - 138, by = top + 13;
            if (hit(mouseX, mouseY, playAllX, by, 64, 22) && !tracks.isEmpty()) {
                mgr.setPlayMode(NetEaseModels.PlayMode.ORDER);
                mgr.playFromList(tracks, 0);
                return;
            }
            if (hit(mouseX, mouseY, shufX, by, 62, 22) && !tracks.isEmpty()) {
                mgr.setPlayMode(NetEaseModels.PlayMode.SHUFFLE);
                mgr.playFromList(tracks, (int) (Math.random() * tracks.size()));
                return;
            }
            listTop = top + 56;
        }

        int listH = Math.max(40, bottom - listTop);
        if (hit(mouseX, mouseY, px, listTop, pw, listH) && !tracks.isEmpty()) {
            int idx = (int) ((mouseY - listTop + trackScroll.value()) / ROW_H);
            if (idx >= 0 && idx < tracks.size()) {
                mgr.playFromList(tracks, idx);
            }
        }
    }

    private void openLoginModal() {
        showLoginModal = true;
        cookieLoginTab = false;
        previewQrOverride = null;
        mgr.startQrLogin();
    }

    private void handleLoginModalClick(int mx, int my) {
        int mw = 286, mh = 256;
        int lx = x + (w - mw) / 2;
        int ly = y + (h - mh) / 2;
        if (!hit(mx, my, lx, ly, mw, mh) || ClientIcons.hit(mx, my, lx + mw - 20, ly + 20, 12)) {
            showLoginModal = false;
            previewQrOverride = null;
            mgr.stopQrPolling();
            return;
        }
        int tabY = ly + 38, tabW = (mw - 40) / 2;
        if (hit(mx, my, lx + 18, tabY, tabW, 24)) {
            cookieLoginTab = false;
            cookieField.setFocused(false);
            if (mgr.getQrMatrix() == null || mgr.getQrStatusCode() == 800) {
                mgr.startQrLogin();
            }
            return;
        }
        if (hit(mx, my, lx + 18 + tabW, tabY, tabW, 24)) {
            cookieLoginTab = true;
            mgr.stopQrPolling();
            return;
        }
        if (!cookieLoginTab) {
            int refBtnW = 92, refBtnX = lx + (mw - refBtnW) / 2, refBtnY = ly + mh - 32;
            if (hit(mx, my, refBtnX, refBtnY, refBtnW, 22)) {
                previewQrOverride = null;
                mgr.startQrLogin();
            }
        } else {
            if (cookieField.mouseClicked(mx, my, 0, lx + 18, ly + 100, mw - 36, 26)) {
                return;
            }
            int btnW = 128, bx = lx + (mw - btnW) / 2, by = ly + 174;
            if (hit(mx, my, bx, by, btnW, 26)) {
                mgr.loginWithCookie(cookieField.getText(), () -> {
                    if (mgr.isLoggedIn()) {
                        showLoginModal = false;
                        activeTab = ViewTab.PLAYLIST;
                    }
                });
            }
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingWindow = false;
        if (draggingSeek) {
            draggingSeek = false;
            mgr.seekFraction(seekFractionFromMouse(mouseX));
        }
        draggingVolume = false;
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (showLoginModal) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                showLoginModal = false;
                previewQrOverride = null;
                mgr.stopQrPolling();
                return;
            }
            if (cookieLoginTab && cookieField.isFocused()) {
                if (keyCode == Keyboard.KEY_RETURN) {
                    mgr.loginWithCookie(cookieField.getText(), () -> {
                        if (mgr.isLoggedIn()) {
                            showLoginModal = false;
                            activeTab = ViewTab.PLAYLIST;
                        }
                    });
                    return;
                }
                if (cookieField.keyTyped(typedChar, keyCode)) return;
            }
            return;
        }

        if (searchField.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN) {
                searchField.setFocused(false);
                mgr.search(searchField.getText());
                return;
            }
            if (searchField.keyTyped(typedChar, keyCode)) return;
        }

        if (keyCode == Keyboard.KEY_SPACE) {
            mgr.togglePlayPause();
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private int seekBarWidth() {
        return Math.max(88, Math.min(182, w - 418));
    }

    private int seekBarLeft() {
        return (x + w / 2 + 8) - seekBarWidth() / 2;
    }

    private int volumeBarWidth() {
        return 58;
    }

    private int volumeBarLeft() {
        return x + w - 92;
    }

    private float seekFractionFromMouse(int mx) {
        return Math.max(0f, Math.min(1f, (float) (mx - seekBarLeft()) / (float) Math.max(1, seekBarWidth())));
    }

    private float volumeFractionFromMouse(int mx) {
        return Math.max(0f, Math.min(1f, (float) (mx - volumeBarLeft()) / (float) Math.max(1, volumeBarWidth())));
    }

    private static boolean hit(int mx, int my, int rx, int ry, int rw, int rh) {
        return mx >= rx && my >= ry && mx < rx + rw && my < ry + rh;
    }
}
