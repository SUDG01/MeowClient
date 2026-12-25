package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.notification.NotificationManager;
import cn.sux1ng.client.util.SoundUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.util.ResourceLocation;

/**
 * Toggleable NeoRaven-style bottom-right frosted pill notifications & module toggle sound engine.
 * Supports Celestial, Nursultan, Smooth, Classic (genuine NeoRaven OGG samples), and Vanilla Lever.
 */
public final class NotificationsMod extends Mod {
    private static volatile boolean suppressSounds;

    public final ModeValue style = new ModeValue("Style", "Pill", new String[]{"Pill", "Card"});
    public final BooleanValue frosted = new BooleanValue("Frosted", true);
    public final BooleanValue progressBar = new BooleanValue("ProgressBar", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final BooleanValue moduleToggles = new BooleanValue("ModuleToggles", true);
    public final BooleanValue toggleSound = new BooleanValue("ToggleSound", true);
    public final ModeValue soundStyle = new ModeValue("SoundStyle", "Celestial",
            new String[]{"Celestial", "Nursultan", "Smooth", "Classic", "Lever"});
    public final NumberValue volume = new NumberValue("Volume", 0.70, 0.05, 1.5, 0.05)
            .setVisibility(() -> toggleSound.getValue());

    public NotificationsMod() {
        super("Notifications", Category.HUD);
        soundStyle.setVisibility(() -> toggleSound.getValue());
        addValues(style, frosted, progressBar, outlineGlow, moduleToggles, toggleSound, soundStyle, volume);
        setEnable(true);
    }

    @Override
    public void disable() {
        NotificationManager.clear();
    }

    public static NotificationsMod getInstance() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(NotificationsMod.class);
    }

    public static boolean isShowingNotifications() {
        NotificationsMod mod = getInstance();
        return mod == null || mod.isEnable();
    }

    public static boolean shouldNotifyModuleToggle() {
        NotificationsMod mod = getInstance();
        return mod == null || (mod.isEnable() && mod.moduleToggles.getValue());
    }

    public static void setSuppressSounds(boolean suppress) {
        suppressSounds = suppress;
    }

    /** Plays the configured NeoRaven module enable/disable sound effect. */
    public static void playToggleSound(boolean enabled) {
        if (suppressSounds) return;
        NotificationsMod mod = getInstance();
        if (mod == null || !mod.toggleSound.getValue()) return;

        String mode = mod.soundStyle.getValue();
        float vol = mod.volume.getValue().floatValue();
        if ("Lever".equals(mode)) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSoundHandler() != null) {
                mc.getSoundHandler().playSound(PositionedSoundRecord.create(
                        new ResourceLocation("random.click"), enabled ? 0.6f : 0.5f));
            }
            return;
        }
        String res = resolveToggleSample(mode, enabled);
        if (res != null) {
            SoundUtil.playResource(res, vol, 1.0f);
        }
    }

    public static String resolveToggleSample(String styleName, boolean enabled) {
        String suffix = enabled ? "_on.ogg" : "_off.ogg";
        if ("Celestial".equals(styleName)) return "neoraven/toggle_celestial" + suffix;
        if ("Nursultan".equals(styleName)) return "neoraven/toggle_nursultan" + suffix;
        if ("Smooth".equals(styleName)) return "neoraven/toggle_smooth" + suffix;
        if ("Classic".equals(styleName)) return "neoraven/toggle" + suffix;
        return null;
    }
}
