package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.AttackEvent;
import cn.sux1ng.client.events.impl.PacketReceiveEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.model.ValorantFinisherModel;
import cn.sux1ng.client.render.model.VictoryEffectRenderer;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.util.SoundUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S13PacketDestroyEntities;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Authentic VALORANT Kill Feedback &amp; 3D Last-Kill Finisher extracted directly from local
 * VALORANT UE 5.3 assets:
 * <ul>
 *   <li><b>Official Riot KillBanners</b>: Mystbloom (Spirit, 4 chromas), DarkRose (Rose, 4 chromas),
 *       and Classic (Base) with genuine layered Frame, Ring, 5-pip radial wheel, Center Emblem,
 *       Headshot star, and ACE petal burst.</li>
 *   <li><b>Official Riot 3D Finishers</b>: 79-bone skeletally animated blooming Mystbloom Giant Lotus
 *       + 3D Garden Flowers + Mandala/Carpet Decal + Ascending Energy Ribbons, OR the 10,279-tri
 *       DarkRose Black Marble &amp; Crimson Rose Monument + Swirling Gothic Ribbons — rendered in
 *       pure Vulkan.</li>
 *   <li><b>Official Riot Wwise Audio</b>: Genuine decoded 1K–5K ACE kill chimes and multi-stem
 *       finisher soundtracks per style, plus optional drop-in overrides in
 *       {@code MeowClient/sounds/valorant/}.</li>
 * </ul>
 */
public final class KillEffectMod extends Mod {
    public static final String KB_RES_BASE = "/assets/meowclient/killeffects/valorant_real/";

    private static final long TRACK_WINDOW_MS = 6500L;
    private static final long KILL_DEDUP_MS = 4500L;
    private static final long CHAT_DEDUP_MS = 1800L;
    private static final long GAME_END_LINK_MS = 9000L;
    private static final long BANNER_NORMAL_MS = 2400L;
    private static final long BANNER_ACE_MS = 4000L;
    private static final long FINISHER_DURATION_MS = 6200L;
    private static final Pattern COLOR_CODES = Pattern.compile("\u00a7[0-9A-FK-ORa-fk-or]");

    public final ModeValue style = new ModeValue("Style", "Mystbloom",
            new String[]{"Mystbloom", "Ayakashi", "Kuronami", "Reaver", "Singularity", "Elderflame", "DarkRose", "Classic"});
    public final ModeValue palette = new ModeValue("Palette", "Pink", new String[]{"Pink", "Blue", "Orange", "Purple", "Theme"});
    public final ModeValue finisherTrigger = new ModeValue("FinisherTrigger", "LastKill", new String[]{"LastKill", "LastOrAce", "EveryKill"});
    public final BooleanValue sound = new BooleanValue("Sound", true);
    public final NumberValue volume = new NumberValue("Volume", 0.85, 0.1, 1.5, 0.05)
            .setVisibility(() -> sound.getValue());
    public final BooleanValue killBanner = new BooleanValue("KillBanner", true);
    public final BooleanValue showText = new BooleanValue("ShowText", false)
            .setVisibility(() -> killBanner.getValue());
    public final NumberValue scale = new NumberValue("Scale", 1.0, 0.6, 1.8, 0.05)
            .setVisibility(() -> killBanner.getValue());
    public final NumberValue bannerY = new NumberValue("BannerY", 78, 15, 92, 1)
            .setVisibility(() -> killBanner.getValue());
    public final BooleanValue finisher3D = new BooleanValue("Finisher3D", true);
    public final BooleanValue screenFlash = new BooleanValue("ScreenFlash", true);
    public final BooleanValue chatDetect = new BooleanValue("ChatDetect", true);
    public final BooleanValue autoReset = new BooleanValue("AutoReset", true);
    public final NumberValue streakWindow = new NumberValue("StreakWindow", 12, 4, 30, 1);

    // Merged VALORANT Champions Victory Effects (Champions 2023 Trophy Stage & Champions 2021 Blood-Moon Eclipse)
    public final BooleanValue victoryEffect = new BooleanValue("VictoryEffect", true);
    public final ModeValue victoryMode = new ModeValue("VictoryMode", "Champions2023",
            new String[]{"Champions2023", "Champions2021"});
    public final BooleanValue showGiant = new BooleanValue("ShowGiant", true);
    public final BooleanValue victorySound = new BooleanValue("VictorySound", true);
    public final BooleanValue victoryDebug = new BooleanValue("VictoryDebug", false);

    private static final double VICTORY_DUR_2021_ORB = 19.0;
    private static final double VICTORY_DUR_2021_ECLIPSE = 37.0;
    private static final double VICTORY_DUR_2023_INTRO = 21.0;
    private static final double VICTORY_DUR_2023_EXTENDED = 43.0;

    private enum VictorySceneKind { NONE, CHAMPIONS_2021_ORB, CHAMPIONS_2021_ECLIPSE, CHAMPIONS_2023 }

    private VictorySceneKind victoryKind = VictorySceneKind.NONE;
    private long victoryStartNs;
    private double victoryOriginX, victoryOriginY, victoryOriginZ;
    private double victoryStartPlayerX, victoryStartPlayerY, victoryStartPlayerZ;
    private float victoryAnchorYaw;
    private double victoryHeadingDeg;
    private ResourceLocation victoryVictimSkin;
    private boolean victoryBurstPlayed;
    private boolean victoryInsideStage;
    private long victoryEntryNs;
    private double victoryEntryFrom;
    private double victoryDuration;
    private SoundUtil.AudioHandle victoryMusicHandle;
    private SoundUtil.AudioHandle victorySfxHandle;

    private final LongSupplier clock;
    private final Map<Integer, TrackedTarget> tracked = new ConcurrentHashMap<>();
    private final Map<Integer, Long> killedEntityIds = new ConcurrentHashMap<>();
    private final List<ActiveFinisher> finishers = new CopyOnWriteArrayList<>();

    // Cached authentic Riot KillBanner UI textures (linear filtered DynamicTextures)
    private final Map<String, ResourceLocation> bannerTexCache = new HashMap<>();
    private TextureManager loadedTextureManager;

    private volatile World world;
    private volatile EntityPlayerSP player;
    private volatile int streak;
    private volatile boolean resetNextKill;
    private int lastPlayerTicks;
    private volatile long lastKillMs;
    private volatile long lastFinisherMs;
    private volatile boolean hasLastKillPos;
    private volatile double lastKillX, lastKillY, lastKillZ;
    private volatile long bannerStartMs;
    private volatile int bannerStreak;
    private volatile boolean bannerHeadshot;
    private volatile boolean bannerFinalKill;
    private volatile String bannerVictim = "";

    public KillEffectMod() {
        this(System::currentTimeMillis);
    }

    public KillEffectMod(LongSupplier clock) {
        super("KillEffect", Category.RENDER);
        this.clock = Objects.requireNonNull(clock, "clock");
        victoryMode.setVisibility(() -> victoryEffect.getValue());
        showGiant.setVisibility(() -> victoryEffect.getValue() && victoryMode.is("Champions2021"));
        victorySound.setVisibility(() -> victoryEffect.getValue());
        victoryDebug.setVisibility(() -> victoryEffect.getValue());
        addValues(style, palette, finisherTrigger, sound, volume, killBanner, showText, scale, bannerY,
                finisher3D, screenFlash, chatDetect, autoReset, streakWindow,
                victoryEffect, victoryMode, showGiant, victorySound, victoryDebug);
        tagBy(style);
    }

    @Override
    public void enable() {
        resetState();
        if (mc != null) {
            world = mc.theWorld;
            player = mc.thePlayer;
        }
    }

    @Override
    public void disable() {
        resetState();
    }

    private void resetState() {
        tracked.clear();
        killedEntityIds.clear();
        finishers.clear();
        streak = 0;
        resetNextKill = false;
        lastPlayerTicks = 0;
        lastKillMs = 0L;
        lastFinisherMs = 0L;
        hasLastKillPos = false;
        bannerStartMs = 0L;
        bannerStreak = 0;
        bannerHeadshot = false;
        bannerFinalKill = false;
        bannerVictim = "";
        world = null;
        player = null;
        stopVictory();
    }

    private boolean syncWorld() {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) {
            if (world != null || player != null) resetState();
            return false;
        }
        if (world == null && player == null) {
            world = mc.theWorld;
            player = mc.thePlayer;
        } else if (world != mc.theWorld || player != mc.thePlayer) {
            resetState();
            world = mc.theWorld;
            player = mc.thePlayer;
        }
        if (player.isDead || player.getHealth() <= 0f) {
            streak = 0;
        }
        return true;
    }

    /** Resets active kill streak back to 0 without cutting off an already-playing finisher/banner. */
    public void resetStreak() {
        streak = 0;
        lastKillMs = 0L;
        resetNextKill = false;
    }

    public int getStreak() {
        if (autoReset.getValue() && streak > 0 && lastKillMs > 0L) {
            long windowMs = streakWindow.getValue().longValue() * 1000L;
            if (clock.getAsLong() - lastKillMs > windowMs) {
                resetStreak();
            }
        }
        return streak;
    }

    public int getBannerStreak() {
        return bannerStreak;
    }

    public String getBannerVictim() {
        return bannerVictim;
    }

    public int activeFinisherCount() {
        long now = clock.getAsLong();
        finishers.removeIf(f -> now - f.startMs >= FINISHER_DURATION_MS);
        return finishers.size();
    }

    public boolean isBannerActive() {
        if (bannerStartMs <= 0L || bannerStreak <= 0) return false;
        long duration = (bannerStreak >= 5 || bannerFinalKill) ? BANNER_ACE_MS : BANNER_NORMAL_MS;
        return clock.getAsLong() - bannerStartMs < duration;
    }

    /** Previews authentic VALORANT 1K–6K KillBanner &amp; genuine Wwise audio. */
    public void triggerPreviewKill() {
        syncWorld();
        long now = clock.getAsLong();
        if (streak >= 6) {
            streak = 0;
            lastKillMs = 0L;
        }
        double fx = 0, fy = 0, fz = 0;
        boolean hasPos = false;
        if (mc != null && mc.thePlayer != null) {
            double[] pos = projectPreviewPoint(mc.theWorld, mc.thePlayer, 6.2);
            fx = pos[0];
            fy = pos[1];
            fz = pos[2];
            hasPos = true;
        }
        String[] sampleNames = {"Jett", "Reyna", "Omen", "Sova", "Viper", "Clove"};
        int nextIdx = Math.min(5, streak);
        boolean isLastPreview = nextIdx >= 4 && finisherTrigger.is("LastOrAce");
        recordKill(now, -1, sampleNames[nextIdx], hasPos, fx, fy, fz, nextIdx == 0 || nextIdx >= 4, isLastPreview);
    }

    /** Previews the full 3D Last-Kill / Game-End VALORANT Finisher + 5K ACE Banner + Wwise audio. */
    public void triggerPreviewFinisher() {
        syncWorld();
        long now = clock.getAsLong();
        double fx = 0, fy = 0, fz = 0;
        boolean hasPos = false;
        if (mc != null && mc.thePlayer != null) {
            double[] pos = projectPreviewPoint(mc.theWorld, mc.thePlayer, 7.2);
            fx = pos[0];
            fy = pos[1];
            fz = pos[2];
            hasPos = true;
        }
        streak = 4; // Advance into 5K ACE for full showcase
        lastKillMs = now;
        recordKill(now, -1, "Viper", hasPos, fx, fy, fz, true, true);
    }

    private static double[] projectPreviewPoint(World w, EntityPlayerSP p, double fallbackDist) {
        net.minecraft.util.Vec3 look = p.getLook(1.0f);
        double eyeX = p.posX;
        double eyeY = p.posY + p.getEyeHeight();
        double eyeZ = p.posZ;
        if (w != null) {
            net.minecraft.util.Vec3 start = new net.minecraft.util.Vec3(eyeX, eyeY, eyeZ);
            net.minecraft.util.Vec3 end = start.addVector(look.xCoord * 14.0, look.yCoord * 14.0, look.zCoord * 14.0);
            net.minecraft.util.MovingObjectPosition mop = w.rayTraceBlocks(start, end, false, true, false);
            if (mop != null && mop.typeOfHit == net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK
                    && mop.hitVec != null) {
                double dx = mop.hitVec.xCoord - eyeX;
                double dy = mop.hitVec.yCoord - eyeY;
                double dz = mop.hitVec.zCoord - eyeZ;
                if (dx * dx + dy * dy + dz * dz >= 9.0) {
                    return new double[]{mop.hitVec.xCoord, mop.hitVec.yCoord, mop.hitVec.zCoord};
                }
            }
        }
        double fx = eyeX + look.xCoord * fallbackDist;
        double fz = eyeZ + look.zCoord * fallbackDist;
        double fy = resolveGroundY(w, fx, eyeY + look.yCoord * fallbackDist, fz);
        return new double[]{fx, fy, fz};
    }

    @EventTarget
    public void onAttack(AttackEvent event) {
        if (!syncWorld() || event.getPlayer() != player || !(event.getTarget() instanceof EntityLivingBase)) return;
        EntityLivingBase target = (EntityLivingBase) event.getTarget();
        if (target == player || target.worldObj != world || !TargetRules.canRender(target)) return;
        if (!target.isEntityAlive() || target.getHealth() <= 0f) return;

        long now = clock.getAsLong();
        boolean crit = player.fallDistance > 0.0F && !player.onGround && !player.isOnLadder()
                && !player.isInWater() && !player.isRiding();
        String name = sanitizeName(target.getName());
        tracked.put(target.getEntityId(), new TrackedTarget(
                target, target.getEntityId(), name,
                target.posX, target.posY, target.posZ, target.getHealth(), now, crit));
        if (tracked.size() > 32) {
            Iterator<Integer> it = tracked.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
    }

    @EventTarget
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event == null || event.getPacket() == null) return;
        final Packet<?> pkt = event.getPacket();
        final long now = clock.getAsLong();
        if (mc != null && !mc.isCallingFromMinecraftThread()) {
            try {
                mc.addScheduledTask(() -> handlePacket(pkt, now));
                return;
            } catch (NullPointerException ignored) {
                // Headless mock Minecraft without scheduledTasks queue runs inline below.
            }
        }
        handlePacket(pkt, now);
    }

    private void handlePacket(Packet<?> pkt, long now) {
        if (!isEnable() || !syncWorld() || pkt == null) return;

        if (pkt instanceof S07PacketRespawn) {
            if (autoReset.getValue()) resetStreak();
            return;
        }

        if (pkt instanceof S19PacketEntityStatus) {
            S19PacketEntityStatus status = (S19PacketEntityStatus) pkt;
            if (status.getOpCode() == 3) {
                Entity ent = status.getEntity(world);
                if (ent instanceof EntityLivingBase) {
                    TrackedTarget hit = tracked.remove(ent.getEntityId());
                    if (hit != null && now - hit.lastHitMs <= TRACK_WINDOW_MS) {
                        boolean lastAlive = isLastLivingEnemy((EntityLivingBase) ent);
                        recordKill(now, hit.entityId, hit.name, true, ent.posX, ent.posY, ent.posZ, hit.headshot, lastAlive);
                    }
                }
            }
            return;
        }

        if (pkt instanceof S13PacketDestroyEntities) {
            int[] ids = ((S13PacketDestroyEntities) pkt).getEntityIDs();
            if (ids == null) return;
            for (int id : ids) {
                TrackedTarget hit = tracked.get(id);
                if (hit != null && now - hit.lastHitMs <= 1400L && hit.lastHealth <= 8.5f) {
                    tracked.remove(id);
                    boolean lastAlive = isLastLivingEnemy(hit.entity);
                    recordKill(now, hit.entityId, hit.name, true, hit.lastX, hit.lastY, hit.lastZ, hit.headshot, lastAlive);
                }
            }
            return;
        }

        if (chatDetect.getValue() && pkt instanceof S02PacketChat) {
            S02PacketChat chat = (S02PacketChat) pkt;
            if (chat.getChatComponent() == null) return;
            String raw = chat.getChatComponent().getUnformattedText();
            if (raw == null || raw.isEmpty()) return;
            String clean = COLOR_CODES.matcher(raw).replaceAll("").trim();
            handleChatMessage(clean, now);
        }
    }

    /** Processes server chat kill feeds and game-end / victory announcements. */
    public void handleChatMessage(String clean, long now) {
        if (clean == null || clean.isEmpty()) return;
        String me = player != null ? player.getName() : "";

        if (me != null && !me.isEmpty()) {
            ChatKillResult parsed = parseChatKill(clean, me);
            if (parsed != null) {
                if (now - lastKillMs <= CHAT_DEDUP_MS && parsed.victim.equalsIgnoreCase(bannerVictim)) {
                    if (parsed.finalKill && now - lastFinisherMs > 2500L) {
                        triggerMystbloomFinisherAt(now, hasLastKillPos, lastKillX, lastKillY, lastKillZ);
                    }
                    return;
                }
                double vx = player.posX, vy = player.posY, vz = player.posZ;
                boolean hasPos = false;
                boolean hs = false;
                for (Iterator<TrackedTarget> it = tracked.values().iterator(); it.hasNext(); ) {
                    TrackedTarget t = it.next();
                    if (t.name.equalsIgnoreCase(parsed.victim)) {
                        vx = t.lastX;
                        vy = t.lastY;
                        vz = t.lastZ;
                        hasPos = true;
                        hs = t.headshot;
                        it.remove();
                        break;
                    }
                }
                if (!hasPos && player != null) {
                    double rad = Math.toRadians(player.rotationYaw);
                    vx = player.posX - Math.sin(rad) * 5.2;
                    vz = player.posZ + Math.cos(rad) * 5.2;
                    vy = resolveGroundY(world, vx, player.posY, vz);
                    hasPos = true;
                }
                recordKill(now, -1, parsed.victim, hasPos, vx, vy, vz, hs, parsed.finalKill);
                return;
            }
        }

        if (isGameEndMessage(clean)) {
            if (now - lastFinisherMs > 3000L) {
                boolean recentKill = lastKillMs > 0L && (now - lastKillMs) <= GAME_END_LINK_MS;
                if (recentKill) {
                    double fx = lastKillX, fy = lastKillY, fz = lastKillZ;
                    boolean hasPos = hasLastKillPos;
                    if (!hasPos && player != null) {
                        double rad = Math.toRadians(player.rotationYaw);
                        fx = player.posX - Math.sin(rad) * 5.5;
                        fz = player.posZ + Math.cos(rad) * 5.5;
                        fy = resolveGroundY(world, fx, player.posY, fz);
                        hasPos = true;
                    }
                    triggerMystbloomFinisherAt(now, hasPos, fx, fy, fz);
                }
            }
            if (autoReset.getValue()) {
                resetStreak();
            }
            return;
        }

        if (autoReset.getValue() && isRoundResetMessage(clean)) {
            resetStreak();
        }
    }

    @Override
    public void update() {
        updateVictory();
        if (!syncWorld()) return;
        long now = clock.getAsLong();
        pruneCaches(now);

        if (autoReset.getValue()) {
            if (player.isDead || player.deathTime > 0 || player.getHealth() <= 0f || player.ticksExisted < lastPlayerTicks) {
                resetStreak();
            }
            lastPlayerTicks = player.ticksExisted;
            if (streak > 0 && lastKillMs > 0L) {
                long windowMs = streakWindow.getValue().longValue() * 1000L;
                if (now - lastKillMs > windowMs) {
                    resetStreak();
                }
            }
        }

        Iterator<Map.Entry<Integer, TrackedTarget>> it = tracked.entrySet().iterator();
        while (it.hasNext()) {
            TrackedTarget t = it.next().getValue();
            if (now - t.lastHitMs > TRACK_WINDOW_MS) {
                it.remove();
                continue;
            }
            EntityLivingBase ent = t.entity;
            if (ent == null || ent.worldObj != world) {
                it.remove();
                continue;
            }
            t.lastX = ent.posX;
            t.lastY = ent.posY;
            t.lastZ = ent.posZ;
            float hp = ent.getHealth();
            if (Float.isFinite(hp)) t.lastHealth = hp;

            if (ent.isDead || ent.deathTime > 0 || (Float.isFinite(hp) && hp <= 0f)) {
                it.remove();
                boolean lastAlive = isLastLivingEnemy(ent);
                recordKill(now, t.entityId, t.name, true, t.lastX, t.lastY, t.lastZ, t.headshot, lastAlive);
            }
        }
    }

    private boolean isLastLivingEnemy(EntityLivingBase victim) {
        if (world == null || player == null || world.loadedEntityList == null) return false;
        boolean pvpVictim = victim instanceof EntityPlayer;
        double maxDistSq = pvpVictim ? (96.0 * 96.0) : (32.0 * 32.0);
        for (Entity e : world.loadedEntityList) {
            if (e == null || e == player || e == victim || !(e instanceof EntityLivingBase)) continue;
            if (pvpVictim && !(e instanceof EntityPlayer)) continue;
            if (!pvpVictim && e instanceof EntityPlayer) continue;
            EntityLivingBase living = (EntityLivingBase) e;
            if (living.isDead || living.deathTime > 0 || !living.isEntityAlive()) continue;
            float hp = living.getHealth();
            if (!Float.isFinite(hp) || hp <= 0f) continue;
            if (player.getDistanceSqToEntity(living) > maxDistSq) continue;
            if (!TargetRules.canAttack(living)) continue;
            return false;
        }
        return true;
    }

    /** Triggered by {@link cn.sux1ng.client.util.FakePlayer} when the practice target is eliminated. */
    public void onPracticeKill(String victimName, double x, double y, double z, ResourceLocation skin) {
        syncWorld();
        recordKill(clock.getAsLong(), -1, victimName != null ? victimName : "Practice_Bot",
                true, x, y, z, true, finisherTrigger.is("LastOrAce") || finisherTrigger.is("EveryKill"));
        if (victoryEffect.getValue()) {
            startVictoryScene(victoryMode.is("Champions2021") ? VictorySceneKind.CHAMPIONS_2021_ORB : VictorySceneKind.CHAMPIONS_2023,
                    x, y, z, skin);
        }
    }

    /** Records a confirmed kill, updates streak, plays authentic Wwise audio, and triggers the 3D Finisher when warranted. */
    public void recordKill(long now, int entityId, String victimName,
                           boolean hasPos, double x, double y, double z,
                           boolean headshot, boolean isLastKill) {
        if (entityId >= 0) {
            Long prev = killedEntityIds.get(entityId);
            if (prev != null && now - prev < KILL_DEDUP_MS) return;
            killedEntityIds.put(entityId, now);
        }
        if (hasPos && victoryEffect.getValue() && victoryDebug.getValue()) {
            ResourceLocation skin = mc != null && mc.thePlayer != null ? mc.thePlayer.getLocationSkin() : null;
            startVictoryScene(victoryMode.is("Champions2021") ? VictorySceneKind.CHAMPIONS_2021_ORB : VictorySceneKind.CHAMPIONS_2023,
                    x, y, z, skin);
        }

        long windowMs = streakWindow.getValue().longValue() * 1000L;
        boolean expired = lastKillMs <= 0L
                || (now - lastKillMs > windowMs)
                || (autoReset.getValue() && (resetNextKill || streak >= 6));
        if (!expired) {
            streak = Math.min(6, streak + 1);
        } else {
            streak = 1;
            resetNextKill = false;
        }
        lastKillMs = now;
        if (autoReset.getValue() && (isLastKill || streak >= 6)) {
            resetNextKill = true;
        }
        if (hasPos) {
            hasLastKillPos = true;
            lastKillX = x;
            lastKillY = y;
            lastKillZ = z;
        }

        bannerStartMs = now;
        bannerStreak = streak;
        bannerHeadshot = headshot;
        bannerFinalKill = isLastKill;
        bannerVictim = victimName != null ? victimName : "";

        boolean shouldFinisher = finisher3D.getValue() && (
                finisherTrigger.is("EveryKill")
                        || (finisherTrigger.is("LastOrAce") && (isLastKill || streak >= 5))
                        || isLastKill
        );

        if (sound.getValue()) {
            playValorantKillSound(streak);
        }
        if (shouldFinisher) {
            triggerMystbloomFinisherAt(now, hasPos, x, y, z);
        }
        if (MeowClient.modManager != null && hasPos) {
            SlashEffectMod slashMod = MeowClient.modManager.getByClass(SlashEffectMod.class);
            if (slashMod != null && slashMod.isEnable()) {
                slashMod.triggerKillSlash(entityId, x, y, z);
            }
        }
    }

    /** Triggers the authentic 3D VALORANT Finisher (Mystbloom 79-bone Lotus or DarkRose Monument) + Wwise finisher audio. */
    public void triggerMystbloomFinisherAt(long now, boolean hasPos, double x, double y, double z) {
        lastFinisherMs = now;
        bannerFinalKill = true;
        if (bannerStartMs <= 0L) {
            bannerStartMs = now;
            if (bannerStreak <= 0) bannerStreak = Math.max(1, streak);
        }
        String activeStyle = style.getValue();
        String activeChroma = chromaKey();
        boolean tintMode = palette.is("Theme") || style.is("Classic");
        if (finisher3D.getValue() && hasPos) {
            double gy = resolveGroundY(world, x, y, z);
            synchronized (finishers) {
                finishers.add(new ActiveFinisher(x, gy, z, now, activeStyle, activeChroma, tintMode,
                        palettePrimary(), paletteSoft(), paletteAccentGold()));
                while (finishers.size() > 4) finishers.remove(0);
            }
        }
        if (sound.getValue()) {
            float vol = volume.getValue().floatValue();
            String resName = finisherSoundResource(activeStyle);
            File custom = resolveNamedCustomSound(resName.substring("valorant/".length()));
            if (custom == null) custom = resolveNamedCustomSound("finisher.wav");
            SoundUtil.playFileOrResource(custom, resName, vol, 1.0f);
        }
    }

    private static String finisherSoundResource(String activeStyle) {
        if ("Ayakashi".equalsIgnoreCase(activeStyle)) return "valorant/yokai_finisher.wav";
        if ("Kuronami".equalsIgnoreCase(activeStyle)) return "valorant/kuronami_finisher.wav";
        if ("Reaver".equalsIgnoreCase(activeStyle)) return "valorant/reaver_finisher.wav";
        if ("Singularity".equalsIgnoreCase(activeStyle)) return "valorant/singularity_finisher.wav";
        if ("Elderflame".equalsIgnoreCase(activeStyle)) return "valorant/dragon_finisher.wav";
        if ("DarkRose".equalsIgnoreCase(activeStyle)) return "valorant/rose_finisher.wav";
        return "valorant/mystbloom_finisher.wav";
    }

    private void playValorantKillSound(int stage) {
        int maxStage = style.is("Ayakashi") ? 6 : 5;
        int clamped = Math.max(1, Math.min(maxStage, stage));
        float vol = volume.getValue().floatValue();
        File customFile = resolveCustomSoundFile(clamped);
        String res;
        if (style.is("Ayakashi")) {
            res = "valorant/yokai_kill_" + clamped + ".wav";
        } else if (style.is("Kuronami")) {
            res = "valorant/kuronami_kill_" + clamped + ".wav";
        } else if (style.is("Reaver")) {
            res = "valorant/reaver_kill_" + clamped + ".wav";
        } else if (style.is("Singularity")) {
            res = "valorant/singularity_kill_" + clamped + ".wav";
        } else if (style.is("Elderflame")) {
            res = "valorant/dragon_kill_" + clamped + ".wav";
        } else if (style.is("DarkRose")) {
            res = "valorant/rose_kill_" + clamped + ".wav";
        } else if (style.is("Classic")) {
            res = "valorant/classic_kill_" + clamped + ".wav";
        } else {
            res = "valorant/kill_" + clamped + ".wav";
        }
        SoundUtil.playFileOrResource(customFile, res, vol, 1.0f);
    }

    private File resolveCustomSoundFile(int stage) {
        if (mc == null || mc.mcDataDir == null) return null;
        File dir = new File(mc.mcDataDir, "MeowClient/sounds/valorant");
        if (!dir.isDirectory()) return null;
        String[] candidates = stage >= 5
                ? new String[]{"ace.wav", "kill5.wav", "kill_5.wav"}
                : new String[]{"kill" + stage + ".wav", "kill_" + stage + ".wav"};
        for (String name : candidates) {
            File f = new File(dir, name);
            if (f.isFile()) return f;
        }
        return null;
    }

    private File resolveNamedCustomSound(String name) {
        if (mc == null || mc.mcDataDir == null) return null;
        File f = new File(mc.mcDataDir, "MeowClient/sounds/valorant/" + name);
        return f.isFile() ? f : null;
    }

    private void pruneCaches(long now) {
        killedEntityIds.entrySet().removeIf(e -> now - e.getValue() > KILL_DEDUP_MS);
        finishers.removeIf(b -> now - b.startMs >= FINISHER_DURATION_MS);
    }

    private static double resolveGroundY(World w, double x, double y, double z) {
        if (w == null) return y;
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int startY = (int) Math.floor(y + 0.5);
        for (int dy = 0; dy <= 20; dy++) {
            int checkY = startY - dy;
            if (checkY < 1) break;
            net.minecraft.util.BlockPos pos = new net.minecraft.util.BlockPos(bx, checkY, bz);
            if (w.isBlockLoaded(pos) && !w.isAirBlock(pos) && w.getBlockState(pos).getBlock().getMaterial().isSolid()) {
                return checkY + 1.0;
            }
        }
        return y;
    }

    static boolean isGameEndMessage(String cleanLine) {
        if (cleanLine == null || cleanLine.isEmpty()) return false;
        if (cleanLine.startsWith("<") || cleanLine.contains(": ")) return false;
        String lower = cleanLine.toLowerCase(Locale.ROOT);
        return lower.contains("victory!") || lower.contains("winner")
                || lower.contains("you won") || lower.contains("1st killer")
                || lower.contains("1st place") || lower.contains("game over")
                || lower.contains("match complete")
                || cleanLine.contains("胜利") || cleanLine.contains("赢了") || cleanLine.contains("游戏结束");
    }

    static boolean isRoundResetMessage(String cleanLine) {
        if (cleanLine == null || cleanLine.isEmpty()) return false;
        if (cleanLine.startsWith("<") || cleanLine.contains(": ")) return false;
        String lower = cleanLine.toLowerCase(Locale.ROOT);
        return lower.contains("the game starts") || lower.contains("cages opened")
                || lower.contains("game started") || lower.contains("round started")
                || lower.contains("defeat") || lower.contains("you died")
                || lower.contains("you have been eliminated") || lower.contains("respawning")
                || cleanLine.contains("游戏开始") || cleanLine.contains("回合开始")
                || cleanLine.contains("比赛开始") || cleanLine.contains("你死了")
                || cleanLine.contains("已被淘汰") || cleanLine.contains("已重生")
                || cleanLine.contains("失败") || cleanLine.contains("下一局");
    }

    static ChatKillResult parseChatKill(String cleanLine, String selfName) {
        if (cleanLine == null || selfName == null || selfName.isEmpty()) return null;
        if (cleanLine.startsWith("<") || cleanLine.contains(": ")) return null;
        String lower = cleanLine.toLowerCase(Locale.ROOT);
        String meLower = selfName.toLowerCase(Locale.ROOT);
        if (!lower.contains(meLower)) return null;
        boolean finalKill = lower.contains("final kill") || cleanLine.contains("最终击杀");

        String[] enPatterns = {
                " was killed by ", " was slain by ", " was shot by ",
                " was knocked into the void by ", " was thrown into the void by ",
                " was blown up by ", " was struck down by ", " was finalized by "
        };
        for (String pat : enPatterns) {
            int idx = lower.indexOf(pat);
            if (idx > 0) {
                String killerPart = lower.substring(idx + pat.length());
                if (killerPart.startsWith(meLower)) {
                    String victim = cleanLine.substring(0, idx).trim();
                    int sp = victim.lastIndexOf(' ');
                    if (sp >= 0) victim = victim.substring(sp + 1);
                    if (!victim.isEmpty() && !victim.equalsIgnoreCase(selfName)) {
                        return new ChatKillResult(victim, finalKill);
                    }
                }
            }
        }
        int zhIdx = cleanLine.indexOf("击杀了");
        if (zhIdx > 0 && cleanLine.substring(0, zhIdx).toLowerCase(Locale.ROOT).contains(meLower)) {
            String after = cleanLine.substring(zhIdx + 3).trim();
            int sp = after.indexOf(' ');
            String victim = sp > 0 ? after.substring(0, sp) : after;
            victim = victim.replace("!", "").replace("！", "").replace(".", "").trim();
            if (!victim.isEmpty() && !victim.equalsIgnoreCase(selfName)) {
                return new ChatKillResult(victim, finalKill);
            }
        }
        return null;
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "";
        return COLOR_CODES.matcher(raw).replaceAll("").trim();
    }

    // ==================== 2D Official Riot Layered KillBanner ====================

    @Override
    public void draw() {
        if (mc == null) return;
        drawVictoryOverlay();
        long now = clock.getAsLong();
        boolean hasBanner = bannerStartMs > 0L && bannerStreak > 0;
        boolean ace = bannerStreak >= 5 || bannerFinalKill;
        long duration = ace ? BANNER_ACE_MS : BANNER_NORMAL_MS;
        long elapsed = hasBanner ? (now - bannerStartMs) : Long.MAX_VALUE;
        boolean bannerAlive = hasBanner && elapsed >= 0L && elapsed < duration;

        float finisherEnv = 0f;
        for (ActiveFinisher f : finishers) {
            long age = now - f.startMs;
            if (age >= 0L && age < FINISHER_DURATION_MS) {
                float p = age / (float) FINISHER_DURATION_MS;
                float fadeIn = Math.min(1f, p / 0.10f);
                float fadeOut = Math.min(1f, (1f - p) / 0.24f);
                finisherEnv = Math.max(finisherEnv, fadeIn * fadeOut);
            }
        }
        if (!bannerAlive && finisherEnv <= 0.005f) return;

        ScaledResolution sr = new ScaledResolution(mc);
        int sw = sr.getScaledWidth();
        int sh = sr.getScaledHeight();

        int primaryCol = palettePrimary();
        int softCol = paletteSoft();
        int goldCol = paletteAccentGold();

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            // 1. Atmospheric Edge Shimmer while 3D Finisher blooms
            if (screenFlash.getValue() && finisherEnv > 0.005f) {
                int aTop = Math.round(finisherEnv * 54f);
                int aSide = Math.round(finisherEnv * 36f);
                int edgeTop = TonalScheme.withAlpha(primaryCol, aTop);
                int edgeSide = TonalScheme.withAlpha(softCol, aSide);
                int zero = TonalScheme.withAlpha(primaryCol, 0);
                DrawUtil.drawGradientVertical(0, 0, sw, sh * 0.15f, edgeTop, zero);
                DrawUtil.drawGradientVertical(0, sh * 0.86f, sw, sh * 0.14f, zero, edgeSide);
                DrawUtil.drawGradientHorizontal(0, 0, sw * 0.07f, sh, edgeSide, zero);
                DrawUtil.drawGradientHorizontal(sw * 0.93f, 0, sw * 0.07f, sh, zero, edgeSide);
            }

            if (!bannerAlive) return;

            // 2. Crisp 200ms Kill Edge Pulse
            if (screenFlash.getValue() && elapsed < 220L) {
                float fp = 1.0f - (elapsed / 220.0f);
                int a = Math.max(0, Math.min(255, Math.round(fp * fp * (ace ? 88f : 56f))));
                int edge = TonalScheme.withAlpha(primaryCol, a);
                int zero = TonalScheme.withAlpha(primaryCol, 0);
                float eh = Math.max(20f, sh * 0.07f);
                float ew = Math.max(20f, sw * 0.05f);
                DrawUtil.drawGradientVertical(0, 0, sw, eh, edge, zero);
                DrawUtil.drawGradientVertical(0, sh - eh, sw, eh, zero, edge);
                DrawUtil.drawGradientHorizontal(0, 0, ew, sh, edge, zero);
                DrawUtil.drawGradientHorizontal(sw - ew, 0, ew, sh, zero, edge);
            }

            if (!killBanner.getValue()) return;

            // Official VALORANT KillBanner Animation Envelope (crisp elastic entrance + smooth dissolve exit)
            float alpha;
            if (elapsed < 95L) {
                alpha = Math.min(1.0f, elapsed / 95.0f);
            } else if (elapsed > duration - 480L) {
                float t = (elapsed - (duration - 480L)) / 480.0f;
                alpha = Math.max(0.0f, 1.0f - t * t * (3.0f - 2.0f * t));
            } else {
                alpha = 1.0f;
            }
            if (alpha <= 0.004f) return;

            float inP = Math.min(1.0f, elapsed / 240.0f);
            float outT = elapsed > duration - 480L ? (elapsed - (duration - 480L)) / 480.0f : 0f;
            // Snappy Riot elastic pop: 1.24 -> 0.97 -> 1.00
            float frameScale = inP < 1.0f
                    ? (0.72f + 0.36f * easeOutBack(inP))
                    : (1.0f - outT * 0.08f);
            float embScale = inP < 1.0f
                    ? (0.48f + 0.52f * easeOutBack(inP))
                    : (1.0f + (ace ? (float) Math.sin(elapsed * 0.008) * 0.032f : 0f) - outT * 0.08f);

            float userScale = scale.getValue().floatValue();
            float cx = sw * 0.5f;
            float cy = sh * (bannerY.getValue().floatValue() / 100.0f);
            float baseFrameSz = 112.0f * userScale;
            float frameSz = baseFrameSz * frameScale;
            boolean isRose = style.is("DarkRose");
            boolean isClassic = style.is("Classic");
            boolean isAyakashi = style.is("Ayakashi");
            String styleDir = resolveBannerStyleDir();
            String chroma = chromaKey();
            boolean themeTint = palette.is("Theme");

            frame.list().pushAlpha(alpha);

            // Layer 1: Subtle dark scrim + Official Riot Radial Glow Backdrop (makes white frame filigree POP on bright sand/sky!)
            ResourceLocation glowTex = resolveBannerTexture(KB_RES_BASE + "common/radial_glow.png");
            float glowPulse = ace ? (1.0f + 0.10f * (float) Math.sin(elapsed * 0.011)) : 1.0f;
            float glowSz = baseFrameSz * (ace ? 1.48f : 1.24f) * glowPulse;
            if (glowTex != null) {
                float scrimSz = baseFrameSz * 1.08f;
                frame.list().texturedQuad(glowTex, cx - scrimSz * 0.5f, cy - scrimSz * 0.5f,
                        scrimSz, scrimSz, 0f, 0f, 1f, 1f, 0x9C0D0A14, 0f);
                int glowCol = TonalScheme.withAlpha(primaryCol, ace ? 155 : 112);
                frame.list().texturedQuad(glowTex, cx - glowSz * 0.5f, cy - glowSz * 0.5f,
                        glowSz, glowSz, 0f, 0f, 1f, 1f, glowCol, 0f);
                // Crisp initial 260ms burst ring flash
                if (elapsed < 280L) {
                    float bt = elapsed / 280.0f;
                    float bSz = baseFrameSz * (0.65f + bt * 1.45f);
                    int bCol = TonalScheme.withAlpha(softCol, Math.round((1f - bt) * (1f - bt) * 180f));
                    frame.list().texturedQuad(glowTex, cx - bSz * 0.5f, cy - bSz * 0.5f,
                            bSz, bSz, 0f, 0f, 1f, 1f, bCol, 0f);
                }
            }

            // Layer 2: Horizontal Burst Petals on multi-kill / ACE (official Riot Spirit_Flower_01 / rose_petal!)
            if (bannerStreak >= 2 || bannerFinalKill) {
                ResourceLocation petTex = resolveBannerTexture(isRose
                        ? (ValorantFinisherModel.TEX_PATH + "rose_petal.png")
                        : (KB_RES_BASE + "common/petal_particle.png"));
                if (petTex != null) {
                    int petCount = ace ? 12 : Math.min(8, bannerStreak * 2);
                    float pt = Math.min(1f, elapsed / (ace ? 1350f : 900f));
                    float petAlpha = (1f - pt) * (1f - pt * 0.5f);
                    if (petAlpha > 0.02f) {
                        for (int i = 0; i < petCount; i++) {
                            boolean right = (i % 2 == 0);
                            float side = right ? 1f : -1f;
                            float spread = 0.25f + (i / 2) * 0.16f;
                            float ease = 1f - (1f - pt) * (1f - pt) * (1f - pt);
                            float dx = side * (18f + ease * (ace ? 88f : 56f) * (0.65f + (i % 3) * 0.24f)) * userScale;
                            float dy = (float) Math.sin(i * 1.7 + pt * 3.1) * (14f + spread * 24f) * userScale
                                    - ease * (8f - (i % 3) * 6f) * userScale;
                            float pw = (isRose ? 11f : 7.5f) * userScale * (1f - pt * 0.35f);
                            float ph = (isRose ? 11f : 14f) * userScale * (1f - pt * 0.35f);
                            int pCol = TonalScheme.withAlpha((i % 3 == 0) ? goldCol : ((i % 2 == 0) ? softCol : primaryCol),
                                    Math.round(petAlpha * 225f));
                            frame.list().texturedQuad(petTex, cx + dx - pw * 0.5f, cy + dy - ph * 0.5f,
                                    pw, ph, 0f, 0f, 1f, 1f, pCol, 0f);
                        }
                    }
                }
            }

            // Layer 2b: Ayakashi 5K/6K Fox-Tail Explosion Burst!
            if (isAyakashi && ace) {
                ResourceLocation burstTex = resolveBannerTexture(KB_RES_BASE + "ayakashi/ace_burst.png");
                if (burstTex != null) {
                    float bt = Math.min(1f, elapsed / 600f);
                    float bSz = frameSz * (0.85f + 0.50f * easeOutCubic(bt));
                    int bCol = TonalScheme.withAlpha(themeTint ? primaryCol : 0xFFFFFFFF, Math.round((1f - bt * 0.35f) * 230f));
                    frame.list().texturedQuad(burstTex, cx - bSz * 0.5f, cy - bSz * 0.5f,
                            bSz, bSz, 0f, 0f, 1f, 1f, bCol, 0f);
                }
            }

            // Layer 3: Official Riot Frame (Spirit / Ayakashi / Kuronami / Reaver / Singularity / Elderflame / Rose / Base)
            ResourceLocation frameTex = resolveBannerTexture(KB_RES_BASE + styleDir + "/frame.png");
            if (frameTex != null) {
                int fTint = themeTint
                        ? TonalScheme.withAlpha(TonalScheme.mix(0xFFFFFFFF, primaryCol, 0.35f), 245)
                        : (ace ? TonalScheme.withAlpha(TonalScheme.mix(0xFFFFFFFF, goldCol, 0.25f), 255) : 0xF5FFFFFF);
                frame.list().texturedQuad(frameTex, cx - frameSz * 0.5f, cy - frameSz * 0.5f,
                        frameSz, frameSz, 0f, 0f, 1f, 1f, fTint, 0f);
            }

            // Layer 4: Official Riot Inner Wheel Ring (when present for the active style)
            ResourceLocation ringTex = resolveBannerTexture(KB_RES_BASE + styleDir + "/ring.png");
            if (ringTex != null) {
                float ringSz = frameSz * (isClassic ? 0.50f : 0.46f);
                int ringTint = TonalScheme.withAlpha(
                        ace ? TonalScheme.mix(0xFFFFFFFF, goldCol, 0.40f) : TonalScheme.mix(0xFFFFFFFF, softCol, 0.28f),
                        235);
                frame.list().texturedQuad(ringTex, cx - ringSz * 0.5f, cy - ringSz * 0.5f,
                        ringSz, ringSz, 0f, 0f, 1f, 1f, ringTint, 0f);
            }

            // Layer 5: Official Riot 5-Slot KillPips lighting up 1..5 around the wheel!
            String pipRes = isClassic
                    ? (KB_RES_BASE + "classic/pips.png")
                    : (KB_RES_BASE + styleDir + "/pips_" + chroma + ".png");
            ResourceLocation pipsTex = resolveBannerTexture(pipRes);
            if (pipsTex != null) {
                int litPips = Math.max(1, Math.min(5, bannerFinalKill && bannerStreak < 5 ? Math.max(bannerStreak, 1) : bannerStreak));
                int pipTint = themeTint ? (0xFF000000 | (primaryCol & 0x00FFFFFF)) : 0xFFFFFFFF;
                for (int k = 0; k < litPips; k++) {
                    float u0 = k / 5.0f;
                    float u1 = (k + 1) / 5.0f;
                    boolean newest = (k == litPips - 1);
                    float pipScale = newest && elapsed < 260L
                            ? (1.0f + 0.26f * (1f - easeOutCubic(elapsed / 260.0f)))
                            : 1.0f;
                    float pSz = frameSz * pipScale;
                    frame.list().texturedQuad(pipsTex, cx - pSz * 0.5f, cy - pSz * 0.5f,
                            pSz, pSz, u0, 0f, u1, 1f, pipTint, 0f);
                }
            }

            // Layer 6: Official Riot Center Emblem (Spirit / Rose / Base)
            String embRes = isClassic
                    ? (KB_RES_BASE + "classic/emblem.png")
                    : (KB_RES_BASE + styleDir + "/emblem_" + chroma + ".png");
            ResourceLocation embTex = resolveBannerTexture(embRes);
            if (embTex != null) {
                float embRatio = isRose ? 0.50f : (isClassic ? 0.39f : 0.44f);
                float embSz = baseFrameSz * embRatio * embScale;
                int embTint = themeTint ? (0xFF000000 | (TonalScheme.mix(0xFFFFFFFF, primaryCol, 0.55f) & 0x00FFFFFF)) : 0xFFFFFFFF;
                frame.list().texturedQuad(embTex, cx - embSz * 0.5f, cy - embSz * 0.5f,
                        embSz, embSz, 0f, 0f, 1f, 1f, embTint, 0f);
            } else {
                DrawUtil.drawRoundedOutline(cx - 20, cy - 20, 40, 40, 20, 2.0, primaryCol);
            }

            // Layer 7: Official Riot Headshot Star at Riot's Badge_HeadshotOffset (0, -29/280)
            if (bannerHeadshot) {
                ResourceLocation hsTex = resolveBannerTexture(KB_RES_BASE + "common/headshot.png");
                if (hsTex != null) {
                    float hsSz = baseFrameSz * 0.145f * embScale;
                    float hsOffY = -baseFrameSz * 0.165f * embScale;
                    int hsCol = TonalScheme.withAlpha(ace ? goldCol : 0xFFFFFFFF, 250);
                    frame.list().texturedQuad(hsTex, cx - hsSz * 0.5f, cy + hsOffY - hsSz * 0.5f,
                            hsSz, hsSz, 0f, 0f, 1f, 1f, hsCol, 0f);
                }
            }

            // Layer 8: Optional Text & Victim Pill (OFF by default for pure icon-only VALORANT HUD!)
            if (showText.getValue()) {
                float lineP = Math.min(1f, elapsed / 260f);
                float lineEase = 1f - (1f - lineP) * (1f - lineP);
                float wingStart = 44.0f * userScale;
                float wingLen = (ace ? 48f : (22f + bannerStreak * 4.5f)) * userScale * lineEase;
                int wingC = TonalScheme.withAlpha(ace ? goldCol : softCol, 195);
                int wingFade = TonalScheme.withAlpha(primaryCol, 0);
                frame.list().line(cx - wingStart, cy, cx - wingStart - wingLen, cy, 1.3f * userScale, wingC, wingFade);
                frame.list().line(cx + wingStart, cy, cx + wingStart + wingLen, cy, 1.3f * userScale, wingC, wingFade);

                UiFont font = UiFont.get();
                String headline = streakHeadline(bannerStreak, bannerHeadshot, bannerFinalKill);
                float labelY = cy + 48.0f * userScale;
                FontAtlas.TextStyle headStyle = ace ? FontAtlas.TextStyle.TITLE : FontAtlas.TextStyle.SUBTITLE;
                int headW = font.getStringWidth(headStyle, headline);
                float headBgW = headW + 18f;
                float headBgH = ace ? 15.5f : 13.5f;
                DrawUtil.drawRoundedRect(cx - headBgW * 0.5f, labelY - 1.5f, headBgW, headBgH, headBgH * 0.5f,
                        TonalScheme.withAlpha(0xFF1F0C1D, 155));
                int headColor = ace ? goldCol : 0xFFFFF5FA;
                font.drawAligned(headStyle, headline, cx, labelY, headColor, true, FontAtlas.ALIGN_CENTER);

                if (bannerVictim != null && !bannerVictim.isEmpty()) {
                    String tag = bannerHeadshot ? ("HS · " + bannerVictim) : bannerVictim;
                    int tagW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, tag);
                    float pillW = tagW + 20f;
                    float pillH = 13f;
                    float pillX = cx - pillW * 0.5f;
                    float pillY = labelY + (ace ? 16.0f : 14.0f);
                    DrawUtil.drawRoundedRect(pillX, pillY, pillW, pillH, 6.5f,
                            TonalScheme.withAlpha(0xFF180A18, 205));
                    DrawUtil.drawRoundedOutline(pillX, pillY, pillW, pillH, 6.5f, 0.7f,
                            TonalScheme.withAlpha(primaryCol, 180));
                    DrawUtil.drawCircle(pillX + 7.5f, pillY + pillH * 0.5f, 2.2f,
                            ace ? goldCol : softCol);
                    font.drawString(FontAtlas.TextStyle.CAPTION, tag, pillX + 13f, pillY + 2.5f, 0xFFFFF4FA);
                }
            }

            frame.list().popAlpha();
        }
    }

    private String resolveBannerStyleDir() {
        if (style.is("Ayakashi")) return "ayakashi";
        if (style.is("Kuronami")) return "kuronami";
        if (style.is("Reaver")) return "reaver";
        if (style.is("Singularity")) return "singularity";
        if (style.is("Elderflame")) return "elderflame";
        if (style.is("DarkRose")) return "rose";
        if (style.is("Classic")) return "classic";
        return "mystbloom";
    }

    private String streakHeadline(int kills, boolean headshot, boolean finalKill) {
        String prefixZh;
        String prefixEn;
        if (style.is("Ayakashi")) { prefixZh = "胧夜月华"; prefixEn = "AYAKASHI"; }
        else if (style.is("Kuronami")) { prefixZh = "塑水宗"; prefixEn = "KURONAMI"; }
        else if (style.is("Reaver")) { prefixZh = "掠夺印象"; prefixEn = "REAVER"; }
        else if (style.is("Singularity")) { prefixZh = "奇点"; prefixEn = "SINGULARITY"; }
        else if (style.is("Elderflame")) { prefixZh = "至尊龙炎"; prefixEn = "ELDERFLAME"; }
        else if (style.is("DarkRose")) { prefixZh = "暗夜玫瑰"; prefixEn = "DARK ROSE"; }
        else if (style.is("Classic")) { prefixZh = "无畏契约"; prefixEn = "VALORANT"; }
        else { prefixZh = "千灵华绽"; prefixEn = "MYSTBLOOM"; }
        if (ClientLanguage.isChinese()) {
            if (kills >= 6) return prefixZh + " · 六杀 6K";
            if (finalKill && kills >= 5) return prefixZh + " · ACE";
            if (finalKill) return "终结击杀 · " + prefixZh;
            switch (Math.min(6, Math.max(1, kills))) {
                case 1: return headshot ? "暴击击杀" : "击杀";
                case 2: return "双杀";
                case 3: return "三杀";
                case 4: return "四杀";
                default: return "五杀 · ACE";
            }
        }
        if (kills >= 6) return prefixEn + " · 6K";
        if (finalKill && kills >= 5) return prefixEn + " ACE";
        if (finalKill) return "FINISHER · " + prefixEn;
        switch (Math.min(6, Math.max(1, kills))) {
            case 1: return headshot ? "CRIT KILL" : "KILL";
            case 2: return "DOUBLE KILL";
            case 3: return "TRIPLE KILL";
            case 4: return "QUADRA KILL";
            default: return "ACE";
        }
    }

    // ==================== Official Riot Chromas (Spirit + Rose + Base) ====================

    private int palettePrimary() {
        if (palette.is("Theme")) return MeowTheme.scheme().primary;
        if (style.is("Ayakashi")) {
            if (palette.is("Blue")) return 0xFF44C0FF;
            if (palette.is("Orange")) return 0xFFFF3A3A;
            if (palette.is("Purple")) return 0xFFB86EFF;
            return 0xFFFF6CD0; // Sakura Yokai Pink
        }
        if (style.is("Kuronami")) {
            if (palette.is("Purple")) return 0xFF9C7AFF;
            if (palette.is("Orange")) return 0xFFFF9054;
            if (palette.is("Pink")) return 0xFFDCEAFF;
            return 0xFF42C8FF; // Iconic Kuronami Storm Cyan
        }
        if (style.is("Reaver")) {
            if (palette.is("Orange")) return 0xFFFF3038;
            if (palette.is("Blue")) return 0xFF8AA8C8;
            if (palette.is("Pink")) return 0xFFE8D8FF;
            return 0xFF9E5CFF; // Iconic Reaver Shadow Violet
        }
        if (style.is("Singularity")) {
            if (palette.is("Blue")) return 0xFF48B4FF;
            if (palette.is("Orange")) return 0xFFFF4C52;
            if (palette.is("Pink")) return 0xFFFFC866;
            return 0xFFA660FF; // Iconic Singularity Cosmic Purple
        }
        if (style.is("Elderflame")) {
            if (palette.is("Blue")) return 0xFF4CC4FF;
            if (palette.is("Purple")) return 0xFFB460FF;
            if (palette.is("Pink")) return 0xFFFF6898;
            return 0xFFFF6822; // Iconic Elderflame Dragonfire
        }
        if (style.is("DarkRose")) {
            if (palette.is("Blue")) return 0xFF37FED1;
            if (palette.is("Orange")) return 0xFFFEBC5B;
            if (palette.is("Purple")) return 0xFFCE82FD;
            return 0xFFF9001A; // Official Rose Crimson
        }
        if (style.is("Classic")) {
            if (palette.is("Blue")) return 0xFF4CD8FF;
            if (palette.is("Orange")) return 0xFFFFA04A;
            if (palette.is("Purple")) return 0xFFB078FF;
            return 0xFF3CEBC3; // Official VALORANT Mint-Teal
        }
        // Official Mystbloom (Spirit) hexes from KillBannerData_Spirit*.json
        if (palette.is("Blue")) return 0xFF56C8FF;
        if (palette.is("Orange")) return 0xFFFF7A5A;
        if (palette.is("Purple")) return 0xFF9E8CFF;
        return 0xFFFF6EB4; // Official Spirit Pink (#CD5188 boosted for HUD radiance)
    }

    private int paletteSoft() {
        if (palette.is("Theme")) return DrawUtil.blend(MeowTheme.scheme().primary, 0xFFFFFFFF, 0.55f);
        if (style.is("DarkRose")) {
            if (palette.is("Blue")) return 0xFFB8FFF0;
            if (palette.is("Orange")) return 0xFFFFE6B8;
            if (palette.is("Purple")) return 0xFFF0D4FF;
            return 0xFFFF9AA4;
        }
        if (style.is("Classic")) return 0xFFB8FFF0;
        if (palette.is("Blue")) return 0xFFC2F0FF;
        if (palette.is("Orange")) return 0xFFFFD8B0;
        if (palette.is("Purple")) return 0xFFE6DCFF;
        return 0xFFFFC4E4;
    }

    private int paletteAccentGold() {
        if (palette.is("Theme")) return MeowTheme.scheme().secondary;
        if (style.is("DarkRose")) return 0xFFFFD699;
        if (palette.is("Blue")) return 0xFFD6F7FF;
        if (palette.is("Orange")) return 0xFFFFE596;
        if (palette.is("Purple")) return 0xFFF2CCFF;
        return 0xFFFFDC88;
    }

    private String chromaKey() {
        if (palette.is("Blue")) return "blue";
        if (palette.is("Orange")) return "orange";
        if (palette.is("Purple")) return "purple";
        return "pink";
    }

    private ResourceLocation resolveBannerTexture(String resourcePath) {
        if (mc == null || mc.getTextureManager() == null) return null;
        TextureManager tm = mc.getTextureManager();
        if (loadedTextureManager != tm) {
            bannerTexCache.clear();
            loadedTextureManager = tm;
        }
        ResourceLocation cached = bannerTexCache.get(resourcePath);
        if (cached != null && tm.getTexture(cached) != null) return cached;

        try (InputStream is = KillEffectMod.class.getResourceAsStream(resourcePath)) {
            if (is == null) return null;
            BufferedImage img = ImageIO.read(is);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            GlStateManager.bindTexture(dyn.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            ResourceLocation loc = tm.getDynamicTextureLocation("meow_valkb_" + Integer.toHexString(resourcePath.hashCode()), dyn);
            bannerTexCache.put(resourcePath, loc);
            return loc;
        } catch (Throwable t) {
            return null;
        }
    }

    private static float easeOutCubic(float t) {
        float u = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - u * u * u;
    }

    private static float easeOutBack(float t) {
        float c = Math.max(0f, Math.min(1f, t)) - 1f;
        float s = 1.70158f;
        return 1f + c * c * ((s + 1f) * c + s);
    }

    // ==================== 3D Official VALORANT Finisher Rendering ====================

    @Override
    public void render(float partialTicks) {
        renderVictory();
        if (!finisher3D.getValue() || !syncWorld() || finishers.isEmpty()) return;
        long now = clock.getAsLong();
        finishers.removeIf(b -> now - b.startMs >= FINISHER_DURATION_MS);
        if (finishers.isEmpty()) return;

        RenderManager rm = mc.getRenderManager();
        ValorantFinisherModel model = ValorantFinisherModel.get();
        float durSec = FINISHER_DURATION_MS / 1000.0f;

        try (RenderState state = RenderState.capture()) {
            for (ActiveFinisher fin : finishers) {
                float ageSec = Math.max(0f, (now - fin.startMs) / 1000.0f);
                if (ageSec >= durSec) continue;

                double cx = fin.x - rm.renderPosX;
                double cy = fin.y - rm.renderPosY;
                double cz = fin.z - rm.renderPosZ;

                if ("Ayakashi".equalsIgnoreCase(fin.finStyle)) {
                    model.renderAyakashi(cx, cy, cz, ageSec, durSec, fin.finChroma, fin.tintMode,
                            fin.cPrimary, fin.cSoft, fin.cGold);
                } else if ("Kuronami".equalsIgnoreCase(fin.finStyle)) {
                    model.renderKuronami(cx, cy, cz, ageSec, durSec, fin.cPrimary, fin.cSoft, fin.cGold);
                } else if ("Reaver".equalsIgnoreCase(fin.finStyle)) {
                    model.renderReaver(cx, cy, cz, ageSec, durSec, fin.cPrimary, fin.cSoft, fin.cGold);
                } else if ("Singularity".equalsIgnoreCase(fin.finStyle)) {
                    model.renderSingularity(cx, cy, cz, ageSec, durSec, fin.cPrimary, fin.cSoft, fin.cGold);
                } else if ("Elderflame".equalsIgnoreCase(fin.finStyle)) {
                    model.renderElderflame(cx, cy, cz, ageSec, durSec, fin.cPrimary, fin.cSoft, fin.cGold);
                } else if ("DarkRose".equalsIgnoreCase(fin.finStyle)) {
                    boolean tint = fin.tintMode || !"pink".equals(fin.finChroma);
                    model.renderDarkRose(cx, cy, cz, ageSec, durSec, tint, fin.cPrimary, fin.cSoft, fin.cGold);
                } else {
                    model.renderMystbloom(cx, cy, cz, ageSec, durSec, fin.finChroma, fin.tintMode,
                            fin.cPrimary, fin.cSoft, fin.cGold);
                }
            }
        }
    }

    // ==================== Merged VALORANT Champions Victory Effects ====================

    public static KillEffectMod instance() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(KillEffectMod.class);
    }

    public boolean isVictoryPlaying() {
        return victoryKind != VictorySceneKind.NONE;
    }

    public String getVictoryLabel() {
        switch (victoryKind) {
            case CHAMPIONS_2021_ORB: return "Champions 2021 (Orb)";
            case CHAMPIONS_2021_ECLIPSE: return "Champions 2021 (Eclipse)";
            case CHAMPIONS_2023: return "Champions 2023";
            default: return victoryMode.getValue();
        }
    }

    public void stopVictory() {
        victoryKind = VictorySceneKind.NONE;
        victoryBurstPlayed = false;
        victoryInsideStage = false;
        victoryEntryNs = 0L;
        victoryEntryFrom = 0.0;
        if (victoryMusicHandle != null) {
            victoryMusicHandle.stop();
            victoryMusicHandle = null;
        }
        if (victorySfxHandle != null) {
            victorySfxHandle.stop();
            victorySfxHandle = null;
        }
    }

    /** Previews the selected VALORANT Champions Victory Effect (2023 Stage or 2021 Orb -> Eclipse). */
    public void triggerPreviewVictory() {
        if (victoryMode.is("Champions2021") && victoryKind == VictorySceneKind.CHAMPIONS_2021_ORB) {
            enterVictoryEclipse(System.nanoTime());
            return;
        }
        double[] pt = projectFrontVictoryPoint(7.0);
        ResourceLocation skin = (mc != null && mc.thePlayer != null) ? mc.thePlayer.getLocationSkin() : null;
        startVictoryScene(victoryMode.is("Champions2021") ? VictorySceneKind.CHAMPIONS_2021_ORB : VictorySceneKind.CHAMPIONS_2023,
                pt[0], pt[1], pt[2], skin);
    }

    /** Directly previews Champions 2021 Act 2 (Blood-Moon Eclipse + Giant Player). */
    public void triggerPreviewEclipse() {
        double[] pt = projectFrontVictoryPoint(6.0);
        ResourceLocation skin = (mc != null && mc.thePlayer != null) ? mc.thePlayer.getLocationSkin() : null;
        startVictoryScene(VictorySceneKind.CHAMPIONS_2021_ECLIPSE, pt[0], pt[1], pt[2], skin);
    }

    public static void onVictoryChat(String raw) {
        KillEffectMod mod = instance();
        if (mod == null || !mod.isEnable() || !mod.victoryEffect.getValue() || raw == null) return;
        if (isVictoryText(raw)) {
            mod.triggerVictoryAtPlayer(6.0);
        }
    }

    public static void onVictoryTitle(String raw) {
        KillEffectMod mod = instance();
        if (mod == null || !mod.isEnable() || !mod.victoryEffect.getValue() || raw == null) return;
        if (isVictoryText(raw)) {
            mod.triggerVictoryAtPlayer(6.0);
        }
    }

    /** Pure matcher for Hypixel/BedWars/SkyWars/Chinese match victory announcements. */
    public static boolean isVictoryText(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String plain = COLOR_CODES.matcher(raw).replaceAll("").trim().toLowerCase(Locale.ROOT);
        if (plain.isEmpty()) return false;
        return plain.equals("victory!") || plain.equals("victory")
                || plain.contains("you won!") || plain.contains("you win!")
                || plain.contains("winner - ") || plain.contains("1st killer")
                || plain.contains("游戏胜利") || plain.contains("你赢了") || plain.contains("胜利!");
    }

    private void triggerVictoryAtPlayer(double forwardDist) {
        if (victoryKind != VictorySceneKind.NONE && (System.nanoTime() - victoryStartNs) < 3_000_000_000L) return;
        double[] pt = projectFrontVictoryPoint(forwardDist);
        ResourceLocation skin = (mc != null && mc.thePlayer != null) ? mc.thePlayer.getLocationSkin() : null;
        startVictoryScene(victoryMode.is("Champions2021") ? VictorySceneKind.CHAMPIONS_2021_ORB : VictorySceneKind.CHAMPIONS_2023,
                pt[0], pt[1], pt[2], skin);
    }

    private void startVictoryScene(VictorySceneKind kind, double x, double y, double z, ResourceLocation skin) {
        stopVictory();
        long now = System.nanoTime();
        this.victoryKind = kind;
        this.victoryStartNs = now;
        this.victoryOriginX = x;
        this.victoryOriginY = y;
        this.victoryOriginZ = z;
        this.victoryVictimSkin = skin;
        if (mc != null && mc.thePlayer != null) {
            EntityPlayerSP p = mc.thePlayer;
            this.victoryStartPlayerX = p.posX;
            this.victoryStartPlayerY = p.posY;
            this.victoryStartPlayerZ = p.posZ;
            this.victoryAnchorYaw = p.rotationYaw;
            this.victoryHeadingDeg = Math.toDegrees(Math.atan2(p.posX - x, p.posZ - z));
            if (mc.theWorld != null && kind == VictorySceneKind.CHAMPIONS_2023) {
                net.minecraft.util.MovingObjectPosition ground = mc.theWorld.rayTraceBlocks(
                        new net.minecraft.util.Vec3(x, y + 0.2, z),
                        new net.minecraft.util.Vec3(x, y - 4.0, z), false, true, false);
                if (ground != null && ground.hitVec != null) {
                    this.victoryOriginY = ground.hitVec.yCoord;
                }
            }
        } else {
            this.victoryAnchorYaw = 0.0F;
            this.victoryHeadingDeg = 0.0;
        }
        if (kind == VictorySceneKind.CHAMPIONS_2021_ORB) {
            this.victoryDuration = VICTORY_DUR_2021_ORB;
            playVictoryTrack("victory/victory.wav");
        } else if (kind == VictorySceneKind.CHAMPIONS_2021_ECLIPSE) {
            this.victoryDuration = VICTORY_DUR_2021_ECLIPSE;
            playVictoryTrack("victory/victory_eclipse.wav");
        } else if (kind == VictorySceneKind.CHAMPIONS_2023) {
            this.victoryDuration = VICTORY_DUR_2023_INTRO;
            playVictoryTrack("victory/champions_intro.wav");
        }
    }

    private void enterVictoryEclipse(long now) {
        stopVictory();
        victoryKind = VictorySceneKind.CHAMPIONS_2021_ECLIPSE;
        victoryStartNs = now;
        victoryDuration = VICTORY_DUR_2021_ECLIPSE;
        if (mc != null && mc.thePlayer != null) {
            victoryAnchorYaw = mc.thePlayer.rotationYaw;
        }
        playVictoryTrack("victory/victory_eclipse.wav");
    }

    private void playVictoryTrack(String relPath) {
        if (!victorySound.getValue() || !sound.getValue()) return;
        victoryMusicHandle = SoundUtil.playResourceCancellable(relPath, volume.getValue().floatValue());
    }

    private double[] projectFrontVictoryPoint(double dist) {
        if (mc == null || mc.thePlayer == null) return new double[]{0.0, 64.0, dist};
        EntityPlayerSP p = mc.thePlayer;
        double yawRad = Math.toRadians(p.rotationYaw);
        return new double[]{p.posX - Math.sin(yawRad) * dist, p.posY, p.posZ + Math.cos(yawRad) * dist};
    }

    private double victoryEntryProgress(long now) {
        if (victoryEntryNs == 0L) return 0.0;
        double elapsed = (now - victoryEntryNs) * 1e-9;
        return victoryInsideStage
                ? Math.min(1.0, victoryEntryFrom + elapsed / 0.89)
                : Math.max(0.0, victoryEntryFrom - elapsed / 0.64);
    }

    private void updateVictory() {
        if (victoryKind == VictorySceneKind.NONE) return;
        long now = System.nanoTime();
        double elapsed = (now - victoryStartNs) * 1e-9;
        if (elapsed >= victoryDuration) {
            stopVictory();
            return;
        }
        if (mc == null || mc.thePlayer == null) return;
        EntityPlayerSP p = mc.thePlayer;
        if (victoryKind == VictorySceneKind.CHAMPIONS_2021_ORB && elapsed > 1.65) {
            double dx = p.posX - victoryOriginX;
            double dz = p.posZ - victoryOriginZ;
            double movedSq = (p.posX - victoryStartPlayerX) * (p.posX - victoryStartPlayerX)
                    + (p.posZ - victoryStartPlayerZ) * (p.posZ - victoryStartPlayerZ);
            if (movedSq > 0.16 && (dx * dx + dz * dz) < 2.25 && Math.abs(p.posY - victoryOriginY) < 4.5) {
                enterVictoryEclipse(now);
            }
        } else if (victoryKind == VictorySceneKind.CHAMPIONS_2023 && elapsed > 1.70 && elapsed < victoryDuration - 0.9) {
            double dist = Math.hypot(p.posX - victoryOriginX, p.posZ - victoryOriginZ);
            double dy = Math.abs(p.posY - victoryOriginY);
            double movedSq = (p.posX - victoryStartPlayerX) * (p.posX - victoryStartPlayerX)
                    + (p.posZ - victoryStartPlayerZ) * (p.posZ - victoryStartPlayerZ);
            boolean shouldFlip = victoryInsideStage
                    ? (dist > 2.45 || dy > 2.8)
                    : (dist < 1.55 && dy < 2.0 && (victoryEntryNs != 0L || movedSq > 0.04));
            if (shouldFlip) {
                victoryEntryFrom = victoryEntryProgress(now);
                victoryEntryNs = now;
                victoryInsideStage = !victoryInsideStage;
                if (victoryInsideStage) victoryDuration = VICTORY_DUR_2023_EXTENDED;
                if (victoryMusicHandle != null) victoryMusicHandle.stop();
                playVictoryTrack(victoryInsideStage ? "victory/champions_center.wav" : "victory/champions_intro.wav");
            }
        }
    }

    private void renderVictory() {
        if (victoryKind == VictorySceneKind.NONE || mc == null || mc.getRenderManager() == null) return;
        if (VkEngine.get().isShadowPassActive() || VkEngine.get().isSilhouetteMaskActive()) return;
        long now = System.nanoTime();
        double time = (now - victoryStartNs) * 1e-9;
        if (time < 0.0 || time >= victoryDuration) {
            stopVictory();
            return;
        }
        RenderManager rm = mc.getRenderManager();
        double relX = victoryOriginX - rm.viewerPosX;
        double relY = victoryOriginY - rm.viewerPosY;
        double relZ = victoryOriginZ - rm.viewerPosZ;
        double eyeH = mc.getRenderViewEntity() != null ? mc.getRenderViewEntity().getEyeHeight() : 1.62;

        if (victoryKind == VictorySceneKind.CHAMPIONS_2021_ORB) {
            VictoryEffectRenderer.renderChampions2021Orb(relX, relY, relZ, eyeH, time, victoryDuration, victoryHeadingDeg);
        } else if (victoryKind == VictorySceneKind.CHAMPIONS_2021_ECLIPSE) {
            ResourceLocation skin = mc.thePlayer != null ? mc.thePlayer.getLocationSkin() : victoryVictimSkin;
            VictoryEffectRenderer.renderChampions2021Eclipse(time, victoryDuration, victoryAnchorYaw, showGiant.getValue(), skin);
        } else if (victoryKind == VictorySceneKind.CHAMPIONS_2023) {
            if (!victoryBurstPlayed && time >= 0.90 && time < 1.45 && victorySound.getValue() && sound.getValue()) {
                victoryBurstPlayed = true;
                victorySfxHandle = SoundUtil.playResourceCancellable("victory/champions_burst.wav", volume.getValue().floatValue());
            }
            ResourceLocation winSkin = mc.thePlayer != null ? mc.thePlayer.getLocationSkin() : victoryVictimSkin;
            VictoryEffectRenderer.renderChampions2023(relX, relY, relZ, eyeH, time, victoryDuration,
                    victoryEntryProgress(now), victoryHeadingDeg, winSkin);
        }
    }

    private void drawVictoryOverlay() {
        if (victoryKind == VictorySceneKind.NONE || mc == null) return;
        long now = System.nanoTime();
        double time = (now - victoryStartNs) * 1e-9;
        if (time < 0.0 || time >= victoryDuration) return;
        ScaledResolution sr = new ScaledResolution(mc);
        int w = sr.getScaledWidth();
        int h = sr.getScaledHeight();

        if (victoryKind == VictorySceneKind.CHAMPIONS_2021_ECLIPSE) {
            double fade = (1.0 - VictoryEffectRenderer.smooth(victoryDuration - 1.15, victoryDuration, time))
                    * VictoryEffectRenderer.smooth(0.0, 0.75, time);
            int a = (int) Math.round(34.0 * fade);
            if (a > 0) {
                DrawUtil.drawRect(0, 0, w, h, (a << 24) | 0xA80512);
            }
        } else if (victoryKind == VictorySceneKind.CHAMPIONS_2023) {
            double age = time - 1.16;
            double flash = VictoryEffectRenderer.smooth(-0.05, 0.03, age)
                    * (1.0 - VictoryEffectRenderer.smooth(0.07, 0.45, age));
            double entry = victoryEntryProgress(now);
            int goldA = (int) Math.round(48.0 * flash + 22.0 * entry);
            if (goldA > 0) {
                DrawUtil.drawRect(0, 0, w, h, (Math.min(72, goldA) << 24) | 0xE67E18);
            }
        }
    }

    static final class ChatKillResult {
        final String victim;
        final boolean finalKill;

        ChatKillResult(String victim, boolean finalKill) {
            this.victim = victim;
            this.finalKill = finalKill;
        }
    }

    private static final class TrackedTarget {
        final EntityLivingBase entity;
        final int entityId;
        final String name;
        double lastX, lastY, lastZ;
        float lastHealth;
        final long lastHitMs;
        final boolean headshot;

        TrackedTarget(EntityLivingBase entity, int entityId, String name,
                      double x, double y, double z, float health, long lastHitMs, boolean headshot) {
            this.entity = entity;
            this.entityId = entityId;
            this.name = name;
            this.lastX = x;
            this.lastY = y;
            this.lastZ = z;
            this.lastHealth = health;
            this.lastHitMs = lastHitMs;
            this.headshot = headshot;
        }
    }

    private static final class ActiveFinisher {
        final double x, y, z;
        final long startMs;
        final String finStyle;
        final String finChroma;
        final boolean tintMode;
        final int cPrimary, cSoft, cGold;

        ActiveFinisher(double x, double y, double z, long startMs,
                       String finStyle, String finChroma, boolean tintMode,
                       int cPrimary, int cSoft, int cGold) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.startMs = startMs;
            this.finStyle = finStyle;
            this.finChroma = finChroma;
            this.tintMode = tintMode;
            this.cPrimary = cPrimary;
            this.cSoft = cSoft;
            this.cGold = cGold;
        }
    }
}
