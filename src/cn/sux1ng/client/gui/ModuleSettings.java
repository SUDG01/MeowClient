package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.component.UiColorPicker;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiScrollController;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.draw.ArrayListMod;
import cn.sux1ng.client.mod.mods.render.CapeMod;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.mod.mods.render.SlashEffectMod;
import cn.sux1ng.client.mod.mods.render.WarpTransitionMod;
import cn.sux1ng.client.mod.mods.render.YsmMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.CapeManager;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import cn.sux1ng.client.value.TextValue;
import cn.sux1ng.client.value.Value;
import cn.sux1ng.client.value.ValueGroup;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Material 3 Expressive module setting inspector powering the windowed ClickGUI.
 * Features animated switches, glowing gradient sliders, floating mode dropdown menus,
 * expandable inline HSVA color pickers, nested group accent rails, and damped scrolling.
 */
public final class ModuleSettings {
    private Mod mod;
    private int x, y, width, height;
    private NumberValue slider;
    private TextValue text;
    private boolean binding;
    private ModeValue openMenu;
    private float menuX, menuY, menuW, menuMaxH, menuScroll;
    private final UiAnim menuAnim = new UiAnim(0f);
    private ColorValue expandedColor;
    private final UiColorPicker colorPicker = new UiColorPicker();
    private final UiScrollController scroller = new UiScrollController();
    private final List<Row> rows = new ArrayList<>();
    private final Map<Object, UiAnim> hoverAnims = new IdentityHashMap<>();
    private final Map<BooleanValue, UiAnim> toggleAnims = new IdentityHashMap<>();
    private long lastFrameNanos;

    public boolean isCapturingKeyboard() {
        return binding || text != null;
    }

    public Mod selectedMod() {
        return mod;
    }

    public float scrollValue() {
        return scroller.target();
    }

    public void setScroll(float value) {
        scroller.jumpTo(value);
    }

    public String expandedColorName() {
        return expandedColor == null ? null : expandedColor.getName();
    }

    public void restoreExpandedColor(String valueName) {
        expandedColor = null;
        if (valueName == null || mod == null) return;
        expandedColor = findColorValue(mod.getValues(), valueName);
    }

    private static ColorValue findColorValue(List<? extends Value> values, String name) {
        for (Value<?> v : values) {
            if (v instanceof ColorValue && name.equals(v.getName())) return (ColorValue) v;
            if (v instanceof ValueGroup) {
                ColorValue found = findColorValue(((ValueGroup) v).getChildren(), name);
                if (found != null) return found;
            }
        }
        return null;
    }

    public void select(Mod next) {
        if (mod == next) return;
        mod = next;
        scroller.reset();
        slider = null;
        text = null;
        binding = false;
        openMenu = null;
        menuAnim.set(0f);
        expandedColor = null;
        colorPicker.release();
        hoverAnims.clear();
        toggleAnims.clear();
    }

    public void layout(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        rows.clear();
        if (mod == null) {
            scroller.setBounds(height, 0);
            return;
        }
        rows.add(new Row(null, 0, 26, 0));
        rows.add(new Row(null, 26, 26, 0));
        int top = 52;
        for (Value<?> value : mod.getValues()) {
            top = append(value, top, 0);
        }
        if (mod instanceof ArrayListMod) {
            rows.add(new Row(null, top, 30, 0, ACTION_ARRAYLIST_FILTER));
            top += 30;
        } else if (mod instanceof KillEffectMod) {
            rows.add(new Row(null, top, 30, 0, ACTION_TEST_KILL));
            top += 30;
            rows.add(new Row(null, top, 30, 0, ACTION_TEST_FINISHER));
            top += 30;
            rows.add(new Row(null, top, 30, 0, ACTION_TEST_VICTORY));
            top += 30;
            rows.add(new Row(null, top, 30, 0, ACTION_TEST_ECLIPSE));
            top += 30;
        } else if (mod instanceof SlashEffectMod) {
            rows.add(new Row(null, top, 30, 0, ACTION_TEST_SLASH));
            top += 30;
        } else if (mod instanceof YsmMod) {
            rows.add(new Row(null, top, 30, 0, ACTION_YSM_BROWSER));
            top += 30;
            rows.add(new Row(null, top, 30, 0, ACTION_YSM_WHEEL));
            top += 30;
        } else if (mod instanceof WarpTransitionMod) {
            rows.add(new Row(null, top, 30, 0, ACTION_TEST_WARP));
            top += 30;
        }
        scroller.setBounds(height, top);
    }

    private int append(Value<?> value, int top, int depth) {
        if (!value.isVisible()) return top;
        int h;
        if (value instanceof ValueGroup) {
            h = 24;
        } else if (value instanceof BooleanValue) {
            h = 28;
        } else if (value instanceof ColorValue && value == expandedColor) {
            h = 38 + Math.round(UiColorPicker.HEIGHT) + 6;
        } else {
            h = 38;
        }
        rows.add(new Row(value, top, h, depth));
        top += h;
        if (value instanceof ValueGroup) {
            for (Value<?> child : ((ValueGroup) value).getChildren()) {
                top = append(child, top, depth + 1);
            }
        }
        return top;
    }

    public void wheel(int delta) {
        if (delta == 0) return;
        if (openMenu != null) {
            float fullH = UiControls.menuFullHeight(openMenu.getModes().length);
            float maxS = Math.max(0f, fullH - menuMaxH);
            menuScroll = Math.max(0f, Math.min(maxS, menuScroll - Integer.signum(delta) * 22f));
            return;
        }
        scroller.wheel(delta, 30f);
        layout(x, y, width, height);
    }

    public void draw(int mx, int my) {
        if (mod == null) return;
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;
        scroller.update(dt);
        menuAnim.to(openMenu != null ? 1f : 0f, 160f, UiEase.EMPHASIZED_DECELERATE);
        menuAnim.update(dt);

        if (slider != null) updateSlider(mx);
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        int scroll = scroller.intValue();
        boolean pointerAllowed = openMenu == null && mx >= x && mx < x + width && my >= y && my < y + height;

        try (UiClip clip = new UiClip(x, y, width, height)) {
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                int top = y + row.top - scroll;
                int left = rowLeft(row);
                int w = rowWidth(row);
                int cardHeight = row.height - 4;
                if (top + row.height < y || top >= y + height) continue;

                // Nested ValueGroup vertical accent rail (NeoRaven Onyx style)
                if (row.depth > 0) {
                    DrawUtil.drawRoundedRect(x + (row.depth - 1) * 8 + 3, top, 1.5, row.height, 0.75,
                            TonalScheme.withAlpha(s.primary, 95));
                }

                Value<?> value = row.value;
                if (value instanceof ValueGroup) {
                    String title = ClientLanguage.value(value);
                    float ty = font.centeredY(FontAtlas.TextStyle.CAPTION, top + 3, row.height - 3);
                    DrawUtil.drawCircle(left + 6, top + row.height * 0.56, 2.0, s.primary);
                    font.drawString(FontAtlas.TextStyle.CAPTION,
                            font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, title, w - 16),
                            left + 12, ty, s.primary);
                    int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, title);
                    if (w - tw - 24 > 12) {
                        DrawUtil.roundedGradient(left + tw + 18, top + row.height * 0.54, w - tw - 22, 0.9, 0.45,
                                TonalScheme.withAlpha(s.primary, 110),
                                TonalScheme.withAlpha(s.outlineVariant, 25));
                    }
                    continue;
                }

                Object animKey = value != null ? value : Integer.valueOf(i);
                int baseHeaderH = (value instanceof ColorValue && value == expandedColor) ? 34 : cardHeight;
                boolean hover = pointerAllowed && mx >= left && mx < left + w
                        && my >= Math.max(y, top) && my < Math.min(y + height, top + baseHeaderH);
                UiAnim hAnim = hoverAnims.computeIfAbsent(animKey, k -> new UiAnim(0f));
                hAnim.to(hover ? 1f : 0f, 130f, UiEase.STANDARD);
                hAnim.update(dt);
                float hv = hAnim.value();

                int cardTopBg = MeowTheme.glassSurface(TonalScheme.mix(s.surface, s.surfaceHigh, hv * 0.85f),
                        Math.round(112 + 34 * hv), Math.round(146 + 32 * hv));
                int cardBotBg = MeowTheme.glassSurface(TonalScheme.mix(s.surfaceLow, s.surface, hv * 0.65f),
                        Math.round(94 + 30 * hv), Math.round(130 + 28 * hv));
                DrawUtil.roundedGradientVertical(left, top, w, cardHeight, 9, cardTopBg, cardBotBg);
                DrawUtil.drawRoundedOutline(left, top, w, cardHeight, 9, 0.75,
                        TonalScheme.mix(TonalScheme.withAlpha(s.frostBorder, s.dark ? 58 : 96),
                                TonalScheme.withAlpha(s.primary, 175), hv * 0.65f));

                if (row.action != 0) {
                    int accent = row.action == ACTION_TEST_KILL ? 0xFFFF6EAB
                            : row.action == ACTION_TEST_FINISHER ? 0xFFFFB8D8
                            : row.action == ACTION_TEST_VICTORY ? 0xFFFFC852
                            : row.action == ACTION_TEST_ECLIPSE ? 0xFFFF3A4E
                            : row.action == ACTION_TEST_SLASH ? 0xFFFF385C
                            : row.action == ACTION_YSM_BROWSER ? 0xFF7AE8FF
                            : row.action == ACTION_YSM_WHEEL ? 0xFFFF9AD2 : s.primary;
                    int bgLeft = row.action == ACTION_TEST_FINISHER
                            ? TonalScheme.mix(0xFF421C35, s.surfaceHigh, 0.25f - hv * 0.20f)
                            : TonalScheme.mix(s.primaryContainer, s.surfaceHigh, 0.35f - hv * 0.25f);
                    int bgRight = row.action == ACTION_TEST_FINISHER
                            ? TonalScheme.mix(0xFF3A2442, 0xFF5D2D4E, 0.35f + hv * 0.45f)
                            : TonalScheme.mix(s.surfaceHigh, s.primaryContainer, 0.25f + hv * 0.35f);
                    DrawUtil.roundedGradient(left, top, w, cardHeight, 9, bgLeft, bgRight);
                    DrawUtil.drawRoundedOutline(left, top, w, cardHeight, 9, 0.9,
                            TonalScheme.withAlpha(accent, Math.round(140 + 85 * hv)));
                    if (row.action == ACTION_ARRAYLIST_FILTER) {
                        ClientIcons.filterList(left + 14, top + cardHeight * 0.5, accent);
                        String title = ClientLanguage.ui("Manage Modules");
                        int shown = 0, total = 0;
                        if (MeowClient.modManager != null) {
                            total = MeowClient.modManager.getMods().size();
                            for (Mod m : MeowClient.modManager.getMods()) if (m.isShownInArrayList()) shown++;
                        }
                        String badge = shown + "/" + total;
                        int bw = Math.max(32, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), s.onSurface);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                s.surfaceLowest, accent, TonalScheme.withAlpha(accent, 110));
                    } else if (row.action == ACTION_TEST_KILL) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 4.5, accent);
                        String title = ClientLanguage.ui("Test Kill Effect");
                        KillEffectMod ke = (KillEffectMod) mod;
                        String badge = "#" + Math.min(6, (ke.getStreak() >= 6 ? 0 : ke.getStreak()) + 1);
                        int bw = Math.max(26, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), s.onSurface);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(accent, 55), 0xFFFFE2F0, TonalScheme.withAlpha(accent, 150));
                    } else if (row.action == ACTION_TEST_FINISHER) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 5.0, 0xFFFFDF8E);
                        String title = ClientLanguage.ui("Test Finisher");
                        String badge = ClientLanguage.isChinese() ? "终结" : "FINAL";
                        int bw = Math.max(32, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), 0xFFFFF4FA);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(0xFFFFD87A, 55), 0xFFFFF2C8, TonalScheme.withAlpha(0xFFFFD87A, 165));
                    } else if (row.action == ACTION_TEST_SLASH) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 4.5, accent);
                        String title = ClientLanguage.ui("Test Slash");
                        String badge = "X";
                        int bw = Math.max(24, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), s.onSurface);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(accent, 55), 0xFFFFDCE2, TonalScheme.withAlpha(accent, 165));
                    } else if (row.action == ACTION_YSM_BROWSER) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 4.5, accent);
                        String title = ClientLanguage.ui("Open YSM Browser");
                        String badge = "3D";
                        int bw = Math.max(26, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), s.onSurface);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(accent, 52), 0xFFDDF9FF, TonalScheme.withAlpha(accent, 155));
                    } else if (row.action == ACTION_YSM_WHEEL) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 4.5, accent);
                        String title = ClientLanguage.ui("Open Emote Wheel");
                        YsmMod ym = (YsmMod) mod;
                        String badge = ym.emoteKey.getValue();
                        int bw = Math.max(24, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), s.onSurface);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(accent, 52), 0xFFFFE5F5, TonalScheme.withAlpha(accent, 155));
                    } else if (row.action == ACTION_TEST_VICTORY) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 5.0, 0xFFFFD86E);
                        String title = ClientLanguage.ui("Test Victory");
                        String badge = ((KillEffectMod) mod).victoryMode.is("Champions2021") ? "2021" : "2023";
                        int bw = Math.max(30, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), 0xFFFFF4DC);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(0xFFFFC852, 55), 0xFFFFEEB8, TonalScheme.withAlpha(0xFFFFC852, 165));
                    } else if (row.action == ACTION_TEST_ECLIPSE) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 4.8, 0xFFFF3A4E);
                        String title = ClientLanguage.ui("Test Eclipse");
                        String badge = ClientLanguage.isChinese() ? "血月" : "ECLIPSE";
                        int bw = Math.max(32, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), 0xFFFFE2E6);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(0xFFFF2A42, 55), 0xFFFFCBD2, TonalScheme.withAlpha(0xFFFF2A42, 165));
                    } else if (row.action == ACTION_TEST_WARP) {
                        ClientIcons.sparkle(left + 14, top + cardHeight * 0.5, 4.5, accent);
                        String title = ClientLanguage.ui("Test Warp");
                        String badge = ClientLanguage.isChinese() ? "跃迁" : "WARP";
                        int bw = Math.max(30, font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12);
                        font.drawString(font.trimStringToWidth(title, Math.max(20, w - bw - 34)),
                                left + 25, font.centeredY(top, cardHeight), s.onSurface);
                        UiControls.pill(left + w - bw - 7, top + (cardHeight - 14) * 0.5f, bw, 14, badge,
                                TonalScheme.withAlpha(accent, 52), 0xFFDDF7FF, TonalScheme.withAlpha(accent, 155));
                    }
                    continue;
                }

                if (i < 2) {
                    String label = ClientLanguage.ui(i == 0 ? "Key" : "Bind");
                    String result = i == 0
                            ? (binding ? ClientLanguage.ui("Press key...")
                                : mod.getKey() == 0 ? ClientLanguage.ui("None") : Keyboard.getKeyName(mod.getKey()))
                            : ClientLanguage.bindMode(mod.getBindMode());
                    float textY = font.centeredY(top, cardHeight);
                    font.drawString(font.trimStringToWidth(label, w / 2 - 10), left + 9, textY, s.onSurface);
                    int pillW = Math.min(w / 2, Math.max(36, font.getStringWidth(FontAtlas.TextStyle.CAPTION, result) + 16));
                    int pillBg = (i == 0 && binding) ? s.primaryContainer : s.surfaceHighest;
                    int pillFg = (i == 0 && binding) ? s.onPrimaryContainer : s.onSurface;
                    UiControls.pill(left + w - pillW - 6, top + (cardHeight - 15) * 0.5f, pillW, 15,
                            result, pillBg, pillFg, (i == 0 && binding) ? s.primary : 0);
                } else if (value instanceof BooleanValue) {
                    BooleanValue bv = (BooleanValue) value;
                    UiAnim tAnim = toggleAnims.computeIfAbsent(bv, k -> new UiAnim(bv.getValue() ? 1f : 0f));
                    tAnim.to(bv.getValue() ? 1f : 0f, 190f, UiEase.EMPHASIZED_DECELERATE);
                    tAnim.update(dt);
                    font.drawString(font.trimStringToWidth(ClientLanguage.value(bv), w - 48),
                            left + 9, font.centeredY(top, cardHeight), s.onSurface);
                    MeowTheme.m3Toggle(left + w - 34, top + (cardHeight - 14) * 0.5, 26, 14, tAnim.value(), hv, false);
                } else if (value instanceof NumberValue) {
                    NumberValue n = (NumberValue) value;
                    String number = number(n.getValue());
                    int chipW = Math.min(w / 2, Math.max(28, font.getStringWidth(FontAtlas.TextStyle.CAPTION, number) + 12));
                    int chipX = left + w - chipW - 7;
                    int chipY = top + 4;
                    font.drawString(font.trimStringToWidth(ClientLanguage.value(n), chipX - (left + 9) - 6),
                            left + 9, font.centeredY(chipY, 14), s.onSurface);
                    UiControls.pill(chipX, chipY, chipW, 14, number,
                            slider == n ? s.primaryContainer : s.surfaceHighest,
                            slider == n ? s.onPrimaryContainer : s.primary, 0);
                    int trackX = trackLeft(row), trackW = trackWidth(row);
                    float trackY = top + cardHeight - 9f;
                    double range = n.getMax() - n.getMin();
                    float frac = range == 0 ? 0f : (float) ((n.getValue() - n.getMin()) / range);
                    UiControls.slider(trackX, trackY, trackW, frac, hv, slider == n);
                } else if (value instanceof ModeValue) {
                    ModeValue mv = (ModeValue) value;
                    String modeLabel = ClientLanguage.mode(mv);
                    int chipW = Math.min(Math.max(64, w / 2 + 12), Math.max(64, font.getStringWidth(modeLabel) + 28));
                    int chipX = left + w - chipW - 7;
                    int chipH = 22;
                    int chipY = top + (cardHeight - chipH) / 2;
                    font.drawString(font.trimStringToWidth(ClientLanguage.value(mv), Math.max(24, chipX - (left + 9) - 8)),
                            left + 9, font.centeredY(top, cardHeight), s.onSurface);
                    boolean isOpen = openMenu == mv;
                    DrawUtil.drawRoundedRect(chipX, chipY, chipW, chipH, 7,
                            isOpen ? s.primaryContainer : TonalScheme.mix(s.surfaceHighest, s.primaryContainer, hv * 0.5f));
                    DrawUtil.drawRoundedOutline(chipX, chipY, chipW, chipH, 7, isOpen ? 0.95 : 0.75,
                            isOpen ? s.primary : TonalScheme.withAlpha(s.outlineVariant, 150));
                    font.drawString(font.trimStringToWidth(modeLabel, chipW - 22), chipX + 8,
                            font.centeredY(chipY, chipH), isOpen ? s.onPrimaryContainer : s.primary);
                    ClientIcons.chevron(chipX + chipW - 10, chipY + chipH * 0.5, !isOpen,
                            isOpen ? s.onPrimaryContainer : s.onSurfaceVariant);
                } else if (value instanceof ColorValue) {
                    ColorValue c = (ColorValue) value;
                    font.drawString(FontAtlas.TextStyle.CAPTION,
                            font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(c), w - 40),
                            left + 9, top + 4, s.onSurfaceVariant);
                    font.drawString(font.trimStringToWidth("#" + c.getHexCode(), w - 42),
                            left + 9, top + 17, s.onSurface);
                    float swX = left + w - 28f, swY = top + 9f;
                    DrawUtil.drawBloom(swX, swY, 20, 14, 6, 6, TonalScheme.withAlpha(c.getRGB(), 65));
                    DrawUtil.drawRoundedRect(swX, swY, 20, 14, 6, c.getRGB());
                    DrawUtil.drawRoundedOutline(swX, swY, 20, 14, 6, 1.0,
                            expandedColor == c ? s.primary : s.frostBorder);
                    if (expandedColor == c) {
                        colorPicker.draw(c, left + 5, top + 34, w - 10, mx, my);
                    }
                } else if (value instanceof TextValue) {
                    TextValue tv = (TextValue) value;
                    boolean capePicker = mod instanceof CapeMod && "CapeFile".equals(tv.getName());
                    font.drawString(FontAtlas.TextStyle.CAPTION,
                            font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(tv), w - 18),
                            left + 9, top + 4, s.onSurfaceVariant);
                    String val = tv.getValue();
                    boolean editing = text == tv;
                    int pickW = capePicker ? 36 : 0;
                    int boxW = w - 14 - (capePicker ? pickW + 4 : 0);
                    DrawUtil.drawRoundedRect(left + 7, top + 15, boxW, cardHeight - 18, 5,
                            editing ? s.surfaceLowest : s.surfaceHigh);
                    if (editing) {
                        DrawUtil.drawRoundedOutline(left + 7, top + 15, boxW, cardHeight - 18, 5, 0.9, s.primary);
                    }
                    boolean caret = editing && ((System.currentTimeMillis() / 520L) & 1L) == 0L;
                    String shown = (capePicker && !editing && val.isEmpty())
                            ? ClientLanguage.ui("Auto")
                            : (val + (caret ? "|" : ""));
                    int textCol = (capePicker && !editing && val.isEmpty()) ? s.onSurfaceVariant : s.onSurface;
                    font.drawString(font.trimStringToWidth(shown, Math.max(12, boxW - 8)),
                            left + 11, font.centeredY(top + 15, cardHeight - 18), textCol);
                    if (capePicker) {
                        int pickX = left + w - pickW - 7;
                        boolean pickHov = pointerAllowed && mx >= pickX && mx < pickX + pickW
                                && my >= top + 15 && my < top + cardHeight - 3;
                        UiControls.pill(pickX, top + 15, pickW, cardHeight - 18, ClientLanguage.ui("Pick"),
                                pickHov ? s.primaryContainer : s.surfaceHighest,
                                pickHov ? s.onPrimaryContainer : s.primary,
                                pickHov ? s.primary : 0);
                    }
                }
            }
        }

        // Draw floating Mode dropdown popup above all clipped rows
        if (openMenu != null) {
            String[] modes = openMenu.getModes();
            String[] labels = new String[modes.length];
            int selIdx = 0;
            for (int m = 0; m < modes.length; m++) {
                labels[m] = ClientLanguage.option(openMenu.getName(), modes[m]);
                if (modes[m].equalsIgnoreCase(openMenu.getValue())) selIdx = m;
            }
            int hoveredIdx = (mx >= menuX && mx < menuX + menuW && my >= menuY && my < menuY + menuMaxH)
                    ? UiControls.menuIndexAt(menuY, my, menuScroll, modes.length) : -1;
            UiControls.modeMenu(menuX, menuY, menuW, menuMaxH, labels, selIdx, hoveredIdx, menuScroll, menuAnim.value());
        }

        boolean sbHover = mx >= x + width - 6 && mx <= x + width + 2 && my >= y && my < y + height;
        scroller.drawScrollbar(x + width - 3, y, 2.5f, sbHover);
    }

    public boolean hasOpenMenu() {
        return openMenu != null;
    }

    /**
     * Handles clicks while a floating ModeValue dropdown popup is open.
     * Always consumes the click so items underneath (e.g. Theme below Style) never get clicked through.
     */
    public boolean clickOpenMenu(int mx, int my, int button) {
        if (openMenu == null) return false;
        ModeValue active = openMenu;
        String[] modes = active.getModes();
        float popH = Math.min(UiControls.menuFullHeight(modes.length), menuMaxH);
        if (button == 0 && mx >= menuX && mx < menuX + menuW && my >= menuY && my < menuY + popH) {
            int idx = UiControls.menuIndexAt(menuY, my, menuScroll, modes.length);
            if (idx >= 0 && idx < modes.length) {
                active.setValue(modes[idx]);
            }
        }
        openMenu = null;
        return true;
    }

    public void click(int mx, int my, int button) {
        slider = null;
        text = null;
        binding = false;
        colorPicker.release();
        if (mod == null) {
            openMenu = null;
            return;
        }

        // Handle clicks on open ModeValue floating popup first
        if (clickOpenMenu(mx, my, button)) {
            return;
        }

        if (mx < x || mx >= x + width || my < y || my >= y + height) return;
        int scroll = scroller.intValue();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int top = y + row.top - scroll;
            int cardHeight = row.height - 4;
            if (my < top || my >= top + cardHeight) continue;
            Value<?> value = row.value;
            if (row.action == ACTION_ARRAYLIST_FILTER && button == 0) {
                Minecraft mc = Minecraft.getMinecraft();
                if (mc != null) mc.displayGuiScreen(new ArrayListFilterScreen(mc.currentScreen));
                return;
            }
            if (row.action == ACTION_TEST_KILL && button == 0 && mod instanceof KillEffectMod) {
                KillEffectMod ke = (KillEffectMod) mod;
                if (!ke.isEnable()) ke.setEnable(true);
                ke.triggerPreviewKill();
                return;
            }
            if (row.action == ACTION_TEST_FINISHER && button == 0 && mod instanceof KillEffectMod) {
                KillEffectMod ke = (KillEffectMod) mod;
                if (!ke.isEnable()) ke.setEnable(true);
                ke.triggerPreviewFinisher();
                return;
            }
            if (row.action == ACTION_TEST_SLASH && button == 0 && mod instanceof SlashEffectMod) {
                SlashEffectMod se = (SlashEffectMod) mod;
                if (!se.isEnable()) se.setEnable(true);
                se.triggerPreview();
                return;
            }
            if (row.action == ACTION_YSM_BROWSER && button == 0 && mod instanceof YsmMod) {
                Minecraft mc = Minecraft.getMinecraft();
                if (mc != null) mc.displayGuiScreen(new YsmBrowserScreen(mc.currentScreen));
                return;
            }
            if (row.action == ACTION_YSM_WHEEL && button == 0 && mod instanceof YsmMod) {
                YsmMod ym = (YsmMod) mod;
                if (!ym.isEnable()) ym.setEnable(true);
                Minecraft mc = Minecraft.getMinecraft();
                if (mc != null) mc.displayGuiScreen(new YsmEmoteWheelScreen());
                return;
            }
            if (row.action == ACTION_TEST_VICTORY && button == 0 && mod instanceof KillEffectMod) {
                KillEffectMod ke = (KillEffectMod) mod;
                if (!ke.isEnable()) ke.setEnable(true);
                ke.triggerPreviewVictory();
                return;
            }
            if (row.action == ACTION_TEST_ECLIPSE && button == 0 && mod instanceof KillEffectMod) {
                KillEffectMod ke = (KillEffectMod) mod;
                if (!ke.isEnable()) ke.setEnable(true);
                ke.triggerPreviewEclipse();
                return;
            }
            if (row.action == ACTION_TEST_WARP && button == 0 && mod instanceof WarpTransitionMod) {
                WarpTransitionMod wt = (WarpTransitionMod) mod;
                if (!wt.isEnable()) wt.setEnable(true);
                wt.triggerPreview();
                return;
            }
            if (i == 0 && button == 0) {
                binding = true;
            } else if (i == 1 && button == 0) {
                Mod.BindMode[] modes = Mod.BindMode.values();
                mod.setBindMode(modes[(mod.getBindMode().ordinal() + 1) % modes.length]);
            } else if (value instanceof BooleanValue && button == 0) {
                ((BooleanValue) value).setValue(!((BooleanValue) value).getValue());
            } else if (value instanceof ModeValue) {
                ModeValue mv = (ModeValue) value;
                if (button == 1) {
                    mv.cycle();
                } else if (button == 0) {
                    openMenuFor(mv, row, top, cardHeight);
                }
            } else if (value instanceof NumberValue && button == 0) {
                slider = (NumberValue) value;
                updateSlider(mx);
            } else if (value instanceof TextValue && button == 0) {
                TextValue tv = (TextValue) value;
                int left = rowLeft(row), w = rowWidth(row);
                if (mod instanceof CapeMod && "CapeFile".equals(tv.getName()) && mx >= left + w - 45) {
                    cycleLocalCape((CapeMod) mod, tv);
                } else {
                    text = tv;
                }
            } else if (value instanceof ColorValue) {
                ColorValue c = (ColorValue) value;
                int left = rowLeft(row), w = rowWidth(row);
                if (expandedColor == c && my >= top + 34) {
                    colorPicker.mouseClicked(c, left + 5, top + 34, w - 10, mx, my, button);
                } else if (button == 0 && Keyboard.isCreated()
                        && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT))) {
                    c.setAlpha((c.getAlpha() + 32) % 256);
                } else if (button == 0) {
                    expandedColor = (expandedColor == c) ? null : c;
                    layout(x, y, width, height);
                } else if (button == 1) {
                    c.setSaturation(c.getSaturation() >= 0.9f ? 0.3f : c.getSaturation() + 0.2f);
                } else if (button == 2) {
                    c.setBrightness(c.getBrightness() >= 0.9f ? 0.3f : c.getBrightness() + 0.2f);
                }
            }
            return;
        }
    }

    private void openMenuFor(ModeValue mv, Row row, int top, int cardHeight) {
        int left = rowLeft(row);
        int w = rowWidth(row);
        menuW = Math.min(w - 8, Math.max(96f, w * 0.62f));
        menuX = left + w - menuW - 6f;
        float fullH = UiControls.menuFullHeight(mv.getModes().length);
        float spaceBelow = (y + height) - (top + cardHeight + 3);
        float spaceAbove = (top - 3) - y;
        if (spaceBelow >= Math.min(fullH, 92f) || spaceBelow >= spaceAbove) {
            menuMaxH = Math.max(48f, Math.min(fullH, Math.max(spaceBelow, 76f)));
            menuY = top + cardHeight + 2f;
        } else {
            menuMaxH = Math.max(48f, Math.min(fullH, spaceAbove));
            menuY = Math.max(y, top - menuMaxH - 2f);
        }
        menuScroll = 0f;
        openMenu = mv;
        menuAnim.set(0.15f);
        menuAnim.to(1f, 160f, UiEase.EMPHASIZED_DECELERATE);
    }

    private void updateSlider(int mx) {
        for (Row row : rows) {
            if (row.value == slider) {
                double t = Math.max(0, Math.min(1, (mx - trackLeft(row)) / (double) trackWidth(row)));
                slider.setValue(slider.getMin() + t * (slider.getMax() - slider.getMin()));
                return;
            }
        }
        slider = null;
    }

    private int rowLeft(Row row) {
        return x + row.depth * 8;
    }

    private int rowWidth(Row row) {
        int gutter = scroller.isScrollable() ? 7 : 0;
        return x + width - gutter - rowLeft(row);
    }

    private int trackLeft(Row row) {
        return rowLeft(row) + 9;
    }

    private int trackWidth(Row row) {
        return Math.max(1, rowWidth(row) - 18);
    }

    public void release() {
        slider = null;
        colorPicker.release();
    }

    public void blur() {
        slider = null;
        text = null;
        binding = false;
        openMenu = null;
        colorPicker.release();
    }

    public boolean key(char c, int code) {
        if (openMenu != null && code == Keyboard.KEY_ESCAPE) {
            openMenu = null;
            return true;
        }
        if (binding) {
            if (code != Keyboard.KEY_ESCAPE) {
                mod.setKey(code == Keyboard.KEY_DELETE || code == Keyboard.KEY_BACK ? 0 : code);
            }
            binding = false;
            return true;
        }
        if (text == null) return false;
        if (code == Keyboard.KEY_ESCAPE || code == Keyboard.KEY_RETURN) {
            text = null;
        } else if (code == Keyboard.KEY_BACK) {
            String s = text.getValue();
            if (!s.isEmpty()) text.setValue(s.substring(0, s.length() - 1));
        } else if (c >= 32 && c != 127 && text.getValue().length() < 80) {
            text.setValue(text.getValue() + c);
        }
        return true;
    }

    public static void cycleLocalCape(CapeMod capeMod, TextValue capeFile) {
        Minecraft mc = Minecraft.getMinecraft();
        List<String> files = CapeManager.listLocalCapeNames(mc == null ? null : mc.mcDataDir);
        if (files.isEmpty()) {
            capeFile.setValue("");
        } else {
            String cur = capeFile.getValue() == null ? "" : capeFile.getValue().trim();
            int idx = -1;
            for (int i = 0; i < files.size(); i++) {
                if (files.get(i).equalsIgnoreCase(cur)) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                capeFile.setValue(files.get(0));
            } else if (idx + 1 < files.size()) {
                capeFile.setValue(files.get(idx + 1));
            } else {
                capeFile.setValue("");
            }
        }
        if (capeMod != null) {
            CapeManager.configure(capeMod.capeStyle.getValue(), capeMod.optifine.getValue(),
                    capeMod.capeColor.getColor().getRGB(), capeFile.getValue());
            CapeManager.refreshLocalCapeIfChanged();
        }
    }

    private static String number(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static final int ACTION_ARRAYLIST_FILTER = 1;
    private static final int ACTION_TEST_KILL = 2;
    private static final int ACTION_TEST_FINISHER = 3;
    private static final int ACTION_TEST_SLASH = 6;
    private static final int ACTION_YSM_BROWSER = 7;
    private static final int ACTION_YSM_WHEEL = 8;
    private static final int ACTION_TEST_VICTORY = 9;
    private static final int ACTION_TEST_ECLIPSE = 10;
    private static final int ACTION_TEST_WARP = 11;

    private static final class Row {
        final Value<?> value;
        final int top, height, depth, action;

        Row(Value<?> value, int top, int height, int depth) {
            this(value, top, height, depth, 0);
        }

        Row(Value<?> value, int top, int height, int depth, int action) {
            this.value = value;
            this.top = top;
            this.height = height;
            this.depth = depth;
            this.action = action;
        }
    }
}
