package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.ClickEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.ArrayDeque;
import java.util.Deque;

/** NeoRaven Onyx frosted Keystrokes HUD with live animated WASD, LMB/RMB CPS, and Spacebar. */
public final class KeystrokesMod extends Mod {
    public final NumberValue x = new NumberValue("X", 10.0, 0.0, 1000.0, 1.0);
    public final NumberValue y = new NumberValue("Y", 48.0, 0.0, 1000.0, 1.0);
    public final BooleanValue showMouse = new BooleanValue("MouseButtons", true);
    public final BooleanValue showCps = new BooleanValue("ShowCPS", true).setVisibility(() -> showMouse.getValue());
    public final BooleanValue showSpace = new BooleanValue("Spacebar", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);

    private static final float KEY = 24f;
    private static final float GAP = 3f;
    private final UiAnim[] pressAnims = new UiAnim[7]; // W, A, S, D, LMB, RMB, SPACE
    private final Deque<Long> leftClicks = new ArrayDeque<>();
    private final Deque<Long> rightClicks = new ArrayDeque<>();
    private boolean prevLeftDown, prevRightDown;
    private long lastFrameNanos;

    public KeystrokesMod() {
        super("Keystrokes", Category.HUD);
        for (int i = 0; i < pressAnims.length; i++) pressAnims[i] = new UiAnim(0f);
        addValues(x, y, showMouse, showCps, showSpace, outlineGlow);
    }

    @EventTarget
    public void onClick(ClickEvent event) {
        long now = System.currentTimeMillis();
        if (event.getType() == ClickEvent.ClickType.LEFT) leftClicks.addLast(now);
        else if (event.getType() == ClickEvent.ClickType.RIGHT) rightClicks.addLast(now);
    }

    public float contentWidth() {
        return KEY * 3f + GAP * 2f;
    }

    public float contentHeight() {
        float h = KEY * 2f + GAP;
        if (showMouse.getValue()) h += GAP + 22f;
        if (showSpace.getValue()) h += GAP + 14f;
        return h;
    }

    @Override
    public void draw() {
        if (mc == null || mc.gameSettings == null) return;
        long nowNs = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, nowNs);
        lastFrameNanos = nowNs;

        long nowMs = System.currentTimeMillis();
        boolean lmb = isDown(mc.gameSettings.keyBindAttack.getKeyCode());
        boolean rmb = isDown(mc.gameSettings.keyBindUseItem.getKeyCode());
        if (lmb && !prevLeftDown && mc.currentScreen == null && leftClicks.isEmpty()) leftClicks.addLast(nowMs);
        if (rmb && !prevRightDown && mc.currentScreen == null && rightClicks.isEmpty()) rightClicks.addLast(nowMs);
        prevLeftDown = lmb;
        prevRightDown = rmb;

        while (!leftClicks.isEmpty() && nowMs - leftClicks.peekFirst() > 1000L) leftClicks.removeFirst();
        while (!rightClicks.isEmpty() && nowMs - rightClicks.peekFirst() > 1000L) rightClicks.removeFirst();

        boolean[] down = {
                isDown(mc.gameSettings.keyBindForward.getKeyCode()),
                isDown(mc.gameSettings.keyBindLeft.getKeyCode()),
                isDown(mc.gameSettings.keyBindBack.getKeyCode()),
                isDown(mc.gameSettings.keyBindRight.getKeyCode()),
                lmb, rmb,
                isDown(mc.gameSettings.keyBindJump.getKeyCode())
        };
        for (int i = 0; i < pressAnims.length; i++) {
            pressAnims[i].to(down[i] ? 1f : 0f, down[i] ? 60f : 150f, UiEase.STANDARD);
            pressAnims[i].update(dt);
        }

        float bx = x.getValue().floatValue();
        float by = y.getValue().floatValue();
        float totalW = contentWidth();

        // Row 1: W
        drawKeyCap(bx + KEY + GAP, by, KEY, KEY, "W", null, pressAnims[0].value());
        // Row 2: A S D
        float row2Y = by + KEY + GAP;
        drawKeyCap(bx, row2Y, KEY, KEY, "A", null, pressAnims[1].value());
        drawKeyCap(bx + KEY + GAP, row2Y, KEY, KEY, "S", null, pressAnims[2].value());
        drawKeyCap(bx + (KEY + GAP) * 2f, row2Y, KEY, KEY, "D", null, pressAnims[3].value());

        float curY = row2Y + KEY;
        if (showMouse.getValue()) {
            curY += GAP;
            float mw = (totalW - GAP) * 0.5f;
            String lSub = showCps.getValue() ? (leftClicks.size() + " CPS") : null;
            String rSub = showCps.getValue() ? (rightClicks.size() + " CPS") : null;
            drawKeyCap(bx, curY, mw, 22f, "LMB", lSub, pressAnims[4].value());
            drawKeyCap(bx + mw + GAP, curY, mw, 22f, "RMB", rSub, pressAnims[5].value());
            curY += 22f;
        }
        if (showSpace.getValue()) {
            curY += GAP;
            drawSpaceCap(bx, curY, totalW, 14f, pressAnims[6].value());
        }
    }

    private void drawKeyCap(float kx, float ky, float kw, float kh, String label, String sub, float press) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        int bgTop = TonalScheme.mix(TonalScheme.withAlpha(s.surfaceLow, 215), TonalScheme.withAlpha(s.primaryContainer, 240), press);
        int bgBot = TonalScheme.mix(TonalScheme.withAlpha(s.surfaceDim, 228), TonalScheme.withAlpha(s.primary, 210), press * 0.65f);
        int rim = TonalScheme.mix(s.frostBorder, s.primary, press);
        int fg = TonalScheme.mix(s.onSurface, s.onPrimaryContainer, press);

        if (outlineGlow.getValue()) {
            MeowTheme.outlineGlowBackdrop(kx, ky, kw, kh, 6, s.primary, s.secondary, 0.72f + 0.55f * press);
        }
        DrawUtil.drawShadow(kx, ky, kw, kh, 6, 8, 0.5, 2, s.shadow);
        DrawUtil.roundedGradientVertical(kx, ky, kw, kh, 6, bgTop, bgBot);
        DrawUtil.drawRoundedOutline(kx, ky, kw, kh, 6, press > 0.05f ? 1.0 : 0.75, rim);
        if (outlineGlow.getValue()) {
            MeowTheme.outlineGlowRim(kx, ky, kw, kh, 6, s.primary, s.secondary, 0.72f + 0.55f * press);
        }

        if (sub == null) {
            int tw = font.getStringWidth(FontAtlas.TextStyle.SUBTITLE, label);
            font.drawString(FontAtlas.TextStyle.SUBTITLE, label, kx + (kw - tw) * 0.5f,
                    font.centeredY(FontAtlas.TextStyle.SUBTITLE, ky, kh), fg);
        } else {
            int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, label);
            int sw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, sub);
            font.drawString(FontAtlas.TextStyle.CAPTION, label, kx + (kw - tw) * 0.5f, ky + 3f, fg);
            font.drawString(FontAtlas.TextStyle.CAPTION, sub, kx + (kw - sw) * 0.5f, ky + 11.5f,
                    TonalScheme.mix(s.onSurfaceVariant, s.onPrimaryContainer, press));
        }
    }

    private void drawSpaceCap(float kx, float ky, float kw, float kh, float press) {
        TonalScheme s = MeowTheme.scheme();
        int bgTop = TonalScheme.mix(TonalScheme.withAlpha(s.surfaceLow, 215), TonalScheme.withAlpha(s.primaryContainer, 240), press);
        int bgBot = TonalScheme.mix(TonalScheme.withAlpha(s.surfaceDim, 228), TonalScheme.withAlpha(s.primary, 210), press * 0.65f);
        int rim = TonalScheme.mix(s.frostBorder, s.primary, press);
        int bar = TonalScheme.mix(s.onSurfaceVariant, s.onPrimaryContainer, press);

        if (outlineGlow.getValue()) {
            MeowTheme.outlineGlowBackdrop(kx, ky, kw, kh, 5, s.primary, s.secondary, 0.72f + 0.55f * press);
        }
        DrawUtil.drawShadow(kx, ky, kw, kh, 5, 8, 0.5, 2, s.shadow);
        DrawUtil.roundedGradientVertical(kx, ky, kw, kh, 5, bgTop, bgBot);
        DrawUtil.drawRoundedOutline(kx, ky, kw, kh, 5, press > 0.05f ? 1.0 : 0.75, rim);
        if (outlineGlow.getValue()) {
            MeowTheme.outlineGlowRim(kx, ky, kw, kh, 5, s.primary, s.secondary, 0.72f + 0.55f * press);
        }
        DrawUtil.drawRoundedRect(kx + kw * 0.25f, ky + (kh - 2.2f) * 0.5f, kw * 0.5f, 2.2f, 1.1f, bar);
    }

    private static boolean isDown(int keyCode) {
        if (keyCode == 0) return false;
        if (keyCode > 0) return Keyboard.isCreated() && Keyboard.isKeyDown(keyCode);
        int btn = keyCode + 100;
        return Mouse.isCreated() && btn >= 0 && Mouse.isButtonDown(btn);
    }
}
