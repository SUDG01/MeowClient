package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

import java.util.List;

/**
 * Automatically throws splash healing, regeneration, and speed potions downward when health
 * drops below threshold, with silent slot spoofing and optional main-inventory refill.
 */
public final class AutoPotMod extends Mod {
    public final NumberValue health = new NumberValue("Health", 12.0, 2.0, 19.0, 1.0);
    public final NumberValue delay = new NumberValue("Delay", 450, 150, 1500, 50);
    public final BooleanValue healing = new BooleanValue("Healing", true);
    public final BooleanValue regen = new BooleanValue("Regen", true);
    public final BooleanValue speedBuff = new BooleanValue("SpeedBuff", false);
    public final BooleanValue onGroundOnly = new BooleanValue("OnlyOnGround", true);
    public final BooleanValue autoRefill = new BooleanValue("AutoRefill", true);

    private int pendingSlot = -1;
    private long lastThrowMs;

    public AutoPotMod() {
        super("AutoPot", Category.PLAYER);
        addValues(health, delay, healing, regen, speedBuff, onGroundOnly, autoRefill);
    }

    @Override
    public void disable() {
        pendingSlot = -1;
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMotion(MotionEvent event) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.getNetHandler() == null) return;
        EntityPlayerSP player = mc.thePlayer;

        if (event.type == MotionEvent.Type.POST) {
            if (pendingSlot >= 0 && pendingSlot < 9) {
                int slot = pendingSlot;
                pendingSlot = -1;
                ItemStack stack = player.inventory.mainInventory[slot];
                if (stack != null && stack.getItem() instanceof ItemPotion) {
                    int prev = player.inventory.currentItem;
                    if (slot != prev) {
                        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
                    }
                    mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(stack));
                    if (slot != prev) {
                        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(prev));
                    }
                    lastThrowMs = System.currentTimeMillis();
                }
            }
            return;
        }

        pendingSlot = -1;
        if (!MovementSupport.active(mc) || mc.currentScreen != null || player.isUsingItem()) return;
        if (onGroundOnly.getValue() && !player.onGround) return;

        long now = System.currentTimeMillis();
        if (now - lastThrowMs < delay.getValue().longValue()) return;

        int potType = desiredPotionId(player);
        if (potType < 0) return;

        int slot = findHotbarPotion(player, potType);
        if (slot < 0 && autoRefill.getValue()) {
            refillPotion(player, potType);
            slot = findHotbarPotion(player, potType);
        }
        if (slot < 0) return;

        // Aim downward so splash potion triggers immediately at player feet
        event.pitch = 88.5F;
        pendingSlot = slot;
    }

    private int desiredPotionId(EntityPlayerSP player) {
        boolean lowHp = player.getHealth() <= health.getValue().floatValue();
        if (lowHp && healing.getValue() && hasPotionAvailable(player, Potion.heal.id)) {
            return Potion.heal.id;
        }
        if (lowHp && regen.getValue() && !player.isPotionActive(Potion.regeneration)
                && hasPotionAvailable(player, Potion.regeneration.id)) {
            return Potion.regeneration.id;
        }
        if (speedBuff.getValue() && !player.isPotionActive(Potion.moveSpeed)
                && hasPotionAvailable(player, Potion.moveSpeed.id)) {
            return Potion.moveSpeed.id;
        }
        return -1;
    }

    private boolean hasPotionAvailable(EntityPlayerSP player, int potionId) {
        if (findHotbarPotion(player, potionId) >= 0) return true;
        return autoRefill.getValue() && findInventoryPotion(player, potionId) >= 0;
    }

    private int findHotbarPotion(EntityPlayerSP player, int potionId) {
        for (int i = 0; i < 9; i++) {
            if (isSplashPotionWith(player.inventory.mainInventory[i], potionId)) return i;
        }
        return -1;
    }

    private int findInventoryPotion(EntityPlayerSP player, int potionId) {
        if (player.inventoryContainer == null) return -1;
        for (int i = 9; i < 36; i++) {
            if (isSplashPotionWith(player.inventoryContainer.getSlot(i).getStack(), potionId)) return i;
        }
        return -1;
    }

    private void refillPotion(EntityPlayerSP player, int potionId) {
        if (mc.playerController == null) return;
        int src = findInventoryPotion(player, potionId);
        if (src < 0) return;
        int dst = -1;
        for (int i = 0; i < 9; i++) {
            if (player.inventory.mainInventory[i] == null) {
                dst = i;
                break;
            }
        }
        if (dst < 0) dst = 8;
        mc.playerController.windowClick(player.inventoryContainer.windowId, src, dst, 2, player);
    }

    private static boolean isSplashPotionWith(ItemStack stack, int potionId) {
        if (stack == null || !(stack.getItem() instanceof ItemPotion)) return false;
        if (!ItemPotion.isSplash(stack.getMetadata())) return false;
        List<PotionEffect> effects = ((ItemPotion) stack.getItem()).getEffects(stack);
        if (effects == null) return false;
        for (PotionEffect effect : effects) {
            if (effect.getPotionID() == potionId) return true;
        }
        return false;
    }
}
