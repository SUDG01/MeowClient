package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.SkinAvatar;
import cn.sux1ng.client.gui.component.UiControls;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.combat.AimbotMod;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.Locale;

/**
 * NeoRaven Onyx Material 3 Expressive TargetHUD with frosted glass card, optional neon outline glow,
 * SDF rounded player avatar with hurt-pulse shrink/flash, WIN/LOSE indicator chip, damage lag trail, and absorption bar.
 */
public class TargetHUDMod extends Mod {
    public NumberValue x = new NumberValue("X", 100.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 100.0, 0.0, 1000.0, 1.0);
    public ModeValue style = new ModeValue("Style", "Neon", new String[]{"Neon", "Simple"});
    public BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public BooleanValue glowTheme = new BooleanValue("GlowTheme", true)
            .setVisibility(() -> outlineGlow.getValue());
    public ColorValue glowColor = new ColorValue("GlowColor", new Color(246, 168, 204))
            .setVisibility(() -> outlineGlow.getValue() && !glowTheme.getValue());
    public NumberValue glowStrength = new NumberValue("GlowStrength", 1.05, 0.3, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());

    private static final double HEALTH_BAR_WIDTH = 90;
    private static final int LOSS_COLOR = 0xFFFF7A96;
    private static final long LOSS_HOLD_NANOS = 110_000_000L;
    private static final long LOSS_FADE_NANOS = 420_000_000L;

    private double hpWidth;
    private double previousHealthWidth;
    private float previousHealth;
    private double lossStartWidth;
    private long lossStartTime;
    private EntityLivingBase previousTarget;
    private EntityLivingBase failedPortrait;
    private long lastFrame;

    public TargetHUDMod() {
        super("TargetHUD", Category.HUD);
        addValues(x, y, style, outlineGlow, glowTheme, glowColor, glowStrength);
    }

    @Override public void enable() { resetHealth(); }
    @Override public void disable() { resetHealth(); }

    private void resetHealth() {
        hpWidth = 0;
        lossStartWidth = 0;
        previousTarget = null;
        failedPortrait = null;
    }

    public EntityLivingBase getDisplayTarget() {
        if (mc == null || mc.thePlayer == null || MeowClient.modManager == null) return null;
        KillAuraMod ka = MeowClient.modManager.getByClass(KillAuraMod.class);
        EntityLivingBase target = null;
        if (ka != null && ka.isEnable()) {
            target = ka.getTarget();
        }
        if (target != null && !TargetRules.canRender(target)) target = null;
        AimbotMod aim = MeowClient.modManager.getByClass(AimbotMod.class);
        if (target == null && aim != null && aim.isEnable() && TargetRules.canRender(aim.getTarget())) {
            target = aim.getTarget();
        }
        if (target == null && mc.currentScreen != null) {
            target = mc.thePlayer;
        }
        return target;
    }

    @Override
    public void draw() {
        EntityLivingBase target = getDisplayTarget();
        if (target == null) {
            resetHealth();
            return;
        }
        float rawHealth = target.getHealth(), maxHealth = target.getMaxHealth();
        float health = safeHealth(rawHealth);
        long now = System.nanoTime();
        updateHealth(target, rawHealth, maxHealth, now);

        if (style.is("Neon")) {
            renderNeon(target, health, maxHealth, now);
        } else {
            renderSimple(target, health, now);
        }
    }

    private void updateHealth(EntityLivingBase target, float health, float maxHealth, long now) {
        boolean valid = Float.isFinite(health) && Float.isFinite(maxHealth) && maxHealth > 0;
        double targetWidth = HEALTH_BAR_WIDTH * healthFraction(health, maxHealth);
        if (previousTarget != target || !Double.isFinite(hpWidth)) {
            failedPortrait = null;
            lossStartWidth = 0;
            hpWidth = targetWidth;
        } else {
            if (valid && Float.isFinite(previousHealth) && health < previousHealth && targetWidth < previousHealthWidth) {
                lossStartWidth = Math.max(previousHealthWidth, lossWidth(now));
                lossStartTime = now;
            } else if (!valid || health > previousHealth || targetWidth > previousHealthWidth) {
                lossStartWidth = 0;
            }
            hpWidth += (targetWidth - hpWidth) * (1 - Math.exp(-Math.min(0.1, (now - lastFrame) / 1e9) * 10));
        }
        previousHealth = health;
        previousHealthWidth = targetWidth;
        previousTarget = target;
        lastFrame = now;
    }

    private double lossProgress(long now) {
        return Math.max(0, Math.min(1, (now - lossStartTime - LOSS_HOLD_NANOS) / (double) LOSS_FADE_NANOS));
    }

    private double lossWidth(long now) {
        double remaining = 1 - lossProgress(now);
        return hpWidth + Math.max(0, lossStartWidth - hpWidth) * remaining * remaining;
    }

    private void renderNeon(EntityLivingBase target, float health, float maxHealth, long now) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        float startX = x.getValue().floatValue();
        float startY = y.getValue().floatValue();
        float cardW = 168f;
        float cardH = 56f;

        // Avatar portrait well (3D entity portrait with safe state restoration; falls back to SDF skin head / icon)
        float hurtFrac = target.maxHurtTime > 0 ? Math.max(0f, Math.min(1f, target.hurtTime / (float) target.maxHurtTime)) : 0f;
        int glowC1 = glowTheme.getValue() ? s.primary : glowColor.getRGB();
        int glowC2 = glowTheme.getValue() ? s.secondary : DrawUtil.blend(glowC1, 0xFFFFFFFF, 0.35f);
        if (hurtFrac > 0.05f) {
            glowC1 = DrawUtil.blend(glowC1, LOSS_COLOR, hurtFrac * 0.65f);
        }
        MeowTheme.glassPanel(startX, startY, cardW, cardH, 14,
                outlineGlow.getValue(), glowC1, glowC2, glowStrength.getValue().floatValue());

        float avatarBoxX = startX + 9f;
        float avatarBoxY = startY + 9f;
        float avatarSize = 38f;
        DrawUtil.drawRoundedRect(avatarBoxX, avatarBoxY, avatarSize, avatarSize, 10, s.surfaceLowest);
        drawEntityPortrait(target, avatarBoxX, avatarBoxY, avatarSize, hurtFrac, s);
        if (hurtFrac > 0.05f) {
            DrawUtil.drawRoundedOutline(avatarBoxX, avatarBoxY, avatarSize, avatarSize, 10, 1.2,
                    TonalScheme.withAlpha(LOSS_COLOR, Math.round(210 * hurtFrac)));
        }

        // Right info column: Name + Win/Lose badge + HP/Distance + Smooth Health & Absorption Bars
        float contentX = startX + 55f;
        float contentW = cardW - 64f;

        // Win/Lose chip relative to player effective HP
        String badgeText = null;
        int badgeColor = s.onSurfaceVariant;
        if (mc.thePlayer != null && target != mc.thePlayer) {
            float myHp = safeEntityHealth(mc.thePlayer) + safeAbsorption(mc.thePlayer);
            float theirHp = health + safeAbsorption(target);
            if (myHp > theirHp + 0.5f) {
                badgeText = "WIN";
                badgeColor = s.success;
            } else if (theirHp > myHp + 0.5f) {
                badgeText = "LOSE";
                badgeColor = s.error;
            } else {
                badgeText = "TIE";
                badgeColor = s.warning;
            }
        }
        int badgeW = badgeText == null ? 0 : font.getStringWidth(FontAtlas.TextStyle.CAPTION, badgeText) + 10;
        font.drawString(FontAtlas.TextStyle.SUBTITLE,
                font.trimStringToWidth(FontAtlas.TextStyle.SUBTITLE, target.getName(), Math.max(24, (int) contentW - badgeW - 4)),
                contentX, startY + 9, s.onSurface);
        if (badgeText != null) {
            UiControls.pill(contentX + contentW - badgeW, startY + 8, badgeW, 13, badgeText,
                    TonalScheme.withAlpha(badgeColor, 48), badgeColor, 0);
        }

        String distStr = mc.thePlayer != null && target != mc.thePlayer
                ? String.format(Locale.ROOT, " · %.1fm", mc.thePlayer.getDistanceToEntity(target)) : "";
        String hpStr = String.format(Locale.ROOT, "%.1f", health) + (ClientLanguage.isChinese() ? " 生命" : " HP") + distStr;
        font.drawString(FontAtlas.TextStyle.CAPTION,
                font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, hpStr, (int) contentW),
                contentX, startY + 24, s.onSurfaceVariant);

        double barY = startY + 37;
        double visualScale = contentW / HEALTH_BAR_WIDTH;
        double drawHpW = hpWidth * visualScale;
        double drawTrailW = lossWidth(now) * visualScale;
        DrawUtil.drawRoundedRect(contentX, barY, contentW, 6, 3, s.surfaceHighest);
        if (drawTrailW > drawHpW) {
            DrawUtil.drawRoundedRect(contentX, barY, drawTrailW, 6, 3,
                    TonalScheme.withAlpha(LOSS_COLOR, lossAlpha(now, 165)));
        }
        int healthColor = getHealthColor(health, maxHealth);
        if (drawHpW > 0.5) {
            DrawUtil.roundedGradient(contentX, barY, Math.max(6, drawHpW), 6, 3,
                    healthColor, DrawUtil.blend(healthColor, s.secondary, 0.35f));
        }

        float absorption = safeAbsorption(target);
        if (Float.isFinite(absorption) && absorption > 0) {
            double amount = Float.isFinite(maxHealth) && maxHealth > 0 ? Math.min(1, absorption / maxHealth) : 0;
            DrawUtil.drawRoundedRect(contentX, startY + 46, Math.max(4, contentW * amount), 2.4, 1.2, 0xFFF5D491);
        }
    }

    private void drawEntityPortrait(EntityLivingBase target, float boxX, float boxY, float size, float hurtFrac, TonalScheme s) {
        GlStateManager.color(1, 1, 1, 1);
        if (failedPortrait != target) {
            float yaw = target.renderYawOffset, rotation = target.rotationYaw, pitch = target.rotationPitch;
            float head = target.rotationYawHead, previousHead = target.prevRotationYawHead;
            RenderManager manager = mc.getRenderManager();
            float viewYaw = manager.playerViewY;
            boolean shadow = manager.isRenderShadow();
            try (RenderState state = RenderState.capture()) {
                int modelDepth = GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
                int projectionDepth = GL11.glGetInteger(GL11.GL_PROJECTION_STACK_DEPTH);
                try {
                    GuiInventory.drawEntityOnScreen((int) (boxX + size * 0.5f), (int) (boxY + size - 3f), 16, 0, 0, target);
                } catch (RuntimeException failedEntityRenderer) {
                    failedPortrait = target;
                } finally {
                    GlStateManager.matrixMode(GL11.GL_MODELVIEW);
                    while (GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH) > modelDepth) GlStateManager.popMatrix();
                    GlStateManager.matrixMode(GL11.GL_PROJECTION);
                    while (GL11.glGetInteger(GL11.GL_PROJECTION_STACK_DEPTH) > projectionDepth) GlStateManager.popMatrix();
                }
            } finally {
                manager.setPlayerViewY(viewYaw);
                manager.setRenderShadow(shadow);
                target.renderYawOffset = yaw;
                target.rotationYaw = rotation;
                target.rotationPitch = pitch;
                target.rotationYawHead = head;
                target.prevRotationYawHead = previousHead;
            }
        }
        if (failedPortrait == target) {
            if (target instanceof AbstractClientPlayer) {
                float shrink = hurtFrac * 2.5f;
                int tint = TonalScheme.mix(0xFFFFFFFF, 0xFFFF6878, hurtFrac * 0.72f);
                SkinAvatar.drawRoundedHead(SkinAvatar.safeSkin((AbstractClientPlayer) target),
                        boxX + shrink, boxY + shrink,
                        size - shrink * 2f, Math.max(4f, 10f - shrink * 0.5f), tint);
            } else {
                ClientIcons.category(Category.PLAYER, (int) (boxX + size * 0.5f), (int) (boxY + size * 0.5f), s.onSurfaceVariant);
            }
        }
    }

    private int lossAlpha(long now, int peakAlpha) {
        return (int) Math.round(peakAlpha * (1 - lossProgress(now)));
    }

    private void renderSimple(EntityLivingBase target, float health, long now) {
        TonalScheme s = MeowTheme.scheme();
        float startX = x.getValue().floatValue();
        float startY = y.getValue().floatValue();
        String text = target.getName() + " §c" + (int) health + "❤";
        int strWidth = UiFont.get().getStringWidth(text);
        int glowC1 = glowTheme.getValue() ? s.primary : glowColor.getRGB();
        int glowC2 = glowTheme.getValue() ? s.secondary : DrawUtil.blend(glowC1, 0xFFFFFFFF, 0.35f);
        MeowTheme.glassPanel(startX - 4, startY - 4, strWidth + 14, 18, 9,
                outlineGlow.getValue(), glowC1, glowC2, glowStrength.getValue().floatValue());
        if (lossStartWidth > 0 && lossProgress(now) < 1) {
            DrawUtil.drawRoundedOutline(startX - 4, startY - 4, strWidth + 14, 18, 9, 1.0,
                    TonalScheme.withAlpha(LOSS_COLOR, lossAlpha(now, 160)));
        }
        UiFont.get().drawString(text, startX + 3, UiFont.get().centeredY(startY - 4, 18), s.onSurface);
    }

    private int getHealthColor(float health, float maxHealth) {
        return MeowTheme.health(healthFraction(health, maxHealth));
    }

    private static float safeHealth(float health) {
        return Float.isFinite(health) ? Math.max(0, health) : 0;
    }

    private static float safeEntityHealth(EntityLivingBase entity) {
        if (entity == null) return 0f;
        try {
            return safeHealth(entity.getHealth());
        } catch (RuntimeException ignored) {
            return 0f;
        }
    }

    private static float safeAbsorption(EntityLivingBase entity) {
        if (entity == null) return 0f;
        try {
            return safeHealth(entity.getAbsorptionAmount());
        } catch (RuntimeException ignored) {
            return 0f;
        }
    }

    private static float healthFraction(float health, float maxHealth) {
        if (!Float.isFinite(maxHealth) || maxHealth <= 0) return 0;
        return MathHelper.clamp_float(safeHealth(health) / maxHealth, 0, 1);
    }
}
