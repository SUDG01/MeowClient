package cn.sux1ng.client.movement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;

/**
 * Tick-locked NeoRaven/OpenNovoline rotation & movement-fix coordinator.
 *
 * <p>Guarantees that {@code Entity.moveFlying} ONLY substitutes {@code silentYaw} on ticks where
 * {@link #applyMovementInputFix} actually remapped the player's WASD input with that exact yaw,
 * eliminating transition-tick backwards walking and strafe sign inversions.</p>
 */
public final class RotationController {
    private static EntityPlayerSP owner;
    private static int activeTick = Integer.MIN_VALUE;
    private static float silentYaw;
    private static boolean moveFixEnabled;

    // Tick-locked MoveFix snapshot shared across MovementInputEvent -> jump() -> moveFlying()
    private static int inputFixTick = Integer.MIN_VALUE;
    private static float inputFixYaw;
    private static float desiredTravelYaw;
    private static float rawForward;
    private static float rawStrafe;
    private static int rawInputTick = Integer.MIN_VALUE;
    private static boolean inputFixActive;
    private static boolean inputFixExact;

    private RotationController() {}

    public static void clear() {
        owner = null;
        activeTick = Integer.MIN_VALUE;
        moveFixEnabled = false;
        inputFixTick = Integer.MIN_VALUE;
        inputFixActive = false;
        inputFixExact = false;
        rawInputTick = Integer.MIN_VALUE;
        rawForward = 0f;
        rawStrafe = 0f;
    }

    /** Immediately clears active MoveFix for this player when a module drops rotation or disables. */
    public static void clearMoveFix(EntityPlayerSP player) {
        if (player == null || player == owner) {
            moveFixEnabled = false;
            inputFixActive = false;
            inputFixExact = false;
            inputFixTick = Integer.MIN_VALUE;
        }
    }

    /** Records the player's pre-MoveFix WASD input for modules like Scaffold Expand to query. */
    public static void recordRawInput(EntityPlayerSP player, MovementInput input) {
        if (player == null || input == null) return;
        rawForward = input.moveForward;
        rawStrafe = input.moveStrafe;
        rawInputTick = player.ticksExisted;
    }

    public static float rawMoveForward(EntityPlayerSP player) {
        if (player != null && rawInputTick == player.ticksExisted) return rawForward;
        return player != null && player.movementInput != null ? player.movementInput.moveForward : 0f;
    }

    public static float rawMoveStrafe(EntityPlayerSP player) {
        if (player != null && rawInputTick == player.ticksExisted) return rawStrafe;
        return player != null && player.movementInput != null ? player.movementInput.moveStrafe : 0f;
    }

    public static void submitSilentYaw(EntityPlayerSP player, float yaw, boolean moveFix) {
        if (player == null) return;
        owner = player;
        activeTick = player.ticksExisted;
        silentYaw = yaw;
        moveFixEnabled = moveFix;
        if (!moveFix) {
            inputFixActive = false;
            inputFixTick = Integer.MIN_VALUE;
        }
        // Sync third-person visual head/body yaw cleanly without mutating camera rotationYaw.
        player.rotationYawHead = yaw;
        player.renderYawOffset = yaw;
    }

    /**
     * Tick-locked MoveFix entry called from {@code MovementInputEvent} (Strict 8-way default).
     * Remaps WASD input into {@code targetYaw}'s local basis and arms {@link #resolveMovementYaw}
     * for THIS exact tick only, so input remapping and {@code moveFlying} yaw can never desync.
     */
    public static void applyMovementInputFix(EntityPlayerSP player, MovementInput input, float targetYaw) {
        applyMovementInputFix(player, input, targetYaw, false);
    }

    /**
     * Tick-locked MoveFix entry supporting both exact continuous-vector rotation ({@code exactVector = true},
     * 0° deviation from the player's first-person camera) and strict 8-way discrete WASD ({@code exactVector = false}).
     */
    public static void applyMovementInputFix(EntityPlayerSP player, MovementInput input, float targetYaw, boolean exactVector) {
        if (player == null || input == null) return;
        recordRawInput(player, input);
        owner = player;
        silentYaw = targetYaw;
        moveFixEnabled = true;

        float forward = input.moveForward;
        float strafe = input.moveStrafe;
        if (Math.abs(forward) < 1e-4f && Math.abs(strafe) < 1e-4f) {
            inputFixActive = false;
            inputFixExact = false;
            inputFixTick = Integer.MIN_VALUE;
            return;
        }

        desiredTravelYaw = computeMoveYaw(player.rotationYaw, forward, strafe);
        if (exactVector) {
            correctMovementInputExact(input, player.rotationYaw, targetYaw);
        } else {
            correctMovementInput(input, player.rotationYaw, targetYaw);
        }
        inputFixYaw = targetYaw;
        inputFixTick = player.ticksExisted;
        inputFixActive = true;
        inputFixExact = exactVector;
    }

    /** Returns true when exact-vector Silent MoveFix is active this tick and the player is pressing W. */
    public static boolean shouldPreserveSprint(EntityPlayerSP player) {
        return inputFixActive && inputFixExact && player != null && player == owner
                && player.ticksExisted == inputFixTick && rawInputTick == player.ticksExisted
                && rawForward >= 0.8f;
    }

    /** Returns effective forward input for sprint initiation when exact-vector MoveFix rotated W. */
    public static float effectiveSprintForward(EntityPlayerSP player) {
        if (shouldPreserveSprint(player)) return rawForward;
        return player != null && player.movementInput != null ? player.movementInput.moveForward : 0f;
    }

    /**
     * Returns the active MoveFix yaw for {@code Entity.moveFlying} ONLY when
     * {@link #applyMovementInputFix} transformed input on this exact tick.
     */
    public static float resolveMovementYaw(Entity entity, float fallbackYaw) {
        if (!inputFixActive || entity == null || entity != owner) return fallbackYaw;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && mc.thePlayer != entity) return fallbackYaw;
        if (entity.ticksExisted != inputFixTick) {
            inputFixActive = false;
            return fallbackYaw;
        }
        return inputFixYaw;
    }

    /**
     * Returns the sprint-jump impulse yaw for {@code EntityLivingBase.jump()}.
     * When Silent MoveFix rotates the player's body backwards (e.g. during Scaffold),
     * vanilla's +0.2 sprint-jump impulse along {@code inputFixYaw} would throw the player
     * backwards. Instead, when remapped forward input is non-forward, boost along the player's
     * intended travel yaw so jumping always propels forward along WASD.
     */
    public static float resolveJumpYaw(Entity entity, float fallbackYaw) {
        if (!inputFixActive || entity == null || entity != owner) return fallbackYaw;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && mc.thePlayer != entity) return fallbackYaw;
        if (entity.ticksExisted != inputFixTick) {
            inputFixActive = false;
            return fallbackYaw;
        }
        if (inputFixExact) {
            return desiredTravelYaw;
        }
        if (entity instanceof EntityPlayerSP) {
            EntityPlayerSP sp = (EntityPlayerSP) entity;
            if (sp.movementInput != null && sp.movementInput.moveForward >= 0.5f) {
                return inputFixYaw;
            }
            return desiredTravelYaw;
        }
        return desiredTravelYaw;
    }

    /**
     * Computes the Minecraft world travel yaw (in degrees) produced by {@code moveFlying(strafe, forward)}
     * when facing {@code baseYaw}.
     * Matches vanilla: {@code ax = strafe*cos(y) - forward*sin(y), az = forward*cos(y) + strafe*sin(y)}.
     */
    public static float computeMoveYaw(float baseYaw, float forward, float strafe) {
        double rad = Math.toRadians(baseYaw);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        double ax = strafe * cos - forward * sin;
        double az = forward * cos + strafe * sin;
        return MathHelper.wrapAngleTo180_float((float) Math.toDegrees(Math.atan2(-ax, az)));
    }

    /**
     * Remaps player WASD input relative to {@code cameraYaw} so that {@code moveFlying()} with
     * {@code targetYaw} accelerates in the exact world direction the player intended.
     *
     * <p>Uses NeoRaven's 8-way angular minimization over discrete key states {@code {-1, 0, +1}^2},
     * guaranteeing valid Minecraft input magnitudes and zero rotation-sign inversion across all 360°.</p>
     */
    public static void correctMovementInput(MovementInput input, float cameraYaw, float targetYaw) {
        if (input == null) return;
        float forward = input.moveForward;
        float strafe = input.moveStrafe;
        if (Math.abs(forward) < 1e-4f && Math.abs(strafe) < 1e-4f) return;

        float speed = Math.max(Math.abs(forward), Math.abs(strafe));
        float desiredYaw = computeMoveYaw(cameraYaw, forward, strafe);

        float bestForward = 0f;
        float bestStrafe = 0f;
        float bestDiff = Float.POSITIVE_INFINITY;

        for (int f = -1; f <= 1; f++) {
            for (int s = -1; s <= 1; s++) {
                if (f == 0 && s == 0) continue;
                float candidateYaw = computeMoveYaw(targetYaw, f, s);
                float diff = Math.abs(MathHelper.wrapAngleTo180_float(desiredYaw - candidateYaw));
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestForward = f;
                    bestStrafe = s;
                }
            }
        }

        input.moveForward = bestForward * speed;
        input.moveStrafe = bestStrafe * speed;
    }

    /**
     * Exact continuous-vector rotation of WASD input from {@code cameraYaw} into {@code targetYaw}'s basis.
     * Produces 0.000° directional error relative to first-person view across all 360°.
     */
    public static void correctMovementInputExact(MovementInput input, float cameraYaw, float targetYaw) {
        if (input == null) return;
        float forward = input.moveForward;
        float strafe = input.moveStrafe;
        if (Math.abs(forward) < 1e-4f && Math.abs(strafe) < 1e-4f) return;

        double delta = Math.toRadians(MathHelper.wrapAngleTo180_float(targetYaw - cameraYaw));
        double cos = Math.cos(delta);
        double sin = Math.sin(delta);
        input.moveForward = (float) (forward * cos - strafe * sin);
        input.moveStrafe = (float) (forward * sin + strafe * cos);
    }

    /** Quantizes an angle step to Minecraft's mouse-sensitivity GCD grid. */
    public static float gcdStep(float current, float target, float mouseSensitivity) {
        float f = mouseSensitivity * 0.6f + 0.2f;
        float gcd = f * f * f * 1.2f;
        if (gcd < 1e-4f) return target;
        float delta = target - current;
        return current + Math.round(delta / gcd) * gcd;
    }
}
