package cn.sux1ng.client.gui.clickgui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.ArrayListFilterScreen;
import cn.sux1ng.client.gui.ClickGuiState;
import cn.sux1ng.client.gui.ModuleSettings;
import cn.sux1ng.client.gui.YsmBrowserScreen;
import cn.sux1ng.client.gui.YsmEmoteWheelScreen;
import cn.sux1ng.client.gui.component.UiColorPicker;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.draw.ArrayListMod;
import cn.sux1ng.client.mod.mods.draw.ClickGUIMod;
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
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import cn.sux1ng.client.value.TextValue;
import cn.sux1ng.client.value.Value;
import cn.sux1ng.client.value.ValueGroup;
import org.lwjgl.input.Keyboard;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Animated Material 3 module row and inline settings drawer for Dropdown ClickGUI.
 * Shares {@link UiControls} and {@link UiColorPicker} with the windowed ClickGUI.
 */
public class ModPanel {
    public Mod mod;
    public int x, y, width;
    public int height = 26;
    public int finalHeight = 26;

    public boolean extended = false;
    private boolean binding = false;
    private TextValue editingText;
    private NumberValue draggingNumber;
    private ColorValue expandedColor;
    private final UiColorPicker colorPicker = new UiColorPicker();

    private final UiAnim hoverAnim = new UiAnim(0f);
    private final UiAnim enableAnim = new UiAnim(0f);
    private final UiAnim expandAnim = new UiAnim(0f);
    private final Map<BooleanValue, UiAnim> boolAnims = new IdentityHashMap<>();

    public ModPanel(Mod mod) {
        this.mod = mod;
        this.enableAnim.set(mod.isEnable() ? 1f : 0f);
    }

    public boolean isCapturingKeyboard() {
        return binding || editingText != null;
    }

    public boolean isDragging() {
        return draggingNumber != null || colorPicker.isDragging();
    }

    public void blur() {
        editingText = null;
        binding = false;
        colorPicker.release();
    }

    public void setExtendedInstant(boolean ext) {
        this.extended = ext;
        this.expandAnim.set(ext ? 1f : 0f);
    }

    public String expandedColorName() {
        return expandedColor == null ? null : expandedColor.getName();
    }

    public void restoreExpandedColor(String valueName) {
        expandedColor = null;
        if (valueName == null || mod == null) return;
        expandedColor = findColorValue(mod.getValues(), valueName);
    }

    private static ColorValue findColorValue(java.util.List<? extends Value> values, String name) {
        for (Value<?> v : values) {
            if (v instanceof ColorValue && name.equals(v.getName())) return (ColorValue) v;
            if (v instanceof ValueGroup) {
                ColorValue found = findColorValue(((ValueGroup) v).getChildren(), name);
                if (found != null) return found;
            }
        }
        return null;
    }

    public boolean isHeaderHovered(int mouseX, int mouseY) {
        return isHovered(mouseX, mouseY, x + 4, y + 1, width - 8, height - 2);
    }

    public float measureHeight() {
        float settingsH = measureSettingsHeight();
        return height + settingsH * expandAnim.value();
    }

    private float measureSettingsHeight() {
        float total = 34f; // Key + Bind rows
        for (Value<?> value : mod.getValues()) {
            if (!value.isVisible()) continue;
            total += valueHeight(value);
        }
        total += 18f; // ArrayList visibility row
        if (mod instanceof ArrayListMod || mod instanceof SlashEffectMod || mod instanceof WarpTransitionMod) {
            total += 18f;
        } else if (mod instanceof YsmMod) {
            total += 36f;
        } else if (mod instanceof KillEffectMod) {
            total += 72f;
        }
        return total + 4f;
    }

    private float valueHeight(Value<?> value) {
        if (value instanceof ValueGroup) {
            float total = 15f;
            for (Value<?> child : ((ValueGroup) value).getChildren()) {
                if (child.isVisible()) total += valueHeight(child);
            }
            return total;
        }
        if (value instanceof NumberValue) return 24f;
        if (value instanceof ColorValue) return value == expandedColor ? 18f + UiColorPicker.HEIGHT + 4f : 18f;
        return 18f;
    }

    public void drawScreen(int mouseX, int mouseY, float dt) {
        boolean hovered = isHovered(mouseX, mouseY, x + 4, y + 1, width - 8, height - 2);
        hoverAnim.to(hovered ? 1f : 0f, 130f, UiEase.STANDARD);
        hoverAnim.update(dt);
        enableAnim.to(mod.isEnable() ? 1f : 0f, 190f, UiEase.EMPHASIZED_DECELERATE);
        enableAnim.update(dt);
        expandAnim.to(extended ? 1f : 0f, 220f, UiEase.EMPHASIZED_DECELERATE);
        expandAnim.update(dt);

        TonalScheme s = MeowTheme.scheme();
        UiFont fr = UiFont.get();
        float en = enableAnim.value();
        float hv = hoverAnim.value();

        int base = TonalScheme.mix(s.surface, s.primaryContainer, en);
        int bgColor = TonalScheme.mix(base, s.surfaceHigh, hv * (1f - en * 0.5f));
        int darkA = Math.round(76 + 96 * en + 36 * hv * (1f - en * 0.5f));
        int lightA = Math.round(112 + 94 * en + 32 * hv * (1f - en * 0.5f));
        DrawUtil.drawRoundedRect(x + 4, y + 1, width - 8, height - 3, 8,
                MeowTheme.glassSurface(bgColor, darkA, lightA));
        if (en > 0.05f) {
            DrawUtil.drawRoundedRect(x + 5, y + 6, 2.2, (height - 13) * en, 1.1, s.primary);
            DrawUtil.drawRoundedOutline(x + 4, y + 1, width - 8, height - 3, 8, 0.75,
                    TonalScheme.withAlpha(s.primary, Math.round(120 * en)));
        }

        int inactiveText = TonalScheme.mix(s.onSurface, s.onSurfaceVariant, 0.30f);
        int textColor = TonalScheme.mix(inactiveText, s.onPrimaryContainer, en);
        boolean fav = ClickGuiState.isFavorite(mod);
        boolean showStar = fav || hovered;
        int starX = x + width - (mod.getValues().isEmpty() ? 22 : 33);
        double starY = y + height * 0.5 - 0.5;
        String text = binding ? ClientLanguage.ui("Press key...") : ClientLanguage.module(mod);
        fr.drawString(fr.trimStringToWidth(text, width - (showStar ? 46 : 36)), x + 11,
                fr.centeredY(y + 1, height - 3), textColor);

        if (showStar) {
            boolean starHov = Math.abs(mouseX - starX) <= 6 && Math.abs(mouseY - starY) <= 7;
            ClientIcons.star(starX, starY, 3.3, fav,
                    fav ? 0xFFFFD278 : (starHov ? s.primary : TonalScheme.withAlpha(s.onSurfaceVariant, 160)));
        }
        if (!mod.getValues().isEmpty()) {
            ClientIcons.chevron(x + width - 22, y + height * 0.5 - 0.5, extended,
                    extended ? s.primary : s.onSurfaceVariant);
        }
        DrawUtil.drawCircle(x + width - 10, y + height * 0.5 - 0.5, 2.6,
                TonalScheme.mix(s.outline, s.primary, en));

        float settingsFullH = measureSettingsHeight();
        float shownSettings = settingsFullH * expandAnim.value();
        finalHeight = Math.round(height + shownSettings);

        if (shownSettings > 1f) {
            try (UiClip clip = new UiClip(x + 4, y + height, width - 8, shownSettings)) {
                DrawUtil.drawRoundedRect(x + 5, y + height, width - 10, settingsFullH - 2, 7,
                        MeowTheme.glassSurface(s.surfaceLowest, 134, 166));
                DrawUtil.drawRoundedOutline(x + 5, y + height, width - 10, settingsFullH - 2, 7, 0.65,
                        TonalScheme.withAlpha(s.frostBorder, s.dark ? 54 : 88));
                int sy = y + height + 2;

                // Bind mode row
                String bind = ClientLanguage.ui("Bind") + ": " + ClientLanguage.bindMode(mod.getBindMode());
                fr.drawString(FontAtlas.TextStyle.CAPTION,
                        fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, bind, width - 18),
                        x + 9, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, 16), s.onSurface);
                sy += 16;

                // Keybind row
                String key = binding ? ClientLanguage.ui("Press key...")
                        : mod.getKey() == 0 ? ClientLanguage.ui("None") : Keyboard.getKeyName(mod.getKey());
                fr.drawString(FontAtlas.TextStyle.CAPTION,
                        fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.ui("Key") + ": " + key, width - 18),
                        x + 9, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, 16), binding ? s.primary : s.onSurface);
                sy += 16;
                MeowTheme.divider(x + 9, sy, width - 18);
                sy += 2;

                for (Value<?> value : mod.getValues()) {
                    if (!value.isVisible()) continue;
                    sy = renderSingleValue(value, sy, fr, mouseX, mouseY, dt, 0);
                }

                // Inline ArrayList visibility row (persisted per module)
                boolean shown = mod.isShownInArrayList();
                String alText = ClientLanguage.ui("ArrayList") + ": " + ClientLanguage.ui(shown ? "Shown" : "Hidden");
                fr.drawString(FontAtlas.TextStyle.CAPTION,
                        fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, alText, width - 22),
                        x + 9, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, 18),
                        shown ? s.onSurfaceVariant : s.error);
                sy += 18;

                if (mod instanceof ArrayListMod) {
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Manage Modules"),
                            s.primaryContainer, s.onPrimaryContainer, s.primary);
                } else if (mod instanceof KillEffectMod) {
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Test Kill Effect"),
                            TonalScheme.withAlpha(0xFFFF6EAB, 55), 0xFFFFE2F0, 0xFFFF6EAB);
                    sy += 18;
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Test Finisher"),
                            TonalScheme.withAlpha(0xFFFFC86E, 50), 0xFFFFF2C8, 0xFFFFB0DA);
                    sy += 18;
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Test Victory"),
                            TonalScheme.withAlpha(0xFFFFC852, 55), 0xFFFFEEB8, 0xFFFFC852);
                    sy += 18;
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Test Eclipse"),
                            TonalScheme.withAlpha(0xFFFF2A42, 55), 0xFFFFCBD2, 0xFFFF2A42);
                } else if (mod instanceof SlashEffectMod) {
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Test Slash"),
                            TonalScheme.withAlpha(0xFFFF385C, 55), 0xFFFFDCE2, 0xFFFF385C);
                } else if (mod instanceof YsmMod) {
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Open YSM Browser"),
                            TonalScheme.withAlpha(0xFF7AE8FF, 50), 0xFFDDF9FF, 0xFF7AE8FF);
                    sy += 18;
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Open Emote Wheel"),
                            TonalScheme.withAlpha(0xFFFF9AD2, 50), 0xFFFFE5F5, 0xFFFF9AD2);
                } else if (mod instanceof WarpTransitionMod) {
                    UiControls.pill(x + 8, sy + 2, width - 16, 14, ClientLanguage.ui("Test Warp"),
                            TonalScheme.withAlpha(s.primary, 52), 0xFFDDF7FF, s.primary);
                }
            }
        }
    }

    private int renderSingleValue(Value<?> value, int sy, UiFont fr, int mx, int my, float dt, int depth) {
        TonalScheme s = MeowTheme.scheme();
        int left = x + 8 + depth * 5;
        int availW = width - 16 - depth * 5;

        if (depth > 0) {
            int rowH = Math.round(valueHeight(value));
            DrawUtil.drawRoundedRect(x + 8 + (depth - 1) * 5, sy, 1.2, rowH, 0.6,
                    TonalScheme.withAlpha(s.primary, 90));
        }

        if (value instanceof ValueGroup) {
            ValueGroup g = (ValueGroup) value;
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(g), availW),
                    left, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, 15), s.primary);
            sy += 15;
            for (Value<?> child : g.getChildren()) {
                if (!child.isVisible()) continue;
                sy = renderSingleValue(child, sy, fr, mx, my, dt, depth + 1);
            }
            return sy;
        }

        if (value instanceof NumberValue) {
            NumberValue num = (NumberValue) value;
            int sh = 24;
            int trackX = left + 1;
            int trackW = Math.max(8, availW - 2);
            double range = num.getMax() - num.getMin();
            if (draggingNumber == num) {
                double fraction = Math.max(0, Math.min(1, (mx - trackX) / (double) trackW));
                num.setValue(num.getMin() + range * fraction);
            }
            float frac = range == 0 ? 1f : (float) ((num.getValue() - num.getMin()) / range);
            String number = java.math.BigDecimal.valueOf(num.getValue()).stripTrailingZeros().toPlainString();
            int nw = fr.getStringWidth(FontAtlas.TextStyle.CAPTION, number);
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(num), Math.max(8, availW - nw - 6)),
                    left, sy + 2, s.onSurface);
            fr.drawString(FontAtlas.TextStyle.CAPTION, number, left + availW - nw, sy + 2, s.primary);
            boolean hov = isHovered(mx, my, left, sy, availW, sh);
            UiControls.slider(trackX, sy + 16, trackW, frac, hov ? 1f : 0f, draggingNumber == num);
            return sy + sh;
        }

        int sh = 18;
        if (value instanceof BooleanValue) {
            BooleanValue bool = (BooleanValue) value;
            UiAnim anim = boolAnims.computeIfAbsent(bool, k -> new UiAnim(bool.getValue() ? 1f : 0f));
            anim.to(bool.getValue() ? 1f : 0f, 180f, UiEase.EMPHASIZED_DECELERATE);
            anim.update(dt);
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(bool), Math.max(8, availW - 28)),
                    left, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, sh), s.onSurface);
            boolean hov = isHovered(mx, my, left, sy, availW, sh);
            MeowTheme.m3Toggle(left + availW - 22, sy + (sh - 11) * 0.5, 22, 11, anim.value(), hov ? 1f : 0f, false);
        } else if (value instanceof ModeValue) {
            ModeValue mode = (ModeValue) value;
            String mLabel = ClientLanguage.mode(mode);
            int pillW = Math.min(availW / 2 + 8, Math.max(28, fr.getStringWidth(FontAtlas.TextStyle.CAPTION, mLabel) + 10));
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(mode), Math.max(8, availW - pillW - 4)),
                    left, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, sh), s.onSurface);
            UiControls.pill(left + availW - pillW, sy + 3, pillW, 12, mLabel, s.primaryContainer, s.onPrimaryContainer, 0);
        } else if (value instanceof ColorValue) {
            ColorValue cv = (ColorValue) value;
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, ClientLanguage.value(cv), Math.max(8, availW - 22)),
                    left, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, sh), s.onSurface);
            DrawUtil.drawRoundedRect(left + availW - 16, sy + 4, 16, 10, 4, cv.getRGB());
            DrawUtil.drawRoundedOutline(left + availW - 16, sy + 4, 16, 10, 4, 0.85,
                    expandedColor == cv ? s.primary : s.frostBorder);
            if (expandedColor == cv) {
                colorPicker.draw(cv, left - 1, sy + sh + 1, availW + 2, mx, my);
                return sy + sh + Math.round(UiColorPicker.HEIGHT) + 4;
            }
        } else if (value instanceof TextValue) {
            TextValue tv = (TextValue) value;
            boolean capePicker = mod instanceof CapeMod && "CapeFile".equals(tv.getName());
            int pickW = capePicker ? 26 : 0;
            String val = (capePicker && editingText != tv && tv.getValue().isEmpty())
                    ? ClientLanguage.ui("Auto")
                    : tv.getValue();
            String label = ClientLanguage.value(tv) + ": " + val + (editingText == tv ? "|" : "");
            fr.drawString(FontAtlas.TextStyle.CAPTION,
                    fr.trimStringToWidth(FontAtlas.TextStyle.CAPTION, label, Math.max(8, availW - (capePicker ? pickW + 4 : 0))),
                    left, fr.centeredY(FontAtlas.TextStyle.CAPTION, sy, sh),
                    editingText == tv ? s.primary : s.onSurface);
            if (capePicker) {
                UiControls.pill(left + availW - pickW, sy + 3, pickW, 12, ClientLanguage.ui("Pick"),
                        s.primaryContainer, s.onPrimaryContainer, 0);
            }
        }
        return sy + sh;
    }

    public boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        editingText = null;
        colorPicker.release();
        if (isHovered(mouseX, mouseY, x + 4, y + 1, width - 8, height - 2)) {
            int starX = x + width - (mod.getValues().isEmpty() ? 22 : 33);
            if (mouseButton == 0 && Math.abs(mouseX - starX) <= 6) {
                ClickGuiState.toggleFavorite(mod);
                return true;
            }
            if (mouseButton == 0) {
                Mod clickGUIMod = MeowClient.modManager.getByClass(ClickGUIMod.class);
                if (mod != clickGUIMod) {
                    mod.setEnable(!mod.isEnable());
                }
            } else if (mouseButton == 2) {
                this.binding = !this.binding;
            } else if (mouseButton == 1) {
                this.extended = !this.extended;
            }
            return true;
        }
        if (this.extended) {
            int sy = y + height + 2;
            if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 16) && mouseButton == 0) {
                Mod.BindMode[] modes = Mod.BindMode.values();
                mod.setBindMode(modes[(mod.getBindMode().ordinal() + 1) % modes.length]);
                return true;
            }
            sy += 16;
            if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 16) && mouseButton == 0) {
                binding = true;
                return true;
            }
            sy += 18;
            for (Value<?> value : mod.getValues()) {
                if (!value.isVisible()) continue;
                int[] next = handleValueClick(value, sy, mouseX, mouseY, mouseButton, 0);
                if (next[1] == 1) return true;
                sy = next[0];
            }
            if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 18) && mouseButton == 0) {
                mod.setShownInArrayList(!mod.isShownInArrayList());
                if (MeowClient.configManager != null) MeowClient.configManager.save();
                return true;
            }
            sy += 18;
            if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 18) && mouseButton == 0) {
                if (mod instanceof ArrayListMod) {
                    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
                    if (mc != null) mc.displayGuiScreen(new ArrayListFilterScreen(mc.currentScreen));
                    return true;
                }
                if (mod instanceof KillEffectMod) {
                    KillEffectMod ke = (KillEffectMod) mod;
                    if (!ke.isEnable()) ke.setEnable(true);
                    ke.triggerPreviewKill();
                    return true;
                }
                if (mod instanceof SlashEffectMod) {
                    SlashEffectMod se = (SlashEffectMod) mod;
                    if (!se.isEnable()) se.setEnable(true);
                    se.triggerPreview();
                    return true;
                }
                if (mod instanceof YsmMod) {
                    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
                    if (mc != null) mc.displayGuiScreen(new YsmBrowserScreen(mc.currentScreen));
                    return true;
                }
                if (mod instanceof WarpTransitionMod) {
                    WarpTransitionMod wt = (WarpTransitionMod) mod;
                    if (!wt.isEnable()) wt.setEnable(true);
                    wt.triggerPreview();
                    return true;
                }
            }
            if (mod instanceof KillEffectMod || mod instanceof YsmMod) {
                sy += 18;
                if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 18) && mouseButton == 0) {
                    if (mod instanceof KillEffectMod) {
                        KillEffectMod ke = (KillEffectMod) mod;
                        if (!ke.isEnable()) ke.setEnable(true);
                        ke.triggerPreviewFinisher();
                    } else {
                        YsmMod ym = (YsmMod) mod;
                        if (!ym.isEnable()) ym.setEnable(true);
                        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
                        if (mc != null) mc.displayGuiScreen(new YsmEmoteWheelScreen());
                    }
                    return true;
                }
            }
            if (mod instanceof KillEffectMod) {
                sy += 18;
                if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 18) && mouseButton == 0) {
                    KillEffectMod ke = (KillEffectMod) mod;
                    if (!ke.isEnable()) ke.setEnable(true);
                    ke.triggerPreviewVictory();
                    return true;
                }
                sy += 18;
                if (isHovered(mouseX, mouseY, x + 5, sy, width - 10, 18) && mouseButton == 0) {
                    KillEffectMod ke = (KillEffectMod) mod;
                    if (!ke.isEnable()) ke.setEnable(true);
                    ke.triggerPreviewEclipse();
                    return true;
                }
            }
        }
        return false;
    }

    private int[] handleValueClick(Value<?> value, int sy, int mx, int my, int mb, int depth) {
        if (value instanceof ValueGroup) {
            sy += 15;
            for (Value<?> child : ((ValueGroup) value).getChildren()) {
                if (!child.isVisible()) continue;
                int[] res = handleValueClick(child, sy, mx, my, mb, depth + 1);
                if (res[1] == 1) return res;
                sy = res[0];
            }
            return new int[]{sy, 0};
        }
        int left = x + 8 + depth * 5;
        int availW = width - 16 - depth * 5;
        int sh = value instanceof NumberValue ? 24 : 18;

        if (value instanceof ColorValue && value == expandedColor) {
            if (colorPicker.mouseClicked((ColorValue) value, left - 1, sy + sh + 1, availW + 2, mx, my, mb)) {
                return new int[]{sy, 1};
            }
        }

        if (isHovered(mx, my, left - 2, sy, availW + 4, sh)) {
            if (value instanceof NumberValue && mb == 0) {
                draggingNumber = (NumberValue) value;
            } else if (value instanceof BooleanValue && mb == 0) {
                ((BooleanValue) value).setValue(!((BooleanValue) value).getValue());
            } else if (value instanceof ModeValue && mb == 0) {
                ModeValue mv = (ModeValue) value;
                mv.cycle();
                if (mv == ClickGUIMod.style && ClickGUIMod.style.is("CSGO")) {
                    if (MeowClient.clickGUI != null) MeowClient.clickGUI.captureState();
                    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
                    if (mc != null) {
                        if (MeowClient.csgoGui == null) {
                            MeowClient.csgoGui = new cn.sux1ng.client.gui.csgo.CSGOGui();
                        }
                        mc.displayGuiScreen(MeowClient.csgoGui);
                    }
                }
            } else if (value instanceof ColorValue) {
                ColorValue cv = (ColorValue) value;
                if (mb == 0 && Keyboard.isCreated()
                        && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT))) {
                    cv.setAlpha((cv.getAlpha() + 32) % 256);
                } else if (mb == 0) {
                    expandedColor = (expandedColor == cv) ? null : cv;
                } else if (mb == 1) {
                    cv.setSaturation(cv.getSaturation() >= 0.9f ? 0.3f : cv.getSaturation() + 0.2f);
                } else if (mb == 2) {
                    cv.setBrightness(cv.getBrightness() >= 0.9f ? 0.3f : cv.getBrightness() + 0.2f);
                }
            } else if (value instanceof TextValue && mb == 0) {
                TextValue tv = (TextValue) value;
                if (mod instanceof CapeMod && "CapeFile".equals(tv.getName()) && mx >= left + availW - 28) {
                    ModuleSettings.cycleLocalCape((CapeMod) mod, tv);
                } else {
                    editingText = tv;
                }
            }
            return new int[]{sy, 1};
        }

        int totalH = sh + (value instanceof ColorValue && value == expandedColor ? Math.round(UiColorPicker.HEIGHT) + 4 : 0);
        return new int[]{sy + totalH, 0};
    }

    public boolean keyTyped(char typedChar, int keyCode) {
        if (this.binding) {
            mod.setKey(keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_DELETE ? 0 : keyCode);
            this.binding = false;
            return true;
        }
        if (editingText != null) {
            if (keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_RETURN) {
                editingText = null;
            } else if (keyCode == Keyboard.KEY_BACK) {
                String value = editingText.getValue();
                if (!value.isEmpty()) editingText.setValue(value.substring(0, value.length() - 1));
            } else if (typedChar >= 32 && typedChar != 127 && editingText.getValue().length() < 80) {
                editingText.setValue(editingText.getValue() + typedChar);
            }
            return true;
        }
        return false;
    }

    public void mouseReleased(int mouseX, int mouseY, int state) {
        draggingNumber = null;
        colorPicker.release();
    }

    private boolean isHovered(int mx, int my, int rx, int ry, int rw, int rh) {
        return mx >= rx && my >= ry && mx < rx + rw && my < ry + rh;
    }
}
