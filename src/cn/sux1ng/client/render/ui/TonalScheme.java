package cn.sux1ng.client.render.ui;

/**
 * Pure-Java Material 3 tonal elevation color scheme inspired by NeoRaven's Onyx surfaces,
 * tailored to MeowClient's Sakura / Twilight / Cream identities.
 *
 * <p>Zero Minecraft/GL/Vulkan imports so both OpenGL and Vulkan UIs share exact tonal roles.</p>
 */
public final class TonalScheme {
    public final boolean dark;
    public final int backdropTop;
    public final int backdropBottom;
    public final int scrim;
    public final int shadow;

    // Material 3 tonal surface ladder (recessed -> base -> raised -> highest)
    public final int surfaceDim;
    public final int surfaceLowest;
    public final int surfaceLow;
    public final int surface;
    public final int surfaceHigh;
    public final int surfaceHighest;

    // Glass / frost recipe
    public final int frostTint;
    public final int frostBorder;
    public final int frostHighlight;

    // Accent & semantic roles
    public final int primary;
    public final int onPrimary;
    public final int primaryContainer;
    public final int onPrimaryContainer;
    public final int secondary;
    public final int secondaryContainer;
    public final int tertiary;
    public final int outline;
    public final int outlineVariant;
    public final int onSurface;
    public final int onSurfaceVariant;
    public final int success;
    public final int warning;
    public final int error;

    public TonalScheme(boolean dark,
                       int backdropTop, int backdropBottom, int scrim, int shadow,
                       int surfaceDim, int surfaceLowest, int surfaceLow, int surface,
                       int surfaceHigh, int surfaceHighest,
                       int frostTint, int frostBorder, int frostHighlight,
                       int primary, int onPrimary, int primaryContainer, int onPrimaryContainer,
                       int secondary, int secondaryContainer, int tertiary,
                       int outline, int outlineVariant, int onSurface, int onSurfaceVariant,
                       int success, int warning, int error) {
        this.dark = dark;
        this.backdropTop = backdropTop;
        this.backdropBottom = backdropBottom;
        this.scrim = scrim;
        this.shadow = shadow;
        this.surfaceDim = surfaceDim;
        this.surfaceLowest = surfaceLowest;
        this.surfaceLow = surfaceLow;
        this.surface = surface;
        this.surfaceHigh = surfaceHigh;
        this.surfaceHighest = surfaceHighest;
        this.frostTint = frostTint;
        this.frostBorder = frostBorder;
        this.frostHighlight = frostHighlight;
        this.primary = primary;
        this.onPrimary = onPrimary;
        this.primaryContainer = primaryContainer;
        this.onPrimaryContainer = onPrimaryContainer;
        this.secondary = secondary;
        this.secondaryContainer = secondaryContainer;
        this.tertiary = tertiary;
        this.outline = outline;
        this.outlineVariant = outlineVariant;
        this.onSurface = onSurface;
        this.onSurfaceVariant = onSurfaceVariant;
        this.success = success;
        this.warning = warning;
        this.error = error;
    }

    /** Dark Obsidian-Sakura Onyx: high-contrast deep plum glass + luminous sakura primary. */
    public static final TonalScheme SAKURA = new TonalScheme(
            true,
            0xB80B0912, 0xD81B1224, 0x7A090710, 0x7005030A,
            0xEB100D17, 0xF014111D, 0xF2191624, 0xF5211C2F, 0xF72B243B, 0xFA362D4A,
            0x8E141020, 0x52FFFFFF, 0x2AFFFFFF,
            0xFFF6A8CC, 0xFF2B0E1E, 0xCC4B2840, 0xFFFFE5F1,
            0xFFC4B5FD, 0xB8322B54, 0xFF96E6CC,
            0xFF7D6F96, 0x7252466B, 0xFFFCF9FF, 0xFFD6CBE6,
            0xFF8BE2C2, 0xFFF7CA88, 0xFFFF889E
    );

    /** Midnight Indigo Onyx ("Skeet" config key): crisp slate-indigo glass + periwinkle primary. */
    public static final TonalScheme TWILIGHT = new TonalScheme(
            true,
            0xB8080C15, 0xD812182B, 0x7A060912, 0x7003050B,
            0xEB0D111C, 0xF0111624, 0xF2161C2E, 0xF51D243A, 0xF7262F4A, 0xFA303B5C,
            0x8E101628, 0x50FFFFFF, 0x28FFFFFF,
            0xFFB9B5FF, 0xFF141236, 0xCC2E3061, 0xFFECEBFF,
            0xFF8CD9F8, 0xB81F3A52, 0xFF9CE7D1,
            0xFF707DA3, 0x72485478, 0xFFF7FAFF, 0xFFCCD7F0,
            0xFF8BE2C2, 0xFFF7CA88, 0xFFFF889E
    );

    /** Warm Alabaster Rose Material Light ("Light" config key): clean porcelain surfaces + deep rose. */
    public static final TonalScheme CREAM = new TonalScheme(
            false,
            0xC8EAE0EA, 0xD4DDD2E8, 0x52211929, 0x3825182B,
            0xF2EFE6EE, 0xF8FFFFFF, 0xF7FAF4F8, 0xF5F3EAF2, 0xF5EAE0EA, 0xF7E1D4E2,
            0xA8F7EFF5, 0x6287698A, 0x80FFFFFF,
            0xFFA83870, 0xFFFFFFFF, 0xE6F4D3E3, 0xFF350C22,
            0xFF6B4EA8, 0xE6E4DCF5, 0xFF247A62,
            0xFF8B788E, 0x7AB5A0B6, 0xFF191221, 0xFF4D3F58,
            0xFF2B8C6C, 0xFFB87822, 0xFFC73E5C
    );

    public static TonalScheme forThemeName(String name) {
        if ("Light".equals(name)) return CREAM;
        if ("Skeet".equals(name)) return TWILIGHT;
        return SAKURA;
    }

    public static int withAlpha(int argb, int alpha) {
        int clamped = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (clamped << 24) | (argb & 0x00FFFFFF);
    }

    public static int withAlpha(int argb, float alpha) {
        return withAlpha(argb, Math.round(alpha * 255f));
    }

    public static int scaleAlpha(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        return withAlpha(argb, Math.round(a * Math.max(0f, Math.min(1f, factor))));
    }

    public static int mix(int first, int second, float t) {
        float clamped = t < 0f ? 0f : (t > 1f ? 1f : t);
        int a = Math.round(((first >>> 24) & 0xFF) * (1f - clamped) + ((second >>> 24) & 0xFF) * clamped);
        int r = Math.round(((first >>> 16) & 0xFF) * (1f - clamped) + ((second >>> 16) & 0xFF) * clamped);
        int g = Math.round(((first >>> 8) & 0xFF) * (1f - clamped) + ((second >>> 8) & 0xFF) * clamped);
        int b = Math.round((first & 0xFF) * (1f - clamped) + (second & 0xFF) * clamped);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
