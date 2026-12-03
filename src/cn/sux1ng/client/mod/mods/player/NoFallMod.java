package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.mods.combat.CriticalsMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.AxisAlignedBB;

public final class NoFallMod extends Mod {
    private static final double SUPPORT_DEPTH = 0.5;

    public NoFallMod() {
        super("NoFall", Category.PLAYER);
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (event.type != MotionEvent.Type.PRE || mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player.capabilities.isFlying || player.capabilities.disableDamage || player.isOnLadder()
                || player.isInWater() || player.isInLava() || player.isRiding() || player.onGround
                || player.motionY >= 0 || player.fallDistance <= 0) return;
        AxisAlignedBB box = player.getEntityBoundingBox();
        if (mc.theWorld.getCollidingBoundingBoxes(player,
                new AxisAlignedBB(box.minX, box.minY - SUPPORT_DEPTH, box.minZ,
                        box.maxX, box.minY, box.maxZ)).isEmpty()) return;
        ScaffoldMod scaffold = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(ScaffoldMod.class);
        CriticalsMod criticals = MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(CriticalsMod.class);
        if (scaffold != null && scaffold.isEnable() || criticals != null && criticals.isEnable()) return;
        event.onGround = true;
    }
}
