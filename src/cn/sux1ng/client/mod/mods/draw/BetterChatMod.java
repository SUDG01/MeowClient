package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.client.gui.ChatLine;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.MathHelper;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Modern frosted-glass Chat overlay with smooth per-line cubic slide-in animation,
 * consecutive duplicate spam folding ({@code (xN)}), and cohesive rounded backdrop.
 */
public final class BetterChatMod extends Mod {
    public final BooleanValue frosted = new BooleanValue("Frosted", true);
    public final BooleanValue smoothSlide = new BooleanValue("SmoothSlide", true);
    public final BooleanValue stackDuplicates = new BooleanValue("StackDuplicates", true);
    public final BooleanValue noBackground = new BooleanValue("NoBackground", false);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);

    private static final float LINE_HEIGHT = 10.0f;
    private static final long SLIDE_DURATION_NANOS = 190_000_000L;
    private static final Map<ChatLine, Long> ARRIVAL_TIMES = new IdentityHashMap<>();

    private String lastRawFormatted = null;
    private int lastWrappedCount = 0;
    private int duplicateCount = 1;

    public BetterChatMod() {
        super("BetterChat", Category.HUD);
        addValues(frosted, smoothSlide, stackDuplicates, noBackground, outlineGlow);
        setEnable(true);
    }

    public static BetterChatMod get() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(BetterChatMod.class);
    }

    public static boolean isActive() {
        BetterChatMod mod = get();
        return mod != null && mod.isEnable();
    }

    public static boolean isStackDuplicatesEnabled() {
        BetterChatMod mod = get();
        return mod != null && mod.isEnable() && mod.stackDuplicates.getValue();
    }

    public static void clearState() {
        synchronized (ARRIVAL_TIMES) {
            ARRIVAL_TIMES.clear();
        }
        BetterChatMod mod = get();
        if (mod != null) {
            mod.lastRawFormatted = null;
            mod.lastWrappedCount = 0;
            mod.duplicateCount = 1;
        }
    }

    public static void recordLineArrival(ChatLine line) {
        if (line == null) return;
        synchronized (ARRIVAL_TIMES) {
            if (ARRIVAL_TIMES.size() > 240) {
                ARRIVAL_TIMES.clear();
            }
            ARRIVAL_TIMES.put(line, System.nanoTime());
        }
    }

    /**
     * Checks whether a newly arriving chat message duplicates the immediately preceding message,
     * and if so returns the folded component with {@code §7 (xN)} and removes the previous wrapped lines.
     */
    public IChatComponent processIncoming(IChatComponent incoming, List<ChatLine> drawnLines, List<ChatLine> chatLines) {
        if (!stackDuplicates.getValue() || incoming == null) {
            lastRawFormatted = null;
            lastWrappedCount = 0;
            duplicateCount = 1;
            return incoming;
        }
        String raw = incoming.getFormattedText();
        if (raw != null && raw.equals(lastRawFormatted) && drawnLines != null && !drawnLines.isEmpty()) {
            duplicateCount++;
            int removeCount = Math.min(lastWrappedCount, drawnLines.size());
            for (int i = 0; i < removeCount; i++) {
                drawnLines.remove(0);
            }
            if (chatLines != null && !chatLines.isEmpty()) {
                chatLines.remove(0);
            }
            IChatComponent copy = incoming.createCopy();
            copy.appendSibling(new ChatComponentText(" §7(x" + duplicateCount + ")"));
            return copy;
        }
        lastRawFormatted = raw;
        duplicateCount = 1;
        lastWrappedCount = 0;
        return incoming;
    }

    public void recordWrappedCount(int wrappedLines) {
        this.lastWrappedCount = Math.max(0, wrappedLines);
    }

    /** Pure-Java helper for duplicate folding verification in headless tests. */
    public static String foldDuplicate(String previousRaw, String incomingRaw, int currentCount) {
        if (incomingRaw == null) return "";
        if (incomingRaw.equals(previousRaw)) {
            return incomingRaw + " §7(x" + Math.max(2, currentCount + 1) + ")";
        }
        return incomingRaw;
    }

    private float slideProgress(ChatLine line, long now) {
        if (!smoothSlide.getValue() || line == null) return 1.0f;
        Long arrived;
        synchronized (ARRIVAL_TIMES) {
            arrived = ARRIVAL_TIMES.get(line);
        }
        if (arrived == null) return 1.0f;
        float t = Math.max(0.0f, Math.min(1.0f, (now - arrived) / (float) SLIDE_DURATION_NANOS));
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv; // cubicOut
    }

    /**
     * Renders the visible chat lines in a cohesive frosted-glass rounded card.
     * Coordinates are in the local {@code GuiNewChat} space where y=0 is bottom of chat box and lines go upward.
     */
    public boolean renderChat(List<ChatLine> drawnLines, int scrollPos, int updateCounter,
                              boolean chatOpen, float chatOpacity, float chatScale, int chatWidth,
                              int lineCount, boolean isScrolled) {
        if (!isEnable() || drawnLines == null || drawnLines.isEmpty()) return false;

        int totalLines = drawnLines.size();
        int maxWidth = MathHelper.ceiling_float_int(chatWidth / Math.max(0.1f, chatScale));
        UiFont font = UiFont.get();
        long now = System.nanoTime();

        List<VisibleLine> visible = new ArrayList<>();
        int maxAlpha = 0;
        float widestLine = 0.0f;

        for (int i = 0; i + scrollPos < totalLines && i < lineCount; i++) {
            ChatLine line = drawnLines.get(i + scrollPos);
            if (line == null) continue;
            int age = updateCounter - line.getUpdatedCounter();
            if (age >= 200 && !chatOpen) continue;

            double fade = 1.0 - (double) age / 200.0;
            fade = MathHelper.clamp_double(fade * 10.0, 0.0, 1.0);
            fade *= fade;
            int alpha = chatOpen ? 255 : (int) (255.0 * fade);
            alpha = (int) (alpha * chatOpacity);
            if (alpha <= 4) continue;

            String text = line.getChatComponent().getFormattedText();
            float slide = slideProgress(line, now);
            float w = font.getStringWidth(FontAtlas.TextStyle.BODY, text);
            if (w > widestLine) widestLine = w;
            if (alpha > maxAlpha) maxAlpha = alpha;
            visible.add(new VisibleLine(text, i, alpha, slide));
        }

        if (visible.isEmpty()) return true;

        float boxW = chatOpen ? Math.max(maxWidth + 10.0f, widestLine + 16.0f) : Math.min(maxWidth + 14.0f, widestLine + 16.0f);
        float boxH = visible.size() * LINE_HEIGHT + 8.0f;
        float boxX = 0.0f;
        float boxY = -boxH + 1.0f;

        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            drawChatPanel(boxX, boxY, boxW, boxH, maxAlpha / 255.0f, visible);

            // Sleek theme scrollbar when chat is open and scrollable
            if (chatOpen && totalLines > visible.size()) {
                TonalScheme s = MeowTheme.scheme();
                float trackH = Math.max(12.0f, boxH - 8.0f);
                float thumbH = Math.max(10.0f, trackH * (visible.size() / (float) totalLines));
                float scrollFrac = scrollPos / (float) Math.max(1, totalLines - visible.size());
                float thumbY = boxY + 4.0f + (trackH - thumbH) * (1.0f - Math.max(0.0f, Math.min(1.0f, scrollFrac)));
                DrawUtil.drawRoundedRect(boxX - 4.5f, boxY + 4.0f, 2.2, trackH, 1.1,
                        MeowTheme.withAlpha(s.outlineVariant, 90));
                DrawUtil.drawRoundedRect(boxX - 4.5f, thumbY, 2.2, thumbH, 1.1,
                        MeowTheme.withAlpha(isScrolled ? s.secondary : s.primary, 215));
            }
        }
        return true;
    }

    /** Standalone preview entry point for offscreen GPU verification tests. */
    public void renderChatPreview(float x, float yBottom, String[] lines) {
        if (lines == null || lines.length == 0) return;
        UiFont font = UiFont.get();
        List<VisibleLine> visible = new ArrayList<>(lines.length);
        float widest = 0.0f;
        for (int i = 0; i < lines.length; i++) {
            // lines[0] is oldest (top), lines[len-1] is newest (bottom, rowIndex 0)
            int rowIndex = (lines.length - 1) - i;
            float w = font.getStringWidth(FontAtlas.TextStyle.BODY, lines[i]);
            if (w > widest) widest = w;
            visible.add(new VisibleLine(lines[i], rowIndex, 255, 1.0f));
        }
        float boxW = Math.max(150.0f, widest + 18.0f);
        float boxH = lines.length * LINE_HEIGHT + 8.0f;
        drawChatPanel(x, yBottom - boxH, boxW, boxH, 1.0f, visible);
    }

    private void drawChatPanel(float boxX, float boxY, float boxW, float boxH,
                               float alphaScale, List<VisibleLine> visible) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        float a = Math.max(0.0f, Math.min(1.0f, alphaScale));

        if (!noBackground.getValue() && a > 0.04f) {
            double rad = 7.5;
            if (outlineGlow.getValue()) {
                MeowTheme.outlineGlowBackdrop(boxX, boxY, boxW, boxH, rad, s.primary, s.secondary, 0.85f * a);
            }
            DrawUtil.drawShadow(boxX, boxY, boxW, boxH, rad, 11.0, 1.0, 3.0,
                    MeowTheme.withAlpha(s.shadow, Math.round(((s.shadow >>> 24) & 0xFF) * a)));
            if (frosted.getValue()) {
                int tintAlpha = Math.round((s.dark ? 136 : 168) * a);
                DrawUtil.drawBlur(boxX, boxY, boxW, boxH, rad, 6.5 * a, MeowTheme.withAlpha(s.frostTint, tintAlpha));
                DrawUtil.roundedGradientVertical(boxX, boxY, boxW, boxH, rad,
                        MeowTheme.withAlpha(s.surfaceLow, Math.round((s.dark ? 38 : 54) * a)),
                        MeowTheme.withAlpha(s.surfaceDim, Math.round((s.dark ? 58 : 42) * a)));
            } else {
                DrawUtil.roundedGradientVertical(boxX, boxY, boxW, boxH, rad,
                        MeowTheme.withAlpha(s.surfaceLow, Math.round((s.dark ? 198 : 220) * a)),
                        MeowTheme.withAlpha(s.surfaceDim, Math.round((s.dark ? 215 : 230) * a)));
            }
            DrawUtil.drawRoundedOutline(boxX, boxY, boxW, boxH, rad, 0.9,
                    MeowTheme.withAlpha(s.frostBorder, Math.round(((s.frostBorder >>> 24) & 0xFF) * a)));
            if (outlineGlow.getValue()) {
                MeowTheme.outlineGlowRim(boxX, boxY, boxW, boxH, rad, s.primary, s.secondary, 0.85f * a);
            }
            // Subtle vertical accent strip along left edge
            DrawUtil.roundedGradientVertical(boxX + 3.0f, boxY + 5.0f, 1.8f, Math.max(4.0f, boxH - 10.0f), 0.9,
                    MeowTheme.withAlpha(s.primary, Math.round(210 * a)),
                    MeowTheme.withAlpha(s.secondary, Math.round(180 * a)));
        }

        float baseBottomY = boxY + boxH - 4.0f;
        for (VisibleLine vl : visible) {
            float slideOffset = -20.0f * (1.0f - vl.slide);
            int lineAlpha = Math.max(4, Math.min(255, Math.round(vl.alpha * vl.slide)));
            float ly = baseBottomY - (vl.rowIndex + 1) * LINE_HEIGHT + 0.8f;
            int col = (lineAlpha << 24) | 0x00FFFFFF;
            font.drawString(FontAtlas.TextStyle.BODY, vl.text, boxX + 8.5f + slideOffset, ly, col, true, FontAtlas.ALIGN_LEFT);
        }
    }

    private static final class VisibleLine {
        final String text;
        final int rowIndex;
        final int alpha;
        final float slide;

        VisibleLine(String text, int rowIndex, int alpha, float slide) {
            this.text = text;
            this.rowIndex = rowIndex;
            this.alpha = alpha;
            this.slide = slide;
        }
    }
}
