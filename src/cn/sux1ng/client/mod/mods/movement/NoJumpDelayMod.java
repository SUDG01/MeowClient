package cn.sux1ng.client.mod.mods.movement;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.MovementSupport;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.client.entity.EntityPlayerSP;

public class NoJumpDelayMod extends Mod {

    public BooleanValue removeDelay = new BooleanValue("RemoveDelay", true);

    public NoJumpDelayMod() {
        super("NoJumpDelay", Category.MOVEMENT);
        addValues(removeDelay);
    }

    @Override
    public void update() {
        if (!this.isEnable() || !MovementSupport.active(mc)) return;
        EntityPlayerSP player = mc.thePlayer;
        if (removeDelay.getValue()) {
            player.jumpTicks = 0;
        }
    }
}
