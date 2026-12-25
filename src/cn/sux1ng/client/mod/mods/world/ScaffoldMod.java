package cn.sux1ng.client.mod.mods.world;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.movement.RotationController;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.Block;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * High-speed flat & Speed-Telly Scaffold with flush level targetY tracking,
 * DanielAtiasYT Speed-Telly inspired 0-tick-rebound sprint-jump cycles,
 * predictive edge lookahead, multi-block gap bridging, KillAura tick-interleaving,
 * silent slot spoofing with attack-slot sync, SafeWalk, and exact-vector MoveFix.
 */
public final class ScaffoldMod extends Mod {
    private static final EnumFacing[] HORIZONTAL_FACES = {
            EnumFacing.EAST, EnumFacing.WEST, EnumFacing.SOUTH, EnumFacing.NORTH, EnumFacing.UP
    };
    private static final EnumFacing[] ALL_FACES = {
            EnumFacing.UP, EnumFacing.EAST, EnumFacing.WEST, EnumFacing.SOUTH, EnumFacing.NORTH
    };
    private static final int[][] HORIZONTAL_RING_OFFSETS = {
            {0, 0, 0},
            {-1, 0, 0}, {1, 0, 0}, {0, 0, -1}, {0, 0, 1},
            {-1, 0, -1}, {-1, 0, 1}, {1, 0, -1}, {1, 0, 1},
            {-2, 0, 0}, {2, 0, 0}, {0, 0, -2}, {0, 0, 2},
            {-2, 0, -1}, {-2, 0, 1}, {2, 0, -1}, {2, 0, 1},
            {-1, 0, -2}, {1, 0, -2}, {-1, 0, 2}, {1, 0, 2}
    };
    private static final int[][] BELOW_RING_OFFSETS = {
            {0, -1, 0}, {-1, -1, 0}, {1, -1, 0}, {0, -1, -1}, {0, -1, 1}
    };

    public final ModeValue mode = new ModeValue("Mode", "Normal",
            new String[]{"Normal", "Expand", "KeepY", "Telly", "SpeedTelly"});
    public final ModeValue rotationMode = new ModeValue("Rotation", "Novoline",
            new String[]{"Novoline", "Watchdog", "Snap", "Backwards", "None"});
    public final ModeValue towerMode = new ModeValue("TowerMode", "NCP",
            new String[]{"None", "Vanilla", "NCP", "Motion"});
    public final ModeValue sprintMode = new ModeValue("Sprint", "All",
            new String[]{"All", "Watchdog", "GroundOnly", "Off"});
    public final ModeValue pickMode = new ModeValue("SwitchMode", "Spoof",
            new String[]{"Spoof", "Switch", "SwitchBack"});
    public final ModeValue swingMode = new ModeValue("Swing", "Normal",
            new String[]{"Normal", "Silent", "None"});
    public final ModeValue placeTiming = new ModeValue("PlaceEvent", "Pre",
            new String[]{"Pre", "Post"});
    public final NumberValue delay = new NumberValue("Delay", 0, 0, 300, 5);
    public final NumberValue expandDistance = new NumberValue("ExpandDistance", 1.8, 0.5, 4.0, 0.1)
            .setVisibility(() -> mode.is("Expand"));
    public final NumberValue tellyTicks = new NumberValue("TellyTicks", 2, 1, 5, 1)
            .setVisibility(() -> mode.is("Telly") || mode.is("SpeedTelly"));
    public final BooleanValue safeWalk = new BooleanValue("SafeWalk", true);
    public final BooleanValue downwards = new BooleanValue("Downwards", true);
    public final BooleanValue keepRotations = new BooleanValue("KeepRotations", true)
            .setVisibility(() -> !rotationMode.is("None"));
    public final ModeValue moveFix = (ModeValue) new ModeValue("MoveFix", "Off",
            new String[]{"Off", "Silent", "Strict"})
            .setVisibility(() -> !rotationMode.is("None"));
    public final BooleanValue autoRefill = new BooleanValue("AutoRefill", true);
    public final BooleanValue blockCounter = new BooleanValue("BlockCounter", true);

    private final Random random = new Random();
    private final UiAnim counterAnim = new UiAnim(0f);
    private long lastDrawNanos;

    private BlockData activeData;
    private final List<BlockData> extraPlacements = new ArrayList<>();
    private int activeSlot = -1;
    private boolean hasRotation;
    private boolean yieldedToAura;
    private float serverYaw, serverPitch;
    private int holdRotTicks;
    private int spoofedSlot = -1;
    private int savedClientSlot = -1;
    private double keepYAnchor = Double.NaN;
    private double flatAnchorY = Double.NaN;
    private long lastPlaceMs;
    private int lastPlaceTick = Integer.MIN_VALUE;
    private int placingTick = Integer.MIN_VALUE;
    private int airTicks;
    private int towerStage;
    private boolean goingDown;
    private boolean tellyForwardPhase;

    public ScaffoldMod() {
        super("Scaffold", Category.WORLD);
        addValues(mode, rotationMode, towerMode, sprintMode, pickMode, swingMode, placeTiming,
                delay, expandDistance, tellyTicks, safeWalk, downwards, keepRotations, moveFix, autoRefill, blockCounter);
        tagBy(mode);
    }

    /** Hooked from Entity.moveEntity to prevent stepping off ledges without slowing down active bridging. */
    public static boolean shouldSafeWalk(Entity entity) {
        ModManager mgr = MeowClient.modManager;
        if (mgr == null) return false;
        ScaffoldMod mod = mgr.getByClass(ScaffoldMod.class);
        if (mod == null || !mod.isEnable() || !mod.safeWalk.getValue() || mod.goingDown) return false;
        if (mod.mc == null || entity != mod.mc.thePlayer || mod.mc.theWorld == null) return false;
        EntityPlayerSP player = (EntityPlayerSP) entity;
        if (!player.onGround || player.capabilities.isFlying) return false;

        boolean hasBlocks = mod.findBlockSlot(player) >= 0;
        // During Telly / SpeedTelly / KeepY jump-bridging with blocks ready, never brake takeoff at ledges.
        if (hasBlocks && (mod.mode.is("Telly") || mod.mode.is("SpeedTelly") || mod.mode.is("KeepY"))) {
            return false;
        }
        // During flat Normal/Expand bridging with blocks ready and actively moving, let predictive placement flow
        // without micro-stopping on every block edge; engage SafeWalk if out of blocks or standing still.
        if (hasBlocks && (mod.mode.is("Normal") || mod.mode.is("Expand"))) {
            float rf = RotationController.rawMoveForward(player);
            float rs = RotationController.rawMoveStrafe(player);
            if (Math.abs(rf) > 0.01f || Math.abs(rs) > 0.01f) {
                return false;
            }
        }
        return true;
    }

    /** True ONLY on the exact tick Scaffold is actively placing a block (lets KillAura interleave cleanly). */
    public static boolean isPlacingThisTick(EntityPlayerSP player) {
        if (player == null || MeowClient.modManager == null) return false;
        ScaffoldMod mod = MeowClient.modManager.getByClass(ScaffoldMod.class);
        return mod != null && mod.isEnable() && mod.placingTick == player.ticksExisted;
    }

    /** True while Scaffold currently holds server rotation on this tick. */
    public static boolean isControllingRotationNow(EntityPlayerSP player) {
        if (player == null || MeowClient.modManager == null) return false;
        ScaffoldMod mod = MeowClient.modManager.getByClass(ScaffoldMod.class);
        if (mod == null || !mod.isEnable() || mod.yieldedToAura || mod.tellyForwardPhase) return false;
        return mod.placingTick == player.ticksExisted || (mod.hasRotation && mod.holdRotTicks > 0);
    }

    /** Ensures server held item matches the player's actual weapon slot before KillAura attacks. */
    public static void syncSlotForAttack(EntityPlayerSP player) {
        if (player == null || MeowClient.modManager == null) return;
        ScaffoldMod mod = MeowClient.modManager.getByClass(ScaffoldMod.class);
        if (mod == null || !mod.isEnable() || mod.mc == null) return;
        int cur = player.inventory.currentItem;
        if (mod.spoofedSlot >= 0 && mod.spoofedSlot != cur && mod.mc.getNetHandler() != null) {
            mod.mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(cur));
            mod.spoofedSlot = -1;
        }
    }

    public boolean isActivelyPlacing() {
        if (activeData != null) return true;
        return mc != null && mc.thePlayer != null && Math.abs(mc.thePlayer.ticksExisted - lastPlaceTick) <= 2;
    }

    @Override
    public void enable() {
        resetRuntime();
        if (mc != null && mc.thePlayer != null) {
            savedClientSlot = mc.thePlayer.inventory.currentItem;
            serverYaw = mc.thePlayer.rotationYaw;
            serverPitch = mc.thePlayer.rotationPitch;
            double floorY = Math.floor(mc.thePlayer.posY + 1e-4);
            keepYAnchor = floorY;
            flatAnchorY = floorY;
        }
        counterAnim.set(0f);
        counterAnim.to(1f, 200f, UiEase.EMPHASIZED_DECELERATE);
        lastDrawNanos = System.nanoTime();
    }

    @Override
    public void disable() {
        RotationController.clearMoveFix(mc != null ? mc.thePlayer : null);
        restoreSlot();
        resetRuntime();
    }

    private void resetRuntime() {
        activeData = null;
        extraPlacements.clear();
        activeSlot = -1;
        hasRotation = false;
        yieldedToAura = false;
        holdRotTicks = 0;
        spoofedSlot = -1;
        savedClientSlot = -1;
        keepYAnchor = Double.NaN;
        flatAnchorY = Double.NaN;
        lastPlaceTick = Integer.MIN_VALUE;
        placingTick = Integer.MIN_VALUE;
        airTicks = 0;
        towerStage = 0;
        goingDown = false;
        tellyForwardPhase = false;
    }

    private void restoreSlot() {
        if (mc == null || mc.thePlayer == null) return;
        int cur = mc.thePlayer.inventory.currentItem;
        if (spoofedSlot >= 0 && spoofedSlot != cur && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(cur));
        }
        if (pickMode.is("Switch") && savedClientSlot >= 0 && savedClientSlot < 9) {
            mc.thePlayer.inventory.currentItem = savedClientSlot;
        }
        spoofedSlot = -1;
        savedClientSlot = -1;
    }

    private boolean isJumpBridgeMode() {
        return mode.is("KeepY") || mode.is("Telly") || mode.is("SpeedTelly");
    }

    private boolean isTellyMode() {
        return mode.is("Telly") || mode.is("SpeedTelly");
    }

    private boolean isAuraBusy() {
        KillAuraMod aura = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(KillAuraMod.class);
        return aura != null && aura.isEnable() && aura.getTarget() != null;
    }

    @EventTarget(priority = EventPriority.HIGHEST)
    public void onInput(MovementInputEvent event) {
        if (mc == null || event.player != mc.thePlayer || !MovementSupport.active(mc)) return;
        EntityPlayerSP player = event.player;
        RotationController.recordRawInput(player, event.input);

        if (downwards.getValue() && event.input.sneak) {
            goingDown = true;
            event.input.sneak = false;
        } else {
            goingDown = false;
        }

        boolean moving = Math.abs(event.input.moveForward) > 0.01f || Math.abs(event.input.moveStrafe) > 0.01f;
        boolean hasBlocks = findBlockSlot(player) >= 0;

        // DanielAtiasYT Speed-Telly / KeepY 0-tick rebound: trigger jump directly inside MovementInputEvent
        // BEFORE EntityPlayerSP.onLivingUpdate() runs moveEntityWithHeading(), guaranteeing full +0.20 sprint-jump
        // horizontal burst and zero ground-tick delay on every consecutive landing.
        if (isJumpBridgeMode() && !goingDown && moving && hasBlocks
                && !player.capabilities.isFlying && !player.isInWater() && !player.isInLava()) {
            if (!sprintMode.is("Off") && event.input.moveForward >= 0.5f) {
                player.setSprinting(true);
            }
            if (player.onGround && !mc.gameSettings.keyBindJump.isKeyDown()) {
                keepYAnchor = Math.floor(player.posY + 1e-4);
                event.input.jump = true;
                tellyForwardPhase = isTellyMode();
            }
        } else {
            tellyForwardPhase = false;
        }

        boolean auraBusy = isAuraBusy();
        int forwardAirWindow = tellyTicks.getValue().intValue();
        boolean inTellyFlight = isTellyMode() && !goingDown
                && (player.onGround || (!player.onGround && airTicks < forwardAirWindow && player.posY >= keepYAnchor - 0.15));

        if (!auraBusy && !inTellyFlight && !player.capabilities.isFlying
                && !player.isInWater() && !player.isInLava()
                && hasRotation && holdRotTicks > 0 && !moveFix.is("Off") && !rotationMode.is("None")) {
            RotationController.applyMovementInputFix(player, event.input, serverYaw, moveFix.is("Silent"));
        }
    }

    @EventTarget(priority = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) return;
        EntityPlayerSP player = mc.thePlayer;

        if (event.type == MotionEvent.Type.POST) {
            if (placeTiming.is("Post") || !extraPlacements.isEmpty()) {
                executePlacements(player);
            }
            activeData = null;
            extraPlacements.clear();
            return;
        }

        // PRE motion tick
        activeData = null;
        extraPlacements.clear();
        activeSlot = -1;
        yieldedToAura = false;
        if (!MovementSupport.active(mc) || mc.getRenderViewEntity() != player) {
            restoreSlot();
            hasRotation = false;
            RotationController.clearMoveFix(player);
            return;
        }
        if (player.capabilities.isFlying || player.isInWater() || player.isInLava()) {
            hasRotation = false;
            RotationController.clearMoveFix(player);
            return;
        }

        if (player.onGround) {
            airTicks = 0;
            flatAnchorY = Math.floor(player.posY + 1e-4);
        } else {
            airTicks++;
        }

        // Sprint control
        applySprintPolicy(player);

        // Hotbar block lookup + optional main-inventory auto-refill
        int slot = findBlockSlot(player);
        if (slot < 0 && autoRefill.getValue()) {
            refillHotbarFromInventory(player);
            slot = findBlockSlot(player);
        }
        boolean auraBusy = isAuraBusy();
        if (slot < 0) {
            restoreSlot();
            if (auraBusy) {
                yieldRotationToAura(player);
            } else {
                applyHeldRotation(player, event);
            }
            return;
        }

        float rawF = RotationController.rawMoveForward(player);
        float rawS = RotationController.rawMoveStrafe(player);
        boolean moving = Math.abs(rawF) > 0.01f || Math.abs(rawS) > 0.01f;

        // KeepY / Telly / SpeedTelly anchor maintenance
        boolean keepYActive = isJumpBridgeMode();
        if (keepYActive && !goingDown) {
            if (Double.isNaN(keepYAnchor) || player.posY < keepYAnchor - 1.35 || (!moving && player.onGround)) {
                keepYAnchor = Math.floor(player.posY + 1e-4);
            }
        } else {
            keepYAnchor = Math.floor(player.posY + 1e-4);
        }

        // Telly & SpeedTelly forward-flight window: face forward while rising with full sprint momentum!
        // Emergency clutch override: if player ever dips below bridge height (knockback/lag), immediately snap & place.
        int forwardWindow = tellyTicks.getValue().intValue();
        boolean tellyEmergency = !Double.isNaN(keepYAnchor) && player.posY < keepYAnchor - 0.15;
        boolean inTellyForward = isTellyMode() && !goingDown && !mc.gameSettings.keyBindJump.isKeyDown()
                && !tellyEmergency && moving
                && ((player.onGround && !isAirDirectlyUnder(player, keepYAnchor - 1.0))
                || (!player.onGround && airTicks <= forwardWindow && player.motionY > 0.02));
        tellyForwardPhase = inTellyForward;
        if (inTellyForward) {
            // Let KillAura freely attack during Telly forward-flight ticks!
            hasRotation = false;
            holdRotTicks = 0;
            yieldedToAura = auraBusy;
            RotationController.clearMoveFix(player);
            return;
        }

        // Exact flush targetY directly beneath player feet (fixes 1-block-below bug: Math.floor(posY + 1e-4) - 1)
        double baseY = Math.floor(player.posY + 1e-4);
        double targetY;
        if (goingDown) {
            targetY = baseY - 2.0;
        } else if (keepYActive && !Double.isNaN(keepYAnchor) && !mc.gameSettings.keyBindJump.isKeyDown()) {
            targetY = tellyEmergency ? (baseY - 1.0) : (keepYAnchor - 1.0);
        } else if (!mc.gameSettings.keyBindJump.isKeyDown()
                && !Double.isNaN(flatAnchorY)
                && player.posY <= flatAnchorY + 0.15
                && player.posY >= flatAnchorY - 0.45) {
            // Stay locked on the exact flat bridge layer even when stepping off an edge
            targetY = flatAnchorY - 1.0;
        } else {
            targetY = baseY - 1.0;
        }

        boolean allowBelowFallback = goingDown || (!Double.isNaN(flatAnchorY) && player.posY < flatAnchorY - 0.6);
        BlockData data = resolveTargetBlockData(player, targetY, moving, allowBelowFallback);
        if (data != null) {
            activeData = data;
            activeSlot = slot;
            placingTick = player.ticksExisted;

            // Compute crisp bridge rotation
            float[] rot = computeScaffoldRotation(player, data);
            if (!rotationMode.is("None")) {
                event.yaw = rot[0];
                event.pitch = rot[1];
                serverYaw = rot[0];
                serverPitch = rot[1];
                hasRotation = true;
                holdRotTicks = (auraBusy || isTellyMode()) ? 1 : (keepRotations.getValue() ? 6 : 1);
                RotationController.submitSilentYaw(player, serverYaw, !moveFix.is("Off"));
            }

            // Tower boost when holding Jump with blocks ready
            handleTower(player, moving);

            // When KillAura is also active, place immediately in PRE and restore sword slot cleanly so
            // KillAura can attack on the very next non-placing tick with zero DPS loss.
            if (placeTiming.is("Pre") || auraBusy || mode.is("SpeedTelly")) {
                executePlacements(player);
                // In SpeedTelly / Expand, chain up to 2 extra catch-up placements along the landing trajectory
                // so fast 4-block sprint-jumps always land flush on solid blocks with 0-tick rebound.
                if (mode.is("SpeedTelly") || mode.is("Expand")) {
                    chainAdditionalPlacements(player, targetY, moving, allowBelowFallback, slot);
                }
                if (auraBusy) {
                    syncSlotForAttack(player);
                }
                activeData = null;
            }
        } else {
            towerStage = 0;
            if (auraBusy) {
                yieldRotationToAura(player);
            } else {
                applyHeldRotation(player, event);
            }
        }
    }

    private void yieldRotationToAura(EntityPlayerSP player) {
        yieldedToAura = true;
        hasRotation = false;
        holdRotTicks = 0;
        syncSlotForAttack(player);
    }

    private boolean isAirDirectlyUnder(EntityPlayerSP player, double y) {
        return isReplaceable(new BlockPos(player.posX, y, player.posZ));
    }

    private void applySprintPolicy(EntityPlayerSP player) {
        if (sprintMode.is("Off")) {
            player.setSprinting(false);
        } else if (sprintMode.is("GroundOnly")) {
            if (!player.onGround) player.setSprinting(false);
        } else if (sprintMode.is("Watchdog")) {
            if (!player.onGround && airTicks > 1) player.setSprinting(false);
        } else {
            // "All": keep full sprint momentum while moving forward
            float rf = RotationController.rawMoveForward(player);
            if (rf >= 0.5f && !goingDown && !player.isCollidedHorizontally
                    && (player.getFoodStats().getFoodLevel() > 6 || player.capabilities.allowFlying)) {
                player.setSprinting(true);
            }
        }
    }

    private void handleTower(EntityPlayerSP player, boolean moving) {
        if (towerMode.is("None") || goingDown || !mc.gameSettings.keyBindJump.isKeyDown()) {
            towerStage = 0;
            return;
        }
        if (towerMode.is("Vanilla")) {
            if (!moving) {
                player.motionX *= 0.2;
                player.motionZ *= 0.2;
            }
            player.motionY = 0.42;
            return;
        }
        if (towerMode.is("Motion")) {
            if (player.onGround) {
                player.motionY = 0.42;
            } else if (player.motionY < 0.16 && player.motionY > -0.1) {
                player.motionY = -0.0784;
            }
            return;
        }
        if (!moving) {
            player.motionX = 0.0;
            player.motionZ = 0.0;
        }
        if (player.onGround) {
            towerStage = 0;
        }
        switch (towerStage) {
            case 0:
                player.motionY = 0.41999998688697815;
                towerStage = 1;
                break;
            case 1:
                player.motionY = 0.33319999363422365;
                towerStage = 2;
                break;
            case 2:
                double frac = player.posY - Math.floor(player.posY);
                player.motionY = frac > 0.7 ? (1.0 - frac) : 0.2478;
                towerStage = 0;
                break;
            default:
                towerStage = 0;
                break;
        }
    }

    private BlockData resolveTargetBlockData(EntityPlayerSP player, double targetY, boolean moving, boolean allowBelowFallback) {
        // 1. Always check directly underneath player feet first (highest survival priority).
        BlockPos under = new BlockPos(player.posX, targetY, player.posZ);
        if (isReplaceable(under)) {
            BlockData direct = findBlockData(under, allowBelowFallback);
            if (direct != null) return direct;
        }

        // 2. SpeedTelly / Telly / KeepY trajectory prediction: bridge along current & landing path in midair
        // so the target landing block is ALREADY connected before feet touch ground!
        if (moving && (mode.is("SpeedTelly") || mode.is("Telly") || mode.is("KeepY"))) {
            double vx = player.motionX;
            double vz = player.motionZ;
            double speed = Math.hypot(vx, vz);
            double dirX, dirZ;
            if (speed > 0.04) {
                dirX = vx / speed;
                dirZ = vz / speed;
            } else {
                double[] d = MovementSupport.direction(RotationController.rawMoveForward(player),
                        RotationController.rawMoveStrafe(player), player.rotationYaw, 1.0);
                dirX = d[0];
                dirZ = d[1];
            }
            double maxProbe = mode.is("SpeedTelly") ? 2.4 : 1.4;
            for (double dist = 0.35; dist <= maxProbe; dist += 0.35) {
                BlockPos probe = new BlockPos(player.posX + dirX * dist, targetY, player.posZ + dirZ * dist);
                if (isReplaceable(probe)) {
                    BlockData found = findDirectSupport(probe, allowBelowFallback);
                    if (found != null) return found;
                }
            }
        }

        // 3. Expand mode: reach forward up to ExpandDistance blocks along travel direction
        if (mode.is("Expand") && moving) {
            float forward = RotationController.rawMoveForward(player);
            float strafe = RotationController.rawMoveStrafe(player);
            double maxDist = expandDistance.getValue();
            double mag = Math.hypot(forward, strafe);
            if (mag > 0.001) {
                for (double step = 0.35; step <= maxDist + 0.05; step += 0.35) {
                    double d = Math.min(step, maxDist);
                    double[] dir = MovementSupport.direction(forward, strafe, player.rotationYaw, d / mag);
                    BlockPos probe = new BlockPos(player.posX + dir[0], targetY, player.posZ + dir[1]);
                    if (isReplaceable(probe)) {
                        BlockData found = findDirectSupport(probe, allowBelowFallback);
                        if (found != null) return found;
                    }
                }
            }
        }

        // 4. Normal mode predictive edge lookahead (0.38 blocks ahead along motion/input):
        // places smoothly BEFORE toes hit the edge so flat bridging runs at full speed with zero stutter!
        if (mode.is("Normal") && moving && !goingDown) {
            float forward = RotationController.rawMoveForward(player);
            float strafe = RotationController.rawMoveStrafe(player);
            double mag = Math.hypot(forward, strafe);
            if (mag > 0.001) {
                double[] dir = MovementSupport.direction(forward, strafe, player.rotationYaw, 0.42 / mag);
                BlockPos ahead = new BlockPos(player.posX + dir[0], targetY, player.posZ + dir[1]);
                if (isReplaceable(ahead)) {
                    BlockData found = findDirectSupport(ahead, false);
                    if (found != null) return found;
                }
            }
        }

        return null;
    }

    /** Multi-block chain placement for high-speed SpeedTelly & Expand jumps (max 2 extra blocks/tick). */
    private void chainAdditionalPlacements(EntityPlayerSP player, double targetY, boolean moving,
                                           boolean allowBelowFallback, int slot) {
        if (delay.getValue().longValue() > 0) return;
        int maxExtra = mode.is("SpeedTelly") ? 2 : 1;
        for (int i = 0; i < maxExtra; i++) {
            BlockData next = resolveTargetBlockData(player, targetY, moving, allowBelowFallback);
            if (next == null) break;
            if (!placeSingleBlock(player, next, slot)) break;
        }
    }

    /** Multi-ring BlockData search: strictly stays on targetY horizontal plane unless allowBelowFallback is true. */
    public BlockData findBlockData(BlockPos origin) {
        return findBlockData(origin, false);
    }

    public BlockData findBlockData(BlockPos origin, boolean allowBelowFallback) {
        for (int[] off : HORIZONTAL_RING_OFFSETS) {
            BlockPos candidate = (off[0] == 0 && off[1] == 0 && off[2] == 0)
                    ? origin
                    : origin.add(off[0], off[1], off[2]);
            if (!isReplaceable(candidate)) continue;
            BlockData found = findDirectSupport(candidate, allowBelowFallback);
            if (found != null) return found;
        }
        if (allowBelowFallback) {
            for (int[] off : BELOW_RING_OFFSETS) {
                BlockPos candidate = origin.add(off[0], off[1], off[2]);
                if (!isReplaceable(candidate)) continue;
                BlockData found = findDirectSupport(candidate, true);
                if (found != null) return found;
            }
        }
        return null;
    }

    private BlockData findDirectSupport(BlockPos airPos, boolean preferTop) {
        EnumFacing[] faces = preferTop ? ALL_FACES : HORIZONTAL_FACES;
        for (EnumFacing face : faces) {
            BlockPos support = airPos.offset(face.getOpposite());
            if (!isValidSupport(support)) continue;
            return new BlockData(support, face);
        }
        return null;
    }

    private boolean isReplaceable(BlockPos pos) {
        if (mc == null || mc.theWorld == null) return false;
        if (!mc.theWorld.isBlockLoaded(pos) || !mc.theWorld.getWorldBorder().contains(pos)) return false;
        return mc.theWorld.getBlockState(pos).getBlock().isReplaceable(mc.theWorld, pos);
    }

    private boolean isValidSupport(BlockPos pos) {
        if (mc == null || mc.theWorld == null) return false;
        if (!mc.theWorld.isBlockLoaded(pos) || !mc.theWorld.getWorldBorder().contains(pos)) return false;
        Block block = mc.theWorld.getBlockState(pos).getBlock();
        return InventoryActions.isBridgeSupport(block) && !block.isReplaceable(mc.theWorld, pos);
    }

    private Vec3 getFaceHitVec(BlockPos support, EnumFacing face) {
        double cx = support.getX() + 0.5;
        double cy = support.getY() + 0.5;
        double cz = support.getZ() + 0.5;
        double jitterA = (random.nextDouble() - 0.5) * 0.14;
        double jitterB = (random.nextDouble() - 0.5) * 0.14;
        switch (face) {
            case UP:    return new Vec3(cx + jitterA, support.getY() + 1.0, cz + jitterB);
            case DOWN:  return new Vec3(cx + jitterA, support.getY(), cz + jitterB);
            case NORTH: return new Vec3(cx + jitterA, cy + jitterB * 0.5, support.getZ());
            case SOUTH: return new Vec3(cx + jitterA, cy + jitterB * 0.5, support.getZ() + 1.0);
            case WEST:  return new Vec3(support.getX(), cy + jitterB * 0.5, cz + jitterA);
            case EAST:  return new Vec3(support.getX() + 1.0, cy + jitterB * 0.5, cz + jitterA);
            default:    return new Vec3(cx, cy, cz);
        }
    }

    private MovingObjectPosition rayTraceBlock(EntityPlayerSP player, float yaw, float pitch) {
        if (mc == null || mc.theWorld == null) return null;
        Vec3 eyes = new Vec3(player.posX, player.posY + player.getEyeHeight(), player.posZ);
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(pitch);
        float cosPitch = -MathHelper.cos(-pitchRad);
        double vx = MathHelper.sin(-yawRad - (float) Math.PI) * cosPitch;
        double vy = MathHelper.sin(-pitchRad);
        double vz = MathHelper.cos(-yawRad - (float) Math.PI) * cosPitch;
        Vec3 end = eyes.addVector(vx * 5.0, vy * 5.0, vz * 5.0);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes, end, false);
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK ? hit : null;
    }

    private float[] computeScaffoldRotation(EntityPlayerSP player, BlockData data) {
        if (rotationMode.is("None")) {
            return new float[]{player.rotationYaw, MathHelper.clamp_float(player.rotationPitch, -90.0F, 90.0F)};
        }
        float curYaw = hasRotation ? serverYaw : player.rotationYaw;
        float curPitch = hasRotation ? serverPitch : player.rotationPitch;
        float sens = mc.gameSettings != null ? mc.gameSettings.mouseSensitivity : 0.5F;

        if (hasRotation && rotationMode.is("Novoline") && !isTellyMode()) {
            MovingObjectPosition existing = rayTraceBlock(player, curYaw, curPitch);
            if (existing != null && data.pos.equals(existing.getBlockPos()) && data.face == existing.sideHit) {
                return new float[]{curYaw, curPitch};
            }
        }

        Vec3 hit = getFaceHitVec(data.pos, data.face);
        double dx = hit.xCoord - player.posX;
        double dy = hit.yCoord - (player.posY + player.getEyeHeight());
        double dz = hit.zCoord - player.posZ;
        double horiz = Math.hypot(dx, dz);

        float faceYaw = horiz < 1e-6 ? curYaw : (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float facePitch = MathHelper.clamp_float((float) -Math.toDegrees(Math.atan2(dy, horiz)), -90.0F, 90.0F);
        float rawF = RotationController.rawMoveForward(player);
        float rawS = RotationController.rawMoveStrafe(player);
        float travelYaw = (Math.abs(rawF) > 0.01f || Math.abs(rawS) > 0.01f)
                ? RotationController.computeMoveYaw(player.rotationYaw, rawF, rawS)
                : player.rotationYaw;
        float backYaw = MathHelper.wrapAngleTo180_float(travelYaw + 180.0F);

        float targetYaw;
        float targetPitch;
        if (rotationMode.is("Backwards")) {
            targetYaw = backYaw;
            targetPitch = data.face == EnumFacing.UP ? 88.0F : MathHelper.clamp_float(Math.max(76.0F, facePitch), -90.0F, 90.0F);
        } else if (rotationMode.is("Watchdog")) {
            targetYaw = faceYaw + (random.nextFloat() - 0.5F) * 1.2F;
            targetPitch = data.face == EnumFacing.UP ? 88.5F : MathHelper.clamp_float(facePitch, 74.0F, 86.0F);
        } else if (rotationMode.is("Snap") || mode.is("SpeedTelly")) {
            // Instant crisp snap directly onto the placement face for SpeedTelly / Snap
            targetYaw = faceYaw;
            targetPitch = facePitch;
        } else {
            // Novoline fast face-aimed rotation (140°/tick yaw + 75°/tick pitch so rapid turns never miss blocks)
            float dYaw = MathHelper.wrapAngleTo180_float(faceYaw - curYaw);
            targetYaw = curYaw + MathHelper.clamp_float(dYaw, -140.0F, 140.0F);
            float dPitch = facePitch - curPitch;
            targetPitch = MathHelper.clamp_float(curPitch + MathHelper.clamp_float(dPitch, -75.0F, 75.0F), -90.0F, 90.0F);
        }

        float qYaw = RotationController.gcdStep(curYaw, curYaw + MathHelper.wrapAngleTo180_float(targetYaw - curYaw), sens);
        float qPitch = MathHelper.clamp_float(RotationController.gcdStep(curPitch, targetPitch, sens), -90.0F, 90.0F);
        return new float[]{qYaw, qPitch};
    }

    private void applyHeldRotation(EntityPlayerSP player, MotionEvent event) {
        if (hasRotation && holdRotTicks > 0 && !rotationMode.is("None")) {
            event.yaw = serverYaw;
            event.pitch = serverPitch;
            RotationController.submitSilentYaw(player, serverYaw, !moveFix.is("Off"));
            holdRotTicks--;
            if (holdRotTicks <= 0) {
                hasRotation = false;
                RotationController.clearMoveFix(player);
            }
        }
    }

    private void executePlacements(EntityPlayerSP player) {
        if (activeData != null && activeSlot >= 0) {
            placeSingleBlock(player, activeData, activeSlot);
        }
    }

    private boolean placeSingleBlock(EntityPlayerSP player, BlockData data, int slot) {
        if (data == null || slot < 0 || slot >= 9) return false;

        long now = System.currentTimeMillis();
        long minDelay = delay.getValue().longValue();
        if (minDelay > 0 && now - lastPlaceMs < minDelay) return false;

        ItemStack stack = player.inventory.mainInventory[slot];
        if (!InventoryActions.isBridgeBlock(stack) || !(stack.getItem() instanceof ItemBlock)) return false;
        ItemBlock itemBlock = (ItemBlock) stack.getItem();
        BlockPos target = data.pos.offset(data.face);
        if (!isReplaceable(target) || !isValidSupport(data.pos)) return false;
        if (!player.canPlayerEdit(target, data.face, stack)
                || !itemBlock.canPlaceBlockOnSide(mc.theWorld, data.pos, data.face, player, stack)) {
            return false;
        }

        Vec3 hitVec = getFaceHitVec(data.pos, data.face);
        double reach = mc.playerController.getBlockReachDistance() + 0.35;
        Vec3 eyes = new Vec3(player.posX, player.posY + player.getEyeHeight(), player.posZ);
        if (eyes.distanceTo(hitVec) > reach) return false;

        int previous = player.inventory.currentItem;
        if (pickMode.is("Spoof")) {
            if (spoofedSlot != slot && mc.getNetHandler() != null) {
                mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
                spoofedSlot = slot;
            }
            player.inventory.currentItem = slot;
        } else {
            player.inventory.currentItem = slot;
        }

        boolean placed = false;
        try {
            placed = mc.playerController.onPlayerRightClick(player, mc.theWorld, stack, data.pos, data.face, hitVec);
            if (placed) {
                lastPlaceMs = now;
                lastPlaceTick = player.ticksExisted;
                if (swingMode.is("Normal")) {
                    player.swingItem();
                } else if (swingMode.is("Silent") && mc.getNetHandler() != null) {
                    mc.getNetHandler().addToSendQueue(new C0APacketAnimation());
                }
                if (stack.stackSize <= 0) {
                    player.inventory.mainInventory[slot] = null;
                }
            }
        } finally {
            if (pickMode.is("SwitchBack") && slot != previous) {
                player.inventory.currentItem = previous;
                mc.playerController.syncCurrentPlayItem();
            } else if (pickMode.is("Spoof") && slot != previous) {
                player.inventory.currentItem = previous;
            }
        }
        return placed;
    }

    private int findBlockSlot(EntityPlayerSP player) {
        int current = player.inventory.currentItem;
        if (current >= 0 && current < 9 && InventoryActions.isBridgeBlock(player.inventory.mainInventory[current])) {
            return current;
        }
        int best = -1;
        int bestCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.inventory.mainInventory[i];
            if (InventoryActions.isBridgeBlock(st) && st.stackSize > bestCount) {
                bestCount = st.stackSize;
                best = i;
            }
        }
        return best;
    }

    private void refillHotbarFromInventory(EntityPlayerSP player) {
        if (mc.playerController == null || player.inventoryContainer == null) return;
        int targetHotbar = -1;
        for (int i = 0; i < 9; i++) {
            if (player.inventory.mainInventory[i] == null) {
                targetHotbar = i;
                break;
            }
        }
        if (targetHotbar < 0) targetHotbar = Math.max(0, Math.min(8, player.inventory.currentItem));
        for (int slot = 9; slot < 36; slot++) {
            ItemStack st = player.inventoryContainer.getSlot(slot).getStack();
            if (InventoryActions.isBridgeBlock(st)) {
                mc.playerController.windowClick(player.inventoryContainer.windowId, slot, targetHotbar, 2, player);
                return;
            }
        }
    }

    private int totalBlockCount(EntityPlayerSP player) {
        int count = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.inventory.mainInventory[i];
            if (InventoryActions.isBridgeBlock(st)) count += st.stackSize;
        }
        return count;
    }

    /** Sleek frosted block counter pill with animated entrance & fill bar. */
    @Override
    public void draw() {
        if (!blockCounter.getValue() || mc == null || mc.thePlayer == null || mc.currentScreen != null) return;
        long now = System.nanoTime();
        float dt = UiAnim.deltaMs(lastDrawNanos, now);
        lastDrawNanos = now;
        counterAnim.to(1f, 200f, UiEase.EMPHASIZED_DECELERATE);
        counterAnim.update(dt);

        int blocks = totalBlockCount(mc.thePlayer);
        ScaledResolution sr = new ScaledResolution(mc);
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        String label = blocks + (ClientLanguage.isChinese() ? " 方块" : (blocks == 1 ? " Block" : " Blocks"));
        int textW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, label);
        float pillW = Math.max(66f, textW + 26f);
        float pillH = 22f;
        float slide = (1f - counterAnim.value()) * 8f;
        float pillX = (sr.getScaledWidth() - pillW) * 0.5f;
        float pillY = sr.getScaledHeight() * 0.5f + 18f + slide;

        boolean low = blocks < 16;
        int accent = blocks == 0 ? s.error : (low ? s.warning : s.primary);
        MeowTheme.glassPanel(pillX, pillY, pillW, pillH, 10);
        DrawUtil.drawCircle(pillX + 9.5f, pillY + 8.5f, 2.5, accent);
        font.drawString(FontAtlas.TextStyle.CAPTION, label, pillX + 16f, pillY + 4.5f, low ? accent : s.onSurface);

        float barX = pillX + 7f;
        float barY = pillY + pillH - 5f;
        float barW = pillW - 14f;
        float fill = Math.min(1f, blocks / 64f);
        DrawUtil.drawRoundedRect(barX, barY, barW, 2.2f, 1.1f, TonalScheme.withAlpha(s.surfaceHighest, 190));
        if (fill > 0.005f) {
            DrawUtil.roundedGradient(barX, barY, Math.max(2.2f, barW * fill), 2.2f, 1.1f,
                    accent, DrawUtil.blend(accent, s.secondary, 0.4f));
        }
    }

    public static final class BlockData {
        public final BlockPos pos;
        public final EnumFacing face;

        public BlockData(BlockPos pos, EnumFacing face) {
            this.pos = pos;
            this.face = face;
        }
    }
}
