import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.misc.BlatantMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.DataWatcher;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.*;
import net.minecraft.potion.Potion;
import net.minecraft.util.*;
import org.lwjgl.input.Keyboard;
import sun.misc.Unsafe;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Runs the real walking-player PRE -> movement -> POST pipeline against a packet recorder. */
public class R7CombatRegressionTest {
    private static final Unsafe UNSAFE = unsafe();
    private static FixtureMinecraft mc;
    private static FixturePlayer player;
    private static FixtureWorld world;
    private static Connection connection;
    private static AtomicLong clock;
    private static KillAuraMod aura;
    private static int failures;

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        check("Silent retains its previous motion rotation", () -> {
            setup(); aura.autoBlock.setValue(false); aura.rotMode.setValue("Silent"); aura.maxTurnSpeed.setValue(10.0);
            Target target = target(1, 2.5, 2.5); world.loadedEntityList.add(target);
            tick(); float first = lastLookYaw(); tick(); float second = lastLookYaw();
            require(Math.abs(second) > Math.abs(first) + 0.1, "Silent restarted from the camera each tick: " + first + " -> " + second);
            require(player.rotationYaw == 0 && player.rotationPitch == 0, "Silent changed the camera");
        });
        check("Single keeps a valid target when distances cross", () -> {
            setup(); aura.autoBlock.setValue(false); aura.targetMode.setValue("Single");
            Target first = target(1, 0, 2.5), second = target(2, 0.5, 3);
            world.loadedEntityList.add(first); world.loadedEntityList.add(second);
            tick(); require(aura.getTarget() == first, "initial target was not selected");
            second.posZ = 2; second.setEntityBoundingBox(new AxisAlignedBB(0.2, 0, 1.7, 0.8, 1.8, 2.3));
            tick(); require(aura.getTarget() == first, "Single flickered to the newly nearest entity");
        });
        check("no instant attack before acquiring and aiming", () -> {
            setup(); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3));
            tick(); require(attacks() == 0, "first target acquisition attacked immediately");
        });
        check("None requires the manually aimed target", () -> {
            setup(); aura.autoBlock.setValue(false); aura.rotMode.setValue("None");
            world.loadedEntityList.add(target(1, 2.5, 0));
            for (int i = 0; i < 20; i++) tick();
            require(attacks() == 0, "None attacked a target beside the crosshair");
        });
        check("POST cannot attack without a PRE plan", () -> {
            setup(); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3));
            tick(); connection.packets.clear(); clock.addAndGet(1000);
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0, 0, 0, 0, 0, true));
            require(attacks() == 0, "an unpaired POST attacked a stale target");
        });
        check("no attacks through an intervening block", () -> {
            setup(); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3)); world.wall = true;
            for (int i = 0; i < 25; i++) tick();
            require(attacks() == 0, "a wall did not prevent attacks");
        });
        check("manual sword blocking is not released by Aura", () -> {
            setup(); ItemStack sword = new ItemStack(Items.iron_sword); player.inventory.mainInventory[0] = sword;
            player.setItemInUse(sword, 72000); connection.packets.clear(); aura.setEnable(false);
            require(count(C07PacketPlayerDigging.class) == 0 && player.getItemInUse() == sword,
                    "disabling Aura released a block it did not start");
        });
        for (String mode : new String[]{"Lock", "Smooth", "Silent", "None"}) {
            check(mode + " attacks only after movement and emits one attack per tick", () -> {
                setup(); aura.rotMode.setValue(mode); aura.autoBlock.setValue(false);
                world.loadedEntityList.add(target(1, 0, 3));
                int events[] = {0}; Object listener = new Object() {
                    @cn.sux1ng.client.events.EventTarget public void attack(cn.sux1ng.client.events.impl.AttackEvent event) { events[0]++; }
                };
                EventManager.register(listener);
                try {
                    for (int tick = 0; tick < 80; tick++) {
                        int before = attacks(); tick();
                        require(attacks() - before <= 1, "more than one attack in a tick");
                        if (attacks() > before) {
                            int index = lastIndex(C02PacketUseEntity.class);
                            require(index > 0 && connection.packets.get(index - 1) instanceof C0APacketAnimation,
                                    "attack did not follow a swing");
                            boolean movement = false;
                            for (int i = index - 2; i >= 0; i--) {
                                if (connection.packets.get(i) instanceof C02PacketUseEntity) break;
                                if (connection.packets.get(i) instanceof C03PacketPlayer) { movement = true; break; }
                            }
                            require(movement, "attack did not follow movement submission");
                        }
                        int after = attacks();
                        EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0, 0, 0, lastLookYaw(), player.rotationPitch, true));
                        require(attacks() == after, "duplicate POST attacked again");
                    }
                    require(attacks() >= 25, "mode never finished acquiring/aiming: " + attacks());
                    require(events[0] == attacks(), "attack effects were emitted twice or skipped");
                } finally { EventManager.unregister(listener); }
            });
        }
        check("Switch holds a target before cycling by identity", () -> {
            setup(); aura.rotMode.setValue("Lock"); aura.autoBlock.setValue(false);
            Target first = target(1, 0, 2.5), second = target(2, 0.5, 3); world.loadedEntityList.add(first); world.loadedEntityList.add(second);
            tick(); require(aura.getTarget() == first, "first target missing");
            for (int i = 0; i < 8; i++) { tick(); require(aura.getTarget() == first, "switched on every hit instead of holding the target"); }
            for (int i = 0; i < 6; i++) tick();
            require(aura.getTarget() == second, "Switch did not cycle after a successful attack and dwell time");
        });
        check("block release, swing, attack and later block use standard controller order", () -> {
            setup(); aura.rotMode.setValue("Lock"); world.loadedEntityList.add(target(1, 0, 3));
            player.inventory.mainInventory[0] = new ItemStack(Items.iron_sword);
            for (int i = 0; i < 30; i++) tick();
            require(attacks() > 0 && count(C08PacketPlayerBlockPlacement.class) > 0 && count(C07PacketPlayerDigging.class) > 0, "block cycle did not run");
            int index = lastIndex(C02PacketUseEntity.class);
            require(index >= 2 && connection.packets.get(index - 2) instanceof C07PacketPlayerDigging
                    && connection.packets.get(index - 1) instanceof C0APacketAnimation, "owned block was not released before swinging");
            require(index + 1 == connection.packets.size() || connection.packets.get(index + 1) instanceof C03PacketPlayer,
                    "block was re-entered in the attack tick");
        });
        check("a changed final movement look prevents an off-axis attack", () -> {
            setup(); aura.rotMode.setValue("Lock"); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3));
            for (int i = 0; i < 8; i++) tick(); connection.packets.clear(); clock.addAndGet(200);
            player.ticksExisted++; MotionEvent pre = new MotionEvent(MotionEvent.Type.PRE, 0, 0, 0, 0, 0, true);
            EventManager.call(pre);
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0, 0, 0, 90, 0, true));
            require(attacks() == 0, "attack trusted the planned rather than the submitted look");
        });
        check("manual attacks share the cadence instead of double firing", () -> {
            setup(); aura.rotMode.setValue("None"); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3));
            for (int i = 0; i < 4; i++) tick(); clock.addAndGet(1000); player.ticksExisted++;
            EventManager.call(new MotionEvent(MotionEvent.Type.PRE, 0, 0, 0, 0, 0, true));
            mc.playerController.attackEntity(player, aura.getTarget()); int before = attacks();
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0, 0, 0, 0, 0, true));
            require(attacks() == before, "automatic combat doubled a manual attack");
        });
        check("menus and world changes invalidate prepared attacks", () -> {
            setup(); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3));
            for (int i = 0; i < 6; i++) tick();
            mc.currentScreen = new GuiScreen() {}; aura.render(1);
            require(aura.getTarget() == null, "menu left the old target active");
            mc.currentScreen = null; tick(); connection.packets.clear(); mc.theWorld = allocate(FixtureWorld.class);
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0, 0, 0, 0, 0, true));
            require(attacks() == 0 && aura.getTarget() == null, "world change attacked a stale entity");
        });
        check("duplicate PRE preserves Silent look without accelerating twice", () -> {
            setup(); aura.rotMode.setValue("Silent"); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 2, 2));
            tick(); float yaw = lastLookYaw();
            MotionEvent duplicate = new MotionEvent(MotionEvent.Type.PRE, 0, 0, 0, 0, 0, true);
            EventManager.call(duplicate); require(duplicate.yaw == yaw, "duplicate PRE reset or advanced the rotation");
        });
        check("AutoClicker defers while Aura owns a target", () -> {
            setup(); aura.autoBlock.setValue(false); world.loadedEntityList.add(target(1, 0, 3)); tick();
            cn.sux1ng.client.mod.mods.combat.AutoClickerMod clicker = new cn.sux1ng.client.mod.mods.combat.AutoClickerMod();
            net.minecraft.client.settings.KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), true);
            try { clicker.update(); require(mc.clicks == 0, "AutoClicker issued an extra click"); }
            finally { net.minecraft.client.settings.KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), false); }
        });
        check("aim takes the shortest wrapped path and respects mouse increments", () -> {
            for (String mode : new String[]{"Lock", "Smooth", "Silent"}) {
                cn.sux1ng.client.combat.AimMotion aim = new cn.sux1ng.client.combat.AimMotion();
                float[] result = aim.turn(mode, 179, 0, -179, 0, 45, 15, 0.5f);
                require(result[0] > 179 && result[0] < 182, "rotation crossed the long side of 180 degrees");
                float counts = (result[0] - 179) / 0.15f;
                require(Math.abs(counts - Math.round(counts)) < 0.001, "rotation ignored mouse sensitivity increments");
            }
        });
        check("all turning modes remain bounded while targets change", () -> {
            for (String mode : new String[]{"Lock", "Smooth", "Silent"}) {
                cn.sux1ng.client.combat.AimMotion aim = new cn.sux1ng.client.combat.AimMotion();
                float yaw = 0, pitch = 0;
                for (int tick = 0; tick < 100; tick++) {
                    float destinationYaw = (float)Math.sin(tick * 0.3) * 175, destinationPitch = (float)Math.cos(tick * 0.4) * 89;
                    float[] next = aim.turn(mode, mode.equals("Silent") ? 0 : yaw, mode.equals("Silent") ? 0 : pitch,
                            destinationYaw, destinationPitch, 20, 15, 0.5f);
                    require(Math.hypot(next[0] - yaw, next[1] - pitch) <= 20.25, "rotation exceeded its configured speed");
                    require(next[1] >= -90 && next[1] <= 90, "pitch exceeded the player's range");
                    yaw = next[0]; pitch = next[1];
                }
            }
        });
        check("click interval is held instead of redrawn while waiting", () -> {
            CountingRandom random = new CountingRandom(); cn.sux1ng.client.combat.AttackRhythm rhythm = new cn.sux1ng.client.combat.AttackRhythm(random);
            rhythm.configure(10, 13); rhythm.acquire(1000, 150); rhythm.aligned(true, 1000); int samples = random.calls;
            for (int tick = 0; tick < 3; tick++) { rhythm.aligned(true, 1000 + tick * 50); rhythm.ready(1000 + tick * 50, tick); }
            require(random.calls == samples, "waiting resampled the click interval");
        });
        check("cadence averages the configured rate and avoids catch-up bursts", () -> {
            cn.sux1ng.client.combat.AttackRhythm rhythm = new cn.sux1ng.client.combat.AttackRhythm(new Random(19));
            rhythm.configure(13, 10); rhythm.acquire(0, 0); rhythm.aligned(true, 0);
            int count = 0; Set<Long> gaps = new HashSet<>(); long previous = 0;
            for (int tick = 1; tick <= 200; tick++) {
                long now = tick * 50; rhythm.aligned(true, now);
                if (rhythm.ready(now, tick)) {
                    if (count > 0) gaps.add(now - previous); previous = now; count++; rhythm.attacked(now, tick);
                    require(!rhythm.ready(now, tick), "one deadline was consumed twice");
                }
            }
            require(count >= 95 && count <= 135 && gaps.size() > 1, "cadence remained mechanically fixed or out of range: " + count + "/" + gaps);
            rhythm.attacked(30000, 201); require(!rhythm.ready(30000, 202), "lag left an immediately overdue attack");
        });
        check("AutoBlock off releases only the owned use action", () -> {
            setup(); aura.rotMode.setValue("Lock"); world.loadedEntityList.add(target(1, 0, 3)); player.inventory.mainInventory[0] = new ItemStack(Items.iron_sword);
            for (int i = 0; i < 20 && !player.isUsingItem(); i++) tick();
            require(player.isUsingItem(), "automatic block did not enter use state");
            aura.autoBlock.setValue(false); connection.packets.clear(); tick();
            require(!player.isUsingItem() && count(C07PacketPlayerDigging.class) == 1, "owned block was not cleanly released");
        });
        check("BlockRange starts holding sword block before target enters attack Range and releases cleanly", () -> {
            setup();
            aura.range.setValue(3.6);
            aura.blockRange.setValue(6.0);
            aura.autoBlock.setValue(true);
            aura.autoBlockMode.setValue("Vanilla");
            Target approaching = target(1, 0, 5.0);
            world.loadedEntityList.add(approaching);
            player.inventory.mainInventory[0] = new ItemStack(Items.iron_sword);
            for (int i = 0; i < 5; i++) tick();
            require(attacks() == 0, "BlockRange attacked target outside attack Range: " + attacks());
            require(aura.getTarget() == null && aura.getBlockTarget() == approaching, "expected proactive blockTarget without attack target");
            require(player.isUsingItem() && aura.ownsAutomaticBlock(player) && KillAuraMod.isHoldingAutomaticBlock(player),
                    "proactive BlockRange did not hold automatic sword block");
            require(count(C08PacketPlayerBlockPlacement.class) == 1, "proactive block should hold steadily instead of spamming C08");
            // Move enemy out of BlockRange -> must release sword block cleanly
            approaching.posZ = 8.5;
            approaching.setEntityBoundingBox(new AxisAlignedBB(-0.3, 0, 8.2, 0.3, 1.8, 8.8));
            connection.packets.clear();
            tick();
            require(!player.isUsingItem() && !aura.ownsAutomaticBlock(player) && count(C07PacketPlayerDigging.class) == 1,
                    "leaving BlockRange did not cleanly release sword block");
        });
        check("BlockRange respects walls and supports Fake AutoBlock mode", () -> {
            setup();
            aura.range.setValue(3.6);
            aura.blockRange.setValue(6.0);
            aura.autoBlock.setValue(true);
            aura.throughWalls.setValue(false);
            world.wall = true;
            Target behindWall = target(1, 0, 5.0);
            world.loadedEntityList.add(behindWall);
            player.inventory.mainInventory[0] = new ItemStack(Items.iron_sword);
            for (int i = 0; i < 4; i++) tick();
            require(!player.isUsingItem() && !aura.isFakeBlocking(), "BlockRange blocked through a solid wall");

            world.wall = false;
            aura.autoBlockMode.setValue("Fake");
            connection.packets.clear();
            for (int i = 0; i < 4; i++) tick();
            require(aura.isFakeBlocking() && KillAuraMod.isFakeBlockingNow(), "Fake AutoBlock did not activate inside BlockRange");
            require(count(C08PacketPlayerBlockPlacement.class) == 0, "Fake AutoBlock should not send C08 placement packets");
        });
        check("NeoRaven AnimationsMod styles, slowDown swing duration, and local block-swing restart", () -> {
            setup();
            cn.sux1ng.client.mod.mods.render.AnimationsMod anim = new cn.sux1ng.client.mod.mods.render.AnimationsMod();
            MeowClient.modManager.getMods().add(anim);
            anim.setEnable(true);
            require("Slide".equals(anim.mode.getValue()), "default NeoRaven animation mode must be Slide");
            require(anim.mode.getModes().length == 7, "expected all 7 NeoRaven block styles");
            require(anim.equipArg(0.4f) == 0.0f && anim.swingArg(0.5f) == 0.0f, "Slide equip/swing args mismatch");
            anim.mode.setValue("1.7");
            require(Math.abs(anim.equipArg(0.5f) - 0.2f) < 1e-5f && anim.swingArg(0.5f) == 0.5f, "1.7 equip/swing args mismatch");
            anim.mode.setValue("Exhibition");
            require(Math.abs(anim.equipArg(0.5f) - 0.25f) < 1e-5f && anim.swingArg(0.5f) == 0.0f, "Exhibition equip/swing args mismatch");
            anim.mode.setValue("Wingy");
            require(Math.abs(anim.equipArg(0.5f) - 0.5f) < 1e-5f && anim.swingArg(0.5f) == 0.5f, "Wingy equip/swing args mismatch");

            anim.slowDown.setValue(false);
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveSwingDuration(player, 6) == 6, "vanilla swing duration should stay 6");
            anim.slowDown.setValue(true);
            anim.slowStrength.setValue(6.0);
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveSwingDuration(player, 6) == 16, "slowDown swing duration must equal 10 + slowStrength");

            ItemStack sword = new ItemStack(Items.iron_sword);
            player.inventory.mainInventory[0] = sword;
            player.setItemInUse(sword, 72000);
            player.isSwingInProgress = false;
            player.swingProgressInt = 0;
            connection.packets.clear();
            cn.sux1ng.client.mod.mods.render.AnimationsMod.swingWhileBlocking(mc);
            require(player.isSwingInProgress && player.swingProgressInt == -1, "swingWhileBlocking did not restart local swing");
            require(count(C0APacketAnimation.class) == 0, "swingWhileBlocking must stay purely local and send no packets");

            // 1.7 HitColor (Classic1.7, Custom, Theme, Rainbow, HitFade, ArmorHitColor) & 1.7 PvP feel checks
            require(anim.hitColor.getValue() && anim.armorHitColor.getValue(), "HitColor & ArmorHitColor should default enabled");
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.isArmorHitColorActive(), "ArmorHitColor must be active when enabled");
            float[] classicRgba = cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveHitColor(player, 0f);
            require(classicRgba[0] > 0.95f && classicRgba[1] < 0.2f && classicRgba[3] > 0.35f, "Classic1.7 HitColor should be vivid crimson");
            anim.hitColorMode.setValue("Custom");
            anim.hitColorRgb.setColor(new java.awt.Color(40, 200, 255));
            anim.hitAlpha.setValue(0.60);
            anim.hitFade.setValue(false);
            float[] customRgba = cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveHitColor(player, 0f);
            float fullAlpha = customRgba[3];
            require(Math.abs(customRgba[0] - 40f / 255f) < 0.02f && Math.abs(customRgba[2] - 1.0f) < 0.02f
                    && Math.abs(fullAlpha - 0.60f) < 0.01f, "Custom HitColor RGB/alpha mismatch");
            anim.hitFade.setValue(true);
            player.maxHurtTime = 10;
            player.hurtTime = 2;
            float[] fadedRgba = cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveHitColor(player, 0f);
            require(fadedRgba[3] < fullAlpha * 0.5f, "HitFade must decay alpha as hurtTime decreases");

            // PunchWhileUsing on food (eating) stays client-local with zero packets
            ItemStack apple = new ItemStack(Items.apple);
            player.setItemInUse(apple, 32);
            player.isSwingInProgress = false;
            player.swingProgressInt = 0;
            connection.packets.clear();
            anim.punchWhileUsing.setValue(true);
            cn.sux1ng.client.mod.mods.render.AnimationsMod.swingWhileBlocking(mc);
            require(player.isSwingInProgress && player.swingProgressInt == -1, "PunchWhileUsing should allow client-local swing while eating");
            require(count(C0APacketAnimation.class) == 0, "PunchWhileUsing must never send C0A packets");

            // SmoothSneak eases smoothly between standing 1.62 and crouching 1.54
            cn.sux1ng.client.mod.mods.render.AnimationsMod.resetSmoothSneakState();
            float standEye = cn.sux1ng.client.mod.mods.render.AnimationsMod.smoothEyeHeight(player, 1.62f);
            require(Math.abs(standEye - 1.62f) < 1e-4f, "Initial smoothEyeHeight must snap to current eye height");
            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
            float midEye = cn.sux1ng.client.mod.mods.render.AnimationsMod.smoothEyeHeight(player, 1.54f);
            require(midEye < 1.62f && midEye > 1.54f, "SmoothSneak should ease smoothly between 1.62 and 1.54, got " + midEye);

            // HurtCamScale, NoHeartFlash, NoEquipReset, OldThirdPersonBlock
            anim.hurtCamScale.setValue(0.0);
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.hurtCameraScale() == 0.0f, "HurtCamScale 0.0 must disable hurt tilt");
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.isNoHeartFlashActive(), "NoHeartFlash should default active");
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.isOldThirdPersonBlockActive(), "OldThirdPersonBlock should default active");
            require(!cn.sux1ng.client.mod.mods.render.AnimationsMod.isNoEquipResetActive(), "NoEquipReset should default false");
            anim.noEquipReset.setValue(true);
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.isNoEquipResetActive(), "NoEquipReset toggle failed");
            anim.setEnable(false);
            require(!cn.sux1ng.client.mod.mods.render.AnimationsMod.isArmorHitColorActive(), "Disabled Animations must disable ArmorHitColor");
            require(cn.sux1ng.client.mod.mods.render.AnimationsMod.hurtCameraScale() == 1.0f, "Disabled Animations must restore vanilla hurtCamScale=1.0");
            float[] vanillaOff = cn.sux1ng.client.mod.mods.render.AnimationsMod.resolveHitColor(player, 0f);
            require(vanillaOff[0] == 1.0f && vanillaOff[1] == 0.0f && Math.abs(vanillaOff[3] - 0.3f) < 1e-5f,
                    "Disabled Animations must restore vanilla hurt color");
        });
        if (aura != null) aura.setEnable(false);
        if (failures != 0) throw new AssertionError(failures + " R7 combat checks failed");
        System.out.println("R7 combat checks passed");
    }

    private static void setup() throws Exception {
        if (aura != null) aura.setEnable(false);
        mc = allocate(FixtureMinecraft.class); set(Minecraft.class, null, "theMinecraft", mc);
        mc.gameSettings = new GameSettings(); mc.displayWidth = 854; mc.displayHeight = 480; mc.inGameHasFocus = true;
        mc.fontRendererObj = allocate(FixtureFont.class);
        world = allocate(FixtureWorld.class); set(WorldClient.class.getSuperclass(), world, "loadedEntityList", new ArrayList<Entity>());
        set(WorldClient.class.getSuperclass(), world, "isRemote", true); mc.theWorld = world;
        player = allocate(FixturePlayer.class); player.height = 1.8f; player.width = 0.6f; player.worldObj = world;
        player.inventory = new InventoryPlayer(player); player.setEntityBoundingBox(new AxisAlignedBB(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        watcher(player); mc.thePlayer = player; set(Minecraft.class, mc, "renderViewEntity", player);
        connection = allocate(Connection.class); connection.packets = new ArrayList<>(); mc.connection = connection;
        set(EntityPlayerSP.class, player, "mc", mc); set(EntityPlayerSP.class, player, "sendQueue", connection);
        mc.playerController = new PlayerControllerMP(mc, connection);
        clock = new AtomicLong(1000);
        try { aura = KillAuraMod.class.getConstructor(java.util.function.LongSupplier.class, Random.class).newInstance((java.util.function.LongSupplier)clock::get, new Random(42)); }
        catch (NoSuchMethodException original) { aura = new KillAuraMod(); }
        ModManager manager = new ModManager(); MeowClient.modManager = manager;
        BlatantMod blatant = new BlatantMod(); manager.getMods().add(blatant); manager.getMods().add(aura);
        blatant.setEnable(true); aura.setEnable(true); connection.packets.clear();
        aura.fov.setValue(360.0);
    }
    private static Target target(int id, double x, double z) throws Exception {
        Target target = allocate(Target.class); target.worldObj = world; target.height = 1.8f; target.width = 0.6f;
        target.posX = target.lastTickPosX = x; target.posZ = target.lastTickPosZ = z;
        target.setEntityBoundingBox(new AxisAlignedBB(x - 0.3, 0, z - 0.3, x + 0.3, 1.8, z + 0.3));
        target.inventory = new InventoryPlayer(target); set(Entity.class, target, "entityId", id); watcher(target); return target;
    }
    private static void watcher(Entity entity) throws Exception {
        DataWatcher watcher = new DataWatcher(entity); watcher.addObject(0, (byte)0); watcher.addObject(6, 20f);
        set(Entity.class, entity, "dataWatcher", watcher);
    }
    private static void tick() { clock.addAndGet(50); player.ticksExisted++; player.onUpdateWalkingPlayer(); }
    private static int attacks() { return count(C02PacketUseEntity.class); }
    private static int lastIndex(Class<?> type) { for (int i = connection.packets.size() - 1; i >= 0; i--) if (type.isInstance(connection.packets.get(i))) return i; return -1; }
    private static int count(Class<?> type) { int count = 0; for (Packet packet : connection.packets) if (type.isInstance(packet)) count++; return count; }
    private static float lastLookYaw() {
        float yaw = 0; for (Packet packet : connection.packets) if (packet instanceof C03PacketPlayer && ((C03PacketPlayer)packet).getRotating()) yaw = ((C03PacketPlayer)packet).getYaw();
        return yaw;
    }
    private interface Checked { void run() throws Exception; }
    private static void check(String name, Checked test) { try { test.run(); System.out.println("PASS " + name); } catch (Throwable failure) { failures++; System.err.println("FAIL " + name + ": " + failure); if (!(failure instanceof AssertionError)) failure.printStackTrace(); } }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static <T> T allocate(Class<T> type) throws Exception { return type.cast(UNSAFE.allocateInstance(type)); }
    private static void set(Class<?> type, Object instance, String name, Object value) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(instance, value); }
    private static Unsafe unsafe() { try { Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe)field.get(null); } catch (Exception failure) { throw new RuntimeException(failure); } }
    private static class FixtureMinecraft extends Minecraft {
        Connection connection; int clicks; FixtureMinecraft() { super(null); }
        @Override public NetHandlerPlayClient getNetHandler() { return connection; }
        @Override public boolean isUnicode() { return false; }
        @Override public void clickMouse() { clicks++; }
    }
    private static class FixturePlayer extends EntityPlayerSP {
        FixturePlayer() { super(null, null, null, null); }
        @Override public boolean isSprinting() { return false; }
        @Override public boolean isSneaking() { return false; }
        @Override public boolean isPotionActive(Potion potion) { return false; }
        @Override public void attackTargetEntityWithCurrentItem(Entity target) {}
    }
    private static class Target extends EntityOtherPlayerMP {
        Target() { super(null, null); }
        @Override public boolean isSpectator() { return false; }
    }
    private static class Connection extends NetHandlerPlayClient {
        List<Packet> packets; Connection() { super(null, null, null, null); }
        @Override public void addToSendQueue(Packet packet) { packets.add(packet); }
    }
    private static class FixtureFont extends FontRenderer {
        FixtureFont() { super(null, null, null, false); }
        @Override public int getStringWidth(String text) { return text.length() * 6; }
    }
    private static class FixtureWorld extends WorldClient {
        boolean wall; FixtureWorld() { super(null, null, 0, null, null); }
        @Override public MovingObjectPosition rayTraceBlocks(Vec3 from, Vec3 to) { return rayTraceBlocks(from, to, false, true, false); }
        @Override public MovingObjectPosition rayTraceBlocks(Vec3 from, Vec3 to, boolean liquid, boolean noBox, boolean last) {
            return wall ? new MovingObjectPosition(from.addVector((to.xCoord - from.xCoord) * 0.2, 0, (to.zCoord - from.zCoord) * 0.2), EnumFacing.NORTH, new BlockPos(0, 1, 1)) : null;
        }
    }
    private static class CountingRandom extends Random {
        int calls;
        @Override public double nextDouble() { calls++; return 0.5; }
    }
}
