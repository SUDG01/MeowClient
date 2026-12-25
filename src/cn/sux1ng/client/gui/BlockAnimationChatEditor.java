package cn.sux1ng.client.gui;

import cn.sux1ng.client.mod.mods.render.AnimationsMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import org.lwjgl.input.Keyboard;

import java.util.Locale;

/**
 * Interactive chat-overlay transform editor for {@link AnimationsMod} adapted from NeoRaven B2.6.
 * <p>
 * Opening chat while holding a sword in first-person automatically previews the live blocking
 * animation and displays a draggable handle:
 * <ul>
 *   <li><b>Left-drag</b>: adjusts {@code X} and {@code Y} live.</li>
 *   <li><b>Mouse wheel</b>: adjusts {@code Scale} (hold {@code Shift} + wheel to adjust {@code Z} depth).</li>
 *   <li><b>Right-click handle</b>: resets {@code X / Y / Z / Scale} to defaults.</li>
 * </ul>
 */
public final class BlockAnimationChatEditor {
    private static final float MARGIN = 16.0F;
    private static final float CHAT_MARGIN = 26.0F;
    private static final float HIT_RADIUS = 11.0F;
    private static final double SCALE_STEP = 0.05D;
    private static final double Z_STEP = 0.05D;

    private static boolean dragging;
    private static float pressX;
    private static float pressY;
    private static double startX;
    private static double startY;

    private BlockAnimationChatEditor() {
    }

    public static boolean isAvailable(Minecraft mc, GuiScreen screen) {
        return mc != null && screen instanceof GuiChat && mc.currentScreen == screen
                && mc.theWorld != null && mc.thePlayer != null
                && mc.gameSettings.thirdPersonView == 0
                && !mc.thePlayer.isSpectator()
                && AnimationsMod.active() != null;
    }

    /** Returns true when first-person sword rendering should show the live block pose over chat. */
    public static boolean previewsSword(Minecraft mc, ItemStack stack) {
        return mc != null && mc.currentScreen instanceof GuiChat
                && mc.theWorld != null && mc.thePlayer != null
                && mc.gameSettings.thirdPersonView == 0
                && !mc.thePlayer.isSpectator()
                && AnimationsMod.active() != null
                && stack != null
                && stack.getItem() instanceof ItemSword
                && stack.getItemUseAction() == EnumAction.BLOCK;
    }

    public static void onGuiClosed() {
        dragging = false;
    }

    public static void draw(GuiScreen screen, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!isAvailable(mc, screen)) {
            dragging = false;
            return;
        }
        AnimationsMod mod = AnimationsMod.active();
        if (mod == null) return;

        float[] handle = handlePos(screen.width, screen.height, mod);
        float hx = handle[0], hy = handle[1];
        boolean hovered = hit(mouseX, mouseY, hx, hy);
        boolean active = dragging || hovered;

        TonalScheme s = MeowTheme.scheme();
        // Outer glow ring + crisp center dot
        if (active) {
            DrawUtil.drawCircle(hx, hy, 10.5, TonalScheme.withAlpha(s.primary, 65));
        }
        DrawUtil.drawCircle(hx, hy, 6.8, TonalScheme.withAlpha(s.onSurface, active ? 245 : 195));
        DrawUtil.drawCircle(hx, hy, 4.8, active ? s.primary : s.primaryContainer);

        if (active) {
            String hint = ClientLanguage.ui("Drag to move · Scroll to resize")
                    + String.format(Locale.ROOT, "  %.2fx  (Z %.2f)",
                    mod.scale.getValue(), mod.z.getValue());
            UiFont font = UiFont.get();
            int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, hint);
            float pw = tw + 16.0F;
            float ph = 18.0F;
            float px = Math.max(4.0F, Math.min(hx - pw * 0.5F, screen.width - pw - 4.0F));
            float py = Math.max(4.0F, hy - 28.0F);
            MeowTheme.glassPanel(px, py, pw, ph, 9);
            font.drawAligned(FontAtlas.TextStyle.CAPTION, hint, px + pw * 0.5F,
                    font.centeredY(FontAtlas.TextStyle.CAPTION, py, ph), s.onSurface, false, FontAtlas.ALIGN_CENTER);
        }
    }

    public static boolean mouseClicked(GuiScreen screen, int mouseX, int mouseY, int button) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!isAvailable(mc, screen)) return false;
        AnimationsMod mod = AnimationsMod.active();
        if (mod == null) return false;

        float[] handle = handlePos(screen.width, screen.height, mod);
        if (!hit(mouseX, mouseY, handle[0], handle[1])) {
            dragging = false;
            return false;
        }
        if (button == 1) {
            // Right-click handle: quick reset to neutral defaults
            mod.x.setValue(0.0);
            mod.y.setValue(0.0);
            mod.z.setValue(0.0);
            mod.scale.setValue(1.0);
            dragging = false;
            return true;
        }
        if (button == 0) {
            dragging = true;
            pressX = mouseX;
            pressY = mouseY;
            startX = mod.x.getValue();
            startY = mod.y.getValue();
            return true;
        }
        return false;
    }

    public static boolean mouseDragged(GuiScreen screen, int mouseX, int mouseY, int button) {
        if (!dragging || button != 0) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (!isAvailable(mc, screen)) {
            dragging = false;
            return false;
        }
        AnimationsMod mod = AnimationsMod.active();
        if (mod == null) {
            dragging = false;
            return false;
        }
        applyDrag(screen.width, screen.height, mouseX - pressX, mouseY - pressY, startX, startY, mod);
        return true;
    }

    public static void mouseReleased(int button) {
        if (button == 0) {
            dragging = false;
        }
    }

    public static boolean mouseScrolled(GuiScreen screen, int mouseX, int mouseY, int wheel) {
        if (wheel == 0) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (!isAvailable(mc, screen)) return false;
        AnimationsMod mod = AnimationsMod.active();
        if (mod == null) return false;

        float[] handle = handlePos(screen.width, screen.height, mod);
        if (!dragging && !hit(mouseX, mouseY, handle[0], handle[1])) return false;

        boolean shift = Keyboard.isCreated()
                && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT));
        applyWheel(mod, wheel, shift);
        return true;
    }

    // Pure math helpers exposed for headless regression tests
    public static float[] handlePos(int screenW, int screenH, AnimationsMod mod) {
        float travelX = Math.max(1.0F, screenW - 2.0F * MARGIN);
        float travelY = Math.max(1.0F, screenH - MARGIN - CHAT_MARGIN);
        float fx = fraction(mod.x.getValue(), mod.x.getMin(), mod.x.getMax());
        float fy = fraction(mod.y.getValue(), mod.y.getMin(), mod.y.getMax());
        return new float[]{MARGIN + travelX * fx, MARGIN + travelY * (1.0F - fy)};
    }

    public static void applyDrag(int screenW, int screenH, float dx, float dy,
                                 double originX, double originY, AnimationsMod mod) {
        float travelX = Math.max(1.0F, screenW - 2.0F * MARGIN);
        float travelY = Math.max(1.0F, screenH - MARGIN - CHAT_MARGIN);
        double rx = mod.x.getMax() - mod.x.getMin();
        double ry = mod.y.getMax() - mod.y.getMin();
        mod.x.setValue(clamp(originX + (dx / travelX) * rx, mod.x.getMin(), mod.x.getMax()));
        mod.y.setValue(clamp(originY - (dy / travelY) * ry, mod.y.getMin(), mod.y.getMax()));
    }

    public static void applyWheel(AnimationsMod mod, int wheel, boolean shiftHeld) {
        if (wheel == 0 || mod == null) return;
        double dir = wheel > 0 ? 1.0 : -1.0;
        if (shiftHeld) {
            mod.z.setValue(clamp(mod.z.getValue() + dir * Z_STEP, mod.z.getMin(), mod.z.getMax()));
        } else {
            mod.scale.setValue(clamp(mod.scale.getValue() + dir * SCALE_STEP, mod.scale.getMin(), mod.scale.getMax()));
        }
    }

    private static boolean hit(float mx, float my, float hx, float hy) {
        float dx = mx - hx;
        float dy = my - hy;
        return dx * dx + dy * dy <= HIT_RADIUS * HIT_RADIUS;
    }

    private static float fraction(double v, double min, double max) {
        if (max <= min) return 0.5F;
        return (float) clamp((v - min) / (max - min), 0.0, 1.0);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
