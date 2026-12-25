import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.misc.BlatantMod;
import cn.sux1ng.client.mod.mods.player.AntiVoidMod;
import cn.sux1ng.client.mod.mods.player.ChestStealerMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.DataWatcher;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.entity.player.PlayerCapabilities;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.FoodStats;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * End-to-end verification for:
 * 1. Scaffold flat flush targetY (places at Y=63 when standing at posY=64.0, never Y=62)
 * 2. Scaffold + KillAura simultaneous coexistence without dropping into void or losing combat hits
 * 3. AntiVoid Pullback recovery back to safe solid ground
 * 4. ChestStealer Silent No-UI looting (right-click -> loot all -> C0DPacketCloseWindow with currentScreen == null)
 */
public class GameplayFixesRegressionTest {
    private static final Unsafe UNSAFE = unsafe();
    private static FixtureMinecraft mc;
    private static FixturePlayer player;
    private static FixtureWorld world;
    private static Connection connection;
    private static FixtureController controller;
    private static AtomicLong clock;

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        testScaffoldFlushLevelAndKillAuraCoexistence();
        testAntiVoidPullbackToSolidGround();
        testSilentChestStealerNoGuiLoot();
        System.out.println("PASS GameplayFixesRegressionTest: Scaffold+KillAura coexistence, AntiVoid Pullback & Silent ChestStealer");
    }

    private static void testScaffoldFlushLevelAndKillAuraCoexistence() throws Exception {
        setup();
        ScaffoldMod scaffold = new ScaffoldMod();
        KillAuraMod aura = new KillAuraMod(clock::get, new Random(7));
        MeowClient.modManager.getMods().add(scaffold);
        MeowClient.modManager.getMods().add(aura);

        // Build a flat bridge floor at Y=63 for X=0..1, Z=0; X=2 is AIR over void!
        world.blocks.put(new BlockPos(0, 63, 0), Blocks.stone.getDefaultState());
        world.blocks.put(new BlockPos(1, 63, 0), Blocks.stone.getDefaultState());

        // Player standing at posY=64.0 on the edge over X=2 (air at (2,63,0)) with wool in slot 1, sword in slot 0
        player.posX = 2.2;
        player.posY = 64.0;
        player.posZ = 0.5;
        player.onGround = true;
        player.rotationYaw = -90f; // facing +X
        player.inventory.currentItem = 0;
        player.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        player.inventory.mainInventory[1] = new ItemStack(Blocks.wool, 64);

        // Place an enemy right next to the player within KillAura range!
        Enemy enemy = allocate(Enemy.class);
        enemy.worldObj = world;
        enemy.height = 1.8f;
        enemy.width = 0.6f;
        enemy.posX = enemy.lastTickPosX = 2.2;
        enemy.posY = enemy.lastTickPosY = 64.0;
        enemy.posZ = enemy.lastTickPosZ = 3.0;
        enemy.setEntityBoundingBox(new AxisAlignedBB(1.9, 64.0, 2.7, 2.5, 65.8, 3.3));
        enemy.inventory = new InventoryPlayer(enemy);
        set(Entity.class, enemy, "entityId", 42);
        watcher(enemy);
        world.loadedEntityList.add(enemy);

        aura.fov.setValue(360.0);
        aura.autoBlock.setValue(false);
        aura.maxTurnSpeed.setValue(360.0);
        aura.smoothness.setValue(0.0);
        aura.reactionDelay.setValue(0.0);
        scaffold.mode.setValue("Normal");
        scaffold.setEnable(true);
        aura.setEnable(true);

        // Tick 1: over air at (2,63,0) while enemy is in KillAura range -> Scaffold MUST place at (2,63,0) NOT (2,62,0)!
        stepMotionTick();
        require(world.blocks.containsKey(new BlockPos(2, 63, 0)),
                "Scaffold failed to place flush level block at (2,63,0) while KillAura was active! Placed=" + controller.placedPositions);
        require(!world.blocks.containsKey(new BlockPos(2, 62, 0)),
                "Scaffold placed 1 block TOO LOW at (2,62,0) instead of flush level (2,63,0)!");

        // Subsequent ticks now standing over solid (2,63,0): KillAura must attack freely and restore sword slot (0)!
        for (int i = 0; i < 6; i++) {
            stepMotionTick();
        }
        int attacks = count(C02PacketUseEntity.class);
        require(attacks > 0, "KillAura failed to attack on non-placing ticks while Scaffold was enabled!");
        int lastHeld = lastHeldSlot();
        require(lastHeld == 0 || lastHeld == -1, "KillAura attacked while server held slot was still spoofed to block: " + lastHeld);

        scaffold.setEnable(false);
        aura.setEnable(false);
        System.out.println("PASS Scaffold flush Y=63 placement + simultaneous KillAura coexistence (attacks=" + attacks + ")");
    }

    private static void testAntiVoidPullbackToSolidGround() throws Exception {
        setup();
        AntiVoidMod antiVoid = new AntiVoidMod();
        MeowClient.modManager.getMods().add(antiVoid);
        antiVoid.mode.setValue("Pullback");
        antiVoid.fallDistance.setValue(3.5);
        antiVoid.warn.setValue(false);

        // Solid platform at (0, 63, 0)
        world.blocks.put(new BlockPos(0, 63, 0), Blocks.stone.getDefaultState());
        player.posX = 0.5;
        player.posY = 64.0;
        player.posZ = 0.5;
        player.setEntityBoundingBox(new AxisAlignedBB(0.2, 64.0, 0.2, 0.8, 65.8, 0.8));
        player.onGround = true;

        antiVoid.setEnable(true);
        antiVoid.update(); // records safe ground at (0.5, 64.0, 0.5)

        // Now player falls into the void at X=5 (no blocks anywhere below!)
        player.posX = 5.5;
        player.posY = 59.0;
        player.posZ = 0.5;
        player.setEntityBoundingBox(new AxisAlignedBB(5.2, 59.0, 0.2, 5.8, 60.8, 0.8));
        player.onGround = false;
        player.motionY = -0.6;
        player.fallDistance = 4.2f;
        connection.packets.clear();

        antiVoid.update();
        require(Math.abs(player.posX - 0.5) < 0.5 && Math.abs(player.posY - 64.05) < 0.2,
                "AntiVoid Pullback did not return player to safe ground! pos=(" + player.posX + "," + player.posY + "," + player.posZ + ")");
        require(player.motionY == 0.0 && player.fallDistance == 0.0f,
                "AntiVoid Pullback did not reset velocity/fallDistance");
        require(count(C03PacketPlayer.C04PacketPlayerPosition.class) >= 1,
                "AntiVoid Pullback did not sync safe position packet");
        antiVoid.setEnable(false);
        System.out.println("PASS AntiVoid Pullback returns falling player to safe solid ground");
    }

    private static void testSilentChestStealerNoGuiLoot() throws Exception {
        setup();
        ChestStealerMod stealer = new ChestStealerMod();
        MeowClient.modManager.getMods().add(stealer);
        stealer.silent.setValue(true);
        stealer.delay.setValue(0.0);
        stealer.setEnable(true);

        // 1. Custom plugin GUI menu must NOT be intercepted silently
        InventoryBasic pluginMenu = new InventoryBasic("BedWars Item Shop", true, 27);
        require(!ChestStealerMod.tryInterceptSilentChest(player, pluginMenu),
                "Silent ChestStealer wrongly intercepted a custom plugin menu!");

        // 2. Real chest MUST be intercepted with mc.currentScreen staying null
        InventoryBasic chestInv = new InventoryBasic("Chest", false, 27);
        require(ChestStealerMod.tryInterceptSilentChest(player, chestInv),
                "Silent ChestStealer failed to intercept standard chest!");
        require(mc.currentScreen == null, "Silent ChestStealer opened a visible GuiScreen!");
        require(player.openContainer instanceof ContainerChest, "openContainer was not bound to ContainerChest!");
        player.openContainer.windowId = 7;

        // Simulate S30PacketWindowItems populating loot into chest
        chestInv.setInventorySlotContents(0, new ItemStack(Items.diamond_sword));
        chestInv.setInventorySlotContents(3, new ItemStack(Blocks.wool, 32));
        chestInv.setInventorySlotContents(8, new ItemStack(Items.golden_apple, 2));
        connection.packets.clear();
        controller.windowClicks = 0;

        ChestStealerMod.onWindowItemsLoaded(7);

        require(controller.windowClicks == 3,
                "Expected 3 instant silent shift-clicks, got " + controller.windowClicks);
        require(count(C0DPacketCloseWindow.class) == 1,
                "Silent ChestStealer did not send C0DPacketCloseWindow after looting!");
        require(player.openContainer == player.inventoryContainer,
                "Silent ChestStealer did not restore player.openContainer to inventoryContainer!");
        require(mc.currentScreen == null, "Silent ChestStealer altered mc.currentScreen!");
        stealer.setEnable(false);
        System.out.println("PASS Silent ChestStealer loots all chest items with zero GUI and sends C0DPacketCloseWindow");
    }

    private static void stepMotionTick() {
        clock.addAndGet(50);
        player.ticksExisted++;
        MotionEvent pre = new MotionEvent(MotionEvent.Type.PRE, player.posX, player.posY, player.posZ,
                player.rotationYaw, player.rotationPitch, player.onGround);
        EventManager.call(pre);
        MotionEvent post = new MotionEvent(MotionEvent.Type.POST, pre.x, pre.y, pre.z, pre.yaw, pre.pitch, pre.onGround);
        EventManager.call(post);
    }

    private static void setup() throws Exception {
        if (MeowClient.modManager != null) {
            for (cn.sux1ng.client.mod.Mod m : MeowClient.modManager.getMods()) {
                if (m.isEnable()) m.setEnable(false);
            }
        }
        mc = allocate(FixtureMinecraft.class);
        set(Minecraft.class, null, "theMinecraft", mc);
        mc.gameSettings = new GameSettings();
        mc.inGameHasFocus = true;
        mc.currentScreen = null;
        mc.fontRendererObj = allocate(FixtureFont.class);

        world = allocate(FixtureWorld.class);
        world.blocks = new HashMap<>();
        world.border = new WorldBorder();
        set(WorldClient.class.getSuperclass(), world, "loadedEntityList", new ArrayList<Entity>());
        set(WorldClient.class.getSuperclass(), world, "isRemote", true);
        mc.theWorld = world;

        player = allocate(FixturePlayer.class);
        player.worldObj = world;
        player.width = 0.6f;
        player.height = 1.8f;
        player.capabilities = new PlayerCapabilities();
        player.movementInput = new MovementInput();
        set(net.minecraft.entity.player.EntityPlayer.class, player, "foodStats", new FoodStats());
        player.inventory = new InventoryPlayer(player);
        player.inventoryContainer = new net.minecraft.inventory.ContainerPlayer(player.inventory, true, player);
        player.openContainer = player.inventoryContainer;
        watcher(player);

        connection = allocate(Connection.class);
        connection.packets = new ArrayList<>();
        mc.connection = connection;
        set(EntityPlayerSP.class, player, "mc", mc);
        set(EntityPlayerSP.class, player, "sendQueue", connection);
        mc.thePlayer = player;
        set(Minecraft.class, mc, "renderViewEntity", player);

        controller = new FixtureController(mc, connection);
        mc.playerController = controller;
        clock = new AtomicLong(1000);

        MeowClient.modManager = new ModManager();
        BlatantMod blatant = new BlatantMod();
        MeowClient.modManager.getMods().add(blatant);
        blatant.setEnable(true);
    }

    private static void watcher(Entity entity) throws Exception {
        DataWatcher watcher = new DataWatcher(entity);
        watcher.addObject(0, (byte) 0);
        watcher.addObject(6, 20f);
        set(Entity.class, entity, "dataWatcher", watcher);
    }

    private static int count(Class<?> type) {
        int c = 0;
        for (Packet<?> p : connection.packets) if (type.isInstance(p)) c++;
        return c;
    }

    private static int lastHeldSlot() {
        int slot = -1;
        for (Packet<?> p : connection.packets) {
            if (p instanceof C09PacketHeldItemChange) {
                slot = ((C09PacketHeldItemChange) p).getSlotId();
            }
        }
        return slot;
    }

    private static void require(boolean cond, String msg) { if (!cond) throw new AssertionError(msg); }
    private static <T> T allocate(Class<T> type) throws Exception { return type.cast(UNSAFE.allocateInstance(type)); }
    private static void set(Class<?> type, Object instance, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(instance, value);
    }
    private static Unsafe unsafe() {
        try { Field f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); return (Unsafe) f.get(null); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static class FixtureMinecraft extends Minecraft {
        Connection connection;
        FixtureMinecraft() { super(null); }
        @Override public NetHandlerPlayClient getNetHandler() { return connection; }
        @Override public boolean isUnicode() { return false; }
    }

    private static class FixturePlayer extends EntityPlayerSP {
        FixturePlayer() { super(null, null, null, null); }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isOnLadder() { return false; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean isRiding() { return false; }
        @Override public boolean isPotionActive(Potion potion) { return false; }
        @Override public void swingItem() {}
        @Override public void attackTargetEntityWithCurrentItem(Entity target) {}
        @Override public boolean canPlayerEdit(BlockPos pos, EnumFacing facing, ItemStack stack) { return true; }
    }

    private static class Enemy extends EntityOtherPlayerMP {
        Enemy() { super(null, null); }
        @Override public boolean isSpectator() { return false; }
    }

    private static class FixtureWorld extends WorldClient {
        Map<BlockPos, IBlockState> blocks;
        WorldBorder border;
        FixtureWorld() { super(null, null, 0, null, null); }
        @Override public boolean isBlockLoaded(BlockPos pos) { return true; }
        @Override public boolean isBlockLoaded(BlockPos pos, boolean allowEmpty) { return true; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public IBlockState getBlockState(BlockPos pos) {
            IBlockState s = blocks.get(pos);
            return s != null ? s : Blocks.air.getDefaultState();
        }
        @Override public List<AxisAlignedBB> func_147461_a(AxisAlignedBB bb) {
            List<AxisAlignedBB> out = new ArrayList<>();
            for (Map.Entry<BlockPos, IBlockState> e : blocks.entrySet()) {
                if (e.getValue().getBlock() == Blocks.air) continue;
                BlockPos p = e.getKey();
                AxisAlignedBB blkBox = new AxisAlignedBB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1);
                if (blkBox.intersectsWith(bb)) out.add(blkBox);
            }
            return out;
        }
        @Override public net.minecraft.util.MovingObjectPosition rayTraceBlocks(Vec3 from, Vec3 to, boolean a, boolean b, boolean c) {
            return null;
        }
        @Override public List<Entity> getEntitiesWithinAABBExcludingEntity(Entity e, AxisAlignedBB bb) {
            return Collections.emptyList();
        }
    }

    private static class FixtureController extends PlayerControllerMP {
        int windowClicks;
        final List<BlockPos> placedPositions = new ArrayList<>();
        FixtureController(Minecraft mc, NetHandlerPlayClient net) { super(mc, net); }
        @Override public boolean isSpectator() { return false; }
        @Override public float getBlockReachDistance() { return 4.5f; }
        @Override public boolean onPlayerRightClick(EntityPlayerSP p, WorldClient w, ItemStack stack,
                                                    BlockPos pos, EnumFacing side, Vec3 hitVec) {
            BlockPos target = pos.offset(side);
            world.blocks.put(target, Blocks.wool.getDefaultState());
            placedPositions.add(target);
            return true;
        }
        @Override public ItemStack windowClick(int windowId, int slotId, int mouseButtonClicked, int mode,
                                               net.minecraft.entity.player.EntityPlayer p) {
            windowClicks++;
            if (p.openContainer != null && slotId >= 0 && slotId < p.openContainer.inventorySlots.size()) {
                ItemStack s = p.openContainer.getSlot(slotId).getStack();
                p.openContainer.getSlot(slotId).putStack(null);
                return s;
            }
            return null;
        }
    }

    private static class Connection extends NetHandlerPlayClient {
        List<Packet<?>> packets;
        Connection() { super(null, null, null, null); }
        @Override public void addToSendQueue(Packet packet) { packets.add(packet); }
    }

    private static class FixtureFont extends FontRenderer {
        FixtureFont() { super(null, null, null, false); }
        @Override public int getStringWidth(String text) { return text.length() * 6; }
    }
}
