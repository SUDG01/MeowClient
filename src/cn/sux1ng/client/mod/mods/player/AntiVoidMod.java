package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MoveEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.BlockPos;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

public final class AntiVoidMod extends Mod {
    private final ModeValue mode = new ModeValue("Mode", "Warning", new String[]{"Warning", "Edge"});
    private final NumberValue scanDepth = new NumberValue("ScanDepth", 8, 2, 32, 1);
    private final NumberValue edgeDistance = new NumberValue("EdgeDistance", 1.5, 0.5, 4, 0.25)
            .setVisibility(() -> mode.is("Edge"));
    private final BooleanValue warn = new BooleanValue("Warn", true);
    private boolean warned;

    @Override public void disable() { warned = false; }

    public boolean requiresBlatant() { return mode.is("Edge"); }

    public AntiVoidMod() {
        super("AntiVoid", Category.PLAYER);
        addValues(mode, scanDepth, edgeDistance, warn);
        tagBy(mode);
    }

    @Override
    public void update() {
        EntityPlayerSP player = player();
        if (player == null || player.capabilities.isFlying || player.capabilities.disableDamage || player.isOnLadder()
                || player.isInWater() || player.isInLava() || player.isRiding()) return;
        AxisAlignedBB box = player.getEntityBoundingBox();
        if (player.onGround || hasSupport(mc.theWorld, box, scanDepth.getValue())) {
            warned = false;
        } else if (!warned && warn.getValue() && player.fallDistance > 2 && loaded(mc.theWorld, box)) {
            player.addChatMessage(new ChatComponentText(ClientLanguage.ui("No nearby ground below")));
            warned = true;
        }
    }

    @EventTarget
    public void onMove(MoveEvent event) {
        EntityPlayerSP player = player();
        if (player == null || !mode.is("Edge") || player.capabilities.isFlying || player.capabilities.disableDamage
                || player.isOnLadder() || player.isInWater() || player.isInLava() || player.isRiding()) return;
        if (!player.onGround || event.y > 0 || event.x == 0 && event.z == 0) return;
        AxisAlignedBB box = player.getEntityBoundingBox();
        double distance = edgeDistance.getValue();
        AxisAlignedBB next = box.offset(event.x, 0, event.z);
        AxisAlignedBB leading = next.expand(Math.abs(event.x) * distance, 0, Math.abs(event.z) * distance);
        if (loaded(mc.theWorld, leading) && !hasSupport(mc.theWorld, leading, 1.0)) {
            event.x = event.z = 0;
        }
    }

    private EntityPlayerSP player() {
        return mc == null || mc.thePlayer == null || mc.theWorld == null ? null : mc.thePlayer;
    }

    static boolean loaded(World world, AxisAlignedBB box) {
        return world.isBlockLoaded(new BlockPos(box.minX, 64, box.minZ), false)
                && world.isBlockLoaded(new BlockPos(box.minX, 64, box.maxZ), false)
                && world.isBlockLoaded(new BlockPos(box.maxX, 64, box.minZ), false)
                && world.isBlockLoaded(new BlockPos(box.maxX, 64, box.maxZ), false);
    }

    static boolean hasSupport(World world, AxisAlignedBB box, double depth) {
        AxisAlignedBB probe = new AxisAlignedBB(box.minX, box.minY - depth, box.minZ, box.maxX, box.minY, box.maxZ);
        return !world.func_147461_a(probe).isEmpty();
    }
}
