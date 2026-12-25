package cn.sux1ng.client.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Direct HTTPS client for NetEase Cloud Music's official {@code weapi} endpoints.
 * Handles QR code login, cookie session management, user playlists, daily recommendations,
 * full-catalog search, authenticated stream URL resolution, and LRC lyric fetching.
 */
public final class NetEaseApi {
    private static final String BASE = "https://music.163.com";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;

    private final Map<String, String> cookies = new LinkedHashMap<>();

    public NetEaseApi() {
        cookies.put("os", "pc");
        cookies.put("appver", "2.9.7");
    }

    public synchronized void clearSession() {
        cookies.clear();
        cookies.put("os", "pc");
        cookies.put("appver", "2.9.7");
    }

    /**
     * Imports either a full Cookie string ({@code MUSIC_U=...; __csrf=...}) or a bare
     * {@code MUSIC_U} token value pasted by the user.
     */
    public synchronized void importCookieString(String raw) {
        clearSession();
        if (raw == null) return;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return;
        if (!trimmed.contains("=")) {
            cookies.put("MUSIC_U", trimmed);
            return;
        }
        String[] parts = trimmed.split(";");
        for (String part : parts) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0) {
                String k = p.substring(0, eq).trim();
                String v = p.substring(eq + 1).trim();
                if (!k.isEmpty() && !v.isEmpty()) {
                    cookies.put(k, v);
                }
            }
        }
    }

    public synchronized String exportCookieString() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    public synchronized boolean hasAuthCookie() {
        String u = cookies.get("MUSIC_U");
        return u != null && !u.trim().isEmpty();
    }

    public synchronized String csrfToken() {
        String t = cookies.get("__csrf");
        return t == null ? "" : t;
    }

    /** Step 1 of QR code login: generate a fresh {@code unikey}. */
    public String createQrKey() throws IOException {
        JsonObject req = new JsonObject();
        req.addProperty("type", 1);
        JsonObject resp = postWeapi("/weapi/login/qrcode/unikey", req, false);
        String key = str(resp, "unikey");
        if (key.isEmpty()) {
            throw new IOException("Failed to create NetEase QR key (code=" + intVal(resp, "code", -1) + ")");
        }
        return key;
    }

    /** Returns the official mobile-scannable login URL encoded into the QR code. */
    public static String qrLoginUrl(String unikey) {
        return "https://music.163.com/login?codekey=" + unikey;
    }

    /** Step 2 of QR code login: poll status (800 expired, 801 waiting, 802 scanned, 803 logged in). */
    public NetEaseModels.QrCheckResult checkQrLogin(String unikey) throws IOException {
        JsonObject req = new JsonObject();
        req.addProperty("type", 1);
        req.addProperty("key", unikey);
        JsonObject resp = postWeapi("/weapi/login/qrcode/client/login", req, true);
        int code = intVal(resp, "code", -1);
        String msg = str(resp, "message");
        String nick = str(resp, "nickname");
        String avatar = str(resp, "avatarUrl");
        String cookieStr = code == 803 ? exportCookieString() : "";
        return new NetEaseModels.QrCheckResult(code, msg, nick, avatar, cookieStr);
    }

    /** Verifies active session cookies and returns the logged-in user's profile, or {@code null}. */
    public NetEaseModels.UserProfile fetchCurrentAccount() throws IOException {
        JsonObject resp = postWeapi("/weapi/nuser/account/get", new JsonObject(), false);
        if (resp == null || !resp.has("profile") || !resp.get("profile").isJsonObject()) {
            return null;
        }
        JsonObject p = resp.getAsJsonObject("profile");
        long uid = longVal(p, "userId", 0L);
        if (uid <= 0L) return null;
        int vip = intVal(p, "vipType", 0);
        if (vip == 0 && resp.has("account") && resp.get("account").isJsonObject()) {
            vip = intVal(resp.getAsJsonObject("account"), "vipType", 0);
        }
        return new NetEaseModels.UserProfile(uid, str(p, "nickname"), str(p, "avatarUrl"), vip);
    }

    /** Fetches the user's created and subscribed playlists (including "我喜欢的音乐"). */
    public List<NetEaseModels.Playlist> fetchUserPlaylists(long uid) throws IOException {
        JsonObject req = new JsonObject();
        req.addProperty("uid", uid);
        req.addProperty("limit", 60);
        req.addProperty("offset", 0);
        req.addProperty("includeVideo", true);
        JsonObject resp = postWeapi("/weapi/user/playlist", req, false);
        List<NetEaseModels.Playlist> out = new ArrayList<>();
        if (resp != null && resp.has("playlist") && resp.get("playlist").isJsonArray()) {
            JsonArray arr = resp.getAsJsonArray("playlist");
            for (int i = 0; i < arr.size(); i++) {
                if (!arr.get(i).isJsonObject()) continue;
                JsonObject o = arr.get(i).getAsJsonObject();
                long id = longVal(o, "id", 0L);
                if (id <= 0L) continue;
                String creator = "";
                long creatorId = 0L;
                if (o.has("creator") && o.get("creator").isJsonObject()) {
                    JsonObject c = o.getAsJsonObject("creator");
                    creator = str(c, "nickname");
                    creatorId = longVal(c, "userId", 0L);
                }
                out.add(new NetEaseModels.Playlist(
                        id,
                        str(o, "name"),
                        httpsUrl(str(o, "coverImgUrl")),
                        intVal(o, "trackCount", 0),
                        creator,
                        creatorId == uid));
            }
        }
        return out;
    }

    /** Fetches tracks inside a playlist (up to 300 songs via batched {@code song/detail} expansion). */
    public List<NetEaseModels.Track> fetchPlaylistTracks(long playlistId) throws IOException {
        JsonObject req = new JsonObject();
        req.addProperty("id", playlistId);
        req.addProperty("n", 1000);
        req.addProperty("s", 0);
        JsonObject resp = postWeapi("/weapi/v6/playlist/detail", req, false);
        if (resp == null || !resp.has("playlist") || !resp.get("playlist").isJsonObject()) {
            return Collections.emptyList();
        }
        JsonObject pl = resp.getAsJsonObject("playlist");
        List<NetEaseModels.Track> initial = new ArrayList<>();
        if (pl.has("tracks") && pl.get("tracks").isJsonArray()) {
            parseTrackArray(pl.getAsJsonArray("tracks"), initial);
        }

        // If trackIds has more songs than inline tracks, expand up to 300 tracks via v3/song/detail
        List<Long> allIds = new ArrayList<>();
        if (pl.has("trackIds") && pl.get("trackIds").isJsonArray()) {
            JsonArray ids = pl.getAsJsonArray("trackIds");
            int cap = Math.min(ids.size(), 300);
            for (int i = 0; i < cap; i++) {
                if (ids.get(i).isJsonObject()) {
                    long tid = longVal(ids.get(i).getAsJsonObject(), "id", 0L);
                    if (tid > 0L) allIds.add(tid);
                }
            }
        }
        if (allIds.size() <= initial.size() || allIds.isEmpty()) {
            return initial;
        }

        List<NetEaseModels.Track> full = new ArrayList<>(allIds.size());
        for (int start = 0; start < allIds.size(); start += 100) {
            int end = Math.min(allIds.size(), start + 100);
            List<NetEaseModels.Track> batch = fetchSongDetails(allIds.subList(start, end));
            full.addAll(batch);
        }
        return full.isEmpty() ? initial : full;
    }

    private List<NetEaseModels.Track> fetchSongDetails(List<Long> ids) throws IOException {
        if (ids.isEmpty()) return Collections.emptyList();
        StringBuilder cBuilder = new StringBuilder("[");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) cBuilder.append(',');
            cBuilder.append("{\"id\":").append(ids.get(i)).append('}');
        }
        cBuilder.append(']');
        JsonObject req = new JsonObject();
        req.addProperty("c", cBuilder.toString());
        JsonObject resp = postWeapi("/weapi/v3/song/detail", req, false);
        List<NetEaseModels.Track> out = new ArrayList<>(ids.size());
        if (resp != null && resp.has("songs") && resp.get("songs").isJsonArray()) {
            parseTrackArray(resp.getAsJsonArray("songs"), out);
        }
        return out;
    }

    /** Fetches the logged-in user's personalized Daily Recommended songs. */
    public List<NetEaseModels.Track> fetchDailyRecommend() throws IOException {
        JsonObject resp = postWeapi("/weapi/v3/discovery/recommend/songs", new JsonObject(), false);
        List<NetEaseModels.Track> out = new ArrayList<>();
        if (resp != null && resp.has("data") && resp.get("data").isJsonObject()) {
            JsonObject data = resp.getAsJsonObject("data");
            if (data.has("dailySongs") && data.get("dailySongs").isJsonArray()) {
                parseTrackArray(data.getAsJsonArray("dailySongs"), out);
            }
        }
        return out;
    }

    /** Searches the NetEase Cloud Music catalog by song name, artist, or album. */
    public List<NetEaseModels.Track> searchSongs(String keyword, int limit) throws IOException {
        if (keyword == null || keyword.trim().isEmpty()) return Collections.emptyList();
        JsonObject req = new JsonObject();
        req.addProperty("s", keyword.trim());
        req.addProperty("type", 1);
        req.addProperty("limit", Math.max(1, Math.min(50, limit)));
        req.addProperty("offset", 0);
        req.addProperty("total", true);

        JsonObject resp = postWeapi("/weapi/cloudsearch/get/web", req, false);
        List<NetEaseModels.Track> out = extractSearchSongs(resp);
        if (!out.isEmpty()) return out;

        // Fallback to classic search endpoint if cloudsearch returned empty
        JsonObject fallback = postWeapi("/weapi/search/get", req, false);
        return extractSearchSongs(fallback);
    }

    private static List<NetEaseModels.Track> extractSearchSongs(JsonObject resp) {
        List<NetEaseModels.Track> out = new ArrayList<>();
        if (resp != null && resp.has("result") && resp.get("result").isJsonObject()) {
            JsonObject res = resp.getAsJsonObject("result");
            if (res.has("songs") && res.get("songs").isJsonArray()) {
                parseTrackArray(res.getAsJsonArray("songs"), out);
            }
        }
        return out;
    }

    /**
     * Resolves a playable MP3 stream URL for {@code songId} using the active user's cookies.
     * Requests {@code higher} (320k/192k mp3) first, falling back gracefully to {@code standard}.
     */
    public NetEaseModels.TrackUrlResult fetchTrackUrl(long songId) throws IOException {
        NetEaseModels.TrackUrlResult res = requestTrackUrl(songId, "higher");
        if (res != null && !res.url.isEmpty()) return res;
        res = requestTrackUrl(songId, "standard");
        if (res != null && !res.url.isEmpty()) return res;
        return new NetEaseModels.TrackUrlResult("", 0, false, "mp3");
    }

    private NetEaseModels.TrackUrlResult requestTrackUrl(long songId, String level) throws IOException {
        JsonObject req = new JsonObject();
        req.addProperty("ids", "[" + songId + "]");
        req.addProperty("level", level);
        req.addProperty("encodeType", "mp3");
        JsonObject resp = postWeapi("/weapi/song/enhance/player/url/v1", req, false);
        if (resp != null && resp.has("data") && resp.get("data").isJsonArray()) {
            JsonArray arr = resp.getAsJsonArray("data");
            if (arr.size() > 0 && arr.get(0).isJsonObject()) {
                JsonObject item = arr.get(0).getAsJsonObject();
                String url = httpsUrl(str(item, "url"));
                int br = intVal(item, "br", 0);
                String type = str(item, "type");
                boolean trial = item.has("freeTrialInfo") && item.get("freeTrialInfo").isJsonObject();
                return new NetEaseModels.TrackUrlResult(url, br, trial, type.isEmpty() ? "mp3" : type);
            }
        }
        return null;
    }

    /** Fetches timed LRC lyrics for a track. */
    public List<NetEaseModels.LyricLine> fetchLyrics(long songId) {
        try {
            JsonObject req = new JsonObject();
            req.addProperty("id", songId);
            req.addProperty("lv", -1);
            req.addProperty("tv", -1);
            JsonObject resp = postWeapi("/weapi/song/lyric", req, false);
            if (resp != null && resp.has("lrc") && resp.get("lrc").isJsonObject()) {
                String raw = str(resp.getAsJsonObject("lrc"), "lyric");
                return NetEaseModels.parseLrc(raw);
            }
        } catch (Throwable ignored) {
        }
        return Collections.emptyList();
    }

    // ==================== Transport & Parsing ====================

    private JsonObject postWeapi(String path, JsonObject payload, boolean saveCookies) throws IOException {
        String csrf = csrfToken();
        if (!payload.has("csrf_token")) {
            payload.addProperty("csrf_token", csrf);
        }
        NetEaseCrypto.WeapiPayload enc = NetEaseCrypto.encryptWeapi(payload.toString());
        String body = "params=" + URLEncoder.encode(enc.params, "UTF-8")
                + "&encSecKey=" + URLEncoder.encode(enc.encSecKey, "UTF-8");

        String fullUrl = BASE + path + (csrf.isEmpty() ? "" : ("?csrf_token=" + URLEncoder.encode(csrf, "UTF-8")));
        HttpURLConnection conn = (HttpURLConnection) new URL(fullUrl).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setDoOutput(true);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Referer", "https://music.163.com/");
        conn.setRequestProperty("Origin", "https://music.163.com");
        conn.setRequestProperty("Accept", "*/*");
        conn.setRequestProperty("Accept-Encoding", "gzip");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setRequestProperty("Cookie", exportCookieString());

        byte[] outBytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(outBytes.length);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(outBytes);
        }

        int status = conn.getResponseCode();
        if (saveCookies) {
            mergeResponseCookies(conn);
        }

        InputStream rawIn = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (rawIn == null) {
            throw new IOException("Empty HTTP response (status=" + status + ") from " + path);
        }
        String text = readStreamText(rawIn, conn.getContentEncoding());
        conn.disconnect();

        JsonElement parsed = new JsonParser().parse(text);
        return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
    }

    private synchronized void mergeResponseCookies(HttpURLConnection conn) {
        Map<String, List<String>> headers = conn.getHeaderFields();
        if (headers == null) return;
        for (Map.Entry<String, List<String>> h : headers.entrySet()) {
            if (h.getKey() == null || !h.getKey().equalsIgnoreCase("Set-Cookie") || h.getValue() == null) continue;
            for (String sc : h.getValue()) {
                if (sc == null) continue;
                int semi = sc.indexOf(';');
                String pair = semi >= 0 ? sc.substring(0, semi) : sc;
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    String k = pair.substring(0, eq).trim();
                    String v = pair.substring(eq + 1).trim();
                    if (!k.isEmpty() && !v.isEmpty()) {
                        cookies.put(k, v);
                    }
                }
            }
        }
    }

    private static String readStreamText(InputStream in, String encoding) throws IOException {
        InputStream stream = (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip"))
                ? new GZIPInputStream(in)
                : in;
        try (InputStream s = stream; ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = s.read(buf)) != -1) baos.write(buf, 0, r);
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void parseTrackArray(JsonArray arr, List<NetEaseModels.Track> out) {
        for (int i = 0; i < arr.size(); i++) {
            if (!arr.get(i).isJsonObject()) continue;
            JsonObject o = arr.get(i).getAsJsonObject();
            long id = longVal(o, "id", 0L);
            if (id <= 0L) continue;
            String name = str(o, "name");

            // Artists appear under "ar" (v3/cloudsearch) or "artists" (legacy search)
            StringBuilder artists = new StringBuilder();
            JsonArray ar = o.has("ar") && o.get("ar").isJsonArray()
                    ? o.getAsJsonArray("ar")
                    : (o.has("artists") && o.get("artists").isJsonArray() ? o.getAsJsonArray("artists") : null);
            if (ar != null) {
                for (int j = 0; j < ar.size(); j++) {
                    if (!ar.get(j).isJsonObject()) continue;
                    String an = str(ar.get(j).getAsJsonObject(), "name");
                    if (!an.isEmpty()) {
                        if (artists.length() > 0) artists.append(" / ");
                        artists.append(an);
                    }
                }
            }

            // Album appears under "al" or "album"
            String albumName = "";
            String cover = "";
            JsonObject al = o.has("al") && o.get("al").isJsonObject()
                    ? o.getAsJsonObject("al")
                    : (o.has("album") && o.get("album").isJsonObject() ? o.getAsJsonObject("album") : null);
            if (al != null) {
                albumName = str(al, "name");
                cover = httpsUrl(str(al, "picUrl"));
            }

            long dur = longVal(o, "dt", longVal(o, "duration", 0L));
            int fee = intVal(o, "fee", 0);
            boolean vip = (fee == 1 || fee == 4);
            out.add(new NetEaseModels.Track(id, name, artists.toString(), albumName, cover, dur, vip));
        }
    }

    private static String httpsUrl(String url) {
        if (url == null || url.isEmpty()) return "";
        if (url.startsWith("http://")) return "https://" + url.substring(7);
        return url;
    }

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return "";
        try {
            return o.get(key).getAsString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int intVal(JsonObject o, String key, int def) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return def;
        try {
            return o.get(key).getAsInt();
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static long longVal(JsonObject o, String key, long def) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return def;
        try {
            return o.get(key).getAsLong();
        } catch (Throwable ignored) {
            return def;
        }
    }
}
