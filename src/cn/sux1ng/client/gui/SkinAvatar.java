package cn.sux1ng.client.gui;

import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ResourceLocation;

/** Circular or rounded-square face and hat layer from a player's skin, routed via {@link UiContext}. */
public final class SkinAvatar {
    private SkinAvatar() {
    }

    public static void draw(Minecraft mc, int centerX, int centerY, int radius, boolean hovered) {
        TonalScheme s = MeowTheme.scheme();
        if (hovered) {
            DrawUtil.drawBloom(centerX - radius - 2, centerY - radius - 2,
                    (radius + 2) * 2, (radius + 2) * 2, radius + 2, 5, MeowTheme.withAlpha(s.primary, 95));
        }
        DrawUtil.drawCircle(centerX, centerY, radius + 2.5, hovered ? s.primary : s.outlineVariant);
        DrawUtil.drawCircle(centerX, centerY, radius + 1.2, s.surfaceLowest);
        ResourceLocation skin = safeSkin(mc == null ? null : mc.thePlayer);
        drawRoundedHead(skin, centerX - radius, centerY - radius, radius * 2f, radius, 0xFFFFFFFF);
    }

    /** Safely resolves a player skin, falling back to default skin when netHandler/playerInfo is absent. */
    public static ResourceLocation safeSkin(net.minecraft.client.entity.AbstractClientPlayer player) {
        if (player == null) return DefaultPlayerSkin.getDefaultSkinLegacy();
        try {
            ResourceLocation loc = player.getLocationSkin();
            return loc != null ? loc : DefaultPlayerSkin.getDefaultSkinLegacy();
        } catch (RuntimeException unavailable) {
            return DefaultPlayerSkin.getDefaultSkinLegacy();
        }
    }

    /** Renders the face + hat layer of a skin texture clipped to a rounded square or circle. */
    public static void drawRoundedHead(ResourceLocation skin, float x, float y, float size, float radius, int tint) {
        if (skin == null || size <= 0f) return;
        if (UiContext.defaultBackend() == null) {
            VkUiRenderer.installDefault();
        }
        UiContext.emit(list -> {
            list.texturedQuad(skin, x, y, size, size,
                    8f / 64f, 8f / 64f, 16f / 64f, 16f / 64f, tint, radius);
            list.texturedQuad(skin, x, y, size, size,
                    40f / 64f, 8f / 64f, 48f / 64f, 16f / 64f, tint, radius);
        });
    }

    public static boolean hit(int mouseX, int mouseY, int centerX, int centerY, int radius) {
        int dx = mouseX - centerX;
        int dy = mouseY - centerY;
        return dx * dx + dy * dy <= (radius + 4) * (radius + 4);
    }
}
