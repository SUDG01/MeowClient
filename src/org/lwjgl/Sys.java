package org.lwjgl;

import java.awt.Desktop;
import java.net.URI;

/** Pure LWJGL 3 Sys utility replacement (zero LWJGL 2 natives). */
public final class Sys {
    private static final long START_NANOS = System.nanoTime();

    private Sys() {}

    public static void initialize() {}

    public static String getVersion() {
        return Version.getVersion() + "-Vulkan";
    }

    public static long getTimerResolution() {
        return 1000L;
    }

    public static long getTime() {
        return (System.nanoTime() - START_NANOS) / 1_000_000L;
    }

    public static boolean openURL(String url) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(new URI(url));
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static void alert(String title, String message) {
        System.err.println("[" + title + "] " + message);
    }
}
