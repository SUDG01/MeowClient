package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import cn.sux1ng.client.value.TextValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Mouse;

import java.text.SimpleDateFormat;
import java.util.Date;

public class LogoMod extends Mod {
    private static final String DYNAMIC_ISLAND = "DynamicIsland";
    private static final int ISLAND_TOP = 4;
    private static final int ISLAND_HEIGHT = 22;
    private static final int ISLAND_EXPANSION = 14;

    public NumberValue x = new NumberValue("X", 4.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 4.0, 0.0, 1000.0, 1.0);
    public ModeValue mode = new ModeValue("Mode", "Normal",
            new String[]{"Normal", "Sense", "CSGO(Gamesense)", "Simple", DYNAMIC_ISLAND});
    public final TextValue title = new TextValue("Title", MeowClient.NAME);

    private long lastIslandFrame;
    private float islandExpansion;

    public LogoMod() {
        super("Logo", Category.HUD);
        x.setVisibility(() -> !mode.is(DYNAMIC_ISLAND));
        y.setVisibility(() -> !mode.is(DYNAMIC_ISLAND));
        addValues(x, y, mode, title);
    }

    @Override
    public void draw() {
        UiFont font = UiFont.get();
        MeowTheme.Palette theme = MeowTheme.current();
        String logoTitle = title.getValue();
        logoTitle = logoTitle == null ? "" : logoTitle.replace('\r', ' ').replace('\n', ' ').trim();
        if (logoTitle.isEmpty()) logoTitle = MeowClient.NAME;

        if (mode.is(DYNAMIC_ISLAND)) {
            drawIsland(font, theme, logoTitle);
            return;
        }
        lastIslandFrame = 0;
        int left = x.getValue().intValue();
        int top = y.getValue().intValue();

        if (mode.is("Normal")) {
            int versionWidth = font.getStringWidth(MeowClient.VERSION);
            int width = font.getStringWidth(logoTitle) + versionWidth + 38;
            MeowTheme.panel(left, top, width, 25, 9);
            DrawUtil.drawRoundedRect(left + width - versionWidth - 20, top + 5,
                    versionWidth + 12, 15, 5, theme.accentSoft);
            font.drawStringWithShadow(logoTitle, left + 9, top + 8, theme.text);
            font.drawString(MeowClient.VERSION, left + width - versionWidth - 9,
                    top + 8, theme.accent);
        } else if (mode.is("Sense")) {
            int firstEnd = logoTitle.offsetByCodePoints(0, 1);
            String first = logoTitle.substring(0, firstEnd);
            font.drawStringWithShadow(first, left, top, theme.accent);
            font.drawStringWithShadow(logoTitle.substring(firstEnd) + " " + MeowClient.VERSION,
                    left + font.getStringWidth(first), top, theme.text);
        } else if (mode.is("CSGO(Gamesense)")) {
            String time = new SimpleDateFormat("HH:mm:ss").format(new Date());
            String text = logoTitle + " | " + Minecraft.getDebugFPS() + " FPS | " + time;
            int width = font.getStringWidth(text) + 14;
            DrawUtil.drawRoundedRect(left, top, width, 20, 7, theme.surface);
            DrawUtil.drawRoundedOutline(left, top, width, 20, 7, 1, theme.outline);
            DrawUtil.drawGradientHorizontal(left + 7, top + 2, width - 14, 2,
                    theme.accent, theme.secondary);
            font.drawStringWithShadow(text, left + 7, top + 8, theme.text);
        } else {
            font.drawStringWithShadow(logoTitle + " " + MeowClient.VERSION,
                    left, top, theme.text);
        }
    }

    private void drawIsland(UiFont font, MeowTheme.Palette theme, String logoTitle) {
        ScaledResolution resolution = new ScaledResolution(mc);
        int screenWidth = resolution.getScaledWidth();
        int screenHeight = resolution.getScaledHeight();
        int maxWidth = Math.min(216, screenWidth - 8);
        if (maxWidth < 42 || screenHeight < ISLAND_TOP + ISLAND_HEIGHT) return;

        String fps = Minecraft.getDebugFPS() + " FPS";
        int fpsWidth = font.getStringWidth(fps);
        // Keep the title legible even when the window cannot fit both labels.
        boolean showFps = maxWidth >= fpsWidth + 58;
        int fixedWidth = showFps ? fpsWidth + 42 : 33;
        logoTitle = font.trimStringToWidth(logoTitle, maxWidth - fixedWidth);
        int width = Math.min(maxWidth, Math.max(showFps ? 118 : 56,
                font.getStringWidth(logoTitle) + fixedWidth));
        float left = (screenWidth - width) / 2f;

        int extraHeight = Math.min(ISLAND_EXPANSION, screenHeight - ISLAND_TOP - ISLAND_HEIGHT);
        float currentHeight = ISLAND_HEIGHT + extraHeight * islandExpansion;
        boolean hovered = extraHeight == ISLAND_EXPANSION
                && isIslandHovered(left, width, currentHeight, screenWidth, screenHeight);
        long now = System.nanoTime();
        long elapsed = now - lastIslandFrame;
        if (lastIslandFrame == 0 || elapsed > 250_000_000L) {
            islandExpansion = 0;
        } else {
            float step = elapsed / 160_000_000f;
            islandExpansion = hovered ? Math.min(1, islandExpansion + step)
                    : Math.max(0, islandExpansion - step);
        }
        lastIslandFrame = now;

        float eased = islandExpansion * islandExpansion * (3 - 2 * islandExpansion);
        float height = ISLAND_HEIGHT + extraHeight * eased;

        // HudLayout.drawWidget applies the legacy placement before draw(). Undo it for this fixed anchor.
        HudLayout.Bounds original = HudLayout.originalBounds(this, screenWidth);
        HudLayout.Bounds placed = HudLayout.transform(getName(), original, screenWidth, screenHeight);
        float scale = HudLayout.scale(getName());
        GlStateManager.pushMatrix();
        try {
            GlStateManager.scale(1 / scale, 1 / scale, 1);
            GlStateManager.translate(original.x * scale - placed.x, original.y * scale - placed.y, 0);
            float radius = height / 2;
            DrawUtil.drawRoundedRect(left, ISLAND_TOP + 2, width, height, radius, 0x30080511);
            DrawUtil.drawRoundedRect(left, ISLAND_TOP, width, height, radius,
                    DrawUtil.blend(theme.surface, theme.card, eased * .65f));
            DrawUtil.drawRoundedOutline(left, ISLAND_TOP, width, height, radius, 1,
                    DrawUtil.blend(theme.outline, MeowTheme.withAlpha(theme.accent, 130), eased));
            DrawUtil.drawCircle(left + 13, ISLAND_TOP + ISLAND_HEIGHT / 2f, 2, theme.accent);
            font.drawStringWithShadow(logoTitle, left + 21, ISLAND_TOP + 7, theme.text);
            if (showFps) {
                font.drawString(fps, left + width - fpsWidth - 12, ISLAND_TOP + 7, theme.accent);
            }
            if (extraHeight * eased >= 12) {
                String status = font.trimStringToWidth(islandStatus(), width - 32);
                int alpha = Math.round(255 * (extraHeight * eased - 12) / (ISLAND_EXPANSION - 12));
                if (alpha >= 16) {
                    font.drawString(status, left + (width - font.getStringWidth(status)) / 2f,
                            ISLAND_TOP + ISLAND_HEIGHT + 1, MeowTheme.withAlpha(theme.muted, alpha));
                }
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private boolean isIslandHovered(float left, int width, float height, int screenWidth, int screenHeight) {
        if (mc.currentScreen == null || !Mouse.isCreated() || Mouse.isGrabbed()
                || mc.displayWidth <= 0 || mc.displayHeight <= 0) return false;
        float mouseX = Mouse.getX() * (float) screenWidth / mc.displayWidth;
        float mouseY = screenHeight - Mouse.getY() * (float) screenHeight / mc.displayHeight - 1;
        return mouseX >= left && mouseX < left + width && mouseY >= ISLAND_TOP && mouseY < ISLAND_TOP + height;
    }

    private String islandStatus() {
        if (mc.isSingleplayer()) return "Singleplayer";
        NetHandlerPlayClient connection = mc.getNetHandler();
        NetworkPlayerInfo playerInfo = connection == null || mc.thePlayer == null
                ? null : connection.getPlayerInfo(mc.thePlayer.getUniqueID());
        return playerInfo == null ? "Ping unavailable" : playerInfo.getResponseTime() + " ms ping";
    }
}
