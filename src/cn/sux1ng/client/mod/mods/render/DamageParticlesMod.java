package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.ui.UiFont;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;

import java.awt.Color;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Displays observed health loss after a local attack attempt. */
public class DamageParticlesMod extends Mod {
    private static final long CONFIRMATION_MS = 750;
    private static final int MAX_ENTRIES = 64;
    public NumberValue fontSize = new NumberValue("Size", 2.0, 1.0, 5.0, 0.5);
    public NumberValue lifeTime = new NumberValue("Duration", 1500, 500, 5000, 250);
    public ColorValue textColor = new ColorValue("Color", new Color(255, 80, 80));

    private final List<DamageParticle> particles = new ArrayList<>();
    private final Map<EntityLivingBase, PendingHit> pendingHits = new LinkedHashMap<>();
    private final DecimalFormat format = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private final LongSupplier clock;
    private World world;
    private EntityPlayerSP player;

    public DamageParticlesMod() { this(System::currentTimeMillis); }

    public DamageParticlesMod(LongSupplier clock) {
        super("DamageParticles", Category.RENDER);
        this.clock = Objects.requireNonNull(clock, "clock");
        addValues(fontSize, lifeTime, textColor);
    }

    @Override public void enable() { clear(); }
    @Override public void disable() { clear(); }

    private void clear() {
        particles.clear();
        pendingHits.clear();
        world = null;
        player = null;
    }

    private boolean syncWorld() {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) { clear(); return false; }
        if (world != mc.theWorld || player != mc.thePlayer) {
            clear(); world = mc.theWorld; player = mc.thePlayer;
        }
        return true;
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!syncWorld() || event.getPlayer() != player || !(event.getTarget() instanceof EntityLivingBase)) return;
        EntityLivingBase target = (EntityLivingBase) event.getTarget();
        if (target.worldObj != world || !TargetRules.canRender(target)) return;
        long now = clock.getAsLong();
        observeDamage(now);
        float health = target.getHealth();
        if (!Float.isFinite(health) || health <= 0) return;
        pendingHits.remove(target);
        pendingHits.put(target, new PendingHit(health, now));
        if (pendingHits.size() > MAX_ENTRIES) {
            Iterator<EntityLivingBase> targets = pendingHits.keySet().iterator();
            targets.next();
            targets.remove();
        }
    }

    @Override
    public void update() {
        if (syncWorld()) observeDamage(clock.getAsLong());
    }

    private void observeDamage(long now) {
        Iterator<Map.Entry<EntityLivingBase, PendingHit>> entries = pendingHits.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<EntityLivingBase, PendingHit> entry = entries.next();
            EntityLivingBase target = entry.getKey();
            PendingHit hit = entry.getValue();
            if (target.worldObj != world || now - hit.attackTime > CONFIRMATION_MS) {
                entries.remove();
                continue;
            }
            float health = target.getHealth();
            if (!Float.isFinite(health) || health < 0) {
                entries.remove();
                continue;
            }
            if (health < hit.health) {
                particles.add(new DamageParticle(target, hit.health - health, now));
                if (particles.size() > MAX_ENTRIES) particles.remove(0);
                entries.remove();
            } else if (target.isDead) {
                entries.remove();
            } else {
                hit.health = health;
            }
        }
    }

    @Override
    public void render(float partialTicks) {
        if (!syncWorld()) return;
        long now = clock.getAsLong();
        long maxAge = lifeTime.getValue().longValue();
        particles.removeIf(particle -> now - particle.startTime >= maxAge);
        if (particles.isEmpty()) return;
        RenderManager rm = mc.getRenderManager();
        Color color = textColor.getColor();
        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GlStateManager.enableTexture2D();
            for (DamageParticle particle : particles) {
                float progress = Math.max(0, (now - particle.startTime) / (float) maxAge);
                int alpha = (int) ((1 - progress) * color.getAlpha());
                // Vanilla font fallback interprets tiny alpha values as fully opaque.
                if (alpha < 5) continue;
                GlStateManager.pushMatrix();
                GlStateManager.translate(particle.x - rm.renderPosX,
                        particle.y + progress * 1.1 - rm.renderPosY, particle.z - rm.renderPosZ);
                GlStateManager.rotate(-rm.playerViewY, 0, 1, 0);
                GlStateManager.rotate(rm.playerViewX * (mc.gameSettings.thirdPersonView == 2 ? -1 : 1), 1, 0, 0);
                float scale = fontSize.getValue().floatValue() * 0.02f;
                GlStateManager.scale(-scale, -scale, scale);
                String text = format.format(particle.value);
                UiFont.get().drawStringWithShadow(text, -UiFont.get().getStringWidth(text) / 2f, 0,
                        new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha).getRGB());
                GlStateManager.popMatrix();
            }
        }
    }

    private static final class PendingHit {
        float health;
        final long attackTime;

        PendingHit(float health, long attackTime) {
            this.health = health;
            this.attackTime = attackTime;
        }
    }

    private static final class DamageParticle {
        final double x, y, z;
        final long startTime;
        final float value;

        DamageParticle(EntityLivingBase target, float value, long startTime) {
            this.x = target.posX;
            this.y = target.posY + target.height + 0.25;
            this.z = target.posZ;
            this.value = value;
            this.startTime = startTime;
        }
    }
}
