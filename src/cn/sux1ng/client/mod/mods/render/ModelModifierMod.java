package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/**
 * Independent Self &amp; Others player model modifier + FireScale adapted from NeoRaven B2.6:
 * <ul>
 *   <li><b>SelfBaby / OthersBaby</b>: Renders player models in cute compact baby proportions.</li>
 *   <li><b>SelfRiding / OthersRiding</b>: Forces seated riding leg posture while moving.</li>
 *   <li><b>SelfHideArmor / OthersHideArmor</b>: Hides armor layers cleanly to showcase skins.</li>
 *   <li><b>FireScale</b>: Scales down intrusive first-person &amp; entity burning flames (0.2x - 1.0x).</li>
 * </ul>
 */
public final class ModelModifierMod extends Mod {
    public final BooleanValue selfBaby = new BooleanValue("SelfBaby", false);
    public final BooleanValue selfRiding = new BooleanValue("SelfRiding", false);
    public final BooleanValue selfHideArmor = new BooleanValue("SelfHideArmor", false);
    public final BooleanValue othersBaby = new BooleanValue("OthersBaby", false);
    public final BooleanValue othersRiding = new BooleanValue("OthersRiding", false);
    public final BooleanValue othersHideArmor = new BooleanValue("OthersHideArmor", false);
    public final NumberValue fireScale = new NumberValue("FireScale", 0.65, 0.20, 1.00, 0.05);

    public ModelModifierMod() {
        super("ModelModifier", Category.RENDER);
        addValues(selfBaby, selfRiding, selfHideArmor, othersBaby, othersRiding, othersHideArmor, fireScale);
    }

    public static ModelModifierMod active() {
        if (MeowClient.modManager == null) return null;
        ModelModifierMod mod = MeowClient.modManager.getByClass(ModelModifierMod.class);
        return mod != null && mod.isEnable() ? mod : null;
    }

    private static boolean isLocalPlayer(EntityLivingBase entity) {
        Minecraft mc = Minecraft.getMinecraft();
        return mc != null && entity != null && entity == mc.thePlayer;
    }

    public static boolean shouldRenderBaby(EntityLivingBase entity) {
        ModelModifierMod mod = active();
        if (mod == null || !(entity instanceof EntityPlayer)) return false;
        return isLocalPlayer(entity) ? mod.selfBaby.getValue() : mod.othersBaby.getValue();
    }

    public static boolean shouldRenderRiding(EntityLivingBase entity) {
        ModelModifierMod mod = active();
        if (mod == null || !(entity instanceof EntityPlayer)) return false;
        return isLocalPlayer(entity) ? mod.selfRiding.getValue() : mod.othersRiding.getValue();
    }

    public static boolean shouldHideArmor(EntityLivingBase entity) {
        ModelModifierMod mod = active();
        if (mod == null || !(entity instanceof EntityPlayer)) return false;
        return isLocalPlayer(entity) ? mod.selfHideArmor.getValue() : mod.othersHideArmor.getValue();
    }

    /** Returns fire overlay scale in {@code [0.2, 1.0]} (returns {@code 1.0} when module is disabled). */
    public static float fireOverlayScale() {
        ModelModifierMod mod = active();
        if (mod == null) return 1.0F;
        return Math.max(0.20F, Math.min(1.00F, mod.fireScale.getValue().floatValue()));
    }
}
