import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.init.Blocks;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S01PacketJoinGame;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S0CPacketSpawnPlayer;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkPrimer;

import java.io.File;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Runs real client rendering through a synthetic five-player multiplayer lobby. */
public final class VulkanDeviceLossSmokeTest {
    public static void main(String[] args) {
        String gameDir = System.getProperty("meow.test.gameDir");
        if (gameDir == null || !new File(gameDir).isDirectory()) {
            throw new IllegalArgumentException("Set -Dmeow.test.gameDir to a disposable game directory");
        }
        Thread driver = new Thread(VulkanDeviceLossSmokeTest::drive, "VulkanDeviceLossSmokeDriver");
        driver.setDaemon(true);
        driver.start();
        Start.main(new String[] {"--gameDir", gameDir, "--width", "1280", "--height", "720"});
    }

    private static void drive() {
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
            while (Minecraft.getMinecraft() == null || !(Minecraft.getMinecraft().currentScreen instanceof GuiMainMenu)
                    || !VkEngine.get().isReady()) {
                if (System.nanoTime() > deadline) throw new AssertionError("Main menu timed out");
                Thread.sleep(50);
            }
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> joinLobby(mc)).get(20, TimeUnit.SECONDS);
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
            while (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) {
                if (System.nanoTime() > deadline) throw new AssertionError("World load timed out");
                Thread.sleep(50);
            }
            VkEngine engine = VkEngine.get();
            long initialFrames = mc.addScheduledTask(() -> engine.ctx.frameCounter).get(5, TimeUnit.SECONDS);
            long previous = initialFrames;
            for (int i = 0; i < 5; i++) {
                if ((i == 1 || i == 3) && Boolean.getBoolean("meow.test.rejoin")) {
                    // Recreate sky textures and give the driver an opportunity to recycle handles.
                    mc.addScheduledTask(() -> {
                        mc.loadWorld(null);
                        mc.displayGuiScreen(new GuiMainMenu());
                        mc.refreshResources();
                    }).get(45, TimeUnit.SECONDS);
                    Thread.sleep(500);
                    mc.addScheduledTask(() -> joinLobby(mc)).get(20, TimeUnit.SECONDS);
                    previous = mc.addScheduledTask(() -> engine.ctx.frameCounter).get(5, TimeUnit.SECONDS);
                }
                Thread.sleep(3000);
                final int sample = i;
                long[] stats = mc.addScheduledTask(() -> {
                    if (mc.isSingleplayer() || mc.theWorld.playerEntities.size() != 5
                            || mc.theWorld.getChunkProvider().getLoadedChunkCount() != 121) {
                        throw new AssertionError("Multiplayer lobby did not stay loaded");
                    }
                    if (sample == 2) engine.resize(mc.displayWidth, mc.displayHeight);
                    if (engine.ctx.renderFinishedSemaphores.length != engine.ctx.swapchainImages.length) {
                        throw new AssertionError("Present semaphores do not cover the swapchain");
                    }
                    System.out.println("World check: " + mc.theWorld.getChunkProvider().makeString()
                            + ", players=" + mc.theWorld.playerEntities.size()
                            + ", shadows=" + VkShaderPackManager.get().isRealShadowsActive()
                            + ", chunk draws=" + engine.lastFrameChunkDraws);
                    return new long[] {engine.lastFrameChunkDraws, engine.ctx.frameCounter};
                }).get(5, TimeUnit.SECONDS);
                if (stats[0] <= 0) throw new AssertionError("No visible terrain was drawn");
                long current = stats[1];
                if (current <= previous) throw new AssertionError("Frame submission stalled");
                previous = current;
            }
            long renderedFrames = previous - initialFrames;
            System.out.println("PASS VulkanDeviceLossSmokeTest: " + renderedFrames + " submissions");
            mc.addScheduledTask(mc::shutdown);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(2);
        }
    }

    private static void joinLobby(Minecraft mc) {
        // No channel or server connection. All outbound traffic stays inside this test.
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND) {
            @Override public void sendPacket(Packet packet) {}
        };
        GameProfile self = mc.getSession().getProfile();
        NetHandlerPlayClient handler = new NetHandlerPlayClient(mc, null, network, self);
        WorldSettings.GameType mode = WorldSettings.GameType.ADVENTURE;
        handler.handleJoinGame(new S01PacketJoinGame(100, mode, false, 0, EnumDifficulty.NORMAL, 20, WorldType.FLAT, false));
        mc.theWorld.setWorldTime(20501);
        ChunkPrimer floor = new ChunkPrimer();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) floor.setBlockState(x, 85, z, Blocks.stone.getDefaultState());
        }
        for (int x = -3; x <= 7; x++) {
            for (int z = -4; z <= 6; z++) {
                Chunk chunk = new Chunk(mc.theWorld, floor, x, z);
                chunk.generateSkylightMap();
                handler.handleChunkData(new S21PacketChunkData(chunk, true, 0xffff));
            }
        }
        handler.handlePlayerPosLook(new S08PacketPlayerPosLook(44.5, 86, 25.2, 0, 0, Collections.emptySet()));
        S38PacketPlayerListItem players = new S38PacketPlayerListItem(S38PacketPlayerListItem.Action.ADD_PLAYER);
        players.func_179767_a().add(players.new AddPlayerData(self, 20, mode, null));
        EntityOtherPlayerMP[] others = new EntityOtherPlayerMP[4];
        for (int i = 0; i < others.length; i++) {
            GameProfile profile = new GameProfile(new UUID(0, i + 1), "LobbyPlayer" + i);
            players.func_179767_a().add(players.new AddPlayerData(profile, 20, mode, null));
            others[i] = new EntityOtherPlayerMP(mc.theWorld, profile);
            others[i].setEntityId(101 + i);
            others[i].setPositionAndRotation(43 + i, 86, 28 + i, 180, 0);
        }
        handler.handlePlayerListItem(players);
        for (EntityOtherPlayerMP other : others) handler.handleSpawnPlayer(new S0CPacketSpawnPlayer(other));
    }
}
