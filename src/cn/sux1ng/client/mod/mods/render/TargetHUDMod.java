package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.ui.UiFont;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.combat.AimbotMod;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;


public class TargetHUDMod extends Mod {

    public NumberValue x = new NumberValue("X", 100.0, 0.0, 1000.0, 1.0);
    public NumberValue y = new NumberValue("Y", 100.0, 0.0, 1000.0, 1.0);
    public ModeValue style = new ModeValue("Style", "Neon", new String[]{"Neon", "Simple"});

    private static final double HEALTH_BAR_WIDTH = 90;
    private static final int LOSS_COLOR = 0xFFEF829D;
    private static final long LOSS_HOLD_NANOS = 100_000_000L;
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
        addValues(x, y, style);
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
        if (target == null && aim != null && aim.isEnable() && TargetRules.canRender(aim.getTarget())) target = aim.getTarget();
        if (target == null && mc.currentScreen != null) {
            target = mc.thePlayer;
        }
        return target;
    }

    @Override
    public void draw() {
        EntityLivingBase target = getDisplayTarget();
        if (target == null) { resetHealth(); return; }
        // Sample health once; servers can publish health and maximum-health attributes separately.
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
            // Only a real health decrease with a valid bar produces a damage trail.
            if (valid && Float.isFinite(previousHealth) && health < previousHealth && targetWidth < previousHealthWidth) {
                lossStartWidth = Math.max(previousHealthWidth, lossWidth(now));
                lossStartTime = now;
            } else if (!valid || health > previousHealth || targetWidth > previousHealthWidth) {
                lossStartWidth = 0;
            }
            hpWidth += (targetWidth - hpWidth) * (1 - Math.exp(-Math.min(.1, (now - lastFrame) / 1e9) * 9));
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
        MeowTheme.Palette theme = MeowTheme.current();
        float startX = x.getValue().floatValue();
        float startY = y.getValue().floatValue();
        float width = 160;
        MeowTheme.panel(startX,startY,width,58,10);
        DrawUtil.roundedGradient(startX+7,startY+7,39,44,8,theme.accentSoft,theme.card);
        GlStateManager.color(1,1,1,1);
        if(failedPortrait!=target) {
            float yaw=target.renderYawOffset,rotation=target.rotationYaw,pitch=target.rotationPitch;
            float head=target.rotationYawHead,previousHead=target.prevRotationYawHead;
            net.minecraft.client.renderer.entity.RenderManager manager=mc.getRenderManager();
            float viewYaw=manager.playerViewY;boolean shadow=manager.isRenderShadow();
            try(cn.sux1ng.client.util.RenderState state=cn.sux1ng.client.util.RenderState.capture()) {
                int modelDepth=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_MODELVIEW_STACK_DEPTH);
                int projectionDepth=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_PROJECTION_STACK_DEPTH);
                try {
                    GuiInventory.drawEntityOnScreen((int)(startX+27),(int)(startY+48),18,0,0,target);
                } catch(RuntimeException failedEntityRenderer) {
                    // A cosmetic avatar cannot repeatedly break the HUD on an unsupported entity.
                    failedPortrait=target;
                } finally {
                    GlStateManager.matrixMode(org.lwjgl.opengl.GL11.GL_MODELVIEW);
                    while(org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_MODELVIEW_STACK_DEPTH)>modelDepth) GlStateManager.popMatrix();
                    GlStateManager.matrixMode(org.lwjgl.opengl.GL11.GL_PROJECTION);
                    while(org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_PROJECTION_STACK_DEPTH)>projectionDepth) GlStateManager.popMatrix();
                }
            } finally {
                manager.setPlayerViewY(viewYaw);manager.setRenderShadow(shadow);
                target.renderYawOffset=yaw;target.rotationYaw=rotation;target.rotationPitch=pitch;
                target.rotationYawHead=head;target.prevRotationYawHead=previousHead;
            }
        }
        if(failedPortrait==target) cn.sux1ng.client.ui.ClientIcons.category(Category.PLAYER,(int)(startX+27),(int)(startY+28),theme.muted);
        UiFont font=UiFont.get();
        float contentX = startX + 56;
        DrawUtil.drawRoundedRect(startX+50,startY+10,1,38,.5,theme.outline);
        font.drawString(font.trimStringToWidth(target.getName(),94),contentX,startY+10,theme.text);
        String hpStr=String.format(java.util.Locale.ROOT,"%.1f",health)+(ClientLanguage.isChinese()?" 生命":" HP");
        font.drawString(font.trimStringToWidth(hpStr,94),contentX,startY+24,theme.muted);
        double barY = startY + 39;
        DrawUtil.drawRoundedRect(contentX, barY, HEALTH_BAR_WIDTH, 6, 3, theme.outline);
        double trailWidth = lossWidth(now);
        if (trailWidth > hpWidth) {
            DrawUtil.drawRoundedRect(contentX, barY, trailWidth, 6, 3, MeowTheme.withAlpha(LOSS_COLOR, lossAlpha(now, 156)));
        }
        int healthColor = getHealthColor(health, maxHealth);
        DrawUtil.roundedGradient(contentX, barY, hpWidth, 6, 3, healthColor, DrawUtil.blend(healthColor, theme.secondary, .45f));
        float absorption=target.getAbsorptionAmount();
        if(Float.isFinite(absorption)&&absorption>0) {
            double amount=Float.isFinite(maxHealth)&&maxHealth>0?Math.min(1,absorption/maxHealth):0;
            DrawUtil.drawRoundedRect(contentX,startY+48,HEALTH_BAR_WIDTH*amount,2,1,0xFFF2D5A2);
        }
    }

    private int lossAlpha(long now, int peakAlpha) {
        return (int) Math.round(peakAlpha * (1 - lossProgress(now)));
    }

    private void renderSimple(EntityLivingBase target, float health, long now) {
        float startX = x.getValue().floatValue();
        float startY = y.getValue().floatValue();
        String text = target.getName() + " §c" + (int)health + "❤";
        int strWidth = UiFont.get().getStringWidth(text);
        DrawUtil.drawRoundedRect(startX - 3, startY - 3, strWidth + 10, 15, 4,
                MeowTheme.current().surface);
        if (lossStartWidth > 0 && lossProgress(now) < 1) {
            DrawUtil.drawRoundedOutline(startX - 3, startY - 3, strWidth + 10, 15, 4, 1,
                    MeowTheme.withAlpha(LOSS_COLOR, lossAlpha(now, 120)));
        }
        UiFont.get().drawStringWithShadow(text, startX + 2, startY,
                MeowTheme.current().text);
    }

    private int getHealthColor(float health, float maxHealth) {
        float p = healthFraction(health, maxHealth);
        return MeowTheme.health(p);
    }

    private static float safeHealth(float health) { return Float.isFinite(health) ? Math.max(0, health) : 0; }
    private static float healthFraction(float health, float maxHealth) {
        if (!Float.isFinite(maxHealth) || maxHealth <= 0) return 0;
        return MathHelper.clamp_float(safeHealth(health) / maxHealth, 0, 1);
    }
}
