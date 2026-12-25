package cn.sux1ng.client.util;

import paulscode.sound.SoundBuffer;
import paulscode.sound.codecs.CodecJOrbis;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Low-latency cached WAV & OGG Vorbis audio player supporting both bundled classpath sounds
 * ({@code /assets/meowclient/sounds/...}) and user-dropped external disk overrides.
 */
public class SoundUtil {
    private static final class DecodedAudio {
        final AudioFormat format;
        final byte[] pcm;

        DecodedAudio(AudioFormat format, byte[] pcm) {
            this.format = format;
            this.pcm = pcm;
        }
    }

    private static final Map<String, DecodedAudio> DECODED_CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService AUDIO_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MeowClient-Audio");
        t.setDaemon(true);
        return t;
    });

    public static void playsound(String filename, float volume, float pitch) {
        playResource(filename, volume, pitch);
    }

    /** Plays a WAV or OGG from {@code /assets/meowclient/sounds/<relativePath>} with PCM caching. */
    public static void playResource(String relativePath, float volume, float pitch) {
        if (relativePath == null || relativePath.isEmpty() || volume <= 0.001f) return;
        AUDIO_POOL.execute(() -> {
            DecodedAudio decoded = loadResourceDecoded(relativePath);
            if (decoded != null && decoded.pcm.length > 0) {
                playDecoded(decoded, volume, pitch);
            }
        });
    }

    /**
     * Plays an external WAV/OGG file if present on disk, otherwise falls back to the bundled
     * classpath resource {@code /assets/meowclient/sounds/<fallbackResource>}.
     */
    public static void playFileOrResource(File externalFile, String fallbackResource, float volume, float pitch) {
        if (volume <= 0.001f) return;
        AUDIO_POOL.execute(() -> {
            DecodedAudio decoded = null;
            if (externalFile != null && externalFile.isFile()) {
                decoded = loadFileDecoded(externalFile);
            }
            if (decoded == null && fallbackResource != null && !fallbackResource.isEmpty()) {
                decoded = loadResourceDecoded(fallbackResource);
            }
            if (decoded != null && decoded.pcm.length > 0) {
                playDecoded(decoded, volume, pitch);
            }
        });
    }

    public static boolean hasResource(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) return false;
        String path = relativePath.startsWith("/") ? relativePath : "/assets/meowclient/sounds/" + relativePath;
        return SoundUtil.class.getResource(path) != null;
    }

    /** Decodes and returns PCM byte count for regression verification (0 if unreadable). */
    public static int verifyDecodePcmBytes(String relativePath) {
        DecodedAudio decoded = loadResourceDecoded(relativePath);
        return decoded == null || decoded.pcm == null ? 0 : decoded.pcm.length;
    }

    private static DecodedAudio loadFileDecoded(File file) {
        try {
            String key = "file:" + file.getAbsolutePath() + ":" + file.lastModified();
            DecodedAudio cached = DECODED_CACHE.get(key);
            if (cached != null) return cached;
            if (file.length() <= 0 || file.length() > 16L * 1024L * 1024L) return null;
            DecodedAudio decoded;
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".ogg")) {
                decoded = decodeOggUrl(file.toURI().toURL());
            } else {
                decoded = decodeWavBytes(Files.readAllBytes(file.toPath()));
            }
            if (decoded != null) {
                DECODED_CACHE.put(key, decoded);
            }
            return decoded;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static DecodedAudio loadResourceDecoded(String relativePath) {
        String key = "res:" + relativePath;
        DecodedAudio cached = DECODED_CACHE.get(key);
        if (cached != null) return cached;
        String path = relativePath.startsWith("/") ? relativePath : "/assets/meowclient/sounds/" + relativePath;
        try {
            DecodedAudio decoded;
            if (path.toLowerCase(Locale.ROOT).endsWith(".ogg")) {
                URL url = SoundUtil.class.getResource(path);
                if (url == null) return null;
                decoded = decodeOggUrl(url);
            } else {
                try (InputStream is = SoundUtil.class.getResourceAsStream(path)) {
                    if (is == null) return null;
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream(32768);
                    byte[] chunk = new byte[16384];
                    int nRead;
                    while ((nRead = is.read(chunk, 0, chunk.length)) != -1) {
                        buffer.write(chunk, 0, nRead);
                    }
                    decoded = decodeWavBytes(buffer.toByteArray());
                }
            }
            if (decoded != null) {
                DECODED_CACHE.put(key, decoded);
            }
            return decoded;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static DecodedAudio decodeWavBytes(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) return null;
        try (AudioInputStream raw = AudioSystem.getAudioInputStream(new ByteArrayInputStream(rawBytes))) {
            AudioFormat baseFormat = raw.getFormat();
            AudioFormat pcmFormat = baseFormat;
            AudioInputStream pcmStream = raw;
            if (baseFormat.getEncoding() != AudioFormat.Encoding.PCM_SIGNED) {
                pcmFormat = new AudioFormat(
                        AudioFormat.Encoding.PCM_SIGNED,
                        baseFormat.getSampleRate(),
                        16,
                        baseFormat.getChannels(),
                        baseFormat.getChannels() * 2,
                        baseFormat.getSampleRate(),
                        false);
                pcmStream = AudioSystem.getAudioInputStream(pcmFormat, raw);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(4096, rawBytes.length));
            byte[] buf = new byte[16384];
            int r;
            while ((r = pcmStream.read(buf, 0, buf.length)) != -1) {
                out.write(buf, 0, r);
            }
            byte[] pcm = out.toByteArray();
            return pcm.length == 0 ? null : new DecodedAudio(pcmFormat, pcm);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static DecodedAudio decodeOggUrl(URL url) {
        if (url == null) return null;
        CodecJOrbis codec = new CodecJOrbis();
        try {
            codec.reverseByteOrder(false);
            if (!codec.initialize(url)) {
                return null;
            }
            SoundBuffer buf = codec.readAll();
            if (buf == null || buf.audioData == null || buf.audioData.length == 0 || buf.audioFormat == null) {
                return null;
            }
            return new DecodedAudio(buf.audioFormat, buf.audioData);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                codec.cleanup();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Handle to a currently playing background audio clip, allowing graceful stop or gain fade. */
    public static final class AudioHandle {
        private volatile Clip clip;
        private volatile boolean stopped;

        void attach(Clip c) {
            if (stopped) {
                try { c.stop(); c.close(); } catch (Exception ignored) {}
                return;
            }
            this.clip = c;
        }

        public void setVolume(float volume) {
            Clip c = this.clip;
            if (c == null || stopped || !c.isOpen()) return;
            try {
                if (c.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    FloatControl gain = (FloatControl) c.getControl(FloatControl.Type.MASTER_GAIN);
                    float clamped = Math.max(0.0001f, Math.min(2.0f, volume));
                    float dB = (float) (Math.log10(clamped) * 20.0);
                    gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), dB)));
                }
            } catch (Exception ignored) {}
        }

        public void stop() {
            stopped = true;
            Clip c = this.clip;
            this.clip = null;
            if (c != null) {
                try {
                    if (c.isRunning()) c.stop();
                    if (c.isOpen()) c.close();
                } catch (Exception ignored) {}
            }
        }

        public boolean isStopped() {
            return stopped;
        }
    }

    /** Plays a WAV or OGG from {@code /assets/meowclient/sounds/<relativePath>} returning a stoppable handle. */
    public static AudioHandle playResourceCancellable(String relativePath, float volume) {
        AudioHandle handle = new AudioHandle();
        if (relativePath == null || relativePath.isEmpty() || volume <= 0.001f) {
            handle.stop();
            return handle;
        }
        AUDIO_POOL.execute(() -> {
            if (handle.isStopped()) return;
            DecodedAudio decoded = loadResourceDecoded(relativePath);
            if (decoded != null && decoded.pcm.length > 0 && !handle.isStopped()) {
                playDecoded(decoded, volume, 1.0f, handle);
            }
        });
        return handle;
    }

    private static void playDecoded(DecodedAudio decoded, float volume, float pitch) {
        playDecoded(decoded, volume, pitch, null);
    }

    private static void playDecoded(DecodedAudio decoded, float volume, float pitch, AudioHandle handle) {
        try {
            AudioFormat format = decoded.format;
            DataLine.Info info = new DataLine.Info(Clip.class, format);
            if (!AudioSystem.isLineSupported(info)) return;
            Clip clip = (Clip) AudioSystem.getLine(info);
            clip.addLineListener(ev -> {
                if (ev.getType() == LineEvent.Type.STOP) {
                    clip.close();
                }
            });
            clip.open(format, decoded.pcm, 0, decoded.pcm.length);

            if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl gainControl = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                float clampedVol = Math.max(0.0001f, Math.min(2.0f, volume));
                float dB = (float) (Math.log10(clampedVol) * 20.0);
                dB = Math.max(gainControl.getMinimum(), Math.min(gainControl.getMaximum(), dB));
                gainControl.setValue(dB);
            }
            if (Math.abs(pitch - 1.0f) > 0.005f && clip.isControlSupported(FloatControl.Type.SAMPLE_RATE)) {
                FloatControl rateControl = (FloatControl) clip.getControl(FloatControl.Type.SAMPLE_RATE);
                float rate = format.getSampleRate() * Math.max(0.5f, Math.min(2.0f, pitch));
                rate = Math.max(rateControl.getMinimum(), Math.min(rateControl.getMaximum(), rate));
                rateControl.setValue(rate);
            }
            if (handle != null) {
                handle.attach(clip);
                if (handle.isStopped()) return;
            }
            clip.start();
        } catch (Exception ignored) {
            // Gracefully ignore missing audio devices in headless test environments.
        }
    }
}
