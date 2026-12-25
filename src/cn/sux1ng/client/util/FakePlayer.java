package cn.sux1ng.client.util;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EnumCreatureAttribute;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;

import java.util.UUID;

/**
 * Client-side practice player entity ({@code .fakeplayer} / {@code .fp}) adapted from NeoRaven B2.6.
 * <p>
 * Never sends {@code C02PacketUseEntity} to the server (completely safe on multiplayer), mirrors the
 * local player's skin &amp; equipped armor, takes authentic 1.8 melee damage, knockback, and 1.7
 * {@code HitColor} flashes, and triggers {@link KillEffectMod} (including Champions victory effects) when eliminated.
 */
public final class FakePlayer extends EntityOtherPlayerMP {
    public static final int ENTITY_ID = -133701;

    private static FakePlayer active;
    private static boolean invulnerable;
    private static WorldClient boundWorld;

    private final ResourceLocation skinOverride;
    private final String skinTypeOverride;
    private int hurtCooldown;

    private FakePlayer(WorldClient world, GameProfile profile, ResourceLocation skin, String skinType) {
        super(world, profile);
        this.skinOverride = skin;
        this.skinTypeOverride = skinType != null ? skinType : "default";
        this.setEntityId(ENTITY_ID);
    }

    @Override
    public ResourceLocation getLocationSkin() {
        return skinOverride != null ? skinOverride : super.getLocationSkin();
    }

    @Override
    public String getSkinType() {
        return skinTypeOverride;
    }

    public static FakePlayer get() {
        return active;
    }

    public static boolean isFakePlayer(Entity entity) {
        return entity instanceof FakePlayer || (active != null && entity == active);
    }

    public static boolean isInvulnerableMode() {
        return invulnerable;
    }

    public static void setInvulnerableMode(boolean value) {
        invulnerable = value;
        if (active != null && invulnerable) {
            active.setHealth(active.getMaxHealth());
        }
    }

    /** Spawns (or respawns) the practice target 2.6 blocks in front of the local player. */
    public static FakePlayer spawn(Minecraft mc, boolean invuln) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return null;
        clear(mc);
        invulnerable = invuln;
        EntityPlayerSP p = mc.thePlayer;
        GameProfile base = p.getGameProfile();
        String displayName = (base != null && base.getName() != null ? base.getName() : "Practice") + "_Bot";
        GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(("MeowFake:" + displayName).getBytes()), displayName);
        FakePlayer bot = new FakePlayer(mc.theWorld, profile, p.getLocationSkin(), p.getSkinType());

        double yawRad = Math.toRadians(p.rotationYaw);
        double spawnX = p.posX - Math.sin(yawRad) * 2.6;
        double spawnY = p.posY;
        double spawnZ = p.posZ + Math.cos(yawRad) * 2.6;
        float facingYaw = MathHelper.wrapAngleTo180_float(p.rotationYaw + 180.0F);

        bot.setPositionAndRotation(spawnX, spawnY, spawnZ, facingYaw, 0.0F);
        bot.rotationYawHead = facingYaw;
        bot.prevRotationYawHead = facingYaw;
        bot.renderYawOffset = facingYaw;
        bot.prevRenderYawOffset = facingYaw;
        bot.setHealth(20.0F);
        bot.setAbsorptionAmount(0.0F);
        bot.inventory.copyInventory(p.inventory);
        bot.setCurrentItemOrArmor(0, p.getHeldItem() != null ? p.getHeldItem().copy() : null);
        for (int i = 0; i < 4; i++) {
            ItemStack armor = p.inventory.armorInventory[i];
            bot.setCurrentItemOrArmor(i + 1, armor != null ? armor.copy() : null);
        }

        mc.theWorld.addEntityToWorld(ENTITY_ID, bot);
        active = bot;
        boundWorld = mc.theWorld;
        return bot;
    }

    /** Removes the active practice target from the client world. */
    public static boolean clear(Minecraft mc) {
        FakePlayer old = active;
        active = null;
        WorldClient world = (mc != null && mc.theWorld != null) ? mc.theWorld : boundWorld;
        boundWorld = null;
        if (old != null && world != null) {
            try {
                world.removeEntityFromWorld(ENTITY_ID);
            } catch (Throwable ignored) {}
            return true;
        }
        return old != null;
    }

    /** Ticks local physics &amp; hurt timer cleanly every client tick (called from Client tick). */
    public static void tick(Minecraft mc) {
        if (active == null) return;
        if (mc == null || mc.theWorld == null || mc.thePlayer == null || mc.theWorld != boundWorld || active.isDead) {
            clear(mc);
            return;
        }
        active.stepPhysics();
    }

    private void stepPhysics() {
        if (hurtCooldown > 0) hurtCooldown--;
        this.prevPosX = this.posX;
        this.prevPosY = this.posY;
        this.prevPosZ = this.posZ;
        this.prevRotationYaw = this.rotationYaw;
        this.prevRotationPitch = this.rotationPitch;
        this.prevRotationYawHead = this.rotationYawHead;
        this.prevRenderYawOffset = this.renderYawOffset;

        if (this.hurtTime > 0) this.hurtTime--;

        // Apply knockback velocity & gentle gravity
        this.motionY -= 0.08D;
        this.moveEntity(this.motionX, this.motionY, this.motionZ);
        double drag = this.onGround ? 0.546D : 0.91D;
        this.motionX *= drag;
        this.motionZ *= drag;
        if (this.onGround && this.motionY < 0.0D) {
            this.motionY = 0.0D;
        } else {
            this.motionY *= 0.98D;
        }

        // Smooth limb swing animation from horizontal displacement
        this.prevLimbSwingAmount = this.limbSwingAmount;
        double dx = this.posX - this.prevPosX;
        double dz = this.posZ - this.prevPosZ;
        float speed = MathHelper.sqrt_double(dx * dx + dz * dz) * 4.0F;
        if (speed > 1.0F) speed = 1.0F;
        this.limbSwingAmount += (speed - this.limbSwingAmount) * 0.4F;
        this.limbSwing += this.limbSwingAmount;
    }

    /**
     * Handles a local melee hit against the FakePlayer without sending any server packets.
     * Fires {@link AttackEvent} so HitSound, HitParticles, DamageParticles, KillEffect, and
     * 1.7 HitColor all respond identically to a live combat encounter.
     */
    public static boolean handleLocalHit(EntityPlayer attacker, Entity target) {
        if (!isFakePlayer(target)) return false;
        FakePlayer fake = (FakePlayer) target;
        if (attacker == null || fake.isDead) return true;

        // Notify combat/visual modules (HitSound, HitParticles, KillEffect tracking, TargetHUD)
        EventManager.call(new AttackEvent(attacker, fake));

        if (fake.hurtCooldown > 0) {
            return true;
        }

        float baseDamage = computeMeleeDamage(attacker, fake);
        boolean isCrit = attacker.fallDistance > 0.0F && !attacker.onGround
                && !attacker.isOnLadder() && !attacker.isInWater()
                && !attacker.isPotionActive(Potion.blindness) && attacker.ridingEntity == null;
        if (isCrit) {
            baseDamage *= 1.5F;
            if (attacker instanceof EntityPlayerSP) {
                attacker.onCriticalHit(fake);
            }
        }
        float enchantBonus = EnchantmentHelper.func_152377_a(attacker.getHeldItem(), EnumCreatureAttribute.UNDEFINED);
        if (enchantBonus > 0.0F) {
            baseDamage += enchantBonus;
            if (attacker instanceof EntityPlayerSP) {
                attacker.onEnchantmentCritical(fake);
            }
        }

        fake.hurtCooldown = 10;
        fake.maxHurtTime = 10;
        fake.hurtTime = 10;
        fake.hurtResistantTime = 20;
        fake.attackedAtYaw = 0.0F;

        // Authentic 1.8 knockback impulse
        int kbLevel = EnchantmentHelper.getKnockbackModifier(attacker);
        if (attacker.isSprinting()) kbLevel++;
        double yawRad = Math.toRadians(attacker.rotationYaw);
        double kbHoriz = 0.38D + kbLevel * 0.34D;
        fake.motionX = fake.motionX * 0.5D - Math.sin(yawRad) * kbHoriz;
        fake.motionZ = fake.motionZ * 0.5D + Math.cos(yawRad) * kbHoriz;
        fake.motionY = Math.min(0.42D, fake.motionY * 0.5D + 0.36D);

        if (fake.worldObj != null) {
            fake.worldObj.playSoundAtEntity(fake, "game.player.hurt", 0.9F, 0.95F + fake.rand.nextFloat() * 0.12F);
        }

        if (invulnerable) {
            fake.setHealth(fake.getMaxHealth());
            return true;
        }

        float nextHealth = Math.max(0.0F, fake.getHealth() - Math.max(1.0F, baseDamage));
        fake.setHealth(nextHealth);
        if (nextHealth <= 0.0F) {
            onFakeDeath(fake);
        }
        return true;
    }

    private static float computeMeleeDamage(EntityPlayer attacker, FakePlayer target) {
        float damage = 1.0F;
        if (attacker.getEntityAttribute(SharedMonsterAttributes.attackDamage) != null) {
            damage = (float) attacker.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        }
        // Account for armor reduction on the fake player
        int armorPts = target.getTotalArmorValue();
        if (armorPts > 0) {
            float mult = Math.max(0.2F, 1.0F - armorPts * 0.04F);
            damage *= mult;
        }
        return Math.max(0.5F, damage);
    }

    private static void onFakeDeath(FakePlayer fake) {
        if (fake.worldObj != null) {
            fake.worldObj.playSoundAtEntity(fake, "game.player.die", 1.0F, 1.0F);
        }
        double fx = fake.posX;
        double fy = fake.posY;
        double fz = fake.posZ;
        ResourceLocation skin = fake.getLocationSkin();
        boolean slim = "slim".equalsIgnoreCase(fake.getSkinType());
        String name = fake.getName();

        fake.setDead();
        clear(Minecraft.getMinecraft());

        if (MeowClient.modManager != null) {
            KillEffectMod ke = MeowClient.modManager.getByClass(KillEffectMod.class);
            if (ke != null && ke.isEnable()) {
                ke.onPracticeKill(name, fx, fy, fz, skin);
            }
        }
    }

    /** Pure headless damage helper for unit tests. */
    public static float computeTestDamage(float baseDamage, int armorPoints, boolean critical) {
        float d = Math.max(0.5F, baseDamage * Math.max(0.2F, 1.0F - Math.max(0, armorPoints) * 0.04F));
        return critical ? d * 1.5F : d;
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        return false;
    }
}
