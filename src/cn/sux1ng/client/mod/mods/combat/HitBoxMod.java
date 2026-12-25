package cn.sux1ng.client.mod.mods.combat;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;

/**
 * Expands valid combat targets' raycast collision border in EntityRenderer.getMouseOver (Blatant-gated).
 */
public final class HitBoxMod extends Mod {
    public final NumberValue expand = new NumberValue("Expand", 0.25, 0.0, 0.8, 0.05);

    public HitBoxMod() {
        super("HitBox", Category.COMBAT);
        addValues(expand);
        tagBy(expand);
    }

    public static float borderSize(Entity entity, float vanillaBorder) {
        ModManager mgr = MeowClient.modManager;
        if (mgr == null || !(entity instanceof EntityLivingBase)) return vanillaBorder;
        HitBoxMod mod = mgr.getByClass(HitBoxMod.class);
        if (mod == null || !mod.isEnable()) return vanillaBorder;
        if (!TargetRules.canAttack((EntityLivingBase) entity, true, true, true, false)) return vanillaBorder;
        return vanillaBorder + mod.expand.getValue().floatValue();
    }
}
