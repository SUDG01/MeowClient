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
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import org.lwjgl.input.Keyboard;

import java.awt.Color;
import java.util.List;

/** Material 3 frosted keyboard TabGUI with sliding selection pill. */
public class TabMod extends Mod {
    public ColorValue accentColor = new ColorValue("AccentColor", new Color(246, 168, 204));
    public ColorValue bgColor = new ColorValue("BackgroundColor", new Color(24, 20, 35, 205));
    public NumberValue uiScale = new NumberValue("Scale", 1.0, 0.5, 2.0, 0.1);

    private int currentCategory = 0;
    private int currentMod = 0;
    private boolean modOpen = false;
    private final UiAnim catPillY = new UiAnim(0f);
    private final UiAnim modPillY = new UiAnim(0f);
    private long lastFrameNanos;

    public TabMod() {
        super("Tab", Category.HUD);
        addValues(accentColor, bgColor, uiScale);
    }

    @Override
    public void draw() {
        drawTab(4, 36);
    }

    public boolean isModulesOpen() { return modOpen; }
    public int selectedCategory() { return currentCategory; }

    @Override
    public void key(int key) {
        if (!modOpen) {
            if (key == Keyboard.KEY_UP) {
                currentCategory = (currentCategory > 0) ? currentCategory - 1 : Category.values().length - 1;
            } else if (key == Keyboard.KEY_DOWN) {
                currentCategory = (currentCategory < Category.values().length - 1) ? currentCategory + 1 : 0;
            } else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_RIGHT) {
                modOpen = true;
                currentMod = 0;
                modPillY.set(0f);
            }
        } else {
            List<Mod> mods = MeowClient.modManager.getByCategory(Category.values()[currentCategory]);
            if (mods.isEmpty()) {
                modOpen = false;
                return;
            }
            if (key == Keyboard.KEY_UP) {
                currentMod = (currentMod > 0) ? currentMod - 1 : mods.size() - 1;
            } else if (key == Keyboard.KEY_DOWN) {
                currentMod = (currentMod < mods.size() - 1) ? currentMod + 1 : 0;
            } else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_RIGHT) {
                Mod m = mods.get(currentMod);
                m.setEnable(!m.isEnable());
            } else if (key == Keyboard.KEY_LEFT) {
                modOpen = false;
            }
        }
    }

    private void drawTab(int x, int y) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastFrameNanos, now);
        lastFrameNanos = now;

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            UiFont font = UiFont.get();
            TonalScheme s = MeowTheme.scheme();
            int rowH = Math.max(10, (int) (14 * uiScale.getValue().floatValue()));
            int catWidth = 0;
            for (Category c : Category.values()) {
                catWidth = Math.max(catWidth, font.getStringWidth(ClientLanguage.category(c)) + 16);
            }

            catPillY.to(currentCategory * rowH, 170f, UiEase.EMPHASIZED_DECELERATE);
            catPillY.update(dt);

            int totalH = Category.values().length * rowH + 6;
            DrawUtil.drawBlur(x, y, catWidth, totalH, 9, 5.0, bgColor.getRGB());
            DrawUtil.drawRoundedRect(x, y, catWidth, totalH, 9, bgColor.getRGB());
            DrawUtil.drawRoundedOutline(x, y, catWidth, totalH, 9, 0.85, s.frostBorder);

            float pillTop = y + 3 + catPillY.value();
            DrawUtil.drawRoundedRect(x + 3, pillTop, catWidth - 6, rowH - 1, 6,
                    TonalScheme.withAlpha(accentColor.getRGB(), 135));
            DrawUtil.drawRoundedRect(x + 4, pillTop + 3, 2, rowH - 7, 1, accentColor.getRGB());

            for (int i = 0; i < Category.values().length; i++) {
                String name = ClientLanguage.category(Category.values()[i]);
                int color = i == currentCategory ? s.onSurface : s.onSurfaceVariant;
                font.drawString(name, x + 9, font.centeredY(y + 3 + i * rowH, rowH), color);
            }

            if (modOpen) {
                List<Mod> mods = MeowClient.modManager.getByCategory(Category.values()[currentCategory]);
                if (!mods.isEmpty()) {
                    int modX = x + catWidth + 4;
                    int modY = y + currentCategory * rowH;
                    int modW = 0;
                    for (Mod m : mods) {
                        modW = Math.max(modW, font.getStringWidth(ClientLanguage.module(m)) + 18);
                    }
                    modPillY.to(currentMod * rowH, 160f, UiEase.EMPHASIZED_DECELERATE);
                    modPillY.update(dt);
                    int modTotalH = mods.size() * rowH + 6;

                    DrawUtil.drawBlur(modX, modY, modW, modTotalH, 9, 5.0, bgColor.getRGB());
                    DrawUtil.drawRoundedRect(modX, modY, modW, modTotalH, 9, bgColor.getRGB());
                    DrawUtil.drawRoundedOutline(modX, modY, modW, modTotalH, 9, 0.85, s.frostBorder);

                    float mPillTop = modY + 3 + modPillY.value();
                    DrawUtil.drawRoundedRect(modX + 3, mPillTop, modW - 6, rowH - 1, 6,
                            TonalScheme.withAlpha(accentColor.getRGB(), 135));

                    for (int i = 0; i < mods.size(); i++) {
                        Mod m = mods.get(i);
                        int color = i == currentMod ? s.onSurface
                                : (m.isEnable() ? accentColor.getRGB() : s.onSurfaceVariant);
                        font.drawString(ClientLanguage.module(m), modX + 8, font.centeredY(modY + 3 + i * rowH, rowH), color);
                    }
                }
            }
        }
    }
}
