package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.MathHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/** Compact NeoRaven Onyx 2D-projected frosted self nameplate for third-person view. */
public final class SelfTagMod extends Mod {
    public final BooleanValue thirdPersonOnly = new BooleanValue("ThirdPersonOnly", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);

    private final FloatBuffer mvBuf = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projBuf = BufferUtils.createFloatBuffer(16);
    private final IntBuffer vpBuf = BufferUtils.createIntBuffer(16);
    private final float[] mvMatrix = new float[16];
    private final float[] projMatrix = new float[16];
    private final int[] viewport = new int[4];

    public SelfTagMod() {
        super("SelfTag", Category.RENDER);
        addValues(thirdPersonOnly, outlineGlow);
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.theWorld == null || mc.thePlayer == null
                || (thirdPersonOnly.getValue() && mc.gameSettings.thirdPersonView == 0)) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (mc.getRenderViewEntity() != player || !player.isEntityAlive() || player.isSpectator()
                || player.isPlayerSleeping() || player.isInvisible()) {
            return;
        }

        mvBuf.clear();
        projBuf.clear();
        vpBuf.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mvBuf);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projBuf);
        GL11.glGetInteger(GL11.GL_VIEWPORT, vpBuf);
        for (int i = 0; i < 16; i++) {
            mvMatrix[i] = mvBuf.get(i);
            projMatrix[i] = projBuf.get(i);
        }
        for (int i = 0; i < 4; i++) {
            viewport[i] = vpBuf.get(i);
        }
        if (viewport[2] <= 0 || viewport[3] <= 0) return;

        RenderManager camera = mc.getRenderManager();
        double ix = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks - camera.renderPosX;
        double iy = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks - camera.renderPosY;
        double iz = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks - camera.renderPosZ;

        double hw = Math.max(0.25, player.width * 0.5);
        double sneakDrop = player.isSneaking() ? 0.18 : 0.0;
        double topY = iy + Math.max(0.4, player.height - sneakDrop) + 0.15;

        ScaledResolution sr = new ScaledResolution(mc);
        double[] anchor = NameTagMod.projectEntityAnchor(
                ix - hw, iy, iz - hw,
                ix + hw, topY, iz + hw,
                mvMatrix, projMatrix, viewport, Math.max(1, sr.getScaleFactor()));
        if (anchor == null) return;

        float health = Float.isFinite(player.getHealth()) ? Math.max(0f, player.getHealth()) : 0f;
        float maximum = Float.isFinite(player.getMaxHealth()) && player.getMaxHealth() > 0f ? player.getMaxHealth() : 20f;
        double fraction = MathHelper.clamp_double(health / maximum, 0, 1);

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (RenderState saved = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.loadIdentity();
            GlStateManager.ortho(0, sr.getScaledWidth_double(), sr.getScaledHeight_double(), 0, 1000, 3000);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.loadIdentity();
            GlStateManager.translate(0, 0, -2000);

            try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
                TonalScheme s = MeowTheme.scheme();
                UiFont font = UiFont.get();
                String name = player.getName();
                String hpText = Math.round(health) + "hp";
                int nameW = font.getStringWidth(FontAtlas.TextStyle.BODY, name);
                int hpW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, hpText);

                double pillW = nameW + hpW + 25.0;
                double pillH = 18.5;
                double pillX = anchor[0] - pillW * 0.5;
                double pillY = anchor[1] - pillH;
                double radius = 7.5;

                if (outlineGlow.getValue()) {
                    MeowTheme.outlineGlowBackdrop(pillX, pillY, pillW, pillH, radius, s.primary, s.secondary, 0.9f);
                }
                DrawUtil.drawShadow(pillX, pillY, pillW, pillH, radius, 8.0, 0.5, 2.0, TonalScheme.withAlpha(s.shadow, 170));
                DrawUtil.drawBlur(pillX, pillY, pillW, pillH, radius, 5.0, s.frostTint);
                DrawUtil.roundedGradientVertical(pillX, pillY, pillW, pillH, radius,
                        TonalScheme.withAlpha(s.surfaceLowest, 200), TonalScheme.withAlpha(s.surfaceDim, 224));
                DrawUtil.drawRoundedOutline(pillX, pillY, pillW, pillH, radius, 0.85, TonalScheme.withAlpha(s.frostBorder, 200));
                if (outlineGlow.getValue()) {
                    MeowTheme.outlineGlowRim(pillX, pillY, pillW, pillH, radius, s.primary, s.secondary, 0.9f);
                }

                double textAreaH = pillH - 3.5;
                DrawUtil.drawCircle(pillX + 9.0, pillY + textAreaH * 0.5, 3.0, TonalScheme.withAlpha(s.primary, 55));
                DrawUtil.drawCircle(pillX + 9.0, pillY + textAreaH * 0.5, 1.7, s.primary);

                float bodyY = font.centeredY(FontAtlas.TextStyle.BODY, (float) pillY, (float) textAreaH);
                float capY = font.centeredY(FontAtlas.TextStyle.CAPTION, (float) pillY, (float) textAreaH);
                font.drawStringWithShadow(FontAtlas.TextStyle.BODY, name, (float) (pillX + 14.5), bodyY, s.onSurface);
                int hpCol = MeowTheme.health(fraction);
                font.drawStringWithShadow(FontAtlas.TextStyle.CAPTION, hpText, (float) (pillX + 19.0 + nameW), capY, hpCol);

                double barX = pillX + 6.5;
                double barW = pillW - 13.0;
                double barY = pillY + pillH - 3.2;
                DrawUtil.drawRoundedRect(barX, barY, barW, 1.9, 0.95, TonalScheme.withAlpha(s.surfaceHighest, 185));
                if (fraction > 0.002) {
                    DrawUtil.roundedGradient(barX, barY, Math.max(2.0, barW * fraction), 1.9, 0.95,
                            hpCol, DrawUtil.blend(hpCol, s.secondary, 0.38f));
                }
            }
        }
    }
}
