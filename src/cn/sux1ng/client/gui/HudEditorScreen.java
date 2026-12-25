package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;

/**
 * Interactive HUD layout editor with magnetic center/widget snapping guides,
 * frosted glass dock bar, scale wheel, and live widget preview.
 */
public class HudEditorScreen extends GuiScreen {
    private static final float SNAP_THRESHOLD = 3.5f;
    private static final float SAFE_MARGIN = 8.0f;

    private final GuiScreen parent;
    private Mod selected;
    private boolean dragging;
    private float offsetX, offsetY;
    private Float snapGuideX;
    private Float snapGuideY;
    private boolean gridSnapped;

    public HudEditorScreen(GuiScreen parent) {
        this.parent = parent;
    }

    private HudLayout.Bounds original(Mod mod) {
        return HudLayout.originalBounds(mod, width);
    }

    private HudLayout.Bounds bounds(Mod mod) {
        return HudLayout.transform(mod.getName(), original(mod), width, height);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (MeowClient.modManager == null) return;
        snapGuideX = null;
        snapGuideY = null;
        gridSnapped = false;
        if (dragging && selected != null && !HudLayout.isScreenAnchored(selected)) {
            moveWithSnap(mouseX - offsetX, mouseY - offsetY);
        }

        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        // Subtle darkened scrim so HUD boundaries read crisply against any world lighting
        DrawUtil.drawRect(0, 0, width, height, TonalScheme.withAlpha(s.scrim, 55));

        if (dragging && selected != null) {
            HudLayout.Bounds b = bounds(selected);
            // Subtle screen center & safe margin reference lines while dragging
            int subtleRef = TonalScheme.withAlpha(s.outlineVariant, 55);
            DrawUtil.drawRect(width * 0.5f, 0, 0.75, height - 48, subtleRef);
            DrawUtil.drawRect(0, height * 0.5f, width, 0.75, subtleRef);

            int softGuide = TonalScheme.withAlpha(s.outlineVariant, 120);
            DrawUtil.drawRect(b.x, 0, 0.75, height - 48, softGuide);
            DrawUtil.drawRect(0, b.y, width, 0.75, softGuide);
            DrawUtil.drawRect(b.x + b.width, 0, 0.75, height - 48, softGuide);
            DrawUtil.drawRect(0, b.y + b.height, width, 0.75, softGuide);

            // Glowing magnetic snap guide lines
            int glowCol = TonalScheme.withAlpha(s.primary, 55);
            int snapCol = TonalScheme.withAlpha(s.primary, 225);
            if (snapGuideX != null) {
                DrawUtil.drawRect(snapGuideX - 1.5f, 0, 3.5, height - 48, glowCol);
                DrawUtil.drawRect(snapGuideX, 0, 1.0, height - 48, snapCol);
                DrawUtil.drawCircle(snapGuideX + 0.5f, b.y + b.height * 0.5f, 2.4, snapCol);
            }
            if (snapGuideY != null) {
                DrawUtil.drawRect(0, snapGuideY - 1.5f, width, 3.5, glowCol);
                DrawUtil.drawRect(0, snapGuideY, width, 1.0, snapCol);
                DrawUtil.drawCircle(b.x + b.width * 0.5f, snapGuideY + 0.5f, 2.4, snapCol);
            }
        }

        for (String name : HudLayout.WIDGETS) {
            Mod mod = MeowClient.modManager.getByName(name);
            if (mod == null) continue;
            HudLayout.drawWidget(mod, true);
            HudLayout.Bounds b = bounds(mod);
            boolean isSel = mod == selected;
            boolean isHov = b.contains(mouseX, mouseY);

            int outline = isSel ? s.primary
                    : (isHov ? TonalScheme.withAlpha(s.primary, 145)
                        : TonalScheme.withAlpha(s.outlineVariant, mod.isEnable() ? 190 : 100));
            DrawUtil.drawRoundedOutline(b.x - 2, b.y - 2, b.width + 4, b.height + 4, 8, isSel ? 1.25 : 0.85, outline);

            if (isSel || isHov) {
                String label = ClientLanguage.module(mod) + " · " + Math.round(HudLayout.scale(name) * 100) + "%";
                if (dragging && isSel) {
                    label += " (" + Math.round(b.x) + ", " + Math.round(b.y) + ")";
                    if (gridSnapped) label += " · GRID";
                    else if (snapGuideX != null || snapGuideY != null) label += " · SNAP";
                }
                if (!mod.isEnable()) label += " · " + ClientLanguage.ui("OFF");
                int labelWidth = font.getStringWidth(FontAtlas.TextStyle.CAPTION, label) + 14;
                float labelX = Math.max(4, Math.min(b.x, width - labelWidth - 4));
                float labelY = b.y >= 20 ? b.y - 17 : b.y + b.height + 4;
                UiControls.pill(labelX, labelY, labelWidth, 14, label,
                        isSel ? s.primaryContainer : s.surfaceHigh,
                        isSel ? s.onPrimaryContainer : s.onSurface,
                        isSel ? s.primary : s.outlineVariant);
            }
        }

        // Bottom frosted glass control bar
        int barW = Math.min(width - 24, 520);
        int left = (width - barW) / 2;
        int top = height - 42;
        MeowTheme.glassPanel(left, top, barW, 32, 14);
        DrawUtil.drawCircle(left + 14, top + 16, 3.0, s.primary);
        font.drawString(FontAtlas.TextStyle.SUBTITLE, ClientLanguage.ui("HUD editor"),
                left + 23, font.centeredY(FontAtlas.TextStyle.SUBTITLE, top, 32), s.onSurface);

        button(left + barW - 156, top + 5, 74, ClientLanguage.ui(selected == null ? "Reset all" : "Reset"), mouseX, mouseY, false);
        button(left + barW - 76, top + 5, 68, ClientLanguage.ui("Done"), mouseX, mouseY, true);

        if (selected != null && !dragging) {
            String hint = ClientLanguage.ui("Drag to move · Scroll to scale · Right click to toggle");
            int hw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, hint) + 16;
            UiControls.pill((width - hw) * 0.5f, top - 18, hw, 14, hint,
                    TonalScheme.withAlpha(s.surfaceLow, 220), s.onSurfaceVariant, s.outlineVariant);
        }
    }

    private void button(int x, int y, int w, String label, int mx, int my, boolean primary) {
        TonalScheme s = MeowTheme.scheme();
        boolean hovered = hit(mx, my, x, y, w, 22);
        int bg = primary ? (hovered ? TonalScheme.mix(s.primary, s.secondary, 0.25f) : s.primary)
                : (hovered ? s.surfaceHigh : s.surface);
        int fg = primary ? s.onPrimary : s.onSurface;
        DrawUtil.drawRoundedRect(x, y, w, 22, 11, bg);
        if (!primary) DrawUtil.drawRoundedOutline(x, y, w, 22, 11, 0.8, s.outlineVariant);
        UiFont.get().drawAligned(FontAtlas.TextStyle.BODY, label, x + w * 0.5f,
                UiFont.get().centeredY(y, 22), fg, false, FontAtlas.ALIGN_CENTER);
    }

    private Mod hovered(int mx, int my) {
        if (selected != null && bounds(selected).contains(mx, my)) return selected;
        for (int i = HudLayout.WIDGETS.size() - 1; i >= 0; i--) {
            Mod mod = MeowClient.modManager.getByName(HudLayout.WIDGETS.get(i));
            if (mod != null && bounds(mod).contains(mx, my)) return mod;
        }
        return null;
    }

    private void moveWithSnap(float x, float y) {
        if (Keyboard.isCreated() && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT))) {
            x = Math.round(x / 5f) * 5f;
            y = Math.round(y / 5f) * 5f;
            gridSnapped = true;
        } else {
            HudLayout.Bounds cur = bounds(selected);
            float w = cur.width, h = cur.height;
            // 1. Snap to screen center & safe screen margins (8px)
            float centerX = (width - w) * 0.5f;
            if (Math.abs(x - centerX) <= SNAP_THRESHOLD) {
                x = centerX;
                snapGuideX = width * 0.5f;
            } else if (Math.abs(x - SAFE_MARGIN) <= SNAP_THRESHOLD) {
                x = SAFE_MARGIN;
                snapGuideX = SAFE_MARGIN;
            } else if (Math.abs((x + w) - (width - SAFE_MARGIN)) <= SNAP_THRESHOLD) {
                x = width - SAFE_MARGIN - w;
                snapGuideX = width - SAFE_MARGIN;
            }

            float centerY = (height - h) * 0.5f;
            float safeBottom = Math.max(SAFE_MARGIN + h, height - 52f);
            if (Math.abs(y - centerY) <= SNAP_THRESHOLD) {
                y = centerY;
                snapGuideY = height * 0.5f;
            } else if (Math.abs(y - SAFE_MARGIN) <= SNAP_THRESHOLD) {
                y = SAFE_MARGIN;
                snapGuideY = SAFE_MARGIN;
            } else if (Math.abs((y + h) - safeBottom) <= SNAP_THRESHOLD) {
                y = safeBottom - h;
                snapGuideY = safeBottom;
            }

            // 2. Snap to other widgets' left, right, center, and opposing edges
            for (String otherName : HudLayout.WIDGETS) {
                Mod other = MeowClient.modManager.getByName(otherName);
                if (other == null || other == selected) continue;
                HudLayout.Bounds ob = bounds(other);
                if (snapGuideX == null) {
                    float otherCx = ob.x + ob.width * 0.5f;
                    if (Math.abs(x - ob.x) <= SNAP_THRESHOLD) { x = ob.x; snapGuideX = ob.x; }
                    else if (Math.abs((x + w) - (ob.x + ob.width)) <= SNAP_THRESHOLD) { x = ob.x + ob.width - w; snapGuideX = ob.x + ob.width; }
                    else if (Math.abs((x + w * 0.5f) - otherCx) <= SNAP_THRESHOLD) { x = otherCx - w * 0.5f; snapGuideX = otherCx; }
                    else if (Math.abs(x - (ob.x + ob.width)) <= SNAP_THRESHOLD) { x = ob.x + ob.width; snapGuideX = ob.x + ob.width; }
                    else if (Math.abs((x + w) - ob.x) <= SNAP_THRESHOLD) { x = ob.x - w; snapGuideX = ob.x; }
                }
                if (snapGuideY == null) {
                    float otherCy = ob.y + ob.height * 0.5f;
                    if (Math.abs(y - ob.y) <= SNAP_THRESHOLD) { y = ob.y; snapGuideY = ob.y; }
                    else if (Math.abs((y + h) - (ob.y + ob.height)) <= SNAP_THRESHOLD) { y = ob.y + ob.height - h; snapGuideY = ob.y + ob.height; }
                    else if (Math.abs((y + h * 0.5f) - otherCy) <= SNAP_THRESHOLD) { y = otherCy - h * 0.5f; snapGuideY = otherCy; }
                    else if (Math.abs(y - (ob.y + ob.height)) <= SNAP_THRESHOLD) { y = ob.y + ob.height; snapGuideY = ob.y + ob.height; }
                    else if (Math.abs((y + h) - ob.y) <= SNAP_THRESHOLD) { y = ob.y - h; snapGuideY = ob.y; }
                }
            }
        }
        HudLayout.place(selected.getName(), original(selected), width, height, x, y, HudLayout.scale(selected.getName()));
    }

    private void moveRaw(float x, float y) {
        HudLayout.place(selected.getName(), original(selected), width, height, x, y, HudLayout.scale(selected.getName()));
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) throws IOException {
        int barW = Math.min(width - 24, 520);
        int left = (width - barW) / 2;
        int top = height - 42;
        if (button == 0 && (hit(mx, my, left + barW - 76, top + 5, 68, 22)
                || hit(mx, my, width - 90, height - 36, 68, 21))) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (button == 0 && (hit(mx, my, left + barW - 156, top + 5, 74, 22)
                || hit(mx, my, width - 170, height - 36, 72, 21))) {
            if (selected == null) HudLayout.resetAll();
            else HudLayout.reset(selected.getName());
            return;
        }
        if (my >= height - 46) return;
        selected = hovered(mx, my);
        if (selected == null) return;
        if (button == 1) {
            selected.setEnable(!selected.isEnable());
            return;
        }
        if (button == 0 && !HudLayout.isScreenAnchored(selected)) {
            HudLayout.Bounds b = bounds(selected);
            offsetX = mx - b.x;
            offsetY = my - b.y;
            dragging = true;
        }
    }

    @Override
    protected void mouseReleased(int mx, int my, int state) {
        dragging = false;
        snapGuideX = null;
        snapGuideY = null;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        int mx = Mouse.getEventX() * width / mc.displayWidth;
        int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        Mod mod = hovered(mx, my);
        if (mod == null || my >= height - 46 || HudLayout.isScreenAnchored(mod)) return;
        selected = mod;
        HudLayout.Bounds b = bounds(mod);
        float scale = Math.max(0.5f, Math.min(2, HudLayout.scale(mod.getName()) + (wheel > 0 ? 0.05f : -0.05f)));
        HudLayout.place(mod.getName(), original(mod), width, height, b.x, b.y, scale);
    }

    @Override
    protected void keyTyped(char character, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (key == Keyboard.KEY_TAB) {
            int index = selected == null ? -1 : HudLayout.WIDGETS.indexOf(selected.getName());
            selected = MeowClient.modManager.getByName(HudLayout.WIDGETS.get((index + 1) % HudLayout.WIDGETS.size()));
            return;
        }
        if (selected == null) return;
        if (key == Keyboard.KEY_DELETE) {
            HudLayout.reset(selected.getName());
            return;
        }
        if (HudLayout.isScreenAnchored(selected)) return;
        HudLayout.Bounds b = bounds(selected);
        int step = Keyboard.isCreated() && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)) ? 5 : 1;
        if (key == Keyboard.KEY_LEFT) moveRaw(b.x - step, b.y);
        if (key == Keyboard.KEY_RIGHT) moveRaw(b.x + step, b.y);
        if (key == Keyboard.KEY_UP) moveRaw(b.x, b.y - step);
        if (key == Keyboard.KEY_DOWN) moveRaw(b.x, b.y + step);
    }

    @Override
    public void onGuiClosed() {
        if (MeowClient.configManager != null) MeowClient.configManager.save();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
