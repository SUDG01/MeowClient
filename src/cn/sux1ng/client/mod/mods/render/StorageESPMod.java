package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.Render3D;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.BlockBed;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityDispenser;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * NeoRaven Storage & Bed ESP: highlights Chests, Ender Chests, Furnaces/Hoppers, and Beds
 * through terrain using batched volumetric glow boxes and optional native Vulkan 3D silhouette outline glow.
 */
public final class StorageESPMod extends Mod {
    private static final long START_NANOS = System.nanoTime();

    public final BooleanValue chests = new BooleanValue("Chests", true);
    public final BooleanValue enderChests = new BooleanValue("EnderChests", true);
    public final BooleanValue utilityBlocks = new BooleanValue("Furnaces", false);
    public final BooleanValue beds = new BooleanValue("Beds", true);
    public final BooleanValue themeColor = new BooleanValue("ThemeColor", false);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue glowWidth = new NumberValue("GlowWidth", 2.0, 0.8, 5.0, 0.2)
            .setVisibility(() -> outlineGlow.getValue());
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.15, 0.3, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue());
    public final NumberValue range = new NumberValue("Range", 64, 16, 128, 8);
    public final NumberValue bedRange = new NumberValue("BedRange", 32, 8, 64, 4)
            .setVisibility(() -> beds.getValue());

    private final List<BlockPos> cachedBeds = new ArrayList<>();
    private int lastBedScanTick = Integer.MIN_VALUE;

    public StorageESPMod() {
        super("StorageESP", Category.RENDER);
        addValues(chests, enderChests, utilityBlocks, beds, themeColor, outlineGlow, glowWidth, glowStrength, range, bedRange);
    }

    @Override
    public void disable() {
        cachedBeds.clear();
        lastBedScanTick = Integer.MIN_VALUE;
    }

    @Override
    public void update() {
        if (!beds.getValue() || mc == null || mc.thePlayer == null || mc.theWorld == null) {
            cachedBeds.clear();
            return;
        }
        // Scan for beds every 10 ticks (~0.5s) to keep frame times zero-overhead
        if (Math.abs(mc.thePlayer.ticksExisted - lastBedScanTick) < 10) return;
        lastBedScanTick = mc.thePlayer.ticksExisted;
        cachedBeds.clear();
        int r = bedRange.getValue().intValue();
        int px = (int) Math.floor(mc.thePlayer.posX);
        int py = (int) Math.floor(mc.thePlayer.posY);
        int pz = (int) Math.floor(mc.thePlayer.posZ);
        int minY = Math.max(0, py - Math.min(r, 20));
        int maxY = Math.min(255, py + Math.min(r, 20));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = px - r; x <= px + r; x++) {
            for (int z = pz - r; z <= pz + r; z++) {
                for (int y = minY; y <= maxY; y++) {
                    cursor.func_181079_c(x, y, z);
                    IBlockState state = mc.theWorld.getBlockState(cursor);
                    if (state.getBlock() instanceof BlockBed) {
                        cachedBeds.add(new BlockPos(x, y, z));
                        if (cachedBeds.size() >= 64) return;
                    }
                }
            }
        }
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        RenderManager rm = mc.getRenderManager();
        double maxR = range.getValue();
        double maxRSq = maxR * maxR;
        boolean useGlow = outlineGlow.getValue();

        List<TileEntity> glowChests = useGlow ? new ArrayList<TileEntity>() : null;
        List<Color> glowChestColors = useGlow ? new ArrayList<Color>() : null;
        List<AxisAlignedBB> glowBoxes = useGlow ? new ArrayList<AxisAlignedBB>() : null;
        List<Color> glowBoxColors = useGlow ? new ArrayList<Color>() : null;
        float boxMul = useGlow ? 0.52f : 1.0f;

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            for (TileEntity te : mc.theWorld.loadedTileEntityList) {
                BlockPos pos = te.getPos();
                double distSq = mc.thePlayer.getDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                if (distSq > maxRSq) continue;

                Color top;
                Color bot;
                AxisAlignedBB bb;
                boolean isRealChestModel = false;
                if (te instanceof TileEntityChest && chests.getValue()) {
                    TileEntityChest chest = (TileEntityChest) te;
                    boolean trapped = chest.getChestType() == 1;
                    top = themeColor.getValue()
                            ? MeowTheme.effect(new Color(255, 198, 108), true, 0.0)
                            : (trapped ? new Color(255, 118, 132) : new Color(255, 198, 108));
                    bot = themeColor.getValue() ? MeowTheme.effect(top, true, 1.8) : top.darker();
                    bb = new AxisAlignedBB(
                            pos.getX() + 0.0625 - rm.renderPosX, pos.getY() - rm.renderPosY, pos.getZ() + 0.0625 - rm.renderPosZ,
                            pos.getX() + 0.9375 - rm.renderPosX, pos.getY() + 0.875 - rm.renderPosY, pos.getZ() + 0.9375 - rm.renderPosZ);
                    isRealChestModel = true;
                } else if (te instanceof TileEntityEnderChest && enderChests.getValue()) {
                    top = themeColor.getValue() ? MeowTheme.effect(new Color(188, 132, 255), true, 1.2) : new Color(188, 132, 255);
                    bot = new Color(128, 86, 214);
                    bb = new AxisAlignedBB(
                            pos.getX() + 0.0625 - rm.renderPosX, pos.getY() - rm.renderPosY, pos.getZ() + 0.0625 - rm.renderPosZ,
                            pos.getX() + 0.9375 - rm.renderPosX, pos.getY() + 0.875 - rm.renderPosY, pos.getZ() + 0.9375 - rm.renderPosZ);
                    isRealChestModel = true;
                } else if (utilityBlocks.getValue()
                        && (te instanceof TileEntityFurnace || te instanceof TileEntityHopper || te instanceof TileEntityDispenser)) {
                    top = new Color(142, 206, 255);
                    bot = new Color(96, 152, 218);
                    bb = new AxisAlignedBB(
                            pos.getX() - rm.renderPosX, pos.getY() - rm.renderPosY, pos.getZ() - rm.renderPosZ,
                            pos.getX() + 1.0 - rm.renderPosX, pos.getY() + 1.0 - rm.renderPosY, pos.getZ() + 1.0 - rm.renderPosZ);
                } else {
                    continue;
                }
                if (useGlow) {
                    if (isRealChestModel) {
                        glowChests.add(te);
                        glowChestColors.add(top);
                    } else {
                        glowBoxes.add(bb);
                        glowBoxColors.add(top);
                    }
                }
                float fade = Render3D.distanceFade(distSq, maxR);
                Render3D.drawGlowBox(bb, top, bot, 0.14f * fade * boxMul, 1.4f, 0.88f * fade * boxMul);
            }

            if (beds.getValue() && !cachedBeds.isEmpty()) {
                Color bedTop = themeColor.getValue() ? MeowTheme.effect(new Color(255, 102, 138), true, 0.4) : new Color(255, 102, 138);
                Color bedBot = new Color(255, 168, 196);
                for (BlockPos pos : cachedBeds) {
                    if (!(mc.theWorld.getBlockState(pos).getBlock() instanceof BlockBed)) continue;
                    double distSq = mc.thePlayer.getDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                    float fade = Render3D.distanceFade(distSq, bedRange.getValue());
                    AxisAlignedBB bb = new AxisAlignedBB(
                            pos.getX() - rm.renderPosX, pos.getY() - rm.renderPosY, pos.getZ() - rm.renderPosZ,
                            pos.getX() + 1.0 - rm.renderPosX, pos.getY() + 0.5625 - rm.renderPosY, pos.getZ() + 1.0 - rm.renderPosZ);
                    if (useGlow) {
                        glowBoxes.add(bb);
                        glowBoxColors.add(bedTop);
                    }
                    Render3D.drawGlowBox(bb, bedTop, bedBot, 0.18f * fade * boxMul, 1.6f, 0.94f * fade * boxMul);
                }
            }
        }

        if (useGlow && (!glowChests.isEmpty() || !glowBoxes.isEmpty())) {
            renderStorageSilhouetteGlow(rm, glowChests, glowChestColors, glowBoxes, glowBoxColors, partialTicks);
        }
    }

    private void renderStorageSilhouetteGlow(
            RenderManager rm,
            List<TileEntity> chestsToGlow, List<Color> chestColors,
            List<AxisAlignedBB> boxesToGlow, List<Color> boxColors,
            float partialTicks) {
        VkEngine vk = VkEngine.get();
        if (!vk.isReady() || vk.isSilhouetteMaskActive()) return;

        TonalScheme scheme = MeowTheme.scheme();
        float secR = ((scheme.secondary >> 16) & 255) / 255f;
        float secG = ((scheme.secondary >> 8) & 255) / 255f;
        float secB = (scheme.secondary & 255) / 255f;
        float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);

        try (RenderState saved = RenderState.capture()) {
            Color first = !chestColors.isEmpty() ? chestColors.get(0) : boxColors.get(0);
            if (!vk.beginSilhouetteMask(first.getRed() / 255f, first.getGreen() / 255f, first.getBlue() / 255f, true)) {
                return;
            }
            try {
                GlStateManager.enableDepth();
                GlStateManager.depthMask(true);
                GlStateManager.depthFunc(515);
                GlStateManager.enableAlpha();
                GlStateManager.alphaFunc(516, 0.1f);

                if (!chestsToGlow.isEmpty()) {
                    GlStateManager.enableTexture2D();
                    for (int i = 0; i < chestsToGlow.size(); i++) {
                        TileEntity te = chestsToGlow.get(i);
                        Color c = chestColors.get(i);
                        BlockPos pos = te.getPos();
                        vk.setSilhouetteMaskColor(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);
                        try {
                            TileEntityRendererDispatcher.instance.renderTileEntityAt(
                                    te,
                                    pos.getX() - rm.renderPosX,
                                    pos.getY() - rm.renderPosY,
                                    pos.getZ() - rm.renderPosZ,
                                    partialTicks,
                                    -1);
                        } catch (Throwable ignored) {
                        }
                    }
                }

                if (!boxesToGlow.isEmpty()) {
                    GlStateManager.disableTexture2D();
                    GlStateManager.disableLighting();
                    GlStateManager.disableCull();
                    for (int i = 0; i < boxesToGlow.size(); i++) {
                        Color c = boxColors.get(i);
                        vk.setSilhouetteMaskColor(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);
                        Render3D.drawGradientBoxFill(boxesToGlow.get(i), c, c, 1.0f);
                    }
                }
            } finally {
                vk.endSilhouetteMask();
            }
            vk.compositeSilhouetteGlow(
                    glowWidth.getValue().floatValue(),
                    1.5f,
                    glowStrength.getValue().floatValue(),
                    0.04f,
                    themeColor.getValue(),
                    secR, secG, secB, timeSec);
        }
    }
}
