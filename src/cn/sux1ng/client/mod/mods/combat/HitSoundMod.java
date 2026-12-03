package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.ModeValue;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/** Local audio feedback; damage attribution after a click is necessarily approximate. */
public final class HitSoundMod extends Mod {
    private static final ResourceLocation CHIME = new ResourceLocation("note.pling");
    private static final ResourceLocation TAP = new ResourceLocation("random.click");
    private final ModeValue sound = new ModeValue("HitSoundStyle", "Chime", new String[]{"Chime", "Tap"});
    private final Map<EntityLivingBase, Pending> pending = new IdentityHashMap<>();

    public HitSoundMod() {
        super("HitSound", Category.COMBAT);
        addValues(sound);
    }

    @EventTarget public void onAttack(AttackEvent event) {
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
                    || !Float.isFinite(health)) { it.remove(); continue; }
            if (health < sample.health) { damaged = true; it.remove(); }
            else if (target.isDead) it.remove();
            else sample.health = health;
        }
        if (damaged && mc.getSoundHandler() != null) {
            mc.getSoundHandler().playSound(PositionedSoundRecord.create(sound.is("Chime") ? CHIME : TAP, 1.0F));
        }
    }

    private static final class Pending {
        float health;
        final long time;
        Pending(float health, long time) { this.health = health; this.time = time; }
    }
}
