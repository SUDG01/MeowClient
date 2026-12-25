package cn.sux1ng.client.music;

import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.notification.NotificationManager;
import cn.sux1ng.client.ui.notification.NotificationType;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Persistent background NetEase Cloud Music controller.
 * Keeps music playing smoothly across screens and in-game sessions, manages QR & Cookie login,
 * user playlists, daily recommendations, catalog search, timed LRC lyrics, and ORDER / SHUFFLE /
 * REPEAT_ONE queue advancement.
 */
public final class NetEasePlayerManager {
    private static final int MAX_CACHE_FILES = 15;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final NetEasePlayerManager INSTANCE = new NetEasePlayerManager();

    public static NetEasePlayerManager get() {
        return INSTANCE;
    }

    private final NetEaseApi api = new NetEaseApi();
    private final WinMciAudioBackend audio = new WinMciAudioBackend();
    private final ExecutorService ioPool = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "MeowMusic-IO");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService qrPoller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "MeowMusic-QR");
        t.setDaemon(true);
        return t;
    });
    private final Random shuffleRng = new Random();
    private final AtomicInteger loadSeq = new AtomicInteger(0);

    private boolean initialized;
    private File configDirOverrideForTest;

    // Account & session state
    private volatile NetEaseModels.UserProfile currentUser;
    private volatile boolean sessionRestoring;

    // QR Login state
    private volatile QrMatrix qrMatrix;
    private volatile String qrUnikey = "";
    private volatile String qrStatusMessage = "";
    private volatile int qrStatusCode = 0; // 800 expired, 801 waiting, 802 scanned, 803 ok
    private volatile String qrScannedNickname = "";
    private volatile boolean qrLoading;
    private ScheduledFuture<?> qrPollTask;

    // Library & Search state
    private volatile List<NetEaseModels.Playlist> userPlaylists = Collections.emptyList();
    private volatile boolean playlistsLoading;
    private volatile List<NetEaseModels.Track> dailyTracks = Collections.emptyList();
    private volatile boolean dailyLoading;
    private volatile long activePlaylistId = -1L;
    private volatile String activePlaylistName = "";
    private volatile String activePlaylistCover = "";
    private volatile List<NetEaseModels.Track> activePlaylistTracks = Collections.emptyList();
    private volatile boolean playlistTracksLoading;

    private volatile String lastSearchQuery = "";
    private volatile List<NetEaseModels.Track> searchResults = Collections.emptyList();
    private volatile boolean searchLoading;

    // Queue & playback state
    private final Object queueLock = new Object();
    private List<NetEaseModels.Track> queue = Collections.emptyList();
    private int queueIndex = -1;
    private int[] shuffleOrder = new int[0];
    private int shuffleCursor = -1;

    private volatile NetEaseModels.PlayMode playMode = NetEaseModels.PlayMode.ORDER;
    private volatile NetEaseModels.Track currentTrack;
    private volatile List<NetEaseModels.LyricLine> currentLyrics = Collections.emptyList();
    private volatile boolean trackLoading;
    private volatile String statusBanner = "";

    private NetEasePlayerManager() {
        audio.setOnTrackFinished(this::handleTrackFinished);
    }

    public synchronized void setConfigDirOverrideForTest(File dir) {
        this.configDirOverrideForTest = dir;
        this.initialized = false;
    }

    public synchronized void ensureInitialized() {
        if (initialized) return;
        initialized = true;
        loadSessionFile();
        if (api.hasAuthCookie()) {
            sessionRestoring = true;
            ioPool.submit(() -> {
                try {
                    NetEaseModels.UserProfile prof = api.fetchCurrentAccount();
                    if (prof != null) {
                        currentUser = prof;
                        saveSessionFile();
                        refreshUserLibrary();
                    } else {
                        currentUser = null;
                        api.clearSession();
                        saveSessionFile();
                    }
                } catch (Throwable ignored) {
                    // Keep cached profile offline until network returns
                } finally {
                    sessionRestoring = false;
                }
            });
        }
    }

    // ==================== Accessors ====================

    public NetEaseApi getApi() { return api; }
    public NetEaseModels.UserProfile getCurrentUser() { return currentUser; }
    public boolean isLoggedIn() { return currentUser != null; }
    public boolean isSessionRestoring() { return sessionRestoring; }
    public QrMatrix getQrMatrix() { return qrMatrix; }
    public String getQrStatusMessage() { return qrStatusMessage; }
    public int getQrStatusCode() { return qrStatusCode; }
    public String getQrScannedNickname() { return qrScannedNickname; }
    public boolean isQrLoading() { return qrLoading; }
    public List<NetEaseModels.Playlist> getUserPlaylists() { return userPlaylists; }
    public boolean isPlaylistsLoading() { return playlistsLoading; }
    public List<NetEaseModels.Track> getDailyTracks() { return dailyTracks; }
    public boolean isDailyLoading() { return dailyLoading; }
    public long getActivePlaylistId() { return activePlaylistId; }
    public String getActivePlaylistName() { return activePlaylistName; }
    public String getActivePlaylistCover() { return activePlaylistCover; }
    public List<NetEaseModels.Track> getActivePlaylistTracks() { return activePlaylistTracks; }
    public boolean isPlaylistTracksLoading() { return playlistTracksLoading; }
    public String getLastSearchQuery() { return lastSearchQuery; }
    public List<NetEaseModels.Track> getSearchResults() { return searchResults; }
    public boolean isSearchLoading() { return searchLoading; }
    public NetEaseModels.PlayMode getPlayMode() { return playMode; }
    public NetEaseModels.Track getCurrentTrack() { return currentTrack; }
    public boolean isTrackLoading() { return trackLoading; }
    public String getStatusBanner() { return statusBanner; }
    public boolean isPlaying() { return audio.isPlaying(); }
    public boolean isPaused() { return audio.isPaused(); }
    public long getPositionMs() { return audio.getPositionMs(); }
    public long getDurationMs() {
        long d = audio.getDurationMs();
        if (d > 0) return d;
        NetEaseModels.Track cur = currentTrack;
        return cur != null ? cur.durationMs : 0L;
    }
    public float getVolume() { return audio.getVolume(); }

    public String getCurrentLyricLine() {
        return NetEaseModels.activeLyric(currentLyrics, audio.getPositionMs());
    }

    public List<NetEaseModels.LyricLine> getCurrentLyrics() {
        return currentLyrics;
    }

    public List<NetEaseModels.Track> getQueueSnapshot() {
        synchronized (queueLock) {
            return new ArrayList<>(queue);
        }
    }

    public int getQueueIndex() {
        synchronized (queueLock) {
            return queueIndex;
        }
    }

    // ==================== QR & Cookie Login ====================

    public void startQrLogin() {
        stopQrPolling();
        qrLoading = true;
        qrMatrix = null;
        qrScannedNickname = "";
        qrStatusCode = 0;
        qrStatusMessage = ClientLanguage.ui("Generating QR code...");
        ioPool.submit(() -> {
            try {
                String key = api.createQrKey();
                QrMatrix mat = QrMatrix.encode(NetEaseApi.qrLoginUrl(key));
                qrUnikey = key;
                qrMatrix = mat;
                qrStatusCode = 801;
                qrStatusMessage = ClientLanguage.ui("Scan with NetEase Cloud Music app");
                qrLoading = false;
                scheduleQrPoll(key);
            } catch (Throwable t) {
                qrLoading = false;
                qrStatusCode = -1;
                qrStatusMessage = ClientLanguage.ui("Network error") + ": " + t.getMessage();
            }
        });
    }

    private synchronized void scheduleQrPoll(final String key) {
        stopQrPolling();
        qrPollTask = qrPoller.scheduleWithFixedDelay(() -> {
            try {
                if (!key.equals(qrUnikey)) return;
                NetEaseModels.QrCheckResult r = api.checkQrLogin(key);
                qrStatusCode = r.code;
                if (r.code == 800) {
                    qrStatusMessage = ClientLanguage.ui("QR expired, click to refresh");
                    stopQrPolling();
                } else if (r.code == 801) {
                    qrStatusMessage = ClientLanguage.ui("Scan with NetEase Cloud Music app");
                } else if (r.code == 802) {
                    qrScannedNickname = r.nickname;
                    qrStatusMessage = ClientLanguage.ui("Scanned! Confirm login on phone")
                            + (r.nickname.isEmpty() ? "" : (" (" + r.nickname + ")"));
                } else if (r.code == 803) {
                    stopQrPolling();
                    qrStatusMessage = ClientLanguage.ui("Login successful!");
                    NetEaseModels.UserProfile prof = api.fetchCurrentAccount();
                    if (prof != null) {
                        currentUser = prof;
                        saveSessionFile();
                        refreshUserLibrary();
                        notifyUser(ClientLanguage.ui("NetEase Music"),
                                ClientLanguage.ui("Logged in as") + " " + prof.nickname, NotificationType.SUCCESS);
                    }
                }
            } catch (Throwable ignored) {
            }
        }, 1800L, 2000L, TimeUnit.MILLISECONDS);
    }

    public synchronized void stopQrPolling() {
        if (qrPollTask != null) {
            qrPollTask.cancel(false);
            qrPollTask = null;
        }
    }

    /** Logs in using a user-pasted {@code MUSIC_U} token or browser Cookie header. */
    public void loginWithCookie(String rawCookie, Runnable onDone) {
        stopQrPolling();
        if (rawCookie == null || rawCookie.trim().isEmpty()) {
            qrStatusMessage = ClientLanguage.ui("Please paste MUSIC_U cookie first");
            if (onDone != null) onDone.run();
            return;
        }
        qrLoading = true;
        qrStatusMessage = ClientLanguage.ui("Verifying session...");
        ioPool.submit(() -> {
            try {
                api.importCookieString(rawCookie);
                NetEaseModels.UserProfile prof = api.fetchCurrentAccount();
                if (prof != null) {
                    currentUser = prof;
                    qrStatusCode = 803;
                    qrStatusMessage = ClientLanguage.ui("Login successful!");
                    saveSessionFile();
                    refreshUserLibrary();
                    notifyUser(ClientLanguage.ui("NetEase Music"),
                            ClientLanguage.ui("Logged in as") + " " + prof.nickname, NotificationType.SUCCESS);
                } else {
                    api.clearSession();
                    qrStatusCode = -1;
                    qrStatusMessage = ClientLanguage.ui("Invalid or expired cookie");
                }
            } catch (Throwable t) {
                api.clearSession();
                qrStatusCode = -1;
                qrStatusMessage = ClientLanguage.ui("Login failed") + ": " + t.getMessage();
            } finally {
                qrLoading = false;
                if (onDone != null) onDone.run();
            }
        });
    }

    public void logout() {
        stopQrPolling();
        currentUser = null;
        api.clearSession();
        userPlaylists = Collections.emptyList();
        dailyTracks = Collections.emptyList();
        activePlaylistId = -1L;
        activePlaylistName = "";
        activePlaylistCover = "";
        activePlaylistTracks = Collections.emptyList();
        saveSessionFile();
        statusBanner = ClientLanguage.ui("Signed out");
    }

    // ==================== Playlists & Search ====================

    public void refreshUserLibrary() {
        NetEaseModels.UserProfile user = currentUser;
        if (user == null) return;
        playlistsLoading = true;
        dailyLoading = true;
        ioPool.submit(() -> {
            try {
                List<NetEaseModels.Playlist> lists = api.fetchUserPlaylists(user.userId);
                userPlaylists = lists;
                if (!lists.isEmpty() && activePlaylistId < 0L) {
                    openPlaylist(lists.get(0));
                }
            } catch (Throwable t) {
                statusBanner = ClientLanguage.ui("Failed to load playlists") + ": " + t.getMessage();
            } finally {
                playlistsLoading = false;
            }
        });
        ioPool.submit(() -> {
            try {
                dailyTracks = api.fetchDailyRecommend();
            } catch (Throwable ignored) {
                dailyTracks = Collections.emptyList();
            } finally {
                dailyLoading = false;
            }
        });
    }

    public void openPlaylist(NetEaseModels.Playlist pl) {
        if (pl == null) return;
        activePlaylistId = pl.id;
        activePlaylistName = pl.name;
        activePlaylistCover = pl.coverUrl;
        playlistTracksLoading = true;
        final long pid = pl.id;
        ioPool.submit(() -> {
            try {
                List<NetEaseModels.Track> tracks = api.fetchPlaylistTracks(pid);
                if (activePlaylistId == pid) {
                    activePlaylistTracks = tracks;
                }
            } catch (Throwable t) {
                if (activePlaylistId == pid) {
                    statusBanner = ClientLanguage.ui("Failed to load tracks") + ": " + t.getMessage();
                }
            } finally {
                if (activePlaylistId == pid) {
                    playlistTracksLoading = false;
                }
            }
        });
    }

    public void search(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) return;
        final String q = keyword.trim();
        lastSearchQuery = q;
        searchLoading = true;
        statusBanner = "";
        ioPool.submit(() -> {
            try {
                List<NetEaseModels.Track> found = api.searchSongs(q, 35);
                if (q.equals(lastSearchQuery)) {
                    searchResults = found;
                    if (found.isEmpty()) {
                        statusBanner = ClientLanguage.ui("No songs found");
                    }
                }
            } catch (Throwable t) {
                if (q.equals(lastSearchQuery)) {
                    statusBanner = ClientLanguage.ui("Search failed") + ": " + t.getMessage();
                }
            } finally {
                if (q.equals(lastSearchQuery)) {
                    searchLoading = false;
                }
            }
        });
    }

    // ==================== Queue & Playback Controls ====================

    public void setPlayMode(NetEaseModels.PlayMode mode) {
        if (mode == null) return;
        this.playMode = mode;
        synchronized (queueLock) {
            if (mode == NetEaseModels.PlayMode.SHUFFLE && !queue.isEmpty()) {
                rebuildShuffleOrder(queueIndex);
            }
        }
        saveSessionFile();
    }

    public void cyclePlayMode() {
        setPlayMode(playMode.next());
    }

    /** Sets the active queue and begins playing {@code startIndex}. */
    public void playFromList(List<NetEaseModels.Track> list, int startIndex) {
        if (list == null || list.isEmpty()) return;
        int idx = Math.max(0, Math.min(list.size() - 1, startIndex));
        NetEaseModels.Track chosen;
        synchronized (queueLock) {
            queue = new ArrayList<>(list);
            queueIndex = idx;
            rebuildShuffleOrder(idx);
            chosen = queue.get(idx);
        }
        startTrackAsync(chosen);
    }

    /** Pure queue index step (exposed package-privately / publicly for unit tests). */
    public void setQueueForTest(List<NetEaseModels.Track> list, int startIndex) {
        synchronized (queueLock) {
            queue = new ArrayList<>(list);
            queueIndex = Math.max(0, Math.min(list.size() - 1, startIndex));
            rebuildShuffleOrder(queueIndex);
            currentTrack = queue.isEmpty() ? null : queue.get(queueIndex);
        }
    }

    /** Advances index according to {@link #playMode} and returns the next track without starting I/O. */
    public NetEaseModels.Track computeNextTrack(boolean autoAdvance) {
        synchronized (queueLock) {
            int n = queue.size();
            if (n == 0) return null;
            if (autoAdvance && playMode == NetEaseModels.PlayMode.REPEAT_ONE) {
                return queue.get(Math.max(0, queueIndex));
            }
            if (playMode == NetEaseModels.PlayMode.SHUFFLE) {
                if (shuffleOrder.length != n) rebuildShuffleOrder(queueIndex);
                shuffleCursor++;
                if (shuffleCursor >= n) {
                    int lastIdx = queueIndex;
                    rebuildShuffleOrder(-1);
                    // Avoid repeating the exact same song across shuffle cycle boundary when n > 1
                    if (n > 1 && shuffleOrder[0] == lastIdx) {
                        int tmp = shuffleOrder[0];
                        shuffleOrder[0] = shuffleOrder[n - 1];
                        shuffleOrder[n - 1] = tmp;
                    }
                    shuffleCursor = 0;
                }
                queueIndex = shuffleOrder[shuffleCursor];
            } else {
                queueIndex = (queueIndex + 1) % n;
            }
            currentTrack = queue.get(queueIndex);
            return currentTrack;
        }
    }

    public NetEaseModels.Track computePrevTrack() {
        synchronized (queueLock) {
            int n = queue.size();
            if (n == 0) return null;
            if (playMode == NetEaseModels.PlayMode.SHUFFLE) {
                if (shuffleOrder.length != n) rebuildShuffleOrder(queueIndex);
                shuffleCursor = (shuffleCursor - 1 + n) % n;
                queueIndex = shuffleOrder[shuffleCursor];
            } else {
                queueIndex = (queueIndex - 1 + n) % n;
            }
            currentTrack = queue.get(queueIndex);
            return currentTrack;
        }
    }

    private void rebuildShuffleOrder(int anchorIndex) {
        int n = queue.size();
        shuffleOrder = new int[n];
        for (int i = 0; i < n; i++) shuffleOrder[i] = i;
        for (int i = n - 1; i > 0; i--) {
            int j = shuffleRng.nextInt(i + 1);
            int tmp = shuffleOrder[i];
            shuffleOrder[i] = shuffleOrder[j];
            shuffleOrder[j] = tmp;
        }
        if (anchorIndex >= 0 && anchorIndex < n) {
            for (int i = 0; i < n; i++) {
                if (shuffleOrder[i] == anchorIndex) {
                    shuffleOrder[i] = shuffleOrder[0];
                    shuffleOrder[0] = anchorIndex;
                    break;
                }
            }
            shuffleCursor = 0;
        } else {
            shuffleCursor = 0;
        }
    }

    public void nextTrack() {
        NetEaseModels.Track next = computeNextTrack(false);
        if (next != null) startTrackAsync(next);
    }

    public void prevTrack() {
        // Standard player UX: if past 4s, restart current song first; otherwise go to previous
        if (audio.getPositionMs() > 4000L && currentTrack != null) {
            audio.seekMs(0L);
            return;
        }
        NetEaseModels.Track prev = computePrevTrack();
        if (prev != null) startTrackAsync(prev);
    }

    public void togglePlayPause() {
        if (currentTrack == null) {
            if (!activePlaylistTracks.isEmpty()) playFromList(activePlaylistTracks, 0);
            else if (!searchResults.isEmpty()) playFromList(searchResults, 0);
            return;
        }
        if (audio.isLoaded()) {
            audio.togglePause();
        } else {
            startTrackAsync(currentTrack);
        }
    }

    public void seekFraction(float frac01) {
        long dur = getDurationMs();
        if (dur <= 0L) return;
        long target = (long) (Math.max(0f, Math.min(1f, frac01)) * dur);
        audio.seekMs(target);
    }

    public void setVolume(float vol01) {
        audio.setVolume(vol01);
        saveSessionFile();
    }

    public void stopPlayback() {
        loadSeq.incrementAndGet();
        audio.stop();
        trackLoading = false;
    }

    private void handleTrackFinished() {
        NetEaseModels.Track next = computeNextTrack(true);
        if (next != null) {
            startTrackAsync(next);
        }
    }

    private void startTrackAsync(final NetEaseModels.Track track) {
        final int ticket = loadSeq.incrementAndGet();
        currentTrack = track;
        currentLyrics = Collections.emptyList();
        trackLoading = true;
        statusBanner = "";

        // Load lyrics concurrently
        ioPool.submit(() -> {
            List<NetEaseModels.LyricLine> lrc = api.fetchLyrics(track.id);
            if (loadSeq.get() == ticket) {
                currentLyrics = lrc;
            }
        });

        // Resolve stream URL & download sanitized MP3 into rotating local cache
        ioPool.submit(() -> {
            try {
                NetEaseModels.TrackUrlResult urlRes = api.fetchTrackUrl(track.id);
                if (loadSeq.get() != ticket) return;
                if (urlRes == null || urlRes.url.isEmpty()) {
                    trackLoading = false;
                    statusBanner = ClientLanguage.ui("Song unavailable (VIP or copyright restricted)");
                    notifyUser(track.name, statusBanner, NotificationType.WARNING);
                    return;
                }

                String ext = urlRes.type.toLowerCase();
                if (!ext.equals("mp3") && !ext.equals("m4a") && !ext.equals("wav") && !ext.equals("flac")) {
                    ext = "mp3";
                }
                File cacheFile = new File(getCacheDir(), "track_" + track.id + "." + ext);
                if (!cacheFile.isFile() || cacheFile.length() < 4096L) {
                    byte[] raw = downloadBytes(urlRes.url);
                    if (loadSeq.get() != ticket) return;
                    WinMciAudioBackend.writeSanitizedAudio(raw, cacheFile, "mp3".equals(ext));
                    pruneCacheDir();
                }

                if (loadSeq.get() != ticket) return;
                audio.playFile(cacheFile, track.durationMs);
                trackLoading = false;
                if (urlRes.isTrial) {
                    statusBanner = ClientLanguage.ui("Playing preview (VIP required for full song)");
                } else {
                    statusBanner = "";
                }
                cn.sux1ng.client.mod.mods.draw.LogoMod.pulseMusicSwitch();
                notifyTrackChange(track.name, track.artists);
            } catch (Throwable t) {
                if (loadSeq.get() == ticket) {
                    trackLoading = false;
                    statusBanner = ClientLanguage.ui("Playback failed") + ": " + t.getMessage();
                }
            }
        });
    }

    private static byte[] downloadBytes(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.setRequestProperty("Referer", "https://music.163.com/");
        try (InputStream is = conn.getInputStream(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = is.read(buf)) != -1) baos.write(buf, 0, r);
            return baos.toByteArray();
        } finally {
            conn.disconnect();
        }
    }

    private void pruneCacheDir() {
        File dir = getCacheDir();
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_CACHE_FILES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < files.length - MAX_CACHE_FILES; i++) {
            files[i].delete();
        }
    }

    private File getBaseDir() {
        if (configDirOverrideForTest != null) return configDirOverrideForTest;
        Minecraft mc = Minecraft.getMinecraft();
        File root = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
        return new File(root, "MeowClient");
    }

    private File getSessionFile() {
        File cfg = new File(getBaseDir(), "config");
        if (!cfg.exists()) cfg.mkdirs();
        return new File(cfg, "netease_music.json");
    }

    private File getCacheDir() {
        File cache = new File(getBaseDir(), "music_cache");
        if (!cache.exists()) cache.mkdirs();
        return cache;
    }

    private synchronized void saveSessionFile() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("cookie", api.hasAuthCookie() ? api.exportCookieString() : "");
            o.addProperty("volume", audio.getVolume());
            o.addProperty("playMode", playMode.name());
            NetEaseModels.UserProfile u = currentUser;
            if (u != null) {
                o.addProperty("userId", u.userId);
                o.addProperty("nickname", u.nickname);
                o.addProperty("avatarUrl", u.avatarUrl);
                o.addProperty("vipType", u.vipType);
            }
            Files.write(getSessionFile().toPath(), GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    private synchronized void loadSessionFile() {
        try {
            File f = getSessionFile();
            if (!f.isFile()) return;
            String txt = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            JsonObject o = new JsonParser().parse(txt).getAsJsonObject();
            if (o.has("volume")) audio.setVolume(o.get("volume").getAsFloat());
            if (o.has("playMode")) playMode = NetEaseModels.PlayMode.fromName(o.get("playMode").getAsString());
            if (o.has("cookie")) {
                String c = o.get("cookie").getAsString();
                if (c != null && !c.trim().isEmpty()) {
                    api.importCookieString(c);
                    if (o.has("userId") && o.get("userId").getAsLong() > 0L) {
                        currentUser = new NetEaseModels.UserProfile(
                                o.get("userId").getAsLong(),
                                o.has("nickname") ? o.get("nickname").getAsString() : "",
                                o.has("avatarUrl") ? o.get("avatarUrl").getAsString() : "",
                                o.has("vipType") ? o.get("vipType").getAsInt() : 0);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void notifyUser(String title, String body, NotificationType type) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            NotificationManager.show(title, body, type);
        }
    }

    private static void notifyTrackChange(String title, String body) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            // Avoid overwriting the live Dynamic Island music pill with a plain event toast
            boolean mirrorToIsland = !cn.sux1ng.client.mod.mods.draw.LogoMod.isMusicIslandActive();
            NotificationManager.show(title, body, NotificationType.INFO, mirrorToIsland);
        }
    }
}
