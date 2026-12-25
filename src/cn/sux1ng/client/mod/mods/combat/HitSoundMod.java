package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.util.SoundUtil;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Local hit confirmation audio featuring vanilla tones and genuine NeoRaven modern attack / synth OGG samples. */
public final class HitSoundMod extends Mod {
    private static final ResourceLocation CHIME = new ResourceLocation("note.pling");
    private static final ResourceLocation TAP = new ResourceLocation("random.click");

    private static final String[] CRIT_SAMPLES = {"neoraven/crit1.ogg", "neoraven/crit2.ogg", "neoraven/crit3.ogg"};
    private static final String[] STRONG_SAMPLES = {"neoraven/strong1.ogg", "neoraven/strong2.ogg", "neoraven/strong3.ogg"};
    private static final String[] SWEEP_SAMPLES = {"neoraven/sweep1.ogg", "neoraven/sweep2.ogg", "neoraven/sweep3.ogg"};
    private static final String[] KNOCKBACK_SAMPLES = {"neoraven/knockback1.ogg", "neoraven/knockback2.ogg"};

    public final ModeValue sound = new ModeValue("HitSoundStyle", "Crit",
            new String[]{"Crit", "Strong", "Sweep", "Knockback", "Celestial", "Nursultan", "Chime", "Tap"});
    public final NumberValue volume = new NumberValue("Volume", 0.85, 0.1, 1.5, 0.05);
    public final NumberValue pitch = new NumberValue("Pitch", 1.0, 0.6, 1.6, 0.05);

    private final Map<EntityLivingBase, Pending> pending = new IdentityHashMap<>();

    public HitSoundMod() {
        super("HitSound", Category.COMBAT);
        addValues(sound, volume, pitch);
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (mc.theWorld == null || event.getPlayer() != mc.thePlayer || !(event.getTarget() instanceof EntityLivingBase)) return;
        EntityLivingBase target = (EntityLivingBase) event.getTarget();
        if (target.worldObj != mc.theWorld || !target.isEntityAlive() || !Float.isFinite(target.getHealth())) return;
        long now = System.nanoTime();
        observe(now);
        if (pending.size() < 32) pending.put(target, new Pending(target.getHealth(), now));
    }

    @Override public void update() { observe(System.nanoTime()); }
    @Override public void disable() { pending.clear(); }

    private void observe(long now) {
        boolean damaged = false;
        Iterator<Map.Entry<EntityLivingBase, Pending>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<EntityLivingBase, Pending> entry = it.next();
            EntityLivingBase target = entry.getKey();
            Pending sample = entry.getValue();
            float health = target.getHealth();
            if (mc.theWorld == null || target.worldObj != mc.theWorld || now - sample.time > 750_000_000L
                    || !Float.isFinite(health)) {
                it.remove();
                continue;
            }
            if (health < sample.health) {
                damaged = true;
                it.remove();
            } else if (target.isDead) {
                it.remove();
            } else {
                sample.health = health;
            }
        }
        if (damaged) {
            playHitSound();
        }
    }

    public void playHitSound() {
        String mode = sound.getValue();
        float vol = volume.getValue().floatValue();
        float p = pitch.getValue().floatValue();
        if ("Chime".equals(mode) || "Tap".equals(mode)) {
            if (mc != null && mc.getSoundHandler() != null) {
                mc.getSoundHandler().playSound(PositionedSoundRecord.create("Chime".equals(mode) ? CHIME : TAP, p));
            }
            return;
        }
        String sample = resolveResource(mode);
        if (sample != null) {
            float jitter = 1.0f + (ThreadLocalRandom.current().nextFloat() - 0.5f) * 0.06f;
            SoundUtil.playResource(sample, vol, Math.max(0.5f, Math.min(2.0f, p * jitter)));
        }
    }

    public static String resolveResource(String mode) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if ("Crit".equals(mode)) return CRIT_SAMPLES[rng.nextInt(CRIT_SAMPLES.length)];
        if ("Strong".equals(mode)) return STRONG_SAMPLES[rng.nextInt(STRONG_SAMPLES.length)];
        if ("Sweep".equals(mode)) return SWEEP_SAMPLES[rng.nextInt(SWEEP_SAMPLES.length)];
        if ("Knockback".equals(mode)) return KNOCKBACK_SAMPLES[rng.nextInt(KNOCKBACK_SAMPLES.length)];
        if ("Celestial".equals(mode)) return "neoraven/toggle_celestial_on.ogg";
        if ("Nursultan".equals(mode)) return "neoraven/toggle_nursultan_on.ogg";
        return null;
    }

    private static final class Pending {
        float health;
        final long time;
        Pending(float health, long time) { this.health = health; this.time = time; }
    }
}
