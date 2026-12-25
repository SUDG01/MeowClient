package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.combat.AimMotion;
import cn.sux1ng.client.combat.AttackRhythm;
import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import cn.sux1ng.client.movement.RotationController;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.LongSupplier;

/**
 * NeoRaven-grade KillAura: eye-to-AABB closest-point targeting, SortMode, AimPoint, AutoBlock modes,
 * MoveFix, HurtTime gate, SprintReset, and strict PRE/POST validation preserving all combat invariants.
 */
public class KillAuraMod extends Mod {
    public ModeValue targetMode = new ModeValue("Target", "Switch", new String[]{"Single", "Switch"});
    public ModeValue sortMode = new ModeValue("SortMode", "Distance", new String[]{"Distance", "Health", "Angle", "HurtTime"});
    public NumberValue range = new NumberValue("Range", 4.2, 3.0, 6.0, 0.1);
    public NumberValue fov = new NumberValue("FOV", 120, 10, 360, 10);
    public NumberValue minCPS = new NumberValue("MinCPS", 10, 1, 20, 1);
    public NumberValue maxCPS = new NumberValue("MaxCPS", 13, 1, 20, 1);
    public ModeValue rotMode = new ModeValue("Rotation", "Silent", new String[]{"Silent", "Smooth", "Lock", "None"});
    public ModeValue aimPoint = (ModeValue) new ModeValue("AimPoint", "Closest", new String[]{"Closest", "Body", "Head"})
            .setVisibility(() -> !rotMode.is("None"));
    public NumberValue maxTurnSpeed = new NumberValue("MaxTurnSpeed", 180, 5, 360, 5)
            .setVisibility(() -> !rotMode.is("None"));
    public NumberValue smoothness = new NumberValue("Smoothness", 4, 0, 50, 1)
            .setVisibility(() -> rotMode.is("Smooth") || rotMode.is("Silent"));
    public NumberValue reactionDelay = new NumberValue("ReactionDelay", 50, 0, 500, 25);
    public NumberValue switchDelay = new NumberValue("SwitchDelay", 600, 200, 2000, 50)
            .setVisibility(() -> targetMode.is("Switch"));
    public NumberValue aimVariation = new NumberValue("AimVariation", 0.12, 0, 0.3, 0.01)
            .setVisibility(() -> !rotMode.is("None"));
    public BooleanValue throughWalls = new BooleanValue("ThroughWalls", false);
    public NumberValue maxHurtTime = new NumberValue("HurtTime", 10, 0, 10, 1);
    public BooleanValue sprintReset = new BooleanValue("SprintReset", false);
    public ModeValue moveFix = (ModeValue) new ModeValue("MoveFix", "Off", new String[]{"Off", "Silent", "Strict"})
            .setVisibility(() -> rotMode.is("Silent"));
    public BooleanValue players = new BooleanValue("Players", true).setVisibility(() -> !TargetRules.isUnified());
    public BooleanValue animals = new BooleanValue("Animals", false).setVisibility(() -> !TargetRules.isUnified());
    public BooleanValue mobs = new BooleanValue("Mobs", true).setVisibility(() -> !TargetRules.isUnified());
    public BooleanValue invisible = new BooleanValue("Invisibles", false).setVisibility(() -> !TargetRules.isUnified());
    public BooleanValue autoBlock = new BooleanValue("AutoBlock", true);
    public ModeValue autoBlockMode = (ModeValue) new ModeValue("AutoBlockMode", "Vanilla", new String[]{"Vanilla", "Fake", "Interact"})
            .setVisibility(() -> autoBlock.getValue());
    public NumberValue blockRange = new NumberValue("BlockRange", 5.5, 3.0, 10.0, 0.1)
            .setVisibility(() -> autoBlock.getValue());

    private final LongSupplier clock;
    private final Random random;
    private final AimMotion aim = new AimMotion();
    private final AttackRhythm rhythm;
    private final List<EntityLivingBase> targets = new ArrayList<>();
    private EntityLivingBase target, blockTarget;
    private EntityPlayerSP player, blockedPlayer;
    private World world, blockedWorld;
    private ItemStack blockedStack;
    private boolean ownsBlock, fakeBlocking, prepared, blockOnlyPrepared, selfAttack, hasPreparedRotation;
    private int preparedTick = Integer.MIN_VALUE, lastPreTick = Integer.MIN_VALUE, lastAttackTick = Integer.MIN_VALUE;
    private long selectedAt, nextAimChange;
    private int targetHits;
    private String previousTargetMode, previousRotation;
    private double offsetX, offsetY, offsetZ, goalX, goalY, goalZ;
    private float preparedYaw, preparedPitch;

    public KillAuraMod() { this(() -> System.nanoTime() / 1000000L, new Random()); }

    public KillAuraMod(LongSupplier clock, Random random) {
        super("KillAura", Category.COMBAT);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.random = Objects.requireNonNull(random, "random");
        rhythm = new AttackRhythm(random);
        addValues(targetMode, sortMode, range, fov, minCPS, maxCPS, rotMode, aimPoint, maxTurnSpeed, smoothness,
                reactionDelay, switchDelay, aimVariation, throughWalls, maxHurtTime, sprintReset, moveFix,
                players, animals, mobs, invisible, autoBlock, autoBlockMode, blockRange);
        tagBy(targetMode);
    }

    @Override public void enable() { reset(); }
    @Override public void disable() { reset(); }
    @Override public void update() { if (!playable()) reset(); }
    @Override public void render(float partialTicks) { if (!playable()) reset(); }

    private boolean playable() {
        return mc != null && mc.thePlayer != null && mc.theWorld != null && mc.playerController != null
                && mc.currentScreen == null && mc.inGameHasFocus && !mc.isGamePaused()
                && !mc.thePlayer.isDead && mc.thePlayer.getHealth() > 0 && !mc.thePlayer.isRiding()
                && !mc.playerController.isSpectator();
    }

    private void reset() {
        RotationController.clearMoveFix(mc != null ? mc.thePlayer : null);
        releaseBlock();
        fakeBlocking = false;
        target = null;
        blockTarget = null;
        targets.clear();
        player = null;
        world = null;
        prepared = false;
        blockOnlyPrepared = false;
        hasPreparedRotation = false;
        lastPreTick = preparedTick = lastAttackTick = Integer.MIN_VALUE;
        previousTargetMode = previousRotation = null;
        targetHits = 0;
        aim.reset();
        rhythm.reset();
    }

    private boolean syncContext() {
        if (!playable()) { reset(); return false; }
        if (player != mc.thePlayer || world != mc.theWorld) {
            reset();
            player = mc.thePlayer;
            world = mc.theWorld;
        }
        // A manual use action takes precedence over automatic combat.
        if (ownsBlock && (player.getItemInUse() != blockedStack || mc.gameSettings.keyBindUseItem.isKeyDown())) {
            relinquishBlock();
        }
        if (player.isUsingItem() && !ownsBlock) {
            clearTarget();
            return false;
        }
        return true;
    }

    private void clearTarget() {
        RotationController.clearMoveFix(mc != null ? mc.thePlayer : null);
        releaseBlock();
        fakeBlocking = false;
        target = null;
        blockTarget = null;
        targets.clear();
        prepared = false;
        blockOnlyPrepared = false;
        hasPreparedRotation = false;
        aim.reset();
        rhythm.reset();
        targetHits = 0;
    }

    /** Clears combat rotation/attack lock while keeping proactive BlockRange sword blocking held seamlessly. */
    private void clearAttackTargetKeepBlock() {
        RotationController.clearMoveFix(mc != null ? mc.thePlayer : null);
        target = null;
        targets.clear();
        prepared = false;
        hasPreparedRotation = false;
        aim.reset();
        rhythm.reset();
        targetHits = 0;
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onInput(MovementInputEvent event) {
        if (mc == null || event.player != mc.thePlayer || target == null || !hasPreparedRotation
                || !rotMode.is("Silent") || moveFix.is("Off")) return;
        if (ScaffoldMod.isControllingRotationNow(event.player)) return;
        RotationController.applyMovementInputFix(event.player, event.input, preparedYaw, moveFix.is("Silent"));
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMotion(MotionEvent event) {
        if (!syncContext()) return;
        long now = clock.getAsLong();
        if (event.type == MotionEvent.Type.PRE) {
            if (lastPreTick == player.ticksExisted) {
                if (target != null && !rotMode.is("None") && !ScaffoldMod.isPlacingThisTick(player)) {
                    event.yaw = preparedYaw;
                    event.pitch = preparedPitch;
                }
                return;
            }
            lastPreTick = player.ticksExisted;
            prepared = false;
            blockOnlyPrepared = false;
            updateTargets();
            blockTarget = findBlockRangeTarget();
            if (targets.isEmpty()) {
                if (blockTarget != null && autoBlock.getValue() && !ScaffoldMod.isPlacingThisTick(player)) {
                    clearAttackTargetKeepBlock();
                    blockOnlyPrepared = true;
                    preparedTick = player.ticksExisted;
                } else {
                    clearTarget();
                }
                return;
            }
            EntityLivingBase next = selectTarget(now);
            if (next == null) {
                if (blockTarget != null && autoBlock.getValue() && !ScaffoldMod.isPlacingThisTick(player)) {
                    clearAttackTargetKeepBlock();
                    blockOnlyPrepared = true;
                    preparedTick = player.ticksExisted;
                } else {
                    clearTarget();
                }
                return;
            }
            boolean modeChanged = !targetMode.getValue().equals(previousTargetMode)
                    || !rotMode.getValue().equals(previousRotation);
            if (target != next || modeChanged) {
                if (!autoBlock.getValue() || blockTarget == null) {
                    releaseBlock();
                }
                target = next;
                selectedAt = now;
                targetHits = 0;
                rhythm.configure(minCPS.getValue(), maxCPS.getValue());
                rhythm.acquire(now, reactionDelay.getValue().longValue());
                aim.targetChanged();
                chooseAimPoint(now);
                offsetX = goalX;
                offsetY = goalY;
                offsetZ = goalZ;
                if (modeChanged) aim.reset();
            }
            previousTargetMode = targetMode.getValue();
            previousRotation = rotMode.getValue();
            rhythm.configure(minCPS.getValue(), maxCPS.getValue());

            // Coexistence with Scaffold: on the exact tick Scaffold must place a block under the player,
            // yield rotation & auto-block for this single tick so bridging never fails into the void,
            // while keeping the combat target locked for the very next non-placing tick.
            if (ScaffoldMod.isPlacingThisTick(player)) {
                releaseBlock();
                fakeBlocking = false;
                return;
            }

            if (!rotMode.is("None")) {
                float[] desired = desiredRotation(now);
                float[] rotated = aim.turn(rotMode.getValue(), event.yaw, event.pitch, desired[0], desired[1],
                        maxTurnSpeed.getValue().floatValue(), smoothness.getValue().floatValue(), mc.gameSettings.mouseSensitivity);
                event.yaw = rotated[0];
                event.pitch = rotated[1];
                if (rotMode.is("Silent")) {
                    RotationController.submitSilentYaw(player, event.yaw, !moveFix.is("Off"));
                } else {
                    player.rotationYaw = event.yaw;
                    player.rotationPitch = event.pitch;
                }
            }
            prepared = true;
            hasPreparedRotation = !rotMode.is("None");
            preparedTick = player.ticksExisted;
            preparedYaw = event.yaw;
            preparedPitch = event.pitch;
            return;
        }
        if (blockOnlyPrepared && preparedTick == player.ticksExisted) {
            blockOnlyPrepared = false;
            if (!autoBlock.getValue() || ScaffoldMod.isPlacingThisTick(player)
                    || !isValidInRange(blockTarget, effectiveBlockRange())
                    || !world.loadedEntityList.contains(blockTarget)) {
                clearTarget();
                return;
            }
            if (player.ticksExisted > lastAttackTick) {
                beginBlock();
            }
            return;
        }
        if (!prepared || preparedTick != player.ticksExisted) return;
        prepared = false;
        if (ScaffoldMod.isPlacingThisTick(player)) {
            releaseBlock();
            fakeBlocking = false;
            return;
        }
        if (!isValid(target) || !world.loadedEntityList.contains(target)) {
            if (autoBlock.getValue() && isValidInRange(blockTarget, effectiveBlockRange())
                    && world.loadedEntityList.contains(blockTarget)) {
                clearAttackTargetKeepBlock();
                if (player.ticksExisted > lastAttackTick) beginBlock();
            } else {
                clearTarget();
            }
            return;
        }
        if (!rotMode.is("None")) aim.observe(event.yaw, event.pitch);
        boolean aligned = rayTarget(event.yaw, event.pitch) == target;
        rhythm.aligned(aligned, now);
        boolean proactiveBlock = autoBlock.getValue() && blockRange.getValue() > range.getValue()
                && isValidInRange(target, effectiveBlockRange());
        if (!autoBlock.getValue() || (!aligned && !proactiveBlock)) {
            releaseBlock();
            fakeBlocking = false;
        }
        boolean hurtOk = maxHurtTime.getValue().intValue() >= 10 || target.hurtTime <= maxHurtTime.getValue().intValue();
        if (hurtOk && rhythm.ready(now, player.ticksExisted)) {
            releaseBlock();
            ScaffoldMod.syncSlotForAttack(player);
            selfAttack = true;
            try {
                if (sprintReset.getValue() && player.isSprinting() && player.onGround) {
                    player.setSprinting(false);
                }
                player.swingItem();
                mc.playerController.attackEntity(player, target);
                rhythm.attacked(now, player.ticksExisted);
                targetHits++;
                lastAttackTick = player.ticksExisted;
            } finally {
                selfAttack = false;
            }
            return; // A later movement tick may re-enter blocking; do not release/attack/block in one tick.
        }
        if (player.ticksExisted > lastAttackTick && ((aligned && rhythm.reactionPassed(now)) || proactiveBlock)) {
            beginBlock();
        }
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (selfAttack || mc == null || event.getPlayer() != mc.thePlayer) return;
        rhythm.configure(minCPS.getValue(), maxCPS.getValue());
        rhythm.externalAttack(clock.getAsLong(), mc.thePlayer.ticksExisted);
        lastAttackTick = mc.thePlayer.ticksExisted;
        if (event.getTarget() == target) targetHits++;
    }

    private double eyeToBoxDistSq(EntityLivingBase entity) {
        double eyeX = player.posX;
        double eyeY = player.posY + player.getEyeHeight();
        double eyeZ = player.posZ;
        AxisAlignedBB box = entity.getEntityBoundingBox();
        if (box == null) return player.getDistanceSqToEntity(entity);
        double cx = MathHelper.clamp_double(eyeX, box.minX, box.maxX);
        double cy = MathHelper.clamp_double(eyeY, box.minY, box.maxY);
        double cz = MathHelper.clamp_double(eyeZ, box.minZ, box.maxZ);
        double dx = cx - eyeX, dy = cy - eyeY, dz = cz - eyeZ;
        return dx * dx + dy * dy + dz * dz;
    }

    private void updateTargets() {
        targets.clear();
        double maxRange = range.getValue();
        double maxDistSq = maxRange * maxRange;
        double yawRad = Math.toRadians(player.rotationYaw);
        double facingX = -Math.sin(yawRad), facingZ = Math.cos(yawRad);
        double minimumDot = Math.cos(Math.toRadians(Math.min(180, fov.getValue() * 0.5)));
        boolean fullFov = fov.getValue() >= 360.0;

        for (Entity entity : world.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase) || entity == player || entity.isDead || entity.worldObj != world) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (living.getHealth() <= 0) continue;
            double dx = living.posX - player.posX, dz = living.posZ - player.posZ;
            double horizSq = dx * dx + dz * dz;
            if (!fullFov && horizSq > 1.0E-8
                    && (facingX * dx + facingZ * dz) / Math.sqrt(horizSq) < minimumDot) continue;
            // Use eye-to-AABB reach (and cap feet distance slightly above range to avoid extreme vertical hits).
            if (eyeToBoxDistSq(living) > maxDistSq && player.getDistanceSqToEntity(living) > maxDistSq) continue;
            if (TargetRules.canAttack(living, players.getValue(), mobs.getValue(), animals.getValue(), invisible.getValue())) {
                targets.add(living);
            }
        }
    }

    private EntityLivingBase selectTarget(long now) {
        if (rotMode.is("None")) {
            Entity entity = rayTarget(player.rotationYaw, player.rotationPitch);
            return entity instanceof EntityLivingBase && targets.contains(entity) ? (EntityLivingBase) entity : null;
        }
        if (target == null || !targets.contains(target)) {
            EntityLivingBase best = null;
            double bestMetric = Double.POSITIVE_INFINITY;
            for (EntityLivingBase candidate : targets) {
                double metric = sortMetric(candidate);
                if (best == null || metric < bestMetric
                        || (metric == bestMetric && candidate.getEntityId() < best.getEntityId())) {
                    best = candidate;
                    bestMetric = metric;
                }
            }
            return best;
        }
        if (!targetMode.is("Switch") || targetHits == 0 || now - selectedAt < switchDelay.getValue().longValue() || targets.size() < 2) {
            return target;
        }
        EntityLivingBase next = null, first = null;
        for (EntityLivingBase candidate : targets) {
            if (first == null || candidate.getEntityId() < first.getEntityId()) first = candidate;
            if (candidate.getEntityId() > target.getEntityId()
                    && (next == null || candidate.getEntityId() < next.getEntityId())) next = candidate;
        }
        return next == null ? first : next;
    }

    private double sortMetric(EntityLivingBase candidate) {
        if (sortMode.is("Health")) {
            float hp = candidate.getHealth();
            return Float.isFinite(hp) ? hp : Double.MAX_VALUE;
        }
        if (sortMode.is("Angle")) {
            float yaw = (float) Math.toDegrees(Math.atan2(candidate.posZ - player.posZ, candidate.posX - player.posX)) - 90f;
            return Math.abs(AimMotion.wrap(player.rotationYaw - yaw));
        }
        if (sortMode.is("HurtTime")) {
            return candidate.hurtTime * 100.0 + eyeToBoxDistSq(candidate);
        }
        return player.getDistanceSqToEntity(candidate);
    }

    private double effectiveBlockRange() {
        return autoBlock.getValue() ? Math.max(range.getValue(), blockRange.getValue()) : range.getValue();
    }

    /** Finds the nearest valid target within proactive BlockRange so sword blocking starts early. */
    private EntityLivingBase findBlockRangeTarget() {
        if (!autoBlock.getValue()) return null;
        double maxBlockRange = effectiveBlockRange();
        double maxDistSq = maxBlockRange * maxBlockRange;
        double yawRad = Math.toRadians(player.rotationYaw);
        double facingX = -Math.sin(yawRad), facingZ = Math.cos(yawRad);
        double minimumDot = Math.cos(Math.toRadians(Math.min(180, fov.getValue() * 0.5)));
        boolean fullFov = fov.getValue() >= 360.0;

        EntityLivingBase nearest = null;
        double nearestSq = Double.POSITIVE_INFINITY;
        for (Entity entity : world.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase) || entity == player || entity.isDead || entity.worldObj != world) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (living.getHealth() <= 0) continue;
            double dx = living.posX - player.posX, dz = living.posZ - player.posZ;
            double horizSq = dx * dx + dz * dz;
            if (!fullFov && horizSq > 1.0E-8
                    && (facingX * dx + facingZ * dz) / Math.sqrt(horizSq) < minimumDot) continue;
            double dSq = Math.min(eyeToBoxDistSq(living), player.getDistanceSqToEntity(living));
            if (dSq > maxDistSq) continue;
            if (!TargetRules.canAttack(living, players.getValue(), mobs.getValue(), animals.getValue(), invisible.getValue())) continue;
            if (!throughWalls.getValue() && !hasLineOfSight(living)) continue;
            if (dSq < nearestSq) {
                nearestSq = dSq;
                nearest = living;
            }
        }
        return nearest;
    }

    private boolean hasLineOfSight(EntityLivingBase living) {
        Vec3 from = new Vec3(player.posX, player.posY + player.getEyeHeight(), player.posZ);
        AxisAlignedBB box = living.getEntityBoundingBox();
        Vec3 to = box != null
                ? new Vec3((box.minX + box.maxX) * 0.5, box.minY + (box.maxY - box.minY) * 0.65, (box.minZ + box.maxZ) * 0.5)
                : new Vec3(living.posX, living.posY + living.getEyeHeight(), living.posZ);
        return world.rayTraceBlocks(from, to, false, true, false) == null;
    }

    private boolean isValid(EntityLivingBase entity) {
        return isValidInRange(entity, range.getValue());
    }

    private boolean isValidInRange(EntityLivingBase entity, double maxRange) {
        double maxDistSq = maxRange * maxRange;
        if (entity == null || entity == player || entity.worldObj != world || entity.isDead || entity.getHealth() <= 0
                || (eyeToBoxDistSq(entity) > maxDistSq && player.getDistanceSqToEntity(entity) > maxDistSq)) return false;
        if (!TargetRules.canAttack(entity, players.getValue(), mobs.getValue(), animals.getValue(), invisible.getValue())) return false;
        float yaw = (float) Math.toDegrees(Math.atan2(entity.posZ - player.posZ, entity.posX - player.posX)) - 90;
        return fov.getValue() >= 360 || Math.abs(AimMotion.wrap(player.rotationYaw - yaw)) <= fov.getValue() * 0.5;
    }

    private void chooseAimPoint(long now) {
        double variation = aimVariation.getValue();
        goalX = (random.nextDouble() - 0.5) * variation;
        goalY = (random.nextDouble() - 0.5) * variation;
        goalZ = (random.nextDouble() - 0.5) * variation;
        nextAimChange = now + 350 + random.nextInt(350);
    }

    private float[] desiredRotation(long now) {
        if (now >= nextAimChange) chooseAimPoint(now);
        offsetX += (goalX - offsetX) * 0.2;
        offsetY += (goalY - offsetY) * 0.2;
        offsetZ += (goalZ - offsetZ) * 0.2;

        AxisAlignedBB box = target.getEntityBoundingBox();
        double eyeX = player.posX;
        double eyeY = player.posY + player.getEyeHeight();
        double eyeZ = player.posZ;
        double w = box.maxX - box.minX;
        double h = box.maxY - box.minY;
        double d = box.maxZ - box.minZ;

        double aimX, aimY, aimZ;
        if (aimPoint.is("Head")) {
            aimX = (box.minX + box.maxX) * 0.5 + offsetX * w;
            aimY = box.minY + h * (0.85 + offsetY * 0.5);
            aimZ = (box.minZ + box.maxZ) * 0.5 + offsetZ * d;
        } else if (aimPoint.is("Body")) {
            aimX = (box.minX + box.maxX) * 0.5 + offsetX * w;
            aimY = box.minY + h * (0.62 + offsetY);
            aimZ = (box.minZ + box.maxZ) * 0.5 + offsetZ * d;
        } else {
            // Closest point on target's current-tick AABB (no 0.5-tick lag) with subtle natural variation.
            double padX = Math.min(0.12, w * 0.25);
            double padY = Math.min(0.15, h * 0.15);
            double padZ = Math.min(0.12, d * 0.25);
            aimX = MathHelper.clamp_double(eyeX, box.minX + padX, box.maxX - padX) + offsetX * w * 0.6;
            aimY = MathHelper.clamp_double(eyeY, box.minY + padY, box.maxY - padY) + offsetY * h * 0.4;
            aimZ = MathHelper.clamp_double(eyeZ, box.minZ + padZ, box.maxZ - padZ) + offsetZ * d * 0.6;
        }
        double x = aimX - eyeX;
        double y = aimY - eyeY;
        double z = aimZ - eyeZ;
        return new float[]{
                (float) Math.toDegrees(Math.atan2(z, x)) - 90f,
                MathHelper.clamp_float((float) -Math.toDegrees(Math.atan2(y, Math.hypot(x, z))), -90f, 90f)
        };
    }

    private Entity rayTarget(float yaw, float pitch) {
        Vec3 from = new Vec3(player.posX, player.posY + player.getEyeHeight(), player.posZ);
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch), reach = range.getValue();
        Vec3 to = from.addVector(-Math.sin(y) * Math.cos(p) * reach, -Math.sin(p) * reach, Math.cos(y) * Math.cos(p) * reach);
        MovingObjectPosition block = throughWalls.getValue() ? null : world.rayTraceBlocks(from, to, false, true, false);
        double closest = block == null ? reach * reach : from.squareDistanceTo(block.hitVec);
        Entity hit = null;
        for (Entity entity : world.loadedEntityList) {
            if (entity == player || entity.isDead || !entity.canBeCollidedWith()) continue;
            AxisAlignedBB box = entity.getEntityBoundingBox().expand(
                    entity.getCollisionBorderSize(), entity.getCollisionBorderSize(), entity.getCollisionBorderSize());
            MovingObjectPosition intercept = box.calculateIntercept(from, to);
            double distance = box.isVecInside(from) ? 0
                    : (intercept == null ? Double.POSITIVE_INFINITY : from.squareDistanceTo(intercept.hitVec));
            if (distance < closest) {
                closest = distance;
                hit = entity;
            }
        }
        return hit;
    }

    private void beginBlock() {
        ItemStack held = player.getHeldItem();
        if (!autoBlock.getValue() || held == null || !(held.getItem() instanceof ItemSword)) {
            if (ownsBlock || fakeBlocking) releaseBlock();
            return;
        }
        if (autoBlockMode.is("Fake")) {
            fakeBlocking = true;
            return;
        }
        if (ownsBlock || player.isUsingItem()) return;
        if (autoBlockMode.is("Interact") && target != null && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C02PacketUseEntity(target, C02PacketUseEntity.Action.INTERACT));
        }
        mc.playerController.sendUseItem(player, world, held);
        if (player.getItemInUse() == held) {
            ownsBlock = true;
            blockedStack = held;
            blockedPlayer = player;
            blockedWorld = world;
        }
    }

    private void releaseBlock() {
        fakeBlocking = false;
        boolean release = ownsBlock && mc != null && mc.thePlayer == blockedPlayer && mc.theWorld == blockedWorld
                && mc.playerController != null && blockedPlayer.getItemInUse() == blockedStack;
        EntityPlayerSP owner = blockedPlayer;
        relinquishBlock();
        if (release) mc.playerController.onStoppedUsingItem(owner);
    }

    private void relinquishBlock() {
        ownsBlock = false;
        blockedStack = null;
        blockedPlayer = null;
        blockedWorld = null;
    }

    public EntityLivingBase getTarget() { return target; }

    public EntityLivingBase getBlockTarget() { return blockTarget; }

    public boolean isFakeBlocking() { return fakeBlocking && (target != null || blockTarget != null); }

    public boolean ownsAutomaticBlock(EntityPlayerSP player) {
        return ownsBlock && blockedPlayer == player && blockedWorld == player.worldObj
                && blockedStack != null && player.getItemInUse() == blockedStack;
    }

    public static boolean isHoldingAutomaticBlock(EntityPlayerSP player) {
        if (player == null || cn.sux1ng.client.MeowClient.modManager == null) return false;
        KillAuraMod aura = cn.sux1ng.client.MeowClient.modManager.getByClass(KillAuraMod.class);
        return aura != null && aura.isEnable() && aura.ownsAutomaticBlock(player);
    }

    public static boolean isFakeBlockingNow() {
        if (cn.sux1ng.client.MeowClient.modManager == null) return false;
        KillAuraMod aura = cn.sux1ng.client.MeowClient.modManager.getByClass(KillAuraMod.class);
        return aura != null && aura.isEnable() && aura.isFakeBlocking();
    }
}
