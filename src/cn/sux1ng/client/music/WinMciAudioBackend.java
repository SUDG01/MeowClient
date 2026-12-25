package cn.sux1ng.client.music;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Windows native MP3/M4A/WAV playback backend powered by {@code winmm.dll} ({@code mciSendStringW})
 * over JNA (bundled with Minecraft 1.8.9). Runs all MCI commands on a single dedicated daemon thread
 * for strict Windows MCI thread affinity, strips oversized ID3v2 headers for 100% MP3 compatibility,
 * and supports instant seek, smooth volume control, pause/resume, and track-end callbacks.
 */
public final class WinMciAudioBackend {
    private static final String ALIAS = "meow_ncm_bgm";

    public interface WinMM extends StdCallLibrary {
        int mciSendStringW(WString command, char[] returnString, int returnLength, Pointer hwndCallback);
        boolean mciGetErrorStringW(int fdwError, char[] lpszErrorText, int cchErrorText);
    }

    private static volatile WinMM winmm;
    private static volatile boolean winmmLoaded;

    private final BlockingQueue<Runnable> commands = new LinkedBlockingQueue<>();
    private final AtomicInteger playGeneration = new AtomicInteger(0);
    private final Thread worker;

    private volatile boolean playing;
    private volatile boolean paused;
    private volatile boolean loaded;
    private volatile long positionMs;
    private volatile long durationMs;
    private volatile float volume = 0.65f;
    private volatile String lastError = "";
    private volatile Runnable onTrackFinished;
    private volatile boolean shutdown;

    private boolean opened;
    private boolean finishedNotified;

    public WinMciAudioBackend() {
        this.worker = new Thread(this::runLoop, "MeowMusic-MCI");
        this.worker.setDaemon(true);
        this.worker.start();
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(this::dispose, "MeowMusic-Shutdown"));
        } catch (Throwable ignored) {
        }
    }

    public static boolean isWindowsAvailable() {
        return loadWinMM() != null;
    }

    private static WinMM loadWinMM() {
        if (winmmLoaded) return winmm;
        synchronized (WinMciAudioBackend.class) {
            if (!winmmLoaded) {
                winmmLoaded = true;
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                if (os.contains("win")) {
                    try {
                        winmm = (WinMM) Native.loadLibrary("winmm", WinMM.class);
                    } catch (Throwable ignored) {
                        winmm = null;
                    }
                }
            }
        }
        return winmm;
    }

    public void setOnTrackFinished(Runnable callback) {
        this.onTrackFinished = callback;
    }

    public boolean isPlaying() {
        return playing && !paused;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isLoaded() {
        return loaded;
    }

    public long getPositionMs() {
        return positionMs;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public float getVolume() {
        return volume;
    }

    public String getLastError() {
        return lastError;
    }

    /**
     * Strips leading ID3v2 metadata/album-art headers from MP3 bytes so Windows MCI {@code mpegvideo}
     * decodes every CBR/VBR 128k–320k stream reliably without choking on large embedded JPEG covers.
     */
    public static byte[] stripId3v2(byte[] raw) {
        if (raw == null || raw.length < 16) return raw;
        int start = 0;
        if (raw[0] == 'I' && raw[1] == 'D' && raw[2] == '3') {
            int size = ((raw[6] & 0x7F) << 21)
                    | ((raw[7] & 0x7F) << 14)
                    | ((raw[8] & 0x7F) << 7)
                    | (raw[9] & 0x7F);
            int footer = (raw[5] & 0x10) != 0 ? 10 : 0;
            start = 10 + size + footer;
            if (start < 0 || start >= raw.length - 4) {
                return raw;
            }
            // Advance to first valid MPEG frame sync (0xFF 0xE0..)
            int scanLimit = Math.min(raw.length - 2, start + 4096);
            for (int i = start; i < scanLimit; i++) {
                if ((raw[i] & 0xFF) == 0xFF && (raw[i + 1] & 0xE0) == 0xE0) {
                    start = i;
                    break;
                }
            }
        }
        return start == 0 ? raw : Arrays.copyOfRange(raw, start, raw.length);
    }

    /** Writes raw MP3 bytes (with ID3v2 stripped) to {@code target} safely. */
    public static void writeSanitizedAudio(byte[] raw, File target, boolean isMp3) throws IOException {
        byte[] clean = isMp3 ? stripId3v2(raw) : raw;
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(target)) {
            fos.write(clean);
        }
    }

    public void playFile(File audioFile, long fallbackDurationMs) {
        if (audioFile == null || !audioFile.isFile()) return;
        final int gen = playGeneration.incrementAndGet();
        final String path = audioFile.getAbsolutePath();
        commands.offer(() -> {
            if (gen != playGeneration.get()) return;
            closeInternal();
            WinMM api = loadWinMM();
            if (api == null) {
                lastError = "Windows winmm.dll unavailable";
                return;
            }
            lastError = "";
            String openCmd = "open \"" + path + "\" type mpegvideo alias " + ALIAS;
            int err = mci(api, openCmd, null);
            if (err != 0) {
                // Fallback without explicit type (for WAV/other codecs)
                err = mci(api, "open \"" + path + "\" alias " + ALIAS, null);
            }
            if (err != 0) {
                lastError = describeMciError(api, err);
                return;
            }
            opened = true;
            loaded = true;
            finishedNotified = false;
            mci(api, "set " + ALIAS + " time format milliseconds", null);
            applyVolumeInternal(api, volume);

            long len = queryLong(api, "status " + ALIAS + " length");
            durationMs = len > 0 ? len : Math.max(0L, fallbackDurationMs);
            positionMs = 0L;

            err = mci(api, "play " + ALIAS, null);
            if (err != 0) {
                lastError = describeMciError(api, err);
                closeInternal();
                return;
            }
            playing = true;
            paused = false;
        });
    }

    public void pause() {
        commands.offer(() -> {
            WinMM api = loadWinMM();
            if (api == null || !opened || !playing || paused) return;
            if (mci(api, "pause " + ALIAS, null) == 0) {
                paused = true;
            }
        });
    }

    public void resume() {
        commands.offer(() -> {
            WinMM api = loadWinMM();
            if (api == null || !opened) return;
            if (paused) {
                if (mci(api, "resume " + ALIAS, null) == 0) {
                    paused = false;
                    playing = true;
                    finishedNotified = false;
                }
            } else if (!playing) {
                if (mci(api, "play " + ALIAS + " from 0", null) == 0) {
                    playing = true;
                    paused = false;
                    finishedNotified = false;
                }
            }
        });
    }

    public void togglePause() {
        if (isPlaying()) pause();
        else resume();
    }

    public void seekMs(long targetMs) {
        final long clamped = Math.max(0L, targetMs);
        positionMs = clamped;
        commands.offer(() -> {
            WinMM api = loadWinMM();
            if (api == null || !opened) return;
            long max = durationMs > 500L ? durationMs - 250L : clamped;
            long pos = Math.max(0L, Math.min(clamped, max));
            finishedNotified = false;
            if (playing && !paused) {
                mci(api, "play " + ALIAS + " from " + pos, null);
            } else {
                mci(api, "seek " + ALIAS + " to " + pos, null);
            }
            positionMs = pos;
        });
    }

    public void setVolume(float vol01) {
        float v = Math.max(0f, Math.min(1f, vol01));
        this.volume = v;
        commands.offer(() -> {
            WinMM api = loadWinMM();
            if (api != null && opened) {
                applyVolumeInternal(api, v);
            }
        });
    }

    public void stop() {
        playGeneration.incrementAndGet();
        commands.offer(this::closeInternal);
    }

    public void dispose() {
        shutdown = true;
        playGeneration.incrementAndGet();
        commands.offer(this::closeInternal);
    }

    private void runLoop() {
        while (!shutdown) {
            try {
                Runnable task = commands.poll(180L, TimeUnit.MILLISECONDS);
                if (task != null) {
                    task.run();
                    // Drain any rapid consecutive commands (e.g. volume slider drags)
                    while ((task = commands.poll()) != null) {
                        task.run();
                    }
                }
                pollPlaybackStatus();
            } catch (InterruptedException ignored) {
                if (shutdown) break;
            } catch (Throwable ignored) {
            }
        }
        closeInternal();
    }

    private void pollPlaybackStatus() {
        if (!opened || !playing || paused) return;
        WinMM api = loadWinMM();
        if (api == null) return;
        long pos = queryLong(api, "status " + ALIAS + " position");
        if (pos >= 0) positionMs = pos;
        if (durationMs <= 0) {
            long len = queryLong(api, "status " + ALIAS + " length");
            if (len > 0) durationMs = len;
        }
        String mode = queryString(api, "status " + ALIAS + " mode");
        if ("stopped".equalsIgnoreCase(mode) && !finishedNotified) {
            finishedNotified = true;
            playing = false;
            Runnable cb = onTrackFinished;
            if (cb != null) {
                cb.run();
            }
        }
    }

    private void closeInternal() {
        playing = false;
        paused = false;
        loaded = false;
        positionMs = 0L;
        durationMs = 0L;
        finishedNotified = false;
        if (opened) {
            WinMM api = loadWinMM();
            if (api != null) {
                mci(api, "stop " + ALIAS, null);
                mci(api, "close " + ALIAS, null);
            }
            opened = false;
        }
    }

    private static void applyVolumeInternal(WinMM api, float vol01) {
        // Gentle perceptual volume curve so low slider values remain comfortable for gaming
        float curved = 0.35f * vol01 + 0.65f * vol01 * vol01;
        int mciVol = Math.max(0, Math.min(1000, Math.round(curved * 1000f)));
        mci(api, "setaudio " + ALIAS + " volume to " + mciVol, null);
    }

    private static int mci(WinMM api, String cmd, char[] outBuf) {
        return api.mciSendStringW(new WString(cmd), outBuf, outBuf == null ? 0 : outBuf.length, null);
    }

    private static String queryString(WinMM api, String cmd) {
        char[] buf = new char[128];
        if (mci(api, cmd, buf) != 0) return "";
        int len = 0;
        while (len < buf.length && buf[len] != 0) len++;
        return new String(buf, 0, len).trim();
    }

    private static long queryLong(WinMM api, String cmd) {
        String s = queryString(api, cmd);
        if (s.isEmpty()) return -1L;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    private static String describeMciError(WinMM api, int code) {
        char[] buf = new char[256];
        if (api.mciGetErrorStringW(code, buf, buf.length)) {
            int len = 0;
            while (len < buf.length && buf[len] != 0) len++;
            if (len > 0) return "MCI(" + code + "): " + new String(buf, 0, len).trim();
        }
        return "MCI error " + code;
    }
}
