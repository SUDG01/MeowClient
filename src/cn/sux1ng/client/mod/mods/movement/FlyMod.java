package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

/** Single-press takeoff using the flight permission and speed granted by the game. */
public final class FlyMod extends Mod {
    private final NumberValue speed = new NumberValue("FlightSpeed", 100, 50, 200, 10);
    private EntityPlayerSP flightOwner;
    private World flightWorld;

    public FlyMod() {
        super("Fly", Category.MOVEMENT);
        addValues(speed);
    }

    /** Starts authorized flight on a new jump press. The original double-tap can still end it. */
    public static boolean tryStartFlight(EntityPlayerSP player) {
        if (player.capabilities.isFlying || player.movementInput.sneak || player.sendQueue == null) return false;
        FlyMod mod = activeFor(player);
        if (mod == null || !mod.mc.gameSettings.keyBindJump.isKeyDown()) return false;
        player.capabilities.isFlying = true;
        mod.flightOwner = player;
        mod.flightWorld = player.worldObj;
        player.sendPlayerAbilities();
        return true;
    }

    /** Scale the vanilla movement calculation without changing the player's saved abilities. */
    public static float movementSpeed(EntityPlayer player) {
        float grantedSpeed = player.capabilities.getFlySpeed();
        if (!(player instanceof EntityPlayerSP)) return grantedSpeed;
        FlyMod mod = activeFor((EntityPlayerSP) player);
        return mod == null ? grantedSpeed : grantedSpeed * mod.speed.getValue().floatValue() / 100.0F;
    }

    private static FlyMod activeFor(EntityPlayerSP player) {
        ModManager manager = MeowClient.modManager;
        if (manager == null || !player.capabilities.allowFlying) return null;
        FlyMod mod = manager.getByClass(FlyMod.class);
        if (mod == null || !mod.isEnable() || !MovementSupport.active(mod.mc)
                || player != mod.mc.thePlayer || mod.mc.getRenderViewEntity() != player) return null;
        return mod;
    }

    @Override public void update() {
        if (flightOwner != null && (mc.thePlayer != flightOwner || mc.theWorld != flightWorld
                || !flightOwner.capabilities.allowFlying || !flightOwner.capabilities.isFlying
                || flightOwner.isSpectator() || !flightOwner.isEntityAlive())) clearOwnership();
    }

    @Override public void disable() {
        EntityPlayerSP player = flightOwner;
        World world = flightWorld;
        clearOwnership();
        if (player == null || mc.thePlayer != player || mc.theWorld != world
                || !player.capabilities.allowFlying || !player.capabilities.isFlying || player.isSpectator()) return;
        player.capabilities.isFlying = false;
        if (player.sendQueue != null) player.sendPlayerAbilities();
    }

    private void clearOwnership() {
        flightOwner = null;
        flightWorld = null;
    }
}
