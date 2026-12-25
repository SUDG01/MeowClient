package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemBucketMilk;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;

/**
 * Accelerates consuming food/potions/milk and charging bows via extra C03 ticks or Timer boost.
 */
public final class FastUseMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "Packet", new String[]{"Packet", "Instant", "Timer"});
    public final NumberValue packets = new NumberValue("Packets", 16.0, 1.0, 35.0, 1.0);
    public final NumberValue timerSpeed = new NumberValue("Timer", 2.0, 1.1, 4.0, 0.1);
    public final NumberValue startTick = new NumberValue("StartTick", 1.0, 0.0, 16.0, 1.0);
    public final BooleanValue food = new BooleanValue("Food", true);
    public final BooleanValue potions = new BooleanValue("Potions", true);
    public final BooleanValue bow = new BooleanValue("Bow", false);
    public final BooleanValue onlyGround = new BooleanValue("OnlyOnGround", false);

    private ItemStack lastUsingStack;
    private int lastUsingSlot = -1;
    private int extraUseTicks;
    private boolean timerApplied;

    public FastUseMod() {
        super("FastUse", Category.PLAYER);
        addValues(mode, packets, timerSpeed, startTick, food, potions, bow, onlyGround);
        tagBy(mode);
    }

    @Override
    public void disable() {
        resetUseTracking();
        restoreTimer();
    }

    @Override
    public void update() {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) {
            resetUseTracking();
            restoreTimer();
            return;
        }

        EntityPlayerSP player = mc.thePlayer;
        if (!player.isUsingItem()) {
            resetUseTracking();
            restoreTimer();
            return;
        }

        ItemStack using = player.getItemInUse();
        if (using == null || !isSupportedItem(using)) {
            resetUseTracking();
            restoreTimer();
            return;
        }

        int slot = player.inventory != null ? player.inventory.currentItem : -1;
        if (using != lastUsingStack || slot != lastUsingSlot || player.getItemInUseDuration() <= 0) {
            lastUsingStack = using;
            lastUsingSlot = slot;
            extraUseTicks = 0;
        }

        if (onlyGround.getValue() && !player.onGround) {
            restoreTimer();
            return;
        }

        if (player.getItemInUseDuration() < startTick.getValue().intValue()) {
            restoreTimer();
            return;
        }

        if (mode.is("Timer")) {
            if (mc.timer != null) {
                mc.timer.timerSpeed = timerSpeed.getValue().floatValue();
                timerApplied = true;
            }
            return;
        }

        restoreTimer();
        if (player.sendQueue == null) {
            return;
        }

        boolean isBowItem = isBow(using);
        int needed = isBowItem
                ? Math.max(0, 20 - (player.getItemInUseDuration() + extraUseTicks))
                : Math.min(35, Math.max(0, player.getItemInUseCount() - extraUseTicks));

        if (mode.is("Instant")) {
            sendUseTicks(player, needed);
            if (isBowItem && (player.getItemInUseDuration() + extraUseTicks) >= 20 && mc.playerController != null) {
                mc.playerController.onStoppedUsingItem(player);
                resetUseTracking();
            }
            return;
        }

        // Packet mode: spread remaining ticks according to configured Packets/tick.
        int perTick = Math.max(1, packets.getValue().intValue());
        sendUseTicks(player, Math.min(perTick, needed));
    }

    private void sendUseTicks(EntityPlayerSP player, int count) {
        if (count <= 0) return;
        for (int i = 0; i < count; i++) {
            player.sendQueue.addToSendQueue(new C03PacketPlayer(player.onGround));
        }
        extraUseTicks += count;
    }

    private boolean isSupportedItem(ItemStack stack) {
        Item item = stack.getItem();
        if (item == null) return false;
        EnumAction action = stack.getItemUseAction();
        if (action == EnumAction.BLOCK || action == EnumAction.NONE) {
            return false;
        }
        if (food.getValue() && (item instanceof ItemFood || action == EnumAction.EAT)) {
            return true;
        }
        if (potions.getValue() && (item instanceof ItemPotion || item instanceof ItemBucketMilk || action == EnumAction.DRINK)) {
            if (item instanceof ItemPotion && ItemPotion.isSplash(stack.getMetadata())) {
                return false;
            }
            return true;
        }
        return bow.getValue() && isBow(stack);
    }

    private static boolean isBow(ItemStack stack) {
        return stack != null && (stack.getItem() instanceof ItemBow || stack.getItemUseAction() == EnumAction.BOW);
    }

    private void resetUseTracking() {
        lastUsingStack = null;
        lastUsingSlot = -1;
        extraUseTicks = 0;
    }

    private void restoreTimer() {
        if (timerApplied && mc != null && mc.timer != null) {
            mc.timer.timerSpeed = 1.0F;
        }
        timerApplied = false;
    }
}
