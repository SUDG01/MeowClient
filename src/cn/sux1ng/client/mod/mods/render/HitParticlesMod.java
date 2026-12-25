package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.ClientIcons;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.world.World;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.LongSupplier;

/** One configured particle burst per actual attack, with NeoRaven luminous Petals & Stars motes. */
public class HitParticlesMod extends Mod {
    public ModeValue particleMode = new ModeValue("Effect", "Heart", new String[]{"Heart", "Flame", "Crit", "Slime", "Portal", "Smoke", "Petals", "Stars"});
    public NumberValue count = new NumberValue("Count", 10, 1, 50, 1);
    private final Random random = new Random();
    private final List<Mote> motes = new ArrayList<>();
    private World effectWorld;
    private final LongSupplier clock;
    public BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public ColorValue color = new ColorValue("Color", new Color(246, 175, 203));

    public HitParticlesMod() { this(System::currentTimeMillis); }

    public HitParticlesMod(LongSupplier clock) {
        super("HitParticles", Category.RENDER);
        this.clock = clock;
        themeColor.setVisibility(() -> particleMode.is("Petals") || particleMode.is("Stars"));
        color.setVisibility(() -> (particleMode.is("Petals") || particleMode.is("Stars")) && !themeColor.getValue());
        addValues(particleMode, count, themeColor, color);
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || event.getPlayer() != mc.thePlayer) return;
        Entity target = event.getTarget();
        if (target == null || target.worldObj != mc.theWorld || !TargetRules.canRender(target)) return;
        if (effectWorld != mc.theWorld) {
            motes.clear();
            effectWorld = mc.theWorld;
        }
        if (particleMode.is("Petals") || particleMode.is("Stars")) {
            for (int i = 0; i < count.getValue().intValue(); i++) {
                motes.add(new Mote(target, clock.getAsLong(), random, particleMode.is("Stars")));
            }
            while (motes.size() > 192) motes.remove(0);
            return;
        }
        EnumParticleTypes type;
        switch (particleMode.getValue()) {
            case "Flame": type = EnumParticleTypes.FLAME; break;
            case "Crit": type = EnumParticleTypes.CRIT; break;
            case "Slime": type = EnumParticleTypes.SLIME; break;
            case "Portal": type = EnumParticleTypes.PORTAL; break;
            case "Smoke": type = EnumParticleTypes.SMOKE_LARGE; break;
            default: type = EnumParticleTypes.HEART;
        }
        for (int i = 0; i < count.getValue().intValue(); i++) {
            double spread = Math.max(0.25, target.width * 0.7);
            double x = target.posX + (random.nextDouble() - 0.5) * spread;
            double y = target.posY + target.height * (0.35 + random.nextDouble() * 0.5);
            double z = target.posZ + (random.nextDouble() - 0.5) * spread;
            double vx = (random.nextDouble() - 0.5) * 0.12;
            double vy = 0.03 + random.nextDouble() * 0.06;
            double vz = (random.nextDouble() - 0.5) * 0.12;
            mc.theWorld.spawnParticle(type, true, x, y, z, vx, vy, vz);
        }
    }

    @Override
    public void disable() {
        motes.clear();
        effectWorld = null;
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.theWorld == null || effectWorld != mc.theWorld) {
            motes.clear();
            return;
        }
        long now = clock.getAsLong();
        motes.removeIf(m -> now - m.born >= 900);
        if (motes.isEmpty()) return;
        RenderManager rm = mc.getRenderManager();
        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GlStateManager.enableDepth();
            for (Mote mote : motes) {
                double t = Math.max(0.0, (now - mote.born) / 900.0);
                double seconds = t * 0.9;
                Color tint = MeowTheme.effect(color.getColor(), themeColor.getValue(), mote.phase);
                Color altTint = themeColor.getValue()
                        ? MeowTheme.effect(color.getColor(), true, mote.phase + 1.8)
                        : new Color(DrawUtil.blend(tint.getRGB(), 0xFFFFFFFF, 0.25f), true);
                int alpha = (int) (tint.getAlpha() * (1.0 - t) * (1.0 - t));
                if (alpha < 4) continue;
                int rgba = MeowTheme.withAlpha(tint.getRGB(), alpha);
                int altRgba = MeowTheme.withAlpha(altTint.getRGB(), alpha);
                int glowRgba = MeowTheme.withAlpha(tint.getRGB(), Math.max(2, (int) (alpha * 0.26f)));
                int coreRgba = MeowTheme.withAlpha(DrawUtil.blend(tint.getRGB(), 0xFFFFFFFF, 0.65f),
                        Math.min(255, (int) (alpha * 0.92f)));

                GlStateManager.pushMatrix();
                GlStateManager.translate(
                        mote.x + mote.vx * seconds - rm.renderPosX,
                        mote.y + 0.68 * seconds - 0.68 * seconds * seconds - rm.renderPosY,
                        mote.z + mote.vz * seconds - rm.renderPosZ);
                GlStateManager.rotate(-rm.playerViewY, 0, 1, 0);
                GlStateManager.rotate(rm.playerViewX * (mc.gameSettings.thirdPersonView == 2 ? -1 : 1), 1, 0, 0);
                GlStateManager.rotate((float) (mote.phase * 70.0 + t * 110.0), 0, 0, 1);
                // Smooth pop-in burst then gentle shrink
                double pop = t < 0.15 ? (0.55 + (t / 0.15) * 0.6) : (1.15 - ((t - 0.15) / 0.85) * 0.45);
                double size = 0.0165 * pop;
                GlStateManager.scale(size, size, size);

                // Soft luminous Gaussian radial bloom behind each mote (zero hard edge)
                DrawUtil.drawBloom(-2.2, -2.2, 4.4, 4.4, 2.2, mote.star ? 5.2 : 4.6, glowRgba);
                if (mote.star) {
                    ClientIcons.sparkle(0, 0, 5.4, rgba);
                    ClientIcons.sparkle(0, 0, 2.7, coreRgba);
                } else {
                    DrawUtil.roundedGradientVertical(-3.0, -5.0, 6.0, 10.0, 3.0, rgba, altRgba);
                    DrawUtil.line(0, -3.2, 0, 3.2, 0.7, coreRgba);
                }
                GlStateManager.popMatrix();
            }
        }
    }

    private static final class Mote {
        final double x, y, z, vx, vz, phase;
        final long born;
        final boolean star;

        Mote(Entity target, long born, Random random, boolean star) {
            x = target.posX + (random.nextDouble() - 0.5) * target.width;
            y = target.posY + target.height * (0.35 + random.nextDouble() * 0.5);
            z = target.posZ + (random.nextDouble() - 0.5) * target.width;
            vx = (random.nextDouble() - 0.5) * 1.5;
            vz = (random.nextDouble() - 0.5) * 1.5;
            phase = random.nextDouble() * Math.PI * 2;
            this.born = born;
            this.star = star;
        }
    }
}
