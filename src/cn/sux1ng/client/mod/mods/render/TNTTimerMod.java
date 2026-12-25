package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityTNTPrimed;

import java.util.Locale;

/** NeoRaven Onyx floating primed-TNT countdown pill with pulsing critical urgency halo. */
public class TNTTimerMod extends Mod {
    public NumberValue range = new NumberValue("Range", 64, 8, 128, 4);
    public NumberValue size = new NumberValue("Size", 1, 0.5, 2, 0.1);

    public TNTTimerMod() {
        super("TNTTimer", Category.RENDER);
        addValues(range, size);
    }

    public static String label(int fuse, float partialTicks) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0, fuse - partialTicks) / 20f)
                + (ClientLanguage.isChinese() ? "秒" : "s");
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        RenderManager rm = mc.getRenderManager();
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        double pulse = 0.5 + 0.5 * Math.sin(System.currentTimeMillis() * 0.018);

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            for (Entity entity : mc.theWorld.loadedEntityList) {
                if (!(entity instanceof EntityTNTPrimed) || entity.isDead
                        || entity.getDistanceSqToEntity(mc.thePlayer) > range.getValue() * range.getValue()) continue;
                EntityTNTPrimed tnt = (EntityTNTPrimed) entity;
                GlStateManager.pushMatrix();
                GlStateManager.translate(
                        tnt.lastTickPosX + (tnt.posX - tnt.lastTickPosX) * partialTicks - rm.renderPosX,
                        tnt.lastTickPosY + (tnt.posY - tnt.lastTickPosY) * partialTicks - rm.renderPosY + tnt.height + 0.30,
                        tnt.lastTickPosZ + (tnt.posZ - tnt.lastTickPosZ) * partialTicks - rm.renderPosZ);
                GlStateManager.rotate(-rm.playerViewY, 0, 1, 0);
                GlStateManager.rotate(rm.playerViewX * (mc.gameSettings.thirdPersonView == 2 ? -1 : 1), 1, 0, 0);
                float scale = size.getValue().floatValue() * 0.025f;
                GlStateManager.scale(-scale, -scale, scale);

                String text = label(tnt.fuse, partialTicks);
                int textW = font.getStringWidth(text);
                double frac = Math.max(0.0, Math.min(1.0, (tnt.fuse - partialTicks) / 80.0));
                boolean critical = tnt.fuse <= 24;
                int accentColor = critical ? 0xFFFF6888 : (tnt.fuse <= 45 ? 0xFFFFB870 : s.primary);

                double pillW = textW + 22.0;
                double pillH = 20.5;
                double pillX = -pillW * 0.5;
                double pillY = -4.5;

                // Critical urgency outer bloom halo when < 1.2s remaining
                if (critical) {
                    DrawUtil.drawBloom(pillX, pillY, pillW, pillH, 6.0, 5.5 + pulse * 3.0,
                            TonalScheme.withAlpha(0xFFFF5C7C, (int) (70 + pulse * 65)));
                } else {
                    DrawUtil.drawShadow(pillX, pillY, pillW, pillH, 6.0, 6.0, 0.5, 1.5,
                            TonalScheme.withAlpha(s.shadow, 155));
                }

                // NeoRaven frosted Onyx pill
                DrawUtil.roundedGradientVertical(pillX, pillY, pillW, pillH, 6.0,
                        TonalScheme.withAlpha(s.surfaceLow, 224),
                        TonalScheme.withAlpha(s.surfaceDim, 238));
                DrawUtil.drawRoundedOutline(pillX, pillY, pillW, pillH, 6.0, critical ? 1.1 : 0.85,
                        critical ? TonalScheme.withAlpha(0xFFFF6888, (int) (185 + pulse * 70)) : TonalScheme.withAlpha(s.frostBorder, 195));

                // Status dot left of countdown text
                DrawUtil.drawCircle(pillX + 7.5, pillY + 7.5, critical ? (2.2 + pulse * 0.5) : 2.0, accentColor);

                // Sleek integrated countdown progress bar
                double barX = pillX + 5.5;
                double barW = pillW - 11.0;
                double barY = pillY + pillH - 4.2;
                DrawUtil.drawRoundedRect(barX, barY, barW, 2.3, 1.15, TonalScheme.withAlpha(s.surfaceHighest, 200));
                if (frac > 0.001) {
                    int barEnd = critical ? 0xFFFF9A6C : DrawUtil.blend(accentColor, s.secondary, 0.42f);
                    DrawUtil.roundedGradient(barX, barY, Math.max(2.3, barW * frac), 2.3, 1.15, accentColor, barEnd);
                }

                GlStateManager.enableTexture2D();
                font.drawStringWithShadow(text, (float) (pillX + 13.5), -0.5f,
                        critical ? 0xFFFFA3B5 : s.onSurface);
                GlStateManager.disableTexture2D();
                GlStateManager.popMatrix();
            }
        }
    }
}
