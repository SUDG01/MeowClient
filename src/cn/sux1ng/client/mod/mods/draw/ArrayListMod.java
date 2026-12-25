package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.ColorUtil;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * NeoRaven Onyx-inspired Material 3 active module list with frosted pill cards,
 * animated module entrance slides, per-module customizable visibility, sort modes,
 * subtle suffix styling, and compact multi-column layout.
 */
public class ArrayListMod extends Mod {
    public ModeValue colorMode = new ModeValue("ColorMode", "Static", new String[]{"Rainbow", "Astolfo", "Pulse", "Static"});
    public ModeValue sortMode = new ModeValue("SortMode", "Length", new String[]{"Length", "Alphabetical", "Category"});
    public BooleanValue background = new BooleanValue("Background", true);
    public BooleanValue sidebar = new BooleanValue("Sidebar", true);
    public BooleanValue showSuffix = new BooleanValue("ShowSuffix", true);
    public BooleanValue boundOnly = new BooleanValue("BoundOnly", false);
    public BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public ColorValue staticColor = new ColorValue("StaticColor", new Color(246, 168, 204))
            .setVisibility(() -> colorMode.is("Static") || colorMode.is("Pulse"));

    private final Map<Mod, UiAnim> slideAnims = new IdentityHashMap<>();
    private long lastFrameNanos;

    public ArrayListMod() {
        super("ArrayList", Category.HUD);
        addValues(colorMode, sortMode, background, sidebar, showSuffix, boundOnly, outlineGlow, staticColor);
        setEnable(true);
    }

    /** Returns enabled modules currently allowed to render in ArrayList after user visibility rules. */
    public List<Mod> visibleModules() {
        List<Mod> result = new ArrayList<>();
        if (MeowClient.modManager == null) return result;
        boolean onlyBound = boundOnly.getValue();
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (!mod.isEnable()) continue;
            if (!mod.isShownInArrayList()) continue;
            if (onlyBound && mod.getKey() == 0) continue;
            result.add(mod);
        }
        return result;
    }

    @Override
    public void draw() {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;

        ScaledResolution sr = new ScaledResolution(Minecraft.getMinecraft());
        UiFont font = UiFont.get();
        TonalScheme s = MeowTheme.scheme();
        Layout layout = layout(sr.getScaledHeight());
        List<Mod> enableMods = layout.modules;
        if (enableMods.isEmpty()) {
            slideAnims.clear();
            return;
        }

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            int columnRight = sr.getScaledWidth() - 6;
            int y = 6;
            int count = 0;

            for (Mod mod : enableMods) {
                UiAnim slide = slideAnims.computeIfAbsent(mod, k -> new UiAnim(0f));
                slide.to(1f, 200f, UiEase.EMPHASIZED_DECELERATE);
                slide.update(dt);
                float t = slide.value();

                String baseName = ClientLanguage.module(mod);
                String suffix = showSuffix.getValue() ? mod.getSuffix() : null;
                String suffixText = (suffix != null && !suffix.isEmpty()) ? ClientLanguage.option(suffix) : null;
                String displayName = getDisplayName(mod);
                int moduleWidth = font.getStringWidth(displayName);

                if (count > 0 && count % layout.rows == 0) {
                    columnRight -= layout.widths[count / layout.rows - 1] + 6;
                    y = 6;
                }
                int height = layout.rowHeight;
                float cardH = height - (height > 12 ? 2f : 0f);
                float slideOffset = (1f - t) * 14f;
                float x = columnRight - moduleWidth - 9f + slideOffset;
                float cardX = x - 6f;
                float cardW = moduleWidth + 15f;
                float radius = Math.min(6f, cardH * 0.42f);

                int accent = resolveColor(count, enableMods.size());
                if (ClickGUIMod.theme.is("Light")) {
                    accent = DrawUtil.blend(accent, s.primary, 0.45f);
                }

                if (background.getValue()) {
                    if (outlineGlow.getValue()) {
                        MeowTheme.outlineGlowBackdrop(cardX, y, cardW, cardH, radius, accent, s.secondary, 0.72f);
                    }
                    DrawUtil.drawBlur(cardX, y, cardW, cardH, radius, 4.5, s.frostTint);
                    DrawUtil.drawRoundedRect(cardX, y, cardW, cardH, radius,
                            TonalScheme.withAlpha(s.surfaceLow, s.dark ? 198 : 225));
                    DrawUtil.drawRoundedOutline(cardX, y, cardW, cardH, radius, 0.65,
                            TonalScheme.withAlpha(s.outlineVariant, 120));
                    if (outlineGlow.getValue()) {
                        MeowTheme.outlineGlowRim(cardX, y, cardW, cardH, radius, accent, s.secondary, 0.72f);
                    }
                }

                if (sidebar.getValue()) {
                    float barH = Math.max(5f, cardH - 6f);
                    DrawUtil.drawRoundedRect(cardX + cardW - 3.5f, y + (cardH - barH) * 0.5f,
                            2.4f, barH, 1.2f, accent);
                }

                float textY = y + (cardH - font.FONT_HEIGHT) * 0.5f;
                if (suffixText != null) {
                    font.drawStringWithShadow(baseName, x, textY, accent);
                    int baseW = font.getStringWidth(baseName + "  ");
                    font.drawString(suffixText, x + baseW, textY, s.onSurfaceVariant);
                } else {
                    font.drawStringWithShadow(baseName, x, textY, accent);
                }

                y += height;
                count++;
            }
            // Reset animations for disabled or hidden modules so re-showing slides freshly
            slideAnims.keySet().removeIf(m -> !m.isEnable() || !m.isShownInArrayList());
        }
    }

    private int resolveColor(int index, int total) {
        String mode = colorMode.getValue();
        switch (mode) {
            case "Rainbow":
                return ColorUtil.getRainbow(4000, index * 200);
            case "Astolfo":
                return ColorUtil.getAstolfo(index * 200);
            case "Pulse":
                return ColorUtil.getPulse(staticColor.getColor(), index, Math.max(1, total));
            default:
                return staticColor.getRGB();
        }
    }

    private Layout layout(int screenHeight) {
        List<Mod> modules = visibleModules();
        if (sortMode.is("Alphabetical")) {
            modules.sort(Comparator.comparing(m -> ClientLanguage.module(m), String.CASE_INSENSITIVE_ORDER));
        } else if (sortMode.is("Category")) {
            modules.sort((a, b) -> {
                int c = Integer.compare(a.getCategory().ordinal(), b.getCategory().ordinal());
                return c != 0 ? c : Integer.compare(getWidth(b), getWidth(a));
            });
        } else {
            modules.sort((a, b) -> getWidth(b) - getWidth(a));
        }
        int rows = Math.max(1, Math.min(Math.max(1, modules.size()), Math.max(1, (screenHeight - 12) / 10)));
        int rowHeight = Math.max(10, Math.min(18, (screenHeight - 12) / rows));
        int columns = Math.max(1, (Math.max(1, modules.size()) + rows - 1) / rows);
        int[] widths = new int[columns];
        for (int i = 0; i < modules.size(); i++) {
            widths[i / rows] = Math.max(widths[i / rows], getWidth(modules.get(i)) + 16);
        }
        if (modules.isEmpty()) widths[0] = 76;
        return new Layout(modules, rows, rowHeight, widths);
    }

    public HudLayout.Bounds bounds(int screenWidth, int screenHeight) {
        Layout l = layout(screenHeight);
        int width = 0;
        for (int w : l.widths) width += w;
        width += Math.max(0, l.widths.length - 1) * 6;
        return new HudLayout.Bounds(
                Math.max(0, screenWidth - width - 6),
                6,
                Math.min(width, screenWidth),
                Math.max(16, Math.min(l.rows, Math.max(1, l.modules.size())) * l.rowHeight));
    }

    private static final class Layout {
        final List<Mod> modules;
        final int rows, rowHeight;
        final int[] widths;

        Layout(List<Mod> modules, int rows, int rowHeight, int[] widths) {
            this.modules = modules;
            this.rows = rows;
            this.rowHeight = rowHeight;
            this.widths = widths;
        }
    }

    private int getWidth(Mod mod) {
        return UiFont.get().getStringWidth(getDisplayName(mod));
    }

    public String getDisplayName(Mod mod) {
        String suffix = showSuffix.getValue() ? mod.getSuffix() : null;
        if (suffix != null && !suffix.isEmpty()) {
            return ClientLanguage.module(mod) + "  " + ClientLanguage.option(suffix);
        }
        return ClientLanguage.module(mod);
    }
}
