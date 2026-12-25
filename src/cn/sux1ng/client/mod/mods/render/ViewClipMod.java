package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.NumberValue;

/** Removes third-person camera wall collision clipping and allows customizing camera orbit distance. */
public final class ViewClipMod extends Mod {
    public final NumberValue distance = new NumberValue("Distance", 4.0, 2.0, 8.0, 0.25);

    public ViewClipMod() {
        super("ViewClip", Category.RENDER);
        addValues(distance);
    }

    public static boolean isClipDisabled() {
        if (MeowClient.modManager == null) return false;
        ViewClipMod mod = MeowClient.modManager.getByClass(ViewClipMod.class);
        return mod != null && mod.isEnable();
    }

    public static double cameraDistance(double defaultDistance) {
        if (MeowClient.modManager == null) return defaultDistance;
        ViewClipMod mod = MeowClient.modManager.getByClass(ViewClipMod.class);
        return (mod != null && mod.isEnable()) ? mod.distance.getValue() : defaultDistance;
    }
}
