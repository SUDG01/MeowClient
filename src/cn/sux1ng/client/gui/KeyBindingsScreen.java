package cn.sux1ng.client.gui;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.gui.component.UiScrollController;
import cn.sux1ng.client.gui.component.UiTextField;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.KeyBindings;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiClip;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Searchable Material 3 keybind manager with unified UiTextField, damped scrolling, and conflict highlights. */
public class KeyBindingsScreen extends GuiScreen {
    private static final int ROW_STRIDE = 28;

    private final GuiScreen parent;
    private final UiTextField searchField = new UiTextField("", true);
    private final UiScrollController scroller = new UiScrollController();
    private Mod capturing;
    private long lastFrameNanos;

    public KeyBindingsScreen(GuiScreen parent) {
        this.parent = parent;
        searchField.setMaxLength(80);
    }

    private int panelWidth() { return Math.min(540, width - 24); }
    private int left() { return (width - panelWidth()) / 2; }
    private int top() { return 16; }
    private int bottom() { return height - 46; }

    private List<Mod> modules() {
        List<Mod> result = new ArrayList<>();
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (query.isEmpty() || mod.getName().toLowerCase(Locale.ROOT).contains(query)
                    || ClientLanguage.module(mod).toLowerCase(Locale.ROOT).contains(query)) {
                result.add(mod);
            }
        }
        return result;
    }

    @Override
    public void drawScreen(int mx, int my, float partialTicks) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            TonalScheme s = MeowTheme.scheme();
            UiFont font = UiFont.get();
            MeowTheme.backdrop(width, height);

            int l = left(), t = top(), pw = panelWidth(), ph = height - 32;
            MeowTheme.glassPanel(l, t, pw, ph, 16);

            font.drawString(FontAtlas.TextStyle.SUBTITLE, ClientLanguage.ui("Key bindings"), l + 16, t + 11, s.onSurface);
            searchField.setPlaceholder(ClientLanguage.ui("Search"));
            searchField.update(dt, mx, my, l + 14, t + 27, pw - 28, 22);
            searchField.draw(l + 14, t + 27, pw - 28, 22, mx, my);

            List<Mod> mods = modules();
            int listTop = t + 56;
            int listH = Math.max(24, bottom() - listTop);
            scroller.setBounds(listH, mods.size() * ROW_STRIDE);
            scroller.update(dt);
            int scroll = scroller.intValue();

            String conflictBanner = null;
            try (UiClip clip = new UiClip(l + 12, listTop, pw - 28, listH)) {
                for (int i = 0; i < mods.size(); i++) {
                    Mod mod = mods.get(i);
                    int ry = listTop + i * ROW_STRIDE - scroll;
                    if (ry + 25 < listTop || ry > listTop + listH) continue;
                    boolean hovered = mx >= l + 14 && mx < l + pw - 20 && my >= Math.max(listTop, ry)
                            && my < Math.min(listTop + listH, ry + 24);
                    List<Mod> conflicts = KeyBindings.conflicts(mod, MeowClient.modManager.getMods());
                    DrawUtil.drawRoundedRect(l + 14, ry, pw - 34, 24, 8, hovered ? s.surfaceHigh : s.surface);
                    if (capturing == mod) {
                        DrawUtil.drawRoundedOutline(l + 14, ry, pw - 34, 24, 8, 1.0, s.primary);
                    } else if (!conflicts.isEmpty()) {
                        DrawUtil.drawRoundedOutline(l + 14, ry, pw - 34, 24, 8, 0.85, TonalScheme.withAlpha(s.error, 160));
                    }

                    font.drawString(font.trimStringToWidth(ClientLanguage.module(mod), pw - 196),
                            l + 22, font.centeredY(ry, 24), s.onSurface);

                    String key = capturing == mod ? ClientLanguage.ui("Press key...")
                            : mod.getKey() == 0 ? ClientLanguage.ui("None") : Keyboard.getKeyName(mod.getKey());
                    if (key == null) key = String.valueOf(mod.getKey());
                    int keyPillBg = capturing == mod ? s.primaryContainer
                            : (!conflicts.isEmpty() ? TonalScheme.withAlpha(s.error, 55) : s.surfaceHighest);
                    int keyPillFg = capturing == mod ? s.onPrimaryContainer
                            : (!conflicts.isEmpty() ? s.error : (mod.getKey() == 0 ? s.onSurfaceVariant : s.primary));
                    UiControls.pill(l + pw - 168, ry + 5, 74, 14, key, keyPillBg, keyPillFg, 0);

                    String bindLabel = ClientLanguage.bindMode(mod.getBindMode());
                    UiControls.pill(l + pw - 86, ry + 5, 58, 14, bindLabel, s.surfaceLowest, s.onSurfaceVariant, s.outlineVariant);

                    if (hovered && !conflicts.isEmpty()) {
                        StringBuilder text = new StringBuilder(ClientLanguage.ui("Conflict") + ": ");
                        for (int c = 0; c < conflicts.size(); c++) {
                            if (c > 0) text.append(", ");
                            text.append(ClientLanguage.module(conflicts.get(c)));
                        }
                        conflictBanner = text.toString();
                    }
                }
            }
            scroller.drawScrollbar(l + pw - 14, listTop, 2.5f, false);

            if (conflictBanner != null) {
                font.drawString(FontAtlas.TextStyle.CAPTION,
                        font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, conflictBanner, pw - 108),
                        l + 16, height - 32, s.error);
            }

            boolean backHover = mx >= l + pw - 82 && mx < l + pw - 14 && my >= height - 41 && my < height - 17;
            DrawUtil.drawRoundedRect(l + pw - 82, height - 41, 68, 24, 12, backHover ? s.surfaceHigh : s.surface);
            DrawUtil.drawRoundedOutline(l + pw - 82, height - 41, 68, 24, 12, 0.8, s.outlineVariant);
            font.drawAligned(FontAtlas.TextStyle.BODY, ClientLanguage.ui("Back"),
                    l + pw - 48, font.centeredY(height - 41, 24), s.onSurface, false, FontAtlas.ALIGN_CENTER);
        }
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) throws IOException {
        int l = left(), t = top(), pw = panelWidth();
        if (button == 0 && mx >= l + pw - 82 && mx < l + pw - 14 && my >= height - 41 && my < height - 17) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (capturing != null) {
            capturing = null;
            return;
        }
        if (searchField.mouseClicked(mx, my, button, l + 14, t + 27, pw - 28, 22)) {
            scroller.reset();
            return;
        }
        int listTop = t + 56;
        int listH = Math.max(24, bottom() - listTop);
        if (my < listTop || my >= listTop + listH || mx < l + 14 || mx >= l + pw - 20) return;
        List<Mod> mods = modules();
        int index = (my - listTop + scroller.intValue()) / ROW_STRIDE;
        if (index < 0 || index >= mods.size()) return;
        Mod mod = mods.get(index);
        if (button == 1) {
            MeowClient.modManager.setBinding(mod, 0, mod.getBindMode());
        } else if (button == 0 && mx >= l + pw - 88) {
            MeowClient.modManager.setBinding(mod, mod.getKey(), KeyBindings.nextMode(mod.getBindMode()));
        } else if (button == 0) {
            capturing = mod;
            searchField.setFocused(false);
        }
    }

    @Override
    protected void keyTyped(char character, int key) throws IOException {
        if (capturing != null) {
            if (key != Keyboard.KEY_ESCAPE) {
                MeowClient.modManager.setBinding(capturing,
                        key == Keyboard.KEY_DELETE || key == Keyboard.KEY_BACK ? 0 : key, capturing.getBindMode());
            }
            capturing = null;
            return;
        }
        if (searchField.isFocused()) {
            String before = searchField.getText();
            searchField.keyTyped(character, key);
            if (!before.equals(searchField.getText())) scroller.reset();
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (key == Keyboard.KEY_UP) scroller.wheel(120, ROW_STRIDE);
        if (key == Keyboard.KEY_DOWN) scroller.wheel(-120, ROW_STRIDE);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) scroller.wheel(wheel, ROW_STRIDE * 2.5f);
    }

    @Override
    public void onGuiClosed() {
        searchField.setFocused(false);
        if (MeowClient.configManager != null) MeowClient.configManager.save();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
