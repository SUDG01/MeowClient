package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.player.InventoryMoveMod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.potion.Potion;
import org.lwjgl.input.Keyboard;

/**
 * Reliable Auto-Sprint supporting both Legit (forward-only) and true Omni (360-degree) sprinting
 * synchronized with EntityPlayerSP.onLivingUpdate() and MovementInputEvent.
 */
public class SprintMod extends Mod {

    // 疾跑模式: Legit = 仅向前 / Omni = 全方向
    public ModeValue mode = new ModeValue("Mode", "Legit", new String[]{"Legit", "Omni"});
    // 攻击后是否保持疾跑
    public BooleanValue keepSprint = new BooleanValue("KeepSprint", true);

    public SprintMod() {
        super("Sprint", Category.MOVEMENT);
        setKey(Keyboard.KEY_V);
        addValues(mode, keepSprint);
        tagBy(mode);
    }

    /** Hooked from EntityPlayerSP.onLivingUpdate() line 880 so vanilla does not immediately wipe Omni sprint. */
    public static boolean permitsOmniSprint(EntityPlayerSP player) {
        ModManager manager = MeowClient.modManager;
        if (manager == null || player == null) return false;
        SprintMod mod = manager.getByClass(SprintMod.class);
        return mod != null && mod.isEnable() && mod.mode.is("Omni") && mod.mc != null && mod.mc.thePlayer == player;
    }

    @Override
    public void disable() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && mc.gameSettings != null
                && !mc.gameSettings.keyBindSprint.isKeyDown() && mc.thePlayer.isSprinting()) {
            mc.thePlayer.setSprinting(false);
        }
    }

    @EventTarget
    public void onMovementInput(MovementInputEvent event) {
        if (mc == null || event.player == null || event.player != mc.thePlayer || mc.theWorld == null) return;
        applySprint(event.player, event.input.moveForward, event.input.moveStrafe, event.input.sneak);
    }

    @Override
    public void update() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        if (mc.currentScreen != null) {
            InventoryMoveMod invMove = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(InventoryMoveMod.class);
            if (invMove == null || !invMove.isEnable() || !invMove.allowSprint.getValue()) {
                if (mc.thePlayer.isSprinting()) mc.thePlayer.setSprinting(false);
            }
            return;
        }
        applySprint(mc.thePlayer, mc.thePlayer.moveForward, mc.thePlayer.moveStrafing, mc.thePlayer.isSneaking());
    }

    private void applySprint(EntityPlayerSP player, float forward, float strafe, boolean sneaking) {
        boolean moving = mode.is("Omni")
                ? (Math.abs(forward) > 1e-4f || Math.abs(strafe) > 1e-4f)
                : (forward >= 0.8f);
        NoSlowMod noSlow = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(NoSlowMod.class);
        boolean canSprintItem = !player.isUsingItem() || (noSlow != null && noSlow.permitsItemSprint(player));
        boolean hasFood = player.getFoodStats().getFoodLevel() > 6 || player.capabilities.allowFlying;
        boolean canSprintAttack = player.swingProgress <= 0f
                || keepSprint.getValue()
                || KeepSprintMod.activeFor(player) != null;

        boolean shouldSprint = moving
                && !sneaking
                && canSprintItem
                && hasFood
                && !player.isCollidedHorizontally
                && !player.isPotionActive(Potion.blindness)
                && !player.isInWater()
                && !player.isInLava()
                && canSprintAttack;

        if (shouldSprint) {
            player.setSprinting(true);
        } else if (!moving || sneaking || player.isCollidedHorizontally || !hasFood) {
            if (player.isSprinting()) player.setSprinting(false);
        }
    }
}
