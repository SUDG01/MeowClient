package cn.sux1ng.client.gui.component;

import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;

/** Unified modern rounded text field with animated focus outline, clear button, and clipboard support. */
public final class UiTextField {
    private String text = "";
    private String placeholder = "";
    private int maxLength = 80;
    private boolean focused;
    private boolean showSearchIcon;
    private final UiAnim focusAnim = new UiAnim(0f);
    private final UiAnim hoverAnim = new UiAnim(0f);

    public UiTextField(String placeholder, boolean showSearchIcon) {
        this.placeholder = placeholder == null ? "" : placeholder;
        this.showSearchIcon = showSearchIcon;
    }

    public String getText() {
        return text;
    }

    public void setText(String next) {
        this.text = next == null ? "" : next;
    }

    public void setPlaceholder(String placeholder) {
        this.placeholder = placeholder == null ? "" : placeholder;
    }

    public void setMaxLength(int maxLength) {
        this.maxLength = Math.max(1, maxLength);
    }

    public boolean isFocused() {
        return focused;
    }

    public void setFocused(boolean focused) {
        this.focused = focused;
    }

    public void update(float deltaMs, float mx, float my, float x, float y, float w, float h) {
        boolean hovered = mx >= x && my >= y && mx < x + w && my < y + h;
        hoverAnim.to(hovered ? 1f : 0f, 140f, UiEase.STANDARD);
        hoverAnim.update(deltaMs);
        focusAnim.to(focused ? 1f : 0f, 180f, UiEase.EMPHASIZED_DECELERATE);
        focusAnim.update(deltaMs);
    }

    public void draw(float x, float y, float w, float h, float mx, float my) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        float r = Math.min(h * 0.5f, 11f);
        float f = focusAnim.value();
        float hv = hoverAnim.value();

        int bg = MeowTheme.glassSurface(
                TonalScheme.mix(s.surface, s.surfaceHigh, Math.max(hv * 0.65f, f * 0.85f)),
                Math.round(128 + 44 * Math.max(hv, f)),
                Math.round(166 + 42 * Math.max(hv, f)));
        DrawUtil.drawRoundedRect(x, y, w, h, r, bg);
        int border = TonalScheme.mix(s.frostBorder, s.primary, f);
        DrawUtil.drawRoundedOutline(x, y, w, h, r, f > 0.05f ? 1.1f : 0.8f,
                TonalScheme.withAlpha(border, Math.round(110 + 125 * f)));

        float textLeft = x + (showSearchIcon ? 24f : 10f);
        if (showSearchIcon) {
            ClientIcons.search(x + 12f, y + h * 0.5f, TonalScheme.mix(s.onSurfaceVariant, s.primary, f));
        }

        boolean showClear = !text.isEmpty();
        float clearSize = showClear ? 16f : 0f;
        float textMaxW = Math.max(8f, w - (textLeft - x) - 8f - clearSize);

        try (UiClip clip = new UiClip(textLeft, y, textMaxW, h)) {
            if (text.isEmpty() && !focused) {
                font.drawString(FontAtlas.TextStyle.BODY,
                        font.trimStringToWidth(FontAtlas.TextStyle.BODY, placeholder, (int) textMaxW),
                        textLeft, font.centeredY(FontAtlas.TextStyle.BODY, y, h), s.onSurfaceVariant);
            } else {
                String visible = text;
                float caretReserve = focused ? 3f : 0f;
                while (!visible.isEmpty() && font.getStringWidth(FontAtlas.TextStyle.BODY, visible) > textMaxW - caretReserve) {
                    visible = visible.substring(visible.offsetByCodePoints(0, 1));
                }
                float ty = font.centeredY(FontAtlas.TextStyle.BODY, y, h);
                font.drawString(FontAtlas.TextStyle.BODY, visible, textLeft, ty, s.onSurface);
                if (focused && ((System.currentTimeMillis() / 520L) & 1L) == 0L) {
                    float cx = textLeft + font.getStringWidth(FontAtlas.TextStyle.BODY, visible) + 1f;
                    DrawUtil.drawRoundedRect(cx, y + 5f, 1.2f, Math.max(6f, h - 10f), 0.6f, s.primary);
                }
            }
        }

        if (showClear) {
            float cx = x + w - 11f;
            float cy = y + h * 0.5f;
            boolean clearHover = Math.abs(mx - cx) <= 7f && Math.abs(my - cy) <= 7f;
            if (clearHover) {
                DrawUtil.drawCircle(cx, cy, 6f, TonalScheme.withAlpha(s.onSurface, 26));
            }
            int xCol = clearHover ? s.onSurface : s.onSurfaceVariant;
            DrawUtil.line(cx - 2.3f, cy - 2.3f, cx + 2.3f, cy + 2.3f, 1.1f, xCol);
            DrawUtil.line(cx + 2.3f, cy - 2.3f, cx - 2.3f, cy + 2.3f, 1.1f, xCol);
        }
    }

    /** Returns true if the click hit this field (or cleared it). */
    public boolean mouseClicked(float mx, float my, int button, float x, float y, float w, float h) {
        if (mx < x || my < y || mx >= x + w || my >= y + h) {
            focused = false;
            return false;
        }
        if (button == 0 && !text.isEmpty()) {
            float cx = x + w - 11f;
            float cy = y + h * 0.5f;
            if (Math.abs(mx - cx) <= 7f && Math.abs(my - cy) <= 7f) {
                text = "";
                focused = true;
                return true;
            }
        }
        focused = true;
        return true;
    }

    /** Returns true if the key event was consumed. */
    public boolean keyTyped(char typedChar, int keyCode) {
        if (!focused) return false;
        if (keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_RETURN) {
            focused = false;
            return true;
        }
        if (keyCode == Keyboard.KEY_BACK) {
            if (!text.isEmpty()) {
                text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
            }
            return true;
        }
        boolean ctrl = Keyboard.isCreated()
                && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL));
        if (ctrl && keyCode == Keyboard.KEY_V) {
            append(ChatAllowedCharacters.filterAllowedCharacters(GuiScreen.getClipboardString()));
            return true;
        }
        if (ctrl && keyCode == Keyboard.KEY_BACK) {
            text = "";
            return true;
        }
        if (ChatAllowedCharacters.isAllowedCharacter(typedChar)) {
            append(String.valueOf(typedChar));
            return true;
        }
        return true;
    }

    private void append(String addition) {
        if (addition == null || addition.isEmpty()) return;
        int currentPoints = text.codePointCount(0, text.length());
        int addPoints = addition.codePointCount(0, addition.length());
        int allowed = Math.min(maxLength - currentPoints, addPoints);
        if (allowed > 0) {
            text = text + addition.substring(0, addition.offsetByCodePoints(0, allowed));
        }
    }
}
