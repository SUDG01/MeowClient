package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.MathHelper;

/** A compact self nameplate which does not depend on NameTagMod's compiled API. */
public final class SelfTagMod extends Mod {
    private final BooleanValue thirdPersonOnly = new BooleanValue("ThirdPersonOnly", true);

    public SelfTagMod() {
        super("SelfTag", Category.RENDER);
        addValues(thirdPersonOnly);
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.theWorld == null || mc.thePlayer == null
                || thirdPersonOnly.getValue() && mc.gameSettings.thirdPersonView == 0) return;
        EntityPlayerSP player = mc.thePlayer;
        if (mc.getRenderViewEntity() != player || !player.isEntityAlive() || player.isSpectator()
                || player.isPlayerSleeping() || player.isInvisible()) return;

        RenderManager camera = mc.getRenderManager();
        double x = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks - camera.renderPosX;
        double y = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks - camera.renderPosY;
        double z = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks - camera.renderPosZ;
        float health = player.getHealth();
        float maximum = player.getMaxHealth();
        double fraction = Float.isFinite(health) && Float.isFinite(maximum) && maximum > 0
                ? MathHelper.clamp_double(health / maximum, 0, 1) : 0;
        UiFont font = UiFont.get();
        String text = player.getName() + "  " + Math.max(0, Math.round(Float.isFinite(health) ? health : 0)) + "❤";
        float distance = player.getDistanceToEntity(camera.livingPlayer);
        float scale = Math.max(0.026f, distance / 375f);
        MeowTheme.Palette palette = MeowTheme.current();
        int width = font.getStringWidth(text) + 12;

        try (RenderState state = RenderState.capture()) {
            GlStateManager.translate(x, y + player.height + 0.35, z);
            GlStateManager.rotate(-camera.playerViewY, 0, 1, 0);
            GlStateManager.rotate(camera.playerViewX * (mc.gameSettings.thirdPersonView == 2 ? -1 : 1), 1, 0, 0);
            GlStateManager.scale(-scale, -scale, scale);
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.enableBlend();
            DrawUtil.drawRoundedRect(-width / 2f, -4, width, 17, 5, palette.surface);
            font.drawStringWithShadow(text, -font.getStringWidth(text) / 2f, 0, palette.text);
            DrawUtil.drawRoundedRect(-width / 2f + 5, 10, width - 10, 2, 1, palette.outline);
            DrawUtil.roundedGradient(-width / 2f + 5, 10, (width - 10) * fraction, 2, 1,
                    MeowTheme.health(fraction), palette.secondary);
        }
    }
}
