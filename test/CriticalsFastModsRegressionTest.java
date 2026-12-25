import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.events.impl.JumpEvent;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.events.impl.MovementInputEvent;
import cn.sux1ng.client.mod.BlatantPolicy;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.CriticalsMod;
import cn.sux1ng.client.mod.mods.misc.BlatantMod;
import cn.sux1ng.client.mod.mods.misc.TargetMod;
import cn.sux1ng.client.mod.mods.player.FastUseMod;
import cn.sux1ng.client.mod.mods.world.FastBreakMod;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.DataWatcher;
import net.minecraft.entity.Entity;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.entity.player.PlayerCapabilities;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Timer;
import net.minecraft.util.Vec3;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Verifies singleplayer/multiplayer CriticalsMod mechanics, FastUseMod, and FastBreakMod.
 */
public class CriticalsFastModsRegressionTest {
    private static final Unsafe UNSAFE = unsafe();
    private static FixtureMinecraft mc;
    private static FixturePlayer player;
    private static FixtureWorld world;
    private static Connection connection;
    private static ModManager manager;
    private static CriticalsMod criticals;
    private static FastUseMod fastUse;
    private static FastBreakMod fastBreak;
    private static TargetMod targetMod;
    private static int failures;

    public static void main(String[] args) throws Exception {
        Bootstrap.register();

        check("ModManager, BlatantPolicy, and ClientLanguage register FastUse and FastBreak", () -> {
            ModManager loaded = new ModManager();
            MeowClient.modManager = loaded;
            loaded.load();
            FastUseMod fu = loaded.getByClass(FastUseMod.class);
            FastBreakMod fb = loaded.getByClass(FastBreakMod.class);
            require(fu != null && fu.getCategory() == Category.PLAYER, "FastUse missing or wrong category");
            require(fb != null && fb.getCategory() == Category.WORLD, "FastBreak missing or wrong category");
            require(BlatantPolicy.requiresBlatant(fu), "FastUse must require Blatant");
            require(BlatantPolicy.requiresBlatant(fb), "FastBreak must require Blatant");
            ClientLanguage.setChinese(true);
            require("快速使用".equals(ClientLanguage.module(fu)), "FastUse missing Chinese label");
            require("快速挖掘".equals(ClientLanguage.module(fb)), "FastBreak missing Chinese label");
            require(!ClientLanguage.description(fu).isEmpty() && !ClientLanguage.description(fb).isEmpty(), "Missing Chinese descriptions");
            ClientLanguage.setChinese(false);
            require(!ClientLanguage.description(fu).isEmpty() && !ClientLanguage.description(fb).isEmpty(), "Missing English descriptions");
        });

        check("Criticals Packet mode triggers real server-side crit on singleplayer mobs even with default PvP TargetMod and in non-flying Creative", () -> {
            setup();
            require("Packet".equals(criticals.mode.getValue()), "default Criticals mode should be Packet");
            require(targetMod.isEnable() && !targetMod.mobs.getValue(), "TargetMod default should simulate players-only filter");

            EntityZombie zombie = zombie(10, 0.0, 64.0, 2.5);
            player.posX = 0.0;
            player.posY = 64.0;
            player.posZ = 0.0;
            player.onGround = true;
            player.setEntityBoundingBox(new AxisAlignedBB(-0.3, 64.0, -0.3, 0.3, 65.8, 0.3));

            // 1) Survival singleplayer mob attack
            connection.packets.clear();
            player.ticksExisted = 10;
            mc.playerController.attackEntity(player, zombie);
            verifyServerCritSequence(64.0);

            // 2) Creative mode (standing on ground, NOT flying) must ALSO crit
            player.capabilities.isCreativeMode = true;
            player.capabilities.isFlying = false;
            connection.packets.clear();
            player.ticksExisted = 11;
            mc.playerController.attackEntity(player, zombie);
            verifyServerCritSequence(64.0);

            // 3) Creative flying must NOT emit crit packets
            player.capabilities.isFlying = true;
            connection.packets.clear();
            player.ticksExisted = 12;
            mc.playerController.attackEntity(player, zombie);
            require(count(C03PacketPlayer.class) == 0 && count(C02PacketUseEntity.class) == 1,
                    "flying player should not send Criticals packets");

            // 4) AllEntities=false respects TargetMod filter (blocks mobs when mobs=false)
            player.capabilities.isFlying = false;
            criticals.allEntities.setValue(false);
            connection.packets.clear();
            player.ticksExisted = 13;
            mc.playerController.attackEntity(player, zombie);
            require(count(C03PacketPlayer.class) == 0, "AllEntities=false should respect TargetMod mob filter");

            // 5) HurtTime threshold skips when target is still in hurt frames
            criticals.allEntities.setValue(true);
            criticals.hurtTime.setValue(2.0);
            zombie.hurtTime = 5;
            connection.packets.clear();
            player.ticksExisted = 14;
            mc.playerController.attackEntity(player, zombie);
            require(count(C03PacketPlayer.class) == 0, "HurtTime threshold did not suppress crit packets");

            // 6) Low ceiling fallback uses 0.03125 step when 0.0625 collides
            zombie.hurtTime = 0;
            world.ceilingY = 65.85;
            connection.packets.clear();
            player.ticksExisted = 15;
            mc.playerController.attackEntity(player, zombie);
            verifyServerCritSequence(64.0);
            C03PacketPlayer first = (C03PacketPlayer) connection.packets.get(0);
            require(Math.abs(first.getPositionY() - 64.03125) < 1e-6, "expected 0.03125 low-ceiling fallback, got " + first.getPositionY());
        });

        check("Criticals Hop/AutoJump defers click on ground, jumps, and attacks only on airborne falling tick", () -> {
            setup();
            criticals.mode.setValue("Hop");
            EntityZombie zombie = zombie(11, 0.0, 64.0, 2.5);
            player.posX = 0.0;
            player.posY = 64.0;
            player.posZ = 0.0;
            player.onGround = true;
            player.motionY = 0.0;
            player.fallDistance = 0.0F;
            player.ticksExisted = 1;
            player.setEntityBoundingBox(new AxisAlignedBB(-0.3, 64.0, -0.3, 0.3, 65.8, 0.3));
            MovingObjectPosition hit = new MovingObjectPosition(zombie, new Vec3(0.0, 65.0, 2.5));
            mc.objectMouseOver = hit;

            // Left-click while standing on ground must defer
            boolean deferred = CriticalsMod.deferClick(hit);
            require(deferred, "Hop mode should defer ground click");

            // Tick 1 POST while still on ground (before jump executes): MUST NOT attack on the ground!
            connection.packets.clear();
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0.0, 64.0, 0.0, 0.0F, 0.0F, true));
            require(count(C02PacketUseEntity.class) == 0, "Hop attacked immediately on ground before jumping!");

            // MovementInput requests jump
            MovementInput input = new MovementInput();
            EventManager.call(new MovementInputEvent(player, input));
            require(input.jump, "Hop did not set input.jump=true");

            // JumpEvent shortens jump velocity
            player.motionY = 0.42;
            EventManager.call(new JumpEvent(player, player.posX, player.posY, player.posZ));
            require(player.motionY <= 0.2201, "Hop did not shorten jump motionY: " + player.motionY);

            // Ascending tick (airborne, motionY > 0): must keep waiting
            player.ticksExisted = 2;
            player.onGround = false;
            player.posY = 64.22;
            player.motionY = 0.13;
            player.fallDistance = 0.0F;
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0.0, 64.22, 0.0, 0.0F, 0.0F, false));
            require(count(C02PacketUseEntity.class) == 0, "Hop attacked while still ascending!");

            // Falling tick (airborne, motionY < 0, fallDistance > 0, !event.onGround): MUST attack now!
            player.ticksExisted = 4;
            player.onGround = false;
            player.posY = 64.30;
            player.motionY = -0.05;
            player.fallDistance = 0.05F;
            EventManager.call(new MotionEvent(MotionEvent.Type.POST, 0.0, 64.30, 0.0, 0.0F, 0.0F, false));
            require(count(C02PacketUseEntity.class) == 1, "Hop did not commit attack on falling critical tick!");
        });

        check("FastUse Packet, Instant, Bow, Timer modes and sword-block safety", () -> {
            setup();
            fastUse.setEnable(true);
            fastUse.mode.setValue("Packet");
            fastUse.packets.setValue(16.0);
            fastUse.startTick.setValue(1.0);

            // Sword blocking must NEVER be accelerated
            ItemStack sword = new ItemStack(Items.iron_sword);
            player.inventory.mainInventory[0] = sword;
            player.setItemInUse(sword, 72000);
            setUseCount(player, 71995);
            connection.packets.clear();
            fastUse.update();
            require(count(C03PacketPlayer.class) == 0, "FastUse must ignore sword blocking");

            // Food Packet mode: startTick=1 waits on tick 0, then sends 16 + remaining 14 = 30 packets with no overshoot
            ItemStack apple = new ItemStack(Items.apple);
            player.inventory.mainInventory[0] = apple;
            player.setItemInUse(apple, 32);
            connection.packets.clear();
            fastUse.update(); // duration=0 < startTick=1
            require(count(C03PacketPlayer.class) == 0, "FastUse fired before StartTick");

            setUseCount(player, 31); // duration=1, remaining=31
            fastUse.update();
            require(count(C03PacketPlayer.class) == 16, "expected 16 C03 packets on tick 1, got " + count(C03PacketPlayer.class));

            connection.packets.clear();
            setUseCount(player, 30); // remaining = 30 - 16 = 14
            fastUse.update();
            require(count(C03PacketPlayer.class) == 14, "expected 14 remaining C03 packets on tick 2, got " + count(C03PacketPlayer.class));

            connection.packets.clear();
            setUseCount(player, 29); // remaining <= 0
            fastUse.update();
            require(count(C03PacketPlayer.class) == 0, "FastUse overshot C03 packets after completion");

            // Instant mode on Bow (Bow=true)
            player.clearItemInUse();
            fastUse.update();
            fastUse.mode.setValue("Instant");
            fastUse.bow.setValue(true);
            fastUse.startTick.setValue(0.0);
            ItemStack bow = new ItemStack(Items.bow);
            player.inventory.mainInventory[0] = bow;
            player.setItemInUse(bow, 72000);
            connection.packets.clear();
            fastUse.update();
            require(count(C03PacketPlayer.class) == 20, "Instant bow should send 20 charge C03 ticks, got " + count(C03PacketPlayer.class));
            require(countDigging(C07PacketPlayerDigging.Action.RELEASE_USE_ITEM) == 1, "Instant bow should release arrow");

            // Timer mode boosts timer while eating and restores cleanly on stop & disable
            fastUse.mode.setValue("Timer");
            fastUse.timerSpeed.setValue(2.5);
            player.setItemInUse(apple, 32);
            setUseCount(player, 30);
            fastUse.update();
            require(Math.abs(mc.timer.timerSpeed - 2.5F) < 1e-4F, "Timer mode did not boost timerSpeed");
            fastUse.setEnable(false);
            require(Math.abs(mc.timer.timerSpeed - 1.0F) < 1e-4F, "Disabling FastUse did not restore timerSpeed to 1.0");
        });

        check("FastBreak Packet(0.70), Vanilla speed, Instant, NoDelay, Creative and Bedrock safety", () -> {
            setup();
            BlockPos stonePos = new BlockPos(2, 64, 2);
            BlockPos bedrockPos = new BlockPos(3, 64, 2);
            world.setBlock(stonePos, new ConstantHardnessBlock(0.20F).getDefaultState());
            world.setBlock(bedrockPos, Blocks.bedrock.getDefaultState());

            // 1) Packet mode at BreakPercent=0.70 + NoDelay=true:
            // Step=0.20 -> tick1 click(0.0), damage ticks: 0.2, 0.4, 0.6, 0.8 >= 0.70 (breaks in 4 damage ticks instead of 5!)
            fastBreak.setEnable(true);
            fastBreak.mode.setValue("Packet");
            fastBreak.breakPercent.setValue(0.70);
            fastBreak.noDelay.setValue(true);
            connection.packets.clear();
            mc.playerController.clickBlock(stonePos, EnumFacing.UP);
            for (int i = 0; i < 3; i++) {
                mc.playerController.onPlayerDamageBlock(stonePos, EnumFacing.UP);
                require(world.getBlockState(stonePos).getBlock() != Blocks.air, "Packet mode broke block too early on tick " + (i + 1));
            }
            mc.playerController.onPlayerDamageBlock(stonePos, EnumFacing.UP); // 0.80 >= 0.70 -> breaks!
            require(world.getBlockState(stonePos).getBlock() == Blocks.air, "Packet mode did not break block at 0.70 threshold");
            require(countDigging(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK) == 1, "Packet mode missing STOP_DESTROY_BLOCK");
            require(mc.playerController.getBlockHitDelay() == 0, "NoDelay did not clear blockHitDelay");

            // 2) Vanilla mode at Speed=2.0: step=0.20 * 2.0 = 0.40 -> breaks in 3 damage ticks (1.20 >= 1.0)
            world.setBlock(stonePos, new ConstantHardnessBlock(0.20F).getDefaultState());
            fastBreak.mode.setValue("Vanilla");
            fastBreak.speed.setValue(2.0);
            connection.packets.clear();
            mc.playerController.clickBlock(stonePos, EnumFacing.UP);
            mc.playerController.onPlayerDamageBlock(stonePos, EnumFacing.UP);
            mc.playerController.onPlayerDamageBlock(stonePos, EnumFacing.UP);
            require(world.getBlockState(stonePos).getBlock() != Blocks.air, "Vanilla 2x broke too early at 0.80");
            mc.playerController.onPlayerDamageBlock(stonePos, EnumFacing.UP);
            require(world.getBlockState(stonePos).getBlock() == Blocks.air, "Vanilla 2x did not break on 3rd tick");
            require(mc.playerController.getBlockHitDelay() == 0, "Vanilla NoDelay failed");

            // 3) Instant mode breaks stone on first click with START + STOP, but NEVER breaks Bedrock!
            world.setBlock(stonePos, new ConstantHardnessBlock(0.20F).getDefaultState());
            fastBreak.mode.setValue("Instant");
            connection.packets.clear();
            mc.playerController.clickBlock(stonePos, EnumFacing.UP);
            require(world.getBlockState(stonePos).getBlock() == Blocks.air, "Instant mode did not break stone immediately");
            require(countDigging(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK) == 1
                    && countDigging(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK) == 1,
                    "Instant mode must send START + STOP digging packets");

            connection.packets.clear();
            mc.playerController.clickBlock(bedrockPos, EnumFacing.UP);
            mc.playerController.onPlayerDamageBlock(bedrockPos, EnumFacing.UP);
            require(world.getBlockState(bedrockPos).getBlock() == Blocks.bedrock, "Instant mode must NEVER break Bedrock");
            require(countDigging(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK) == 0, "Bedrock must not emit STOP_DESTROY_BLOCK");

            // 4) Creative NoDelay: 0 when enabled, 5 when disabled
            mc.playerController.setGameType(WorldSettings.GameType.CREATIVE);
            world.setBlock(stonePos, new ConstantHardnessBlock(0.20F).getDefaultState());
            mc.playerController.clickBlock(stonePos, EnumFacing.UP);
            require(mc.playerController.getBlockHitDelay() == 0, "Creative NoDelay should leave blockHitDelay == 0");

            fastBreak.setEnable(false);
            world.setBlock(stonePos, new ConstantHardnessBlock(0.20F).getDefaultState());
            mc.playerController.clickBlock(stonePos, EnumFacing.UP);
            require(mc.playerController.getBlockHitDelay() == 5, "Disabling FastBreak should restore vanilla delay 5");
        });

        cleanup();
        if (failures != 0) throw new AssertionError(failures + " Criticals/FastUse/FastBreak checks failed");
        System.out.println("Criticals/FastUse/FastBreak regression checks passed");
    }

    /** Simulates MC 1.8.9 NetHandlerPlayServer.processPlayer + Entity.updateFallState against emitted packets. */
    private static void verifyServerCritSequence(double groundY) {
        int attackIdx = -1;
        for (int i = 0; i < connection.packets.size(); i++) {
            if (connection.packets.get(i) instanceof C02PacketUseEntity) {
                attackIdx = i;
                break;
            }
        }
        require(attackIdx >= 2, "expected >= 2 C04 movement packets before C02 attack, got packets=" + connection.packets.size());
        double serverY = groundY;
        boolean serverOnGround = true;
        float serverFallDistance = 0.0F;
        for (int i = 0; i < attackIdx; i++) {
            Packet<?> pkt = connection.packets.get(i);
            require(pkt instanceof C03PacketPlayer, "unexpected packet before attack: " + pkt.getClass().getSimpleName());
            C03PacketPlayer move = (C03PacketPlayer) pkt;
            require(move.isMoving(), "Criticals packet must carry position (C04)");
            double d7 = serverY;
            serverY = move.getPositionY();
            serverOnGround = move.isOnGround();
            // Exact Entity.updateFallState(posY - d7, onGround) logic from NetHandlerPlayServer.processPlayer line 433:
            double dy = serverY - d7;
            if (serverOnGround) {
                serverFallDistance = 0.0F;
            } else if (dy < 0.0) {
                serverFallDistance = (float) ((double) serverFallDistance - dy);
            }
        }
        require(serverFallDistance > 0.0F && !serverOnGround,
                "server state at C02 would NOT crit: fallDistance=" + serverFallDistance + ", onGround=" + serverOnGround);
        require(serverY > groundY, "final C04 y should stay strictly above ground to avoid collision reset: " + serverY);
    }

    private static void setup() throws Exception {
        cleanup();
        mc = allocate(FixtureMinecraft.class);
        set(Minecraft.class, null, "theMinecraft", mc);
        mc.gameSettings = new GameSettings();
        mc.displayWidth = 854;
        mc.displayHeight = 480;
        mc.timer = new Timer(20.0F);
        mc.inGameHasFocus = true;
        mc.currentScreen = null;
        mc.entityRenderer = allocate(FixtureEntityRenderer.class);
        mc.soundHandler = allocate(FixtureSoundHandler.class);

        world = allocate(FixtureWorld.class);
        world.blocks = new HashMap<>();
        world.border = new WorldBorder();
        world.ceilingY = Double.POSITIVE_INFINITY;
        set(WorldClient.class.getSuperclass(), world, "loadedEntityList", new ArrayList<Entity>());
        set(WorldClient.class.getSuperclass(), world, "isRemote", true);
        mc.theWorld = world;

        player = allocate(FixturePlayer.class);
        player.height = 1.8F;
        player.width = 0.6F;
        player.worldObj = world;
        player.capabilities = new PlayerCapabilities();
        player.inventory = new InventoryPlayer(player);
        player.setEntityBoundingBox(new AxisAlignedBB(-0.3, 64.0, -0.3, 0.3, 65.8, 0.3));
        watcher(player);
        mc.thePlayer = player;
        set(Minecraft.class, mc, "renderViewEntity", player);

        connection = allocate(Connection.class);
        connection.packets = new ArrayList<>();
        set(EntityPlayerSP.class, player, "mc", mc);
        set(EntityPlayerSP.class, player, "sendQueue", connection);
        mc.playerController = new PlayerControllerMP(mc, connection);

        manager = new ModManager();
        MeowClient.modManager = manager;
        BlatantMod blatant = new BlatantMod();
        targetMod = new TargetMod();
        criticals = new CriticalsMod();
        fastUse = new FastUseMod();
        fastBreak = new FastBreakMod();
        manager.getMods().add(blatant);
        manager.getMods().add(targetMod);
        manager.getMods().add(criticals);
        manager.getMods().add(fastUse);
        manager.getMods().add(fastBreak);
        blatant.setEnable(true);
        targetMod.setEnable(true);
        criticals.setEnable(true);
        connection.packets.clear();
    }

    private static void cleanup() {
        if (criticals != null) criticals.setEnable(false);
        if (fastUse != null) fastUse.setEnable(false);
        if (fastBreak != null) fastBreak.setEnable(false);
    }

    private static EntityZombie zombie(int id, double x, double y, double z) throws Exception {
        EntityZombie zmb = allocate(FixtureZombie.class);
        zmb.worldObj = world;
        zmb.posX = zmb.lastTickPosX = x;
        zmb.posY = zmb.lastTickPosY = y;
        zmb.posZ = zmb.lastTickPosZ = z;
        zmb.setEntityBoundingBox(new AxisAlignedBB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.95, z + 0.3));
        set(Entity.class, zmb, "entityId", id);
        watcher(zmb);
        return zmb;
    }

    private static void watcher(Entity entity) throws Exception {
        DataWatcher watcher = new DataWatcher(entity);
        watcher.addObject(0, (byte) 0);
        watcher.addObject(6, 20.0F);
        set(Entity.class, entity, "dataWatcher", watcher);
    }

    private static void setUseCount(EntityPlayerSP p, int count) throws Exception {
        set(net.minecraft.entity.player.EntityPlayer.class, p, "itemInUseCount", count);
    }

    private static int count(Class<?> type) {
        int c = 0;
        for (Packet<?> p : connection.packets) {
            if (type.isInstance(p)) c++;
        }
        return c;
    }

    private static int countDigging(C07PacketPlayerDigging.Action action) {
        int c = 0;
        for (Packet<?> p : connection.packets) {
            if (p instanceof C07PacketPlayerDigging && ((C07PacketPlayerDigging) p).getStatus() == action) c++;
        }
        return c;
    }

    private interface Checked { void run() throws Exception; }
    private static void check(String name, Checked test) {
        try {
            test.run();
            System.out.println("PASS " + name);
        } catch (Throwable failure) {
            failures++;
            System.err.println("FAIL " + name + ": " + failure);
            if (!(failure instanceof AssertionError)) failure.printStackTrace();
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        return type.cast(UNSAFE.allocateInstance(type));
    }

    private static void set(Class<?> type, Object instance, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private static class FixtureMinecraft extends Minecraft {
        SoundHandler soundHandler;
        FixtureMinecraft() { super(null); }
        @Override public SoundHandler getSoundHandler() { return soundHandler; }
        @Override public boolean isUnicode() { return false; }
    }

    private static class FixtureSoundHandler extends SoundHandler {
        FixtureSoundHandler() { super(null, null); }
        @Override public void playSound(ISound sound) {}
    }

    private static class FixtureEntityRenderer extends EntityRenderer {
        FixtureEntityRenderer() { super(null, null); }
        @Override public void getMouseOver(float partialTicks) {}
    }

    private static class FixturePlayer extends EntityPlayerSP {
        FixturePlayer() { super(null, null, null, null); }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSprinting() { return false; }
        @Override public boolean isSneaking() { return false; }
        @Override public boolean isOnLadder() { return false; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean isPotionActive(Potion potion) { return false; }
        @Override public boolean canEntityBeSeen(Entity entityIn) { return true; }
        @Override public void swingItem() {}
        @Override public void attackTargetEntityWithCurrentItem(Entity target) {}
    }

    private static class FixtureZombie extends EntityZombie {
        FixtureZombie() { super(null); }
    }

    private static class Connection extends NetHandlerPlayClient {
        List<Packet<?>> packets;
        Connection() { super(null, null, null, null); }
        @Override public void addToSendQueue(Packet packet) { packets.add(packet); }
    }

    private static class ConstantHardnessBlock extends Block {
        private final float relativeHardness;
        ConstantHardnessBlock(float relativeHardness) {
            super(net.minecraft.block.material.Material.rock);
            this.relativeHardness = relativeHardness;
        }
        @Override
        public float getPlayerRelativeBlockHardness(net.minecraft.entity.player.EntityPlayer playerIn, net.minecraft.world.World worldIn, BlockPos pos) {
            return relativeHardness;
        }
    }

    private static class FixtureWorld extends WorldClient {
        Map<BlockPos, IBlockState> blocks;
        WorldBorder border;
        double ceilingY = Double.POSITIVE_INFINITY;
        FixtureWorld() { super(null, null, 0, null, null); }
        void setBlock(BlockPos pos, IBlockState state) { blocks.put(pos, state); }
        @Override public IBlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.air.getDefaultState()); }
        @Override public boolean setBlockToAir(BlockPos pos) { blocks.put(pos, Blocks.air.getDefaultState()); return true; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public boolean extinguishFire(net.minecraft.entity.player.EntityPlayer player, BlockPos pos, EnumFacing side) { return false; }
        @Override public void playAuxSFX(int p_175718_1_, BlockPos pos, int p_175718_3_) {}
        @Override public void sendBlockBreakProgress(int breakerId, BlockPos pos, int progress) {}
        @Override public List<AxisAlignedBB> getCollidingBoundingBoxes(Entity entityIn, AxisAlignedBB bb) {
            if (bb.maxY > ceilingY) {
                return Collections.singletonList(new AxisAlignedBB(-10, ceilingY, -10, 10, ceilingY + 1.0, 10));
            }
            return Collections.emptyList();
        }
    }
}
