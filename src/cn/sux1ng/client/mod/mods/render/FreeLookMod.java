package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import net.minecraft.util.MathHelper;
import org.lwjgl.input.Keyboard;

/**
 * NeoRaven 360-degree FreeLook (hold Alt): unlocks third-person camera orbit without rotating the player.
 */
public final class FreeLookMod extends Mod {
    public final BooleanValue invertPitch = new BooleanValue("InvertPitch", false);

    private boolean active;
    private int savedPerspective;
    private float cameraYaw;
    private float cameraPitch;

    public FreeLookMod() {
        super("FreeLook", Category.RENDER);
        setKey(Keyboard.KEY_LMENU);
        setBindMode(BindMode.HOLD);
        addValues(invertPitch);
    }

    @Override
    public void enable() {
        if (mc == null || mc.thePlayer == null || mc.gameSettings == null) {
            active = false;
            return;
        }
        savedPerspective = mc.gameSettings.thirdPersonView;
        cameraYaw = mc.thePlayer.rotationYaw;
        cameraPitch = mc.thePlayer.rotationPitch;
        if (mc.gameSettings.thirdPersonView == 0) {
            mc.gameSettings.thirdPersonView = 1;
            if (mc.renderGlobal != null) mc.renderGlobal.setDisplayListEntitiesDirty();
        }
        active = true;
    }

    @Override
    public void disable() {
        if (active && mc != null && mc.gameSettings != null) {
            mc.gameSettings.thirdPersonView = savedPerspective;
            if (mc.renderGlobal != null) mc.renderGlobal.setDisplayListEntitiesDirty();
        }
        active = false;
    }

    @Override
    public void update() {
        if (active && (mc == null || mc.thePlayer == null || mc.theWorld == null)) {
            active = false;
        }
    }

    private static FreeLookMod activeInstance() {
        if (MeowClient.modManager == null) return null;
        FreeLookMod mod = MeowClient.modManager.getByClass(FreeLookMod.class);
        return (mod != null && mod.isEnable() && mod.active && mod.mc != null && mod.mc.thePlayer != null) ? mod : null;
    }

    public static boolean isFreeLooking() {
        return activeInstance() != null;
    }

    /** Hooked from EntityRenderer before thePlayer.setAngles() so mouse delta orbits camera only. */
    public static boolean consumeMouseDelta(float deltaYaw, float deltaPitch) {
        FreeLookMod mod = activeInstance();
        if (mod == null) return false;
        mod.cameraYaw += deltaYaw;
        mod.cameraPitch = MathHelper.clamp_float(
                mod.cameraPitch + (mod.invertPitch.getValue() ? -deltaPitch : deltaPitch),
                -90.0F, 90.0F);
        return true;
    }

    public static float getCameraYaw(float fallbackYaw) {
        FreeLookMod mod = activeInstance();
        return mod != null ? mod.cameraYaw : fallbackYaw;
    }

    public static float getCameraPitch(float fallbackPitch) {
        FreeLookMod mod = activeInstance();
        return mod != null ? mod.cameraPitch : fallbackPitch;
    }
}
