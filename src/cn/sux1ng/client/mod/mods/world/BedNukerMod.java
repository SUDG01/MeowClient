package cn.sux1ng.client.mod.mods.world;

import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.render.Render3D;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.block.Block;
import net.minecraft.block.BlockAir;
import net.minecraft.block.BlockBed;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

/**
 * Moon 4.1.1 / NeoRaven B2.6 {@code BedAura2} upgrade for {@code BedNuker}:
 * <ul>
 *   <li><b>Packet &amp; Normal Modes</b>: Packet mode drives start/stop digging packets with
 *       10-tick resend and local hardness tracking; Normal mode aligns rotation before mining
 *       and cleanly aborts on target loss.</li>
 *   <li><b>Hypixel Cover Breaker</b>: Recursively inspects both halves of a connected bed and
 *       breaks the fastest-to-mine cover block when all 5 faces are encased.</li>
 *   <li><b>Silent C09 AutoTool</b>: Swaps server-side slot to the optimal tool and restores on finish.</li>
 *   <li><b>3D Progress Highlight &amp; Frosted HUD Progress Bar</b>: Dynamically interpolates
 *       color by break completion (emerald -&gt; amber -&gt; crimson) with a centered frosted HUD bar.</li>
 * </ul>
 */
public final class BedNukerMod extends Mod {
    private static final BlockPos[] SURROUND_OFFSETS = {
            new BlockPos(0, 1, 0),
            new BlockPos(1, 0, 0),
            new BlockPos(-1, 0, 0),
            new BlockPos(0, 0, 1),
            new BlockPos(0, 0, -1)
    };

    public final ModeValue mode = new ModeValue("Mode", "Packet", new String[]{"Packet", "Normal"});
    public final NumberValue range = new NumberValue("Range", 4.5, 3.0, 6.0, 0.25);
    public final BooleanValue breakSurrounding = new BooleanValue("BreakSurrounding", true);
    public final BooleanValue maintainGroundSpeed = new BooleanValue("MaintainGroundSpeed", true);
    public final BooleanValue autoTool = new BooleanValue("AutoTool", true);
    public final BooleanValue rotate = new BooleanValue("Rotation", true);
    public final BooleanValue onlyRotateOnAction = new BooleanValue("OnlyRotateOnAction", true);
    public final BooleanValue showSwing = new BooleanValue("ShowSwing", true);
    public final BooleanValue renderHighlight = new BooleanValue("Outline", true);
    public final BooleanValue colorByProgress = new BooleanValue("ColorByProgress", true);
    public final BooleanValue progressBar = new BooleanValue("ProgressBar", true);

    private BlockPos bedPos;
    private BlockPos surroundingPos;
    private BlockPos breakingPos;
    private double progress;
    private boolean packetBreaking;
    private boolean normalBreaking;
    private int resendTicks;
    private boolean actionTick;
    private int sentSlot = -1;
    private float hudAlpha;
    private long lastDrawNs;

    public BedNukerMod() {
        super("BedNuker", Category.WORLD);
        onlyRotateOnAction.setVisibility(() -> rotate.getValue());
        colorByProgress.setVisibility(() -> renderHighlight.getValue());
        addValues(mode, range, breakSurrounding, maintainGroundSpeed, autoTool,
                rotate, onlyRotateOnAction, showSwing, renderHighlight, colorByProgress, progressBar);
        tagBy(mode);
    }

    @Override
    public String getSuffix() {
        if (breakingPos != null && progress > 0.0) {
            return String.format("%.0f%%", Math.min(1.0, progress) * 100.0);
        }
        return mode.getValue();
    }

    @Override
    public void disable() {
        if (normalBreaking && breakingPos != null && mc != null && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(
                    C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, breakingPos, EnumFacing.UP));
        }
        restoreTool();
        resetState();
    }

    private void resetState() {
        bedPos = null;
        surroundingPos = null;
        breakingPos = null;
        progress = 0.0;
        packetBreaking = false;
        normalBreaking = false;
        resendTicks = 0;
        actionTick = false;
    }

    @EventTarget(priority = EventPriority.HIGH)
    public void onMotion(MotionEvent event) {
        if (event.type != MotionEvent.Type.PRE) return;
        if (!MovementSupport.active(mc) || mc.thePlayer == null || mc.theWorld == null
                || mc.getNetHandler() == null || mc.thePlayer.isSpectator()) {
            restoreTool();
            resetState();
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        actionTick = false;

        updateTarget(player);
        BlockPos target = resolveBreakTarget();
        if (target == null) {
            if (normalBreaking && breakingPos != null) {
                sendDig(C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, breakingPos);
            }
            restoreTool();
            resetState();
            return;
        }

        if (!target.equals(breakingPos)) {
            if (normalBreaking && breakingPos != null) {
                sendDig(C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, breakingPos);
            }
            breakingPos = target;
            progress = 0.0;
            packetBreaking = false;
            normalBreaking = false;
            resendTicks = 0;
        }

        Block block = mc.theWorld.getBlockState(breakingPos).getBlock();
        if (block instanceof BlockAir || block.getBlockHardness(mc.theWorld, breakingPos) < 0.0F) {
            if (breakingPos.equals(surroundingPos)) {
                surroundingPos = null;
            } else if (breakingPos.equals(bedPos)) {
                bedPos = null;
            }
            breakingPos = null;
            progress = 0.0;
            packetBreaking = false;
            normalBreaking = false;
            restoreTool();
            return;
        }

        int toolSlot = autoTool.getValue() ? findBestToolSlot(player, block) : player.inventory.currentItem;
        ItemStack toolStack = player.inventory.mainInventory[toolSlot];
        double step = computeBreakIncrement(player, mc.theWorld, breakingPos, block, toolStack,
                maintainGroundSpeed.getValue());

        if (mode.is("Packet")) {
            tickPacketMode(player, toolSlot, step);
        } else {
            tickNormalMode(player, toolSlot, step);
        }

        if (rotate.getValue() && breakingPos != null && (!onlyRotateOnAction.getValue() || actionTick)) {
            float[] rot = computeLookAngles(player, breakingPos);
            event.yaw = rot[0];
            event.pitch = rot[1];
        }
    }

    private void tickPacketMode(EntityPlayerSP player, int toolSlot, double step) {
        if (!packetBreaking) {
            equipSilentTool(player, toolSlot);
            sendDig(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, breakingPos);
            swing(player);
            packetBreaking = true;
            actionTick = true;
            resendTicks = 0;
        } else {
            equipSilentTool(player, toolSlot);
            resendTicks++;
            if (resendTicks >= 10) {
                sendDig(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, breakingPos);
                resendTicks = 0;
                actionTick = true;
            }
            swing(player);
        }

        progress += step;
        if (progress >= 1.0) {
            equipSilentTool(player, toolSlot);
            sendDig(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK, breakingPos);
            swing(player);
            actionTick = true;
            if (mc.playerController != null) {
                mc.playerController.onPlayerDestroyBlock(breakingPos, EnumFacing.UP);
            }
            if (breakingPos.equals(surroundingPos)) {
                surroundingPos = null;
            } else {
                bedPos = null;
            }
            breakingPos = null;
            progress = 0.0;
            packetBreaking = false;
            restoreTool();
        }
    }

    private void tickNormalMode(EntityPlayerSP player, int toolSlot, double step) {
        equipSilentTool(player, toolSlot);
        if (!normalBreaking) {
            sendDig(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, breakingPos);
            swing(player);
            normalBreaking = true;
            actionTick = true;
            resendTicks = 0;
        } else {
            resendTicks++;
            if (resendTicks >= 15) {
                sendDig(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, breakingPos);
                resendTicks = 0;
                actionTick = true;
            }
            swing(player);
        }
        progress += step;
        if (progress >= 1.0) {
            sendDig(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK, breakingPos);
            actionTick = true;
            if (mc.playerController != null) {
                mc.playerController.onPlayerDestroyBlock(breakingPos, EnumFacing.UP);
            }
            if (breakingPos.equals(surroundingPos)) {
                surroundingPos = null;
            } else {
                bedPos = null;
            }
            breakingPos = null;
            progress = 0.0;
            normalBreaking = false;
            restoreTool();
        }
    }

    private void updateTarget(EntityPlayerSP player) {
        double maxDist = range.getValue();
        if (bedPos != null) {
            boolean outOfRange = distToCenter(player, bedPos) > maxDist + 0.35;
            boolean stillBed = mc.theWorld.getBlockState(bedPos).getBlock() instanceof BlockBed;
            if (outOfRange || !stillBed) {
                if (normalBreaking && breakingPos != null) {
                    sendDig(C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, breakingPos);
                }
                restoreTool();
                resetState();
            } else {
                if (surroundingPos != null && mc.theWorld.isAirBlock(surroundingPos)) {
                    surroundingPos = null;
                }
                return;
            }
        }

        BlockPos nearest = findNearestBed(player, maxDist);
        if (nearest == null) return;
        bedPos = nearest;
        if (breakSurrounding.getValue() && !isBedExposed(mc.theWorld, nearest, new HashSet<>())) {
            surroundingPos = findFastestCoverBlock(player, mc.theWorld, nearest, new HashSet<>());
        } else {
            surroundingPos = null;
        }
    }

    private BlockPos resolveBreakTarget() {
        if (surroundingPos != null) return surroundingPos;
        return bedPos;
    }

    private BlockPos findNearestBed(EntityPlayerSP player, double maxDist) {
        int r = (int) Math.ceil(maxDist);
        int px = (int) Math.floor(player.posX);
        int py = (int) Math.floor(player.posY);
        int pz = (int) Math.floor(player.posZ);
        double bestSq = maxDist * maxDist;
        BlockPos best = null;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = px - r; x <= px + r; x++) {
            for (int y = Math.max(0, py - r); y <= Math.min(255, py + r); y++) {
                for (int z = pz - r; z <= pz + r; z++) {
                    cursor.func_181079_c(x, y, z);
                    if (mc.theWorld.getBlockState(cursor).getBlock() instanceof BlockBed) {
                        double dx = (x + 0.5) - player.posX;
                        double dy = (y + 0.5) - (player.posY + player.getEyeHeight());
                        double dz = (z + 0.5) - player.posZ;
                        double sq = dx * dx + dy * dy + dz * dz;
                        if (sq <= bestSq) {
                            bestSq = sq;
                            best = new BlockPos(x, y, z);
                        }
                    }
                }
            }
        }
        return best;
    }

    /** Recursively checks whether either half of a connected bed touches air on any of its 5 exposed faces. */
    public static boolean isBedExposed(World world, BlockPos pos, Set<BlockPos> visited) {
        if (world == null || pos == null || !visited.add(pos)) return false;
        for (BlockPos offset : SURROUND_OFFSETS) {
            BlockPos adj = pos.add(offset);
            Block b = world.getBlockState(adj).getBlock();
            if (b instanceof BlockAir) return true;
            if (b instanceof BlockBed && !visited.contains(adj)) {
                if (isBedExposed(world, adj, visited)) return true;
            }
        }
        return false;
    }

    private BlockPos findFastestCoverBlock(EntityPlayerSP player, World world, BlockPos pos, Set<BlockPos> visited) {
        if (!visited.add(pos)) return null;
        BlockPos best = null;
        double bestSpeed = -1.0;
        for (BlockPos offset : SURROUND_OFFSETS) {
            BlockPos adj = pos.add(offset);
            Block b = world.getBlockState(adj).getBlock();
            if (b instanceof BlockBed) {
                if (!visited.contains(adj)) {
                    BlockPos sub = findFastestCoverBlock(player, world, adj, visited);
                    if (sub != null) {
                        Block sb = world.getBlockState(sub).getBlock();
                        int slot = findBestToolSlot(player, sb);
                        double sp = computeBreakIncrement(player, world, sub, sb,
                                player.inventory.mainInventory[slot], maintainGroundSpeed.getValue());
                        if (sp > bestSpeed) {
                            bestSpeed = sp;
                            best = sub;
                        }
                    }
                }
                continue;
            }
            if (b instanceof BlockAir || b.getBlockHardness(world, adj) < 0.0F) continue;
            int slot = findBestToolSlot(player, b);
            double sp = computeBreakIncrement(player, world, adj, b,
                    player.inventory.mainInventory[slot], maintainGroundSpeed.getValue());
            if (sp > bestSpeed) {
                bestSpeed = sp;
                best = adj;
            }
        }
        return best != null ? best : pos.up();
    }

    private static int findBestToolSlot(EntityPlayerSP player, Block block) {
        int bestSlot = player.inventory.currentItem;
        float bestStr = 1.0F;
        ItemStack held = player.inventory.mainInventory[bestSlot];
        if (held != null) bestStr = toolStrength(held, block);
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.inventory.mainInventory[i];
            if (st == null) continue;
            float str = toolStrength(st, block);
            if (str > bestStr) {
                bestStr = str;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private static float toolStrength(ItemStack stack, Block block) {
        float str = stack.getStrVsBlock(block);
        if (str > 1.0F) {
            int eff = EnchantmentHelper.getEnchantmentLevel(Enchantment.efficiency.effectId, stack);
            if (eff > 0) str += (float) (eff * eff + 1);
        }
        return str;
    }

    /** Computes per-tick break completion increment, optionally ignoring the 5x airborne mining penalty. */
    public static double computeBreakIncrement(EntityPlayerSP player, World world, BlockPos pos,
                                               Block block, ItemStack tool, boolean maintainGround) {
        float hardness = block.getBlockHardness(world, pos);
        if (hardness < 0.0F) return 0.0;
        if (hardness == 0.0F) return 1.0;

        float speed = tool != null ? toolStrength(tool, block) : 1.0F;
        if (player.isPotionActive(Potion.digSpeed)) {
            speed *= 1.0F + (player.getActivePotionEffect(Potion.digSpeed).getAmplifier() + 1) * 0.2F;
        }
        if (player.isPotionActive(Potion.digSlowdown)) {
            int amp = player.getActivePotionEffect(Potion.digSlowdown).getAmplifier();
            speed *= (amp == 0 ? 0.3F : amp == 1 ? 0.09F : amp == 2 ? 0.0027F : 0.00081F);
        }
        if (!maintainGround && !player.onGround) {
            speed /= 5.0F;
        }
        boolean canHarvest = block.getMaterial().isToolNotRequired() || (tool != null && tool.canHarvestBlock(block));
        double denom = canHarvest ? 30.0 : 100.0;
        return Math.max(0.015, speed / (hardness * denom));
    }

    /** Pure color interpolation from emerald (0%) -> amber (50%) -> crimson (100%) for visual feedback & tests. */
    public static int progressColorArgb(double p) {
        double t = Math.max(0.0, Math.min(1.0, p));
        if (t < 0.5) {
            return DrawUtil.blend(0xFF34D399, 0xFFFBBF24, (float) (t * 2.0));
        }
        return DrawUtil.blend(0xFFFBBF24, 0xFFEF4444, (float) ((t - 0.5) * 2.0));
    }

    private void equipSilentTool(EntityPlayerSP player, int slot) {
        if (!autoTool.getValue() || slot < 0 || slot > 8 || mc.getNetHandler() == null) return;
        if (slot != player.inventory.currentItem && sentSlot != slot) {
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
            sentSlot = slot;
        }
    }

    private void restoreTool() {
        if (sentSlot != -1 && mc != null && mc.thePlayer != null && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(mc.thePlayer.inventory.currentItem));
        }
        sentSlot = -1;
    }

    private void sendDig(C07PacketPlayerDigging.Action action, BlockPos pos) {
        if (mc != null && mc.getNetHandler() != null && pos != null) {
            mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(action, pos, EnumFacing.UP));
        }
    }

    private void swing(EntityPlayerSP player) {
        if (showSwing.getValue()) {
            player.swingItem();
        } else if (mc != null && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C0APacketAnimation());
        }
    }

    private static double distToCenter(EntityPlayerSP player, BlockPos pos) {
        double dx = (pos.getX() + 0.5) - player.posX;
        double dy = (pos.getY() + 0.5) - (player.posY + player.getEyeHeight());
        double dz = (pos.getZ() + 0.5) - player.posZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float[] computeLookAngles(EntityPlayerSP player, BlockPos pos) {
        double dx = (pos.getX() + 0.5) - player.posX;
        double dy = (pos.getY() + 0.5) - (player.posY + player.getEyeHeight());
        double dz = (pos.getZ() + 0.5) - player.posZ;
        double horiz = Math.hypot(dx, dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = MathHelper.clamp_float((float) -Math.toDegrees(Math.atan2(dy, horiz)), -90.0F, 90.0F);
        return new float[]{yaw, pitch};
    }

    @Override
    public void render(float partialTicks) {
        if (!renderHighlight.getValue() || breakingPos == null || mc == null || mc.getRenderManager() == null) return;
        if (VkEngine.get().isShadowPassActive() || VkEngine.get().isSilhouetteMaskActive()) return;

        double rx = mc.getRenderManager().viewerPosX;
        double ry = mc.getRenderManager().viewerPosY;
        double rz = mc.getRenderManager().viewerPosZ;
        double h = Math.max(0.12, Math.min(1.0, progress));
        AxisAlignedBB box = new AxisAlignedBB(
                breakingPos.getX() - rx, breakingPos.getY() - ry, breakingPos.getZ() - rz,
                breakingPos.getX() + 1.0 - rx, breakingPos.getY() + h - ry, breakingPos.getZ() + 1.0 - rz);

        int argb = colorByProgress.getValue() ? progressColorArgb(progress) : MeowTheme.scheme().error;
        Color col = new Color(argb, true);
        try (RenderState state = RenderState.capture()) {
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.disableCull();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            Render3D.drawGlowBox(box, col, col, 0.28f, 0.92f, 2.2f);
        }
    }

    @Override
    public void draw() {
        if (!progressBar.getValue() || mc == null) return;
        long now = System.nanoTime();
        float dt = lastDrawNs == 0L ? 0.016F : Math.min(0.1F, (now - lastDrawNs) * 1e-9F);
        lastDrawNs = now;

        float targetA = breakingPos != null ? 1.0F : 0.0F;
        hudAlpha += (targetA - hudAlpha) * (1.0F - (float) Math.exp(-dt * 14.0));
        if (hudAlpha <= 0.02F) return;

        ScaledResolution sr = new ScaledResolution(mc);
        float pct = (float) Math.max(0.0, Math.min(1.0, progress));
        boolean cover = surroundingPos != null && surroundingPos.equals(breakingPos);
        String label = cover
                ? (ClientLanguage.isChinese() ? "正在破防" : "Breaking Cover")
                : (ClientLanguage.isChinese() ? "正在挖床" : "Breaking Bed");
        drawProgressPill(sr.getScaledWidth(), sr.getScaledHeight(), label, pct, hudAlpha, colorByProgress.getValue());
    }

    /** Standalone frosted HUD progress pill renderer usable in both live HUD and GPU visual checks. */
    public static void drawProgressPill(int screenW, int screenH, String label, float progressFrac,
                                        float alpha, boolean colorShift) {
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        float pw = 124.0F;
        float ph = 24.0F;
        float x = (screenW - pw) * 0.5F;
        float y = screenH * 0.5F + 26.0F;
        int accent = colorShift ? progressColorArgb(progressFrac) : s.primary;
        String pctText = Math.round(progressFrac * 100.0F) + "%";

        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            MeowTheme.glassPanel(x, y, pw, ph, 8.0);
            DrawUtil.drawCircle(x + 9.0, y + 9.0, 2.5, TonalScheme.withAlpha(accent, Math.round(240 * alpha)));
            font.drawString(FontAtlas.TextStyle.CAPTION, label, x + 16.0F, y + 4.0F,
                    TonalScheme.withAlpha(s.onSurface, Math.round(245 * alpha)));
            int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, pctText);
            font.drawString(FontAtlas.TextStyle.CAPTION, pctText, x + pw - tw - 7.0F, y + 4.0F,
                    TonalScheme.withAlpha(accent, Math.round(255 * alpha)));

            float bx = x + 7.0F;
            float by = y + ph - 6.0F;
            float bw = pw - 14.0F;
            DrawUtil.drawRoundedRect(bx, by, bw, 2.8, 1.4,
                    TonalScheme.withAlpha(s.surfaceHighest, Math.round(205 * alpha)));
            if (progressFrac > 0.005F) {
                DrawUtil.roundedGradient(bx, by, Math.max(3.5, bw * progressFrac), 2.8, 1.4,
                        TonalScheme.withAlpha(accent, Math.round(245 * alpha)),
                        TonalScheme.withAlpha(DrawUtil.blend(accent, s.secondary, 0.3f), Math.round(245 * alpha)));
            }
        }
    }
}
