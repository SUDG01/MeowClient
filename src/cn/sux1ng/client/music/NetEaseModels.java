package cn.sux1ng.client.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable domain models for the built-in NetEase Cloud Music player. */
public final class NetEaseModels {
    private static final Pattern LRC_TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");

    private NetEaseModels() {
    }

    public enum PlayMode {
        ORDER("Order"),
        SHUFFLE("Shuffle"),
        REPEAT_ONE("RepeatOne");

        public final String uiKey;

        PlayMode(String uiKey) {
            this.uiKey = uiKey;
        }

        public PlayMode next() {
            PlayMode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }

        public static PlayMode fromName(String raw) {
            if (raw != null) {
                for (PlayMode m : values()) {
                    if (m.name().equalsIgnoreCase(raw) || m.uiKey.equalsIgnoreCase(raw)) return m;
                }
            }
            return ORDER;
        }
    }

    public static final class UserProfile {
        public final long userId;
        public final String nickname;
        public final String avatarUrl;
        public final int vipType;

        public UserProfile(long userId, String nickname, String avatarUrl, int vipType) {
            this.userId = userId;
            this.nickname = nickname == null ? "" : nickname;
            this.avatarUrl = avatarUrl == null ? "" : avatarUrl;
            this.vipType = vipType;
        }
    }

    public static final class Playlist {
        public final long id;
        public final String name;
        public final String coverUrl;
        public final int trackCount;
        public final String creatorName;
        public final boolean owned;

        public Playlist(long id, String name, String coverUrl, int trackCount, String creatorName, boolean owned) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.coverUrl = coverUrl == null ? "" : coverUrl;
            this.trackCount = Math.max(0, trackCount);
            this.creatorName = creatorName == null ? "" : creatorName;
            this.owned = owned;
        }
    }

    public static final class Track {
        public final long id;
        public final String name;
        public final String artists;
        public final String album;
        public final String coverUrl;
        public final long durationMs;
        public final boolean vipOnly;

        public Track(long id, String name, String artists, String album, String coverUrl, long durationMs, boolean vipOnly) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.artists = artists == null ? "" : artists;
            this.album = album == null ? "" : album;
            this.coverUrl = coverUrl == null ? "" : coverUrl;
            this.durationMs = Math.max(0L, durationMs);
            this.vipOnly = vipOnly;
        }

        public String formattedDuration() {
            return formatTime(durationMs);
        }
    }

    public static final class TrackUrlResult {
        public final String url;
        public final int bitrate;
        public final boolean isTrial;
        public final String type;

        public TrackUrlResult(String url, int bitrate, boolean isTrial, String type) {
            this.url = url == null ? "" : url;
            this.bitrate = bitrate;
            this.isTrial = isTrial;
            this.type = type == null ? "mp3" : type;
        }
    }

    public static final class QrCheckResult {
        public final int code; // 800=expired, 801=waiting, 802=scanned, 803=success
        public final String message;
        public final String nickname;
        public final String avatarUrl;
        public final String mergedCookie;

        public QrCheckResult(int code, String message, String nickname, String avatarUrl, String mergedCookie) {
            this.code = code;
            this.message = message == null ? "" : message;
            this.nickname = nickname == null ? "" : nickname;
            this.avatarUrl = avatarUrl == null ? "" : avatarUrl;
            this.mergedCookie = mergedCookie == null ? "" : mergedCookie;
        }
    }

    public static final class LyricLine {
        public final long timeMs;
        public final String text;

        public LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    public static String formatTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long min = sec / 60L;
        long rem = sec % 60L;
        return String.format("%02d:%02d", min, rem);
    }

    /** Parses standard NetEase LRC text into a sorted list of timed lyric lines. */
    public static List<LyricLine> parseLrc(String rawLrc) {
        if (rawLrc == null || rawLrc.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<LyricLine> out = new ArrayList<>();
        String[] lines = rawLrc.split("\\r?\\n");
        for (String line : lines) {
            Matcher m = LRC_TIME.matcher(line);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long mins = Long.parseLong(m.group(1));
                long secs = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long millis = 0L;
                if (frac != null) {
                    if (frac.length() == 1) millis = Long.parseLong(frac) * 100L;
                    else if (frac.length() == 2) millis = Long.parseLong(frac) * 10L;
                    else millis = Long.parseLong(frac);
                }
                stamps.add(mins * 60_000L + secs * 1000L + millis);
                lastEnd = m.end();
            }
            if (!stamps.isEmpty()) {
                String content = line.substring(lastEnd).trim();
                if (!content.isEmpty()) {
                    for (long t : stamps) {
                        out.add(new LyricLine(t, content));
                    }
                }
            }
        }
        out.sort(Comparator.comparingLong(a -> a.timeMs));
        return out;
    }

    /** Finds the active lyric line at {@code positionMs}, or empty string if none. */
    public static String activeLyric(List<LyricLine> lines, long positionMs) {
        if (lines == null || lines.isEmpty()) return "";
        int lo = 0, hi = lines.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= positionMs) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans >= 0 ? lines.get(ans).text : "";
    }
}
