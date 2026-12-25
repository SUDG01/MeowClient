package cn.sux1ng.client.gui;

import cn.sux1ng.client.mod.mods.render.YsmMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.mmd.VmdMotion;
import cn.sux1ng.client.render.ysm.BedrockAnimSet;
import cn.sux1ng.client.render.ysm.YsmPackManager;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Frosted-glass radial YSM Emote Wheel triggered by {@link YsmMod#emoteKey} (default {@code B})
 * or from ClickGUI. Supports click-to-play, number-key shortcuts (1..8), and hold-and-release quick cast.
 */
public final class YsmEmoteWheelScreen extends GuiScreen {
    private static final float OUTER_R = 116.0f;
    private static final float CARD_RING_R = 82.0f;
    private static final float CENTER_R = 30.0f;

    private final int triggerKeyCode;
    private final UiAnim openAnim = new UiAnim(0.84f);
    private List<String> emotes = new ArrayList<>();
    private int hoveredIndex = -1;
    private boolean hoveredCenter = false;
    private boolean hoveredBrowser = false;
    private boolean keyWasHeldOnOpen = false;
    private long lastFrameNanos = 0L;

    public YsmEmoteWheelScreen() {
        this(0);
    }

    public YsmEmoteWheelScreen(int triggerKeyCode) {
        this.triggerKeyCode = triggerKeyCode;
    }

    @Override
    public void initGui() {
        loadEmotes();
        openAnim.set(0.84f);
        openAnim.to(1.0f, 130.0f, UiEase.EMPHASIZED_DECELERATE);
        keyWasHeldOnOpen = triggerKeyCode > 0 && Keyboard.isCreated() && Keyboard.isKeyDown(triggerKeyCode);
        lastFrameNanos = System.nanoTime();
    }

    public void setOpenInstant() {
        openAnim.set(1.0f);
    }

    private void loadEmotes() {
        emotes.clear();
        YsmMod mod = YsmMod.getInstance();
        YsmPackManager.YsmPack pack = mod != null ? mod.resolveActivePack() : YsmPackManager.get().getPack(YsmPackManager.BUILTIN_ID);
        if (pack != null) {
            List<String> list = pack.listEmoteNames();
            for (int i = 0; i < Math.min(8, list.size()); i++) {
                emotes.add(list.get(i));
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // Quick-cast on trigger key release if user held the hotkey and hovered an emote
        if (keyWasHeldOnOpen && triggerKeyCode > 0 && Keyboard.isCreated() && !Keyboard.isKeyDown(triggerKeyCode)) {
            keyWasHeldOnOpen = false;
            if (hoveredIndex >= 0 && hoveredIndex < emotes.size()) {
                triggerEmoteAndClose(emotes.get(hoveredIndex));
                return;
            }
        }
        renderWheel(this.width, this.height, mouseX, mouseY);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    /** Standalone render entry point usable both live and in GPU verification tests. */
    public void renderWheel(int screenW, int screenH, int mouseX, int mouseY) {
        if (emotes.isEmpty()) loadEmotes();
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : Math.min(0.05f, (now - lastFrameNanos) * 1.0e-9f);
        lastFrameNanos = now;
        openAnim.to(1.0f, 130.0f, UiEase.EMPHASIZED_DECELERATE);
        openAnim.update(dt);
        float ease = Math.max(0.84f, openAnim.value());

        float cx = screenW * 0.5f;
        float cy = screenH * 0.5f - 6.0f;

        // Compute hovered slice & center/browser buttons
        float dx = mouseX - cx;
        float dy = mouseY - cy;
        float dist = (float) Math.hypot(dx, dy);
        hoveredCenter = dist <= CENTER_R;
        hoveredIndex = -1;
        int n = emotes.size();
        if (!hoveredCenter && n > 0 && dist >= CENTER_R * 0.85f && dist <= OUTER_R + 34.0f) {
            double ang = Math.atan2(dy, dx) + Math.PI * 0.5; // 0 at top (12 o'clock)
            if (ang < 0) ang += Math.PI * 2.0;
            double sector = (Math.PI * 2.0) / n;
            int idx = (int) Math.floor(((ang + sector * 0.5) % (Math.PI * 2.0)) / sector);
            if (idx >= 0 && idx < n) hoveredIndex = idx;
        }

        float browserW = 114.0f;
        float browserH = 22.0f;
        float browserX = cx - browserW * 0.5f;
        float browserY = cy + OUTER_R + 22.0f;
        hoveredBrowser = mouseX >= browserX && mouseX <= browserX + browserW
                && mouseY >= browserY && mouseY <= browserY + browserH;

        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        YsmMod mod = YsmMod.getInstance();
        YsmPackManager.YsmPack pack = mod != null ? mod.resolveActivePack() : YsmPackManager.get().getPack(YsmPackManager.BUILTIN_ID);
        String activeEmote = mod != null ? mod.getActiveEmoteName() : null;
        boolean zh = ClientLanguage.isChinese();

        UiViewport vp = UiContext.activeViewport();
        if (vp == null) vp = VkUiRenderer.currentViewport();
        try (UiContext.Scope ignored = UiContext.begin(vp)) {
            // Subtle backdrop scrim
            DrawUtil.drawGradientVertical(0, 0, screenW, screenH,
                    MeowTheme.withAlpha(s.backdropTop, 48), MeowTheme.withAlpha(s.backdropBottom, 72));

            // Main frosted-glass circular wheel base
            float ringR = (OUTER_R + 12.0f) * ease;
            DrawUtil.drawShadow(cx - ringR, cy - ringR, ringR * 2.0f, ringR * 2.0f, ringR, 18.0, 2.0, 5.0, s.shadow);
            DrawUtil.drawBlur(cx - ringR, cy - ringR, ringR * 2.0f, ringR * 2.0f, ringR, 8.0,
                    MeowTheme.withAlpha(s.frostTint, s.dark ? 140 : 172));
            DrawUtil.drawRoundedRect(cx - ringR, cy - ringR, ringR * 2.0f, ringR * 2.0f, ringR,
                    MeowTheme.withAlpha(s.surfaceLow, s.dark ? 54 : 68));
            DrawUtil.drawRoundedOutline(cx - ringR, cy - ringR, ringR * 2.0f, ringR * 2.0f, ringR, 1.15, s.frostBorder);

            // Subtle radial spokes
            for (int i = 0; i < n; i++) {
                double spokeAng = -Math.PI * 0.5 + (i + 0.5) * (Math.PI * 2.0 / n);
                float x1 = cx + (float) Math.cos(spokeAng) * (CENTER_R + 4.0f) * ease;
                float y1 = cy + (float) Math.sin(spokeAng) * (CENTER_R + 4.0f) * ease;
                float x2 = cx + (float) Math.cos(spokeAng) * (ringR - 4.0f);
                float y2 = cy + (float) Math.sin(spokeAng) * (ringR - 4.0f);
                DrawUtil.line(x1, y1, x2, y2, 0.75, MeowTheme.withAlpha(s.outlineVariant, 85));
            }

            // Radial emote cards
            for (int i = 0; i < n; i++) {
                String clipName = emotes.get(i);
                double ang = -Math.PI * 0.5 + i * (Math.PI * 2.0 / n);
                boolean hov = (i == hoveredIndex);
                boolean playing = clipName.equalsIgnoreCase(activeEmote);
                float rDist = (CARD_RING_R + (hov ? 5.0f : 0.0f)) * ease;
                float sx = cx + (float) Math.cos(ang) * rDist;
                float sy = cy + (float) Math.sin(ang) * rDist;

                float cardW = hov ? 74.0f : 68.0f;
                float cardH = hov ? 32.0f : 28.0f;
                float bx = sx - cardW * 0.5f;
                float by = sy - cardH * 0.5f;

                if (hov || playing) {
                    DrawUtil.drawBloom(bx, by, cardW, cardH, 9.0, 7.0,
                            MeowTheme.withAlpha(playing ? s.secondary : s.primary, hov ? 120 : 88));
                }
                int fillTop = hov
                        ? MeowTheme.withAlpha(s.primaryContainer, 220)
                        : (playing ? MeowTheme.withAlpha(s.secondary, 84) : MeowTheme.withAlpha(s.surface, 178));
                int fillBot = hov
                        ? MeowTheme.withAlpha(DrawUtil.blend(s.primaryContainer, s.secondary, 0.25f), 228)
                        : MeowTheme.withAlpha(s.surfaceLow, 192);
                DrawUtil.roundedGradientVertical(bx, by, cardW, cardH, 8.5, fillTop, fillBot);
                DrawUtil.drawRoundedOutline(bx, by, cardW, cardH, 8.5, hov ? 1.25 : 0.85,
                        hov ? s.primary : (playing ? s.secondary : s.frostBorder));

                // Number index badge + localized emote name + loop/pose tag
                String title = YsmMod.emoteDisplayName(pack, clipName);
                font.drawString(FontAtlas.TextStyle.CAPTION, String.valueOf(i + 1),
                        bx + 6.0f, by + 3.5f, hov ? s.primary : MeowTheme.withAlpha(s.onSurfaceVariant, 155), true, FontAtlas.ALIGN_LEFT);
                font.drawString(FontAtlas.TextStyle.BODY,
                        font.trimStringToWidth(FontAtlas.TextStyle.BODY, title, Math.round(cardW - 12)),
                        sx, by + 7.5f, hov ? s.onPrimaryContainer : s.onSurface, true, FontAtlas.ALIGN_CENTER);

                String tag;
                if (pack != null && pack.isMmd()) {
                    VmdMotion vm = pack.findVmdMotion(clipName);
                    tag = (vm != null && vm.isStaticPose()) ? (zh ? "姿势" : "Pose") : (zh ? "舞蹈" : "VMD");
                } else {
                    BedrockAnimSet.Clip clip = pack != null ? pack.findEmoteClip(clipName) : null;
                    tag = (clip != null && clip.loop) ? (zh ? "循环" : "Loop") : (zh ? "单次" : "Once");
                }
                font.drawString(FontAtlas.TextStyle.CAPTION, tag, sx, by + cardH - 9.5f,
                        hov ? MeowTheme.withAlpha(s.onPrimaryContainer, 210) : MeowTheme.withAlpha(s.onSurfaceVariant, 180),
                        false, FontAtlas.ALIGN_CENTER);
            }

            // Center hub (Stop active emote or show model title)
            float hubR = CENTER_R * ease;
            if (hoveredCenter && activeEmote != null) {
                DrawUtil.drawBloom(cx - hubR, cy - hubR, hubR * 2.0f, hubR * 2.0f, hubR, 6.0,
                        MeowTheme.withAlpha(s.error, 110));
            }
            DrawUtil.drawCircle(cx, cy, hubR, hoveredCenter
                    ? MeowTheme.withAlpha(activeEmote != null ? s.error : s.surfaceHigh, 215)
                    : MeowTheme.withAlpha(s.surfaceLowest, 224));
            DrawUtil.drawRoundedOutline(cx - hubR, cy - hubR, hubR * 2.0f, hubR * 2.0f, hubR, 1.1,
                    hoveredCenter ? s.primary : s.frostBorder);

            String hubTop = activeEmote != null ? (zh ? "停止动作" : "Stop") : (zh ? "动作轮盘" : "Emotes");
            String hubSub = activeEmote != null ? YsmMod.emoteDisplayName(pack, activeEmote)
                    : (pack != null ? pack.displayName : "YSM");
            font.drawString(FontAtlas.TextStyle.CAPTION, hubTop, cx, cy - 8.5f,
                    hoveredCenter && activeEmote != null ? 0xFFFFFFFF : s.primary, true, FontAtlas.ALIGN_CENTER);
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, hubSub, Math.round(hubR * 1.75f)),
                    cx, cy + 2.0f, s.onSurfaceVariant, false, FontAtlas.ALIGN_CENTER);

            // Bottom quick button to open interactive 3D YSM Model Browser
            DrawUtil.drawBlur(browserX, browserY, browserW, browserH, 11.0, 6.0,
                    MeowTheme.withAlpha(s.frostTint, s.dark ? 155 : 185));
            DrawUtil.drawRoundedRect(browserX, browserY, browserW, browserH, 11.0,
                    hoveredBrowser ? MeowTheme.withAlpha(s.primaryContainer, 215) : MeowTheme.withAlpha(s.surface, 155));
            DrawUtil.drawRoundedOutline(browserX, browserY, browserW, browserH, 11.0, 0.95,
                    hoveredBrowser ? s.primary : s.frostBorder);
            font.drawString(FontAtlas.TextStyle.BODY, zh ? "打开 3D 模型浏览器" : "Open 3D Model Browser",
                    cx, font.centeredY(browserY, browserH),
                    hoveredBrowser ? s.onPrimaryContainer : s.onSurface, true, FontAtlas.ALIGN_CENTER);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton == 0) {
            if (hoveredBrowser) {
                mc.displayGuiScreen(new YsmBrowserScreen(null));
                return;
            }
            if (hoveredCenter) {
                YsmMod mod = YsmMod.getInstance();
                if (mod != null) mod.stopEmote();
                mc.displayGuiScreen(null);
                return;
            }
            if (hoveredIndex >= 0 && hoveredIndex < emotes.size()) {
                triggerEmoteAndClose(emotes.get(hoveredIndex));
                return;
            }
            mc.displayGuiScreen(null);
            return;
        }
        if (mouseButton == 1) {
            mc.displayGuiScreen(null);
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE || (triggerKeyCode > 0 && keyCode == triggerKeyCode && !keyWasHeldOnOpen)) {
            mc.displayGuiScreen(null);
            return;
        }
        if (typedChar >= '1' && typedChar <= '8') {
            int idx = typedChar - '1';
            if (idx < emotes.size()) {
                triggerEmoteAndClose(emotes.get(idx));
                return;
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void triggerEmoteAndClose(String clipName) {
        YsmMod mod = YsmMod.getInstance();
        if (mod != null) {
            if (!mod.isEnable()) mod.setEnable(true);
            mod.playEmote(clipName);
        }
        if (mc != null) {
            mc.displayGuiScreen(null);
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
