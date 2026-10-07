package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumParticleTypes;

import java.util.Random;

/** One configured particle burst per actual attack, including controller-driven attacks. */
public class HitParticlesMod extends Mod {
    public ModeValue particleMode = new ModeValue("Effect", "Heart", new String[]{"Heart", "Flame", "Crit", "Slime", "Portal", "Smoke", "Petals", "Stars"});
    public NumberValue count = new NumberValue("Count", 10, 1, 50, 1);
    private final Random random = new Random();
    private final java.util.List<Mote> motes = new java.util.ArrayList<>();
    private net.minecraft.world.World effectWorld;
    private final java.util.function.LongSupplier clock;
    public cn.sux1ng.client.value.BooleanValue themeColor=new cn.sux1ng.client.value.BooleanValue("ThemeColor",true);
    public cn.sux1ng.client.value.ColorValue color=new cn.sux1ng.client.value.ColorValue("Color",new java.awt.Color(246,175,203));
    public HitParticlesMod() { this(System::currentTimeMillis); }


    public HitParticlesMod(java.util.function.LongSupplier clock) {
        super("HitParticles", Category.RENDER);
        this.clock=clock;
        themeColor.setVisibility(() -> particleMode.is("Petals") || particleMode.is("Stars"));
        color.setVisibility(() -> (particleMode.is("Petals") || particleMode.is("Stars")) && !themeColor.getValue());
        addValues(particleMode, count, themeColor, color);
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || event.getPlayer() != mc.thePlayer) return;
        Entity target = event.getTarget();
        if (target == null || target.worldObj != mc.theWorld || !TargetRules.canRender(target)) return;
        if(effectWorld!=mc.theWorld) { motes.clear();effectWorld=mc.theWorld; }
        if(particleMode.is("Petals")||particleMode.is("Stars")) {
            for(int i=0;i<count.getValue().intValue();i++) motes.add(new Mote(target,clock.getAsLong(),random,particleMode.is("Stars")));
            while(motes.size()>192) motes.remove(0);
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
            // Explicit client effects remain visible when vanilla particle detail is reduced.
            mc.theWorld.spawnParticle(type, true, x, y, z, vx, vy, vz);
        }
    }
    @Override public void disable() { motes.clear();effectWorld=null; }
    @Override public void render(float partialTicks) {
        if(mc==null||mc.theWorld==null||effectWorld!=mc.theWorld) { motes.clear();return; }
        long now=clock.getAsLong();motes.removeIf(m->now-m.born>=900);
        if(motes.isEmpty()) return;
        net.minecraft.client.renderer.entity.RenderManager rm=mc.getRenderManager();
        try(cn.sux1ng.client.util.RenderState state=cn.sux1ng.client.util.RenderState.capture()) {
            cn.sux1ng.client.util.RenderState.setupWorldEffect();
            // These are cosmetic particles, so nearby walls occlude them.
            net.minecraft.client.renderer.GlStateManager.enableDepth();
            for(Mote mote:motes) {
                double t=Math.max(0,(now-mote.born)/900.0),seconds=t*.9;
                java.awt.Color tint=cn.sux1ng.client.ui.MeowTheme.effect(color.getColor(),themeColor.getValue(),mote.phase);
                int rgba=cn.sux1ng.client.ui.MeowTheme.withAlpha(tint.getRGB(),(int)(tint.getAlpha()*(1-t)*(1-t)));
                if((rgba>>>24)<4) continue;
                net.minecraft.client.renderer.GlStateManager.pushMatrix();
                net.minecraft.client.renderer.GlStateManager.translate(mote.x+mote.vx*seconds-rm.renderPosX,
                        mote.y+.65*seconds-.65*seconds*seconds-rm.renderPosY,mote.z+mote.vz*seconds-rm.renderPosZ);
                net.minecraft.client.renderer.GlStateManager.rotate(-rm.playerViewY,0,1,0);
                net.minecraft.client.renderer.GlStateManager.rotate(rm.playerViewX*(mc.gameSettings.thirdPersonView==2?-1:1),1,0,0);
                net.minecraft.client.renderer.GlStateManager.rotate((float)(mote.phase*70+t*90),0,0,1);
                double size=.016*(.7+.3*Math.sin(t*Math.PI));
                net.minecraft.client.renderer.GlStateManager.scale(size,size,size);
                if(mote.star) cn.sux1ng.client.ui.ClientIcons.sparkle(0,0,5,rgba);
                else {
                    cn.sux1ng.client.util.DrawUtil.drawRoundedRect(-3,-5,6,10,3,rgba);
                    cn.sux1ng.client.util.DrawUtil.line(0,-3,0,3,.6,cn.sux1ng.client.ui.MeowTheme.withAlpha(0xFFFFFF,(rgba>>>24)/2));
                }
                net.minecraft.client.renderer.GlStateManager.popMatrix();
            }
        }
    }
    private static final class Mote {
        final double x,y,z,vx,vz,phase;final long born;final boolean star;
        Mote(Entity target,long born,Random random,boolean star) {
            x=target.posX+(random.nextDouble()-.5)*target.width;
            y=target.posY+target.height*(.35+random.nextDouble()*.5);
            z=target.posZ+(random.nextDouble()-.5)*target.width;
            vx=(random.nextDouble()-.5)*1.5;vz=(random.nextDouble()-.5)*1.5;
            phase=random.nextDouble()*Math.PI*2;this.born=born;this.star=star;
        }
    }

}
