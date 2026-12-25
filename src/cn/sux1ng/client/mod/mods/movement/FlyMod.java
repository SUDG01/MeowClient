package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.events.impl.MoveEvent;
import cn.sux1ng.client.events.impl.PacketReceiveEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.world.World;

/**
 * NeoRaven multi-mode Fly supporting Survival (Vanilla/Glide/AirWalk/Smooth/Boost) and Creative modes,
 * with vanilla anti-kick pulse, setback recovery pause, momentum damping on disable, and view bobbing.
 */
public final class FlyMod extends Mod {
    public final ModeValue mode = new ModeValue("Mode", "Vanilla", new String[]{"Vanilla", "Glide", "AirWalk", "Smooth", "Boost", "Creative"});
    public final NumberValue speed = new NumberValue("FlightSpeed", 100, 30, 300, 10);
    public final NumberValue verticalSpeed = new NumberValue("VerticalSpeed", 0.55, 0.15, 1.5, 0.05)
            .setVisibility(() -> mode.is("Vanilla") || mode.is("Smooth") || mode.is("Boost"));
    public final NumberValue glideSpeed = new NumberValue("GlideSpeed", 0.06, 0.01, 0.25, 0.01)
            .setVisibility(() -> mode.is("Glide"));
    public final BooleanValue antiKick = new BooleanValue("AntiKick", true)
            .setVisibility(() -> !mode.is("Creative") && !mode.is("Glide"));
    public final BooleanValue stopOnDisable = new BooleanValue("StopOnDisable", true);
    public final BooleanValue pauseOnSetback = new BooleanValue("PauseOnCorrection", true);
    public final BooleanValue viewBobbing = new BooleanValue("ViewBobbing", false);

    private EntityPlayerSP flightOwner;
    private World flightWorld;
    private int flightTicks;
    private volatile double airWalkY = Double.NaN;
    private volatile long pauseUntilMs;
    private volatile double boostFactor = 1.0;

    public FlyMod() {
        super("Fly", Category.MOVEMENT);
        addValues(mode, speed, verticalSpeed, glideSpeed, antiKick, stopOnDisable, pauseOnSetback, viewBobbing);
        tagBy(mode);
    }

    /** Starts authorized Creative flight on a new jump press (preserved for vanilla ability flow). */
    public static boolean tryStartFlight(EntityPlayerSP player) {
        if (player.capabilities.isFlying || player.movementInput.sneak || player.sendQueue == null) return false;
        FlyMod mod = activeCreativeFor(player);
        if (mod == null || !mod.mc.gameSettings.keyBindJump.isKeyDown()) return false;
        player.capabilities.isFlying = true;
        mod.flightOwner = player;
        mod.flightWorld = player.worldObj;
        player.sendPlayerAbilities();
        return true;
    }

    /** Scale vanilla Creative flight speed without mutating saved player abilities. */
    public static float movementSpeed(EntityPlayer player) {
        float grantedSpeed = player.capabilities.getFlySpeed();
        if (!(player instanceof EntityPlayerSP)) return grantedSpeed;
        FlyMod mod = activeCreativeFor((EntityPlayerSP) player);
        return mod == null ? grantedSpeed : grantedSpeed * mod.speed.getValue().floatValue() / 100.0F;
    }

    private static FlyMod activeCreativeFor(EntityPlayerSP player) {
        ModManager manager = MeowClient.modManager;
        if (manager == null || !player.capabilities.allowFlying) return null;
        FlyMod mod = manager.getByClass(FlyMod.class);
        if (mod == null || !mod.isEnable() || !MovementSupport.active(mod.mc)
                || player != mod.mc.thePlayer || mod.mc.getRenderViewEntity() != player) return null;
        return mod;
    }

    @Override
    public void enable() {
        flightTicks = 0;
        pauseUntilMs = 0L;
        boostFactor = 1.65;
        if (mc != null && mc.thePlayer != null) {
            airWalkY = mc.thePlayer.posY;
        } else {
            airWalkY = Double.NaN;
        }
    }

    @Override
    public void update() {
        if (flightOwner != null && (mc == null || mc.thePlayer != flightOwner || mc.theWorld != flightWorld
                || !flightOwner.capabilities.allowFlying || !flightOwner.capabilities.isFlying
                || flightOwner.isSpectator() || !flightOwner.isEntityAlive())) {
            clearOwnership();
        }
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMotion(MotionEvent event) {
        if (event.type != MotionEvent.Type.PRE || !MovementSupport.active(mc) || mode.is("Creative")) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player.capabilities.isFlying) return;
        if (System.currentTimeMillis() < pauseUntilMs) return;

        flightTicks++;
        if (viewBobbing.getValue() && Math.hypot(player.motionX, player.motionZ) > 0.05) {
            player.cameraYaw = 0.095F;
        }

        if (mode.is("AirWalk")) {
            if (Double.isNaN(airWalkY)) airWalkY = player.posY;
            if (player.movementInput.jump) {
                airWalkY += 0.25;
                player.motionY = 0.25;
            } else if (player.movementInput.sneak) {
                airWalkY -= 0.25;
                player.motionY = -0.25;
            } else {
                player.motionY = 0.0;
                event.onGround = true;
            }
            if (antiKick.getValue() && flightTicks % 35 == 0 && !player.onGround) {
                event.y -= 0.035;
            }
            return;
        }

        if (mode.is("Glide")) {
            if (!player.onGround && player.motionY < -glideSpeed.getValue()) {
                player.motionY = -glideSpeed.getValue();
            }
            return;
        }

        // Vanilla / Smooth / Boost vertical flight
        double vSpeed = verticalSpeed.getValue();
        double targetY = 0.0;
        if (player.movementInput.jump) targetY = vSpeed;
        else if (player.movementInput.sneak) targetY = -vSpeed;

        if (mode.is("Smooth")) {
            player.motionY += (targetY - player.motionY) * 0.35;
        } else {
            player.motionY = targetY;
        }
        if (antiKick.getValue() && Math.abs(targetY) < 1e-4 && flightTicks % 35 == 0) {
            player.motionY = -0.035;
        }
        player.fallDistance = 0.0F;
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMove(MoveEvent event) {
        if (!MovementSupport.active(mc) || mode.is("Creative")) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player.capabilities.isFlying || System.currentTimeMillis() < pauseUntilMs) return;

        float forward = player.movementInput.moveForward;
        float strafe = player.movementInput.moveStrafe;
        boolean moving = Math.hypot(forward, strafe) > 1e-4;

        double baseFly = 0.2873 * (speed.getValue() / 100.0) * 1.45 * MovementSupport.potionFactor(player);
        if (mode.is("Boost")) {
            baseFly *= boostFactor;
            boostFactor = Math.max(1.0, boostFactor * 0.965);
        } else if (mode.is("Glide") || mode.is("AirWalk")) {
            baseFly = Math.max(MovementSupport.baseSpeed(player), 0.2873 * (speed.getValue() / 100.0));
        }

        if (moving) {
            double[] dir = MovementSupport.direction(forward, strafe, player.rotationYaw, baseFly);
            if (mode.is("Smooth")) {
                event.x = player.motionX + (dir[0] - player.motionX) * 0.35;
                event.z = player.motionZ + (dir[1] - player.motionZ) * 0.35;
            } else {
                event.x = dir[0];
                event.z = dir[1];
            }
            player.motionX = event.x;
            player.motionZ = event.z;
        } else if (mode.is("Vanilla") || mode.is("Boost")) {
            event.x = player.motionX = 0.0;
            event.z = player.motionZ = 0.0;
        } else if (mode.is("Smooth")) {
            event.x = player.motionX *= 0.72;
            event.z = player.motionZ *= 0.72;
        }

        if (mode.is("Vanilla") || mode.is("Smooth") || mode.is("Boost")) {
            event.y = player.motionY;
        } else if (mode.is("AirWalk") && !player.movementInput.jump && !player.movementInput.sneak) {
            event.y = 0.0;
        }
    }

    @EventTarget
    public void onReceive(PacketReceiveEvent event) {
        if (pauseOnSetback.getValue() && event.getPacket() instanceof S08PacketPlayerPosLook) {
            pauseUntilMs = System.currentTimeMillis() + 650L;
            boostFactor = 1.0;
            if (mc != null && mc.thePlayer != null) {
                airWalkY = mc.thePlayer.posY;
            }
        }
    }

    @Override
    public void disable() {
        EntityPlayerSP player = flightOwner;
        World world = flightWorld;
        clearOwnership();
        airWalkY = Double.NaN;
        if (mc != null && mc.thePlayer != null && stopOnDisable.getValue() && !mode.is("Creative")) {
            mc.thePlayer.motionX *= 0.25;
            mc.thePlayer.motionZ *= 0.25;
            if (mc.thePlayer.motionY > 0.0) mc.thePlayer.motionY = 0.0;
        }
        if (player == null || mc == null || mc.thePlayer != player || mc.theWorld != world
                || !player.capabilities.allowFlying || !player.capabilities.isFlying || player.isSpectator()) return;
        player.capabilities.isFlying = false;
        if (player.sendQueue != null) player.sendPlayerAbilities();
    }

    private void clearOwnership() {
        flightOwner = null;
        flightWorld = null;
    }
}
