package cn.sux1ng.client.mod;

import cn.sux1ng.client.mod.mods.combat.AutoClickerMod;
import cn.sux1ng.client.mod.mods.combat.AimbotMod;
import cn.sux1ng.client.mod.mods.combat.ClickSoundMod;
import cn.sux1ng.client.mod.mods.combat.CriticalsMod;
import cn.sux1ng.client.mod.mods.combat.HitSoundMod;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.combat.NoClickDelayMod;
import cn.sux1ng.client.mod.mods.combat.HitBoxMod;
import cn.sux1ng.client.mod.mods.combat.ReachMod;
import cn.sux1ng.client.mod.mods.combat.VelocityMod;
import cn.sux1ng.client.mod.mods.combat.WTapMod;
import cn.sux1ng.client.mod.mods.draw.*;
import cn.sux1ng.client.mod.mods.movement.FlyMod;
import cn.sux1ng.client.mod.mods.movement.KeepSprintMod;
import cn.sux1ng.client.mod.mods.movement.NoJumpDelayMod;
import cn.sux1ng.client.mod.mods.movement.NoSlowMod;
import cn.sux1ng.client.mod.mods.movement.SpeedMod;
import cn.sux1ng.client.mod.mods.movement.SprintMod;
import cn.sux1ng.client.mod.mods.movement.TargetStrafeMod;
import cn.sux1ng.client.mod.mods.misc.BlatantMod;
import cn.sux1ng.client.mod.mods.misc.TargetMod;
import cn.sux1ng.client.mod.mods.misc.AntiBotMod;
import cn.sux1ng.client.mod.mods.misc.DisablerMod;
import cn.sux1ng.client.mod.mods.player.AntiVoidMod;
import cn.sux1ng.client.mod.mods.player.AutoArmorMod;
import cn.sux1ng.client.mod.mods.player.AutoClutchMod;
import cn.sux1ng.client.mod.mods.player.AutoGappleMod;
import cn.sux1ng.client.mod.mods.player.AutoPotMod;
import cn.sux1ng.client.mod.mods.player.BlinkMod;
import cn.sux1ng.client.mod.mods.player.FastUseMod;
import cn.sux1ng.client.mod.mods.player.InventoryMoveMod;
import cn.sux1ng.client.mod.mods.player.NoFallMod;
import cn.sux1ng.client.mod.mods.player.ChestStealerMod;
import cn.sux1ng.client.mod.mods.player.InventoryCleanerMod;
import cn.sux1ng.client.mod.mods.player.DerpMod;
import cn.sux1ng.client.mod.mods.player.InventoryManagerMod;
import cn.sux1ng.client.mod.mods.player.SkinDerpMod;
import cn.sux1ng.client.mod.mods.player.TwerkMod;
import cn.sux1ng.client.mod.mods.render.*;
import cn.sux1ng.client.mod.mods.world.TimeChangerMod;
import cn.sux1ng.client.mod.mods.world.AutoGGMod;
import cn.sux1ng.client.mod.mods.world.AutoToolMod;
import cn.sux1ng.client.mod.mods.world.EagleMod;
import cn.sux1ng.client.mod.mods.world.FastBreakMod;
import cn.sux1ng.client.mod.mods.world.FastPlaceMod;
import cn.sux1ng.client.mod.mods.world.BedNukerMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import cn.sux1ng.client.ui.ClientLanguage;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

public class ModManager {
    private final List<Mod> mods = new ArrayList<>();
    private final LongSupplier clock;
    private final Map<Mod, Long> smartPressTimes = new IdentityHashMap<>();
    private final Map<Mod, Boolean> smartInitialStates = new IdentityHashMap<>();

    public ModManager() {
        this(System::currentTimeMillis);
    }

    public ModManager(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public List<Mod> getMods() {
        return mods;
    }

    public List<Mod> getEnableMods(){
        return mods.stream().filter(Mod::isEnable).collect(Collectors.toList());
    }

    /**
     * 按键按下时调用
     */
    public void onKey(int key){
        if (key == 0) return;
        if (YsmMod.handleHotkey(key)) return;
        long now = clock.getAsLong();
        for (Mod mod : mods) {
            if (mod.getKey() != key) continue;

            switch (mod.getBindMode()) {
                case TOGGLE:
                    mod.setEnable(!mod.isEnable());
                    break;
                case HOLD:
                    mod.setEnable(true);
                    break;
                case SMART:
                    if (!smartPressTimes.containsKey(mod)) {
                        smartPressTimes.put(mod, now);
                        smartInitialStates.put(mod, mod.isEnable());
                        try {
                            mod.setEnable(true);
                            if (!mod.isEnable()) {
                                // Action modules such as ClickGUI disable themselves after opening.
                                smartPressTimes.remove(mod);
                                smartInitialStates.remove(mod);
                            }
                        } catch (RuntimeException | Error failure) {
                            smartPressTimes.remove(mod);
                            smartInitialStates.remove(mod);
                            throw failure;
                        }
                    }
                    break;
            }
        }
    }

    /**
     * 按键松开时调用（HOLD/SMART 模式需要）
     */
    public void onKeyRelease(int key) {
        if (key == 0) return;
        long now = clock.getAsLong();
        for (Mod mod : mods) {
            if (mod.getKey() != key) continue;
            Long pressedAt = smartPressTimes.remove(mod);
            Boolean initiallyEnabled = smartInitialStates.remove(mod);
            switch (mod.getBindMode()) {
                case HOLD:
                    mod.setEnable(false);
                    break;
                case SMART:
                    if (pressedAt != null && initiallyEnabled != null) {
                        mod.setEnable(now - pressedAt < 250 ? !initiallyEnabled : initiallyEnabled);
                    }
                    break;
                case TOGGLE:
                default:
                    break;
            }
        }
    }

    public void load(){
        // Restore this permission before any restricted modules during config activation.
        mods.add(new BlatantMod());
        mods.add(new TargetMod());
        mods.add(new AntiBotMod());
        mods.add(new DisablerMod());
        mods.add(new LogoMod());
        mods.add(new SprintMod());
        mods.add(new ArrayListMod());
        mods.add(new ESPMod());
        mods.add(new TabMod());
        mods.add(new FastPlaceMod());
        mods.add(new FastBreakMod());
        mods.add(new NoClickDelayMod());
        mods.add(new AnimationsMod());
        mods.add(new FullBrightMod());
        mods.add(new AutoToolMod());
        mods.add(new NameTagMod());
        mods.add(new ClickGUIMod());
        mods.add(new BetterFontMod());
        mods.add(new AutoClickerMod());
        mods.add(new NoJumpDelayMod());
        mods.add(new EagleMod());
        mods.add(new TimeChangerMod());
        mods.add(new AutoGGMod());
        mods.add(new InfoHUDMod());
        mods.add(new ArmorHUDMod());
        mods.add(new KeystrokesMod());
        mods.add(new PotionHUDMod());
        mods.add(new LyricCardMod());
        mods.add(new HotbarMod());
        mods.add(new ScoreboardHUDMod());
        mods.add(new BetterChatMod());
        mods.add(new SpeedMod());
        mods.add(new TargetStrafeMod());
        mods.add(new FlyMod());
        mods.add(new KeepSprintMod());
        mods.add(new KillAuraMod());
        mods.add(new AimbotMod());
        mods.add(new VelocityMod());
        mods.add(new CriticalsMod());
        mods.add(new ReachMod());
        mods.add(new HitBoxMod());
        mods.add(new WTapMod());
        mods.add(new TargetHUDMod());
        mods.add(new ZoomMod());
        mods.add(new ClickSoundMod());
        mods.add(new HitSoundMod());
        mods.add(new CapeMod());
        mods.add(new NoSlowMod());
        // 趣味/视觉模块
        mods.add(new BreadcrumbsMod());
        mods.add(new JumpEffectMod());
        mods.add(new KillEffectMod());
        mods.add(new FloatingChestMod());
        mods.add(new IndicatorsMod());
        mods.add(new WhiteDrizzleMod());
        mods.add(new WarpTransitionMod());
        mods.add(new ModelModifierMod());
        mods.add(new HitParticlesMod());
        mods.add(new DamageParticlesMod());
        mods.add(new TracersMod());
        mods.add(new TrajectoriesMod());
        mods.add(new TNTTimerMod());
        mods.add(new DamageIndicatorMod());
        mods.add(new SelfTagMod());
        mods.add(new BlockOverlayMod());
        mods.add(new HandOutlineMod());
        mods.add(new TargetESPMod());
        mods.add(new ChunkAnimationMod());
        mods.add(new MeteorsMod());
        mods.add(new ShadersMod());
        mods.add(new MotionBlurMod());
        mods.add(new CustomSkyMod());
        mods.add(new CrosshairMod());
        mods.add(new YsmMod());
        mods.add(new NotificationsMod());
        mods.add(new StorageESPMod());
        mods.add(new ItemESPMod());
        mods.add(new FreeLookMod());
        mods.add(new ViewClipMod());
        mods.add(new PostProcessMod());
        mods.add(new SlashEffectMod());
        mods.add(new Cs2KnifeMod());
        mods.add(new ValorantKnifeMod());
        mods.add(new DerpMod());
        mods.add(new SkinDerpMod());
        mods.add(new TwerkMod());
        mods.add(new AntiVoidMod());
        mods.add(new NoFallMod());
        mods.add(new InventoryMoveMod());
        mods.add(new AutoArmorMod());
        mods.add(new InventoryManagerMod());
        mods.add(new InventoryCleanerMod());
        mods.add(new ChestStealerMod());
        mods.add(new AutoPotMod());
        mods.add(new AutoGappleMod());
        mods.add(new FastUseMod());
        mods.add(new AutoClutchMod());
        mods.add(new BlinkMod());
        mods.add(new BedNukerMod());
        mods.add(new ScaffoldMod());

        // 预设绑定模式
        EagleMod eagle = getByClass(EagleMod.class);
        eagle.setBindMode(Mod.BindMode.HOLD);
        SprintMod sprint = getByClass(SprintMod.class);
        sprint.setBindMode(Mod.BindMode.HOLD);
        ZoomMod zoom = getByClass(ZoomMod.class);
        zoom.setBindMode(Mod.BindMode.HOLD);

        // 预设 tag
        KillAuraMod ka = getByClass(KillAuraMod.class);
        ka.tagBy(ka.targetMode);  // 在 ArrayList 中显示目标模式
        SpeedMod sp = getByClass(SpeedMod.class);
        sp.tagBy(sp.mode);
        getByClass(TargetMod.class).setEnable(true);
        getByClass(AntiBotMod.class).setEnable(true);
        AutoClickerMod ac = getByClass(AutoClickerMod.class);
        ac.tagBy(ac.mode);
    }

    public Mod getByName(String name){
        if (name == null) return null;
        for (Mod mod : mods) {
            if (name.equalsIgnoreCase(mod.getName()) || name.equals(ClientLanguage.module(mod))) {
                return mod;
            }
        }
        if ("VarlorantKnife".equalsIgnoreCase(name) || "Kogitsune".equalsIgnoreCase(name)) {
            return getByClass(ValorantKnifeMod.class);
        }
        if ("BedAura2".equalsIgnoreCase(name) || "BedAura".equalsIgnoreCase(name)) {
            return getByClass(BedNukerMod.class);
        }
        if ("VictoryEffect".equalsIgnoreCase(name) || "冠军胜利特效".equals(name)) {
            return getByClass(KillEffectMod.class);
        }
        return null;
    }

    /** Changes a binding while releasing any temporary Hold/Smart activation. */
    public void setBinding(Mod mod, int key, Mod.BindMode mode) {
        Boolean initial = smartInitialStates.remove(mod);
        smartPressTimes.remove(mod);
        if (initial != null) mod.setEnable(initial);
        else if ((mod.getBindMode() == Mod.BindMode.HOLD || mode == Mod.BindMode.HOLD) && mod.isEnable()) mod.setEnable(false);
        mod.setKey(key);
        mod.setBindMode(mode);
    }

    public List<Mod> getByCategory(Category category){
        return mods.stream().filter(mod -> mod.getCategory() == category).collect(Collectors.toList());
    }

    public <T extends Mod> T getByClass(Class<T> modClass){
        for (Mod mod : mods) {
            if (mod.getClass() == modClass) {
                return (T) mod;
            }
        }
        return null;
    }
}
