package cn.sux1ng.client.gui;

import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockEnderChest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * 3D world-projected frosted-glass FloatingChest loot HUD adapted from NeoRaven B2.6 for
 * {@link cn.sux1ng.client.mod.mods.player.ChestStealerMod}.
 * <p>
 * Captures the right-clicked chest position (supporting double chests &amp; ender chests),
 * projects the chest lid into screen space during the 3D render pass, and draws a crisp
 * single-batch frosted loot card showing remaining items, active target slot, and taken-slot
 * highlight fades during both Silent No-UI looting and standard chest stealing.
 */
public final class FloatingChestHud {
    private static final float CARD_WIDTH = 228.0F;
    private static final float STEP = 23.0F;
    private static final float CELL = 20.0F;
    private static final long LINGER_NS = 950_000_000L;
    private static final long TRANSFER_FADE_NS = 360_000_000L;

    private static final FloatBuffer MODELVIEW = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer PROJECTION = BufferUtils.createFloatBuffer(16);
    private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
    private static final FloatBuffer SCREEN_PT = BufferUtils.createFloatBuffer(4);

    private static BlockPos pendingPos;
    private static long pendingAtNs;

    private static Vec3 lidWorldPos;
    private static float anchorX = 0.5F;
    private static float anchorY = 0.56F;
    private static boolean projectedValid;

    // Session snapshot so card remains visible briefly even after 0ms instant Silent looting
    private static String sessionTitle = "Chest";
    private static int sessionSize;
    private static ItemStack[] snapshotStacks = new ItemStack[54];
    private static long[] takenAtNs = new long[54];
    private static int totalEligible;
    private static int lootedCount;
    private static int activeNextSlot = -1;
    private static long sessionStartedNs;
    private static long activeUntilNs;
    private static boolean sessionOpen;

    private FloatingChestHud() {
    }

    /** Hooked from {@code PlayerControllerMP.onPlayerRightClick} to capture chest block coordinates. */
    public static void onBlockInteract(BlockPos pos, World world) {
        if (pos == null || world == null || pos.getY() < 0) return;
        Block b = world.getBlockState(pos).getBlock();
        if (b instanceof BlockChest || b instanceof BlockEnderChest) {
            pendingPos = new BlockPos(pos);
            pendingAtNs = System.nanoTime();
        }
    }

    /** Begins tracking a loot session (Silent or GUI) anchored at the interacted chest lid. */
    public static void beginSession(Minecraft mc, ContainerChest chest) {
        if (chest == null) return;
        IInventory lower = chest.getLowerChestInventory();
        int size = Math.max(9, Math.min(54, lower.getSizeInventory()));
        sessionTitle = stripFormatting(lower.getDisplayName() != null
                ? lower.getDisplayName().getUnformattedText() : "Chest");
        if (sessionTitle.isEmpty()) sessionTitle = "Chest";
        sessionSize = size;
        Arrays.fill(snapshotStacks, null);
        Arrays.fill(takenAtNs, 0L);
        totalEligible = 0;
        lootedCount = 0;
        activeNextSlot = -1;
        sessionStartedNs = System.nanoTime();
        activeUntilNs = sessionStartedNs + 4_000_000_000L;
        sessionOpen = true;
        projectedValid = false;
        anchorX = 0.5F;
        anchorY = 0.56F;
        lidWorldPos = resolveLidPosition(mc, size);
    }

    /** Updates slot snapshot from the live chest container. */
    public static void syncSlots(ContainerChest chest, int nextSlot, int eligibleTotal) {
        if (chest == null) return;
        IInventory lower = chest.getLowerChestInventory();
        int size = Math.min(54, lower.getSizeInventory());
        sessionSize = Math.max(9, size);
        activeNextSlot = nextSlot;
        if (eligibleTotal > totalEligible) totalEligible = eligibleTotal;
        for (int i = 0; i < size; i++) {
            ItemStack st = lower.getStackInSlot(i);
            if (st != null) {
                snapshotStacks[i] = st.copy();
            } else if (takenAtNs[i] == 0L) {
                snapshotStacks[i] = null;
            }
        }
        activeUntilNs = System.nanoTime() + LINGER_NS;
    }

    /** Records a slot item being looted so it pulses and fades cleanly on the floating grid. */
    public static void recordTransfer(int slot, ItemStack stack) {
        if (slot < 0 || slot >= 54) return;
        if (stack != null) {
            snapshotStacks[slot] = stack.copy();
        }
        takenAtNs[slot] = System.nanoTime();
        lootedCount++;
        if (lootedCount > totalEligible) totalEligible = lootedCount;
        activeUntilNs = System.nanoTime() + LINGER_NS;
    }

    /** Marks the chest session finished while letting the card linger smoothly for 0.95s. */
    public static void endSession() {
        sessionOpen = false;
        activeNextSlot = -1;
        if (lootedCount > 0) {
            activeUntilNs = System.nanoTime() + LINGER_NS;
        } else {
            activeUntilNs = 0L;
        }
    }

    public static void clear() {
        sessionOpen = false;
        activeUntilNs = 0L;
        lidWorldPos = null;
        projectedValid = false;
        sessionSize = 0;
        lootedCount = 0;
        totalEligible = 0;
    }

    public static boolean isVisibleNow() {
        if (sessionSize <= 0) return false;
        long now = System.nanoTime();
        return sessionOpen || now < activeUntilNs;
    }

    /** Projects the chest lid into normalized screen coordinates during the 3D world render pass. */
    public static void projectInWorld(Minecraft mc) {
        if (!isVisibleNow() || lidWorldPos == null || mc == null || mc.getRenderManager() == null) return;
        RenderManager rm = mc.getRenderManager();
        MODELVIEW.clear();
        PROJECTION.clear();
        VIEWPORT.clear();
        SCREEN_PT.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MODELVIEW);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, PROJECTION);
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
        float rx = (float) (lidWorldPos.xCoord - rm.viewerPosX);
        float ry = (float) (lidWorldPos.yCoord - rm.viewerPosY);
        float rz = (float) (lidWorldPos.zCoord - rm.viewerPosZ);
        if (GLU.gluProject(rx, ry, rz, MODELVIEW, PROJECTION, VIEWPORT, SCREEN_PT)
                && SCREEN_PT.get(2) >= 0.0F && SCREEN_PT.get(2) < 1.0F
                && mc.displayWidth > 0 && mc.displayHeight > 0) {
            anchorX = clamp01(SCREEN_PT.get(0) / (float) mc.displayWidth);
            anchorY = clamp01(1.0F - SCREEN_PT.get(1) / (float) mc.displayHeight);
            projectedValid = true;
        }
    }

    /** Draws the floating frosted-glass chest loot card in the 2D HUD pass. */
    public static void drawHud(Minecraft mc) {
        if (mc == null || !isVisibleNow()) return;
        ScaledResolution sr = new ScaledResolution(mc);
        drawCardAt(mc, sr.getScaledWidth(), sr.getScaledHeight(),
                anchorX, anchorY, sessionTitle, sessionSize, snapshotStacks, takenAtNs,
                activeNextSlot, lootedCount, Math.max(totalEligible, lootedCount),
                sessionStartedNs, sessionOpen, activeUntilNs);
    }

    /** Standalone card renderer usable both in live HUD and GPU visual verification tests. */
    public static void drawCardAt(Minecraft mc, int screenW, int screenH,
                                  float normX, float normY, String title, int size,
                                  ItemStack[] stacks, long[] transferNs,
                                  int nextSlot, int looted, int total,
                                  long startedNs, boolean open, long untilNs) {
        if (size <= 0) return;
        int rows = Math.max(1, (size + 8) / 9);
        float cardH = 38.0F + STEP * rows;
        long now = System.nanoTime();
        float elapsedMs = (now - startedNs) / 1_000_000.0F;
        float openT = clamp01((elapsedMs + 16.0F) / 220.0F);
        float fadeOut = open ? 1.0F : clamp01((untilNs - now) / (float) (LINGER_NS * 0.45f));
        float alpha = Math.min(1.0F, openT * 2.5F) * fadeOut;
        if (alpha <= 0.02F) return;

        float scale = Math.min(0.92F, Math.min((screenW - 24.0F) / CARD_WIDTH, (screenH - 28.0F) / cardH));
        float pop = 0.88F + 0.12F * (1.0F - (1.0F - openT) * (1.0F - openT));
        float zoom = scale * pop;
        float drawW = CARD_WIDTH * zoom;
        float drawH = cardH * zoom;
        float cx = Math.max(drawW * 0.5F + 10.0F, Math.min(normX * screenW, screenW - drawW * 0.5F - 10.0F));
        float bottom = Math.max(drawH + 12.0F, Math.min(normY * screenH - 10.0F * openT, screenH - 12.0F));
        float left = cx - drawW * 0.5F;
        float top = bottom - drawH;

        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        // Single-batch frosted panel + slot cells + header badge
        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            MeowTheme.glassPanel(left, top, drawW, drawH, 11.0 * zoom);

            // Title dot + label
            float hdrY = top + 14.0F * zoom;
            DrawUtil.drawCircle(left + 12.0 * zoom, hdrY, 2.8 * zoom, TonalScheme.withAlpha(s.primary, Math.round(240 * alpha)));
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, title, (int) ((CARD_WIDTH - 92) * zoom)),
                    left + 20.0F * zoom, top + 9.0F * zoom, TonalScheme.withAlpha(s.onSurface, Math.round(245 * alpha)));

            // Looted / Total pill badge
            String badge = looted + " / " + Math.max(total, looted);
            int bw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, badge) + 12;
            float bx = left + drawW - bw - 8.0F * zoom;
            float by = top + 6.5F * zoom;
            DrawUtil.drawRoundedRect(bx, by, bw, 14.5 * zoom, 7.0 * zoom,
                    TonalScheme.withAlpha(s.primary, Math.round(48 * alpha)));
            font.drawAligned(FontAtlas.TextStyle.CAPTION, badge, bx + bw * 0.5F,
                    by + 2.5F * zoom, TonalScheme.withAlpha(s.primary, Math.round(255 * alpha)),
                    false, FontAtlas.ALIGN_CENTER);

            // Slot cell tiles
            for (int slot = 0; slot < size; slot++) {
                int col = slot % 9;
                int row = slot / 9;
                float sx = left + (11.0F + col * STEP) * zoom;
                float sy = top + (28.0F + row * STEP) * zoom;
                float cw = CELL * zoom;
                long takenTime = transferNs != null && slot < transferNs.length ? transferNs[slot] : 0L;
                float transferPulse = takenTime > 0L ? clamp01(1.0F - (now - takenTime) / (float) TRANSFER_FADE_NS) : 0.0F;
                boolean isNext = open && slot == nextSlot;

                int cellFill;
                if (transferPulse > 0.01F) {
                    cellFill = TonalScheme.withAlpha(s.primary, Math.round((75 + 110 * transferPulse) * alpha));
                } else if (isNext) {
                    cellFill = TonalScheme.withAlpha(s.primary, Math.round(68 * alpha));
                } else {
                    cellFill = TonalScheme.withAlpha(s.onSurface, Math.round(22 * alpha));
                }
                DrawUtil.drawRoundedRect(sx, sy, cw, cw, 4.5 * zoom, cellFill);
                if (isNext || transferPulse > 0.15F) {
                    DrawUtil.drawRoundedOutline(sx, sy, cw, cw, 4.5 * zoom, 1.0,
                            TonalScheme.withAlpha(s.primary, Math.round(225 * alpha)));
                }
            }
        }

        // Render Minecraft item icons on top of slot cells when RenderItem is available
        if (mc != null && mc.getRenderItem() != null && stacks != null) {
            try (RenderState ignored = RenderState.capture()) {
                RenderHelper.enableGUIStandardItemLighting();
                GlStateManager.enableDepth();
                for (int slot = 0; slot < size && slot < stacks.length; slot++) {
                    ItemStack st = stacks[slot];
                    if (st == null) continue;
                    long takenTime = transferNs != null && slot < transferNs.length ? transferNs[slot] : 0L;
                    if (takenTime > 0L && (now - takenTime) > TRANSFER_FADE_NS) continue;
                    int col = slot % 9;
                    int row = slot / 9;
                    float sx = left + (11.0F + col * STEP + (CELL - 16.0F) * 0.5F) * zoom;
                    float sy = top + (28.0F + row * STEP + (CELL - 16.0F) * 0.5F) * zoom;
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(sx, sy, 0.0F);
                    GlStateManager.scale(zoom, zoom, 1.0F);
                    mc.getRenderItem().renderItemAndEffectIntoGUI(st, 0, 0);
                    if (mc.fontRendererObj != null && st.stackSize > 1) {
                        mc.getRenderItem().renderItemOverlayIntoGUI(mc.fontRendererObj, st, 0, 0, null);
                    }
                    GlStateManager.popMatrix();
                }
                RenderHelper.disableStandardItemLighting();
            }
        }
    }

    private static Vec3 resolveLidPosition(Minecraft mc, int size) {
        if (mc == null || mc.theWorld == null) return null;
        BlockPos pos = pendingPos;
        if (pos == null || (System.nanoTime() - pendingAtNs) > 3_500_000_000L) {
            MovingObjectPosition hit = mc.objectMouseOver;
            if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
                pos = hit.getBlockPos();
            }
        }
        pendingPos = null;
        if (pos == null) return null;
        Block b = mc.theWorld.getBlockState(pos).getBlock();
        if (!(b instanceof BlockChest || b instanceof BlockEnderChest)) return null;
        Vec3 lid = new Vec3(pos.getX() + 0.5D, pos.getY() + 0.96D, pos.getZ() + 0.5D);
        if (b instanceof BlockChest && size == 54) {
            for (EnumFacing side : EnumFacing.Plane.HORIZONTAL) {
                if (mc.theWorld.getBlockState(pos.offset(side)).getBlock() == b) {
                    lid = lid.addVector(0.5D * side.getFrontOffsetX(), 0.0D, 0.5D * side.getFrontOffsetZ());
                    break;
                }
            }
        }
        return lid;
    }

    private static float clamp01(float v) {
        return Math.max(0.0F, Math.min(1.0F, v));
    }

    private static String stripFormatting(String s) {
        if (s == null) return "";
        return s.replaceAll("\u00a7[0-9A-FK-ORa-fk-or]", "").trim();
    }

    // Helper for headless verification tests
    public static void configureTestSession(String title, int size, int looted, int total) {
        sessionTitle = title;
        sessionSize = Math.max(9, Math.min(54, size));
        Arrays.fill(snapshotStacks, null);
        Arrays.fill(takenAtNs, 0L);
        totalEligible = total;
        lootedCount = looted;
        activeNextSlot = Math.min(sessionSize - 1, looted);
        sessionStartedNs = System.nanoTime() - 250_000_000L;
        activeUntilNs = System.nanoTime() + 5_000_000_000L;
        sessionOpen = true;
    }

    public static boolean hasProjectedAnchor() {
        return projectedValid;
    }
}
