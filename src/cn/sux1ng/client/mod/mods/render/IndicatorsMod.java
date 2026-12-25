package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityEnderPearl;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFireball;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Orbital screen-center threat indicators adapted from NeoRaven B2.6.
 * Tracks incoming Fireballs, Ender Pearls, Arrows in flight, and nearby enemy Players,
 * projecting their world positions into a crisp single-batch Vulkan orbital radar ring around
 * the crosshair with directional chevrons/triangles and frosted distance badges.
 */
public final class IndicatorsMod extends Mod {
    public enum ThreatKind {
        FIREBALL(0xFFFF9618, "FB"),
        ENDER_PEARL(0xFFD248FF, "EP"),
        ARROW(0xFF60D5FF, "AR"),
        PLAYER(0xFFFF5268, "PL");

        public final int rgb;
        public final String tag;

        ThreatKind(int rgb, String tag) {
            this.rgb = rgb;
            this.tag = tag;
        }
    }

    public static final class IndicatorDot {
        public final float angleRad;
        public final int distanceMeters;
        public final ThreatKind kind;

        public IndicatorDot(float angleRad, int distanceMeters, ThreatKind kind) {
            this.angleRad = angleRad;
            this.distanceMeters = distanceMeters;
            this.kind = kind;
        }
    }

    public final BooleanValue fireballs = new BooleanValue("Fireballs", true);
    public final BooleanValue enderPearls = new BooleanValue("EnderPearls", true);
    public final BooleanValue arrows = new BooleanValue("Arrows", true);
    public final BooleanValue players = new BooleanValue("Players", false);
    public final ModeValue arrowStyle = new ModeValue("ArrowStyle", "Caret",
            new String[]{"Caret", "Triangle", "Chevron"});
    public final NumberValue radius = new NumberValue("Radius", 68.0, 36.0, 150.0, 2.0);
    public final NumberValue maxDistance = new NumberValue("MaxDistance", 96.0, 24.0, 180.0, 4.0);
    public final BooleanValue itemColors = new BooleanValue("ItemColors", true);
    public final BooleanValue showDistance = new BooleanValue("ShowDistance", true);
    public final BooleanValue onlyThreats = new BooleanValue("OnlyThreats", true);

    private final FloatBuffer modelView = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projection = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private final FloatBuffer screenPt = BufferUtils.createFloatBuffer(4);
    private final List<IndicatorDot> frameDots = new ArrayList<>();

    public IndicatorsMod() {
        super("Indicators", Category.RENDER);
        addValues(fireballs, enderPearls, arrows, players, arrowStyle, radius, maxDistance,
                itemColors, showDistance, onlyThreats);
    }

    @Override
    public void disable() {
        frameDots.clear();
    }

    @Override
    public void render(float partialTicks) {
        frameDots.clear();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.getRenderManager() == null) return;
        if (VkEngine.get().isShadowPassActive() || VkEngine.get().isSilhouetteMaskActive()) return;
        if (mc.displayWidth <= 0 || mc.displayHeight <= 0) return;

        EntityPlayerSP self = mc.thePlayer;
        RenderManager rm = mc.getRenderManager();
        ScaledResolution sr = new ScaledResolution(mc);
        double halfW = sr.getScaledWidth() * 0.5;
        double halfH = sr.getScaledHeight() * 0.5;
        double scaleFactor = Math.max(1, sr.getScaleFactor());
        double maxDist = maxDistance.getValue();
        double maxDistSq = maxDist * maxDist;
        double ringR = radius.getValue();

        modelView.clear();
        projection.clear();
        viewport.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelView);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);

        for (Entity e : mc.theWorld.loadedEntityList) {
            if (e == null || e == self || e.isDead) continue;
            ThreatKind kind = classify(e, self);
            if (kind == null) continue;
            double distSq = self.getDistanceSqToEntity(e);
            if (distSq > maxDistSq || distSq < 2.25) continue;

            double ix = e.lastTickPosX + (e.posX - e.lastTickPosX) * partialTicks;
            double iy = e.lastTickPosY + (e.posY - e.lastTickPosY) * partialTicks + e.height * 0.5;
            double iz = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * partialTicks;

            screenPt.clear();
            boolean projected = GLU.gluProject(
                    (float) (ix - rm.viewerPosX),
                    (float) (iy - rm.viewerPosY),
                    (float) (iz - rm.viewerPosZ),
                    modelView, projection, viewport, screenPt);
            if (!projected) continue;

            double sx = screenPt.get(0) / scaleFactor;
            double sy = sr.getScaledHeight() - (screenPt.get(1) / scaleFactor);
            double dx = sx - halfW;
            double dy = sy - halfH;
            boolean inFront = screenPt.get(2) >= 0.0F && screenPt.get(2) < 1.0F;
            if (!inFront) {
                dx = -dx;
                dy = -dy;
            }
            // Hide if already right next to crosshair in front of player
            if (inFront && Math.hypot(dx, dy) < ringR + 14.0) continue;

            float angle = (float) Math.atan2(dy, dx);
            frameDots.add(new IndicatorDot(angle, (int) Math.round(Math.sqrt(distSq)), kind));
            if (frameDots.size() >= 24) break;
        }
    }

    private ThreatKind classify(Entity e, EntityPlayerSP self) {
        if (e instanceof EntityFireball) {
            if (!fireballs.getValue()) return null;
            if (onlyThreats.getValue() && !isApproaching(e, self)) return null;
            return ThreatKind.FIREBALL;
        }
        if (e instanceof EntityEnderPearl) {
            if (!enderPearls.getValue()) return null;
            return ThreatKind.ENDER_PEARL;
        }
        if (e instanceof EntityArrow) {
            if (!arrows.getValue()) return null;
            double spdSq = (e.posX - e.lastTickPosX) * (e.posX - e.lastTickPosX)
                    + (e.posY - e.lastTickPosY) * (e.posY - e.lastTickPosY)
                    + (e.posZ - e.lastTickPosZ) * (e.posZ - e.lastTickPosZ);
            if (spdSq < 0.0025) return null; // Ignore arrows stuck in ground
            if (onlyThreats.getValue() && !isApproaching(e, self)) return null;
            return ThreatKind.ARROW;
        }
        if (e instanceof EntityPlayer) {
            if (!players.getValue()) return null;
            if (!TargetRules.canAttack(e)) return null;
            return ThreatKind.PLAYER;
        }
        return null;
    }

    /** Pure threat-trajectory test checking whether a projectile's closest approach enters 7 blocks of player. */
    public static boolean isTrajectoryThreat(double px, double py, double pz,
                                             double vx, double vy, double vz,
                                             double tx, double ty, double tz,
                                             double threatRadius) {
        double v2 = vx * vx + vy * vy + vz * vz;
        if (v2 < 1e-6) return false;
        double rx = tx - px, ry = ty - py, rz = tz - pz;
        double t = (rx * vx + ry * vy + rz * vz) / v2;
        if (t < 0.0) return false; // Moving away from player
        double cx = px + vx * t - tx;
        double cy = py + vy * t - ty;
        double cz = pz + vz * t - tz;
        return (cx * cx + cy * cy + cz * cz) <= threatRadius * threatRadius;
    }

    private static boolean isApproaching(Entity proj, EntityPlayerSP self) {
        double vx = proj.posX - proj.lastTickPosX;
        double vy = proj.posY - proj.lastTickPosY;
        double vz = proj.posZ - proj.lastTickPosZ;
        return isTrajectoryThreat(proj.posX, proj.posY, proj.posZ, vx, vy, vz,
                self.posX, self.posY + self.getEyeHeight() * 0.6, self.posZ, 7.5);
    }

    @Override
    public void draw() {
        if (mc == null || frameDots.isEmpty() || mc.gameSettings.hideGUI) return;
        ScaledResolution sr = new ScaledResolution(mc);
        drawOrbitalOverlay(sr.getScaledWidth(), sr.getScaledHeight(),
                radius.getValue().floatValue(), arrowStyle.getValue(),
                itemColors.getValue(), showDistance.getValue(), frameDots);
    }

    /** Single-batch orbital radar renderer usable both live and in GPU visual verification tests. */
    public static void drawOrbitalOverlay(int screenW, int screenH, float ringR,
                                          String style, boolean useColors, boolean showDist,
                                          List<IndicatorDot> dots) {
        if (dots == null || dots.isEmpty()) return;
        float cx = screenW * 0.5F;
        float cy = screenH * 0.5F;
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        try (UiContext.Scope scope = UiContext.begin(UiContext.activeViewport())) {
            for (IndicatorDot dot : dots) {
                float cosA = (float) Math.cos(dot.angleRad);
                float sinA = (float) Math.sin(dot.angleRad);
                float px = cx + ringR * cosA;
                float py = cy + ringR * sinA;
                int col = useColors ? dot.kind.rgb : s.onSurface;
                int glowCol = TonalScheme.withAlpha(col, 90);

                // Soft directional glow aura behind arrow
                DrawUtil.drawCircle(px, py, 7.5, glowCol);

                // Directional indicator geometry oriented along (cosA, sinA)
                float perpX = -sinA;
                float perpY = cosA;
                if ("Triangle".equalsIgnoreCase(style)) {
                    float tipX = px + cosA * 6.5F, tipY = py + sinA * 6.5F;
                    float b1X = px - cosA * 4.5F + perpX * 4.6F, b1Y = py - sinA * 4.5F + perpY * 4.6F;
                    float b2X = px - cosA * 4.5F - perpX * 4.6F, b2Y = py - sinA * 4.5F - perpY * 4.6F;
                    DrawUtil.line(tipX, tipY, b1X, b1Y, 2.2, col);
                    DrawUtil.line(b1X, b1Y, b2X, b2Y, 2.2, col);
                    DrawUtil.line(b2X, b2Y, tipX, tipY, 2.2, col);
                } else if ("Chevron".equalsIgnoreCase(style)) {
                    for (int layer = 0; layer < 2; layer++) {
                        float shift = layer * -3.6F;
                        float tipX = px + cosA * (5.5F + shift), tipY = py + sinA * (5.5F + shift);
                        float lX = px + cosA * (-2.0F + shift) + perpX * 5.2F;
                        float lY = py + sinA * (-2.0F + shift) + perpY * 5.2F;
                        float rX = px + cosA * (-2.0F + shift) - perpX * 5.2F;
                        float rY = py + sinA * (-2.0F + shift) - perpY * 5.2F;
                        int c = layer == 0 ? col : TonalScheme.withAlpha(col, 155);
                        DrawUtil.line(lX, lY, tipX, tipY, 2.1, c);
                        DrawUtil.line(rX, rY, tipX, tipY, 2.1, c);
                    }
                } else {
                    // Classic NeoRaven crisp Caret
                    float tipX = px + cosA * 5.5F, tipY = py + sinA * 5.5F;
                    float lX = px - cosA * 3.0F + perpX * 5.5F, lY = py - sinA * 3.0F + perpY * 5.5F;
                    float rX = px - cosA * 3.0F - perpX * 5.5F, rY = py - sinA * 3.0F - perpY * 5.5F;
                    DrawUtil.line(lX, lY, tipX, tipY, 2.4, col);
                    DrawUtil.line(rX, rY, tipX, tipY, 2.4, col);
                }

                // Tucked frosted distance + threat badge slightly inside the ring
                if (showDist) {
                    float lx = cx + (ringR - 17.0F) * cosA;
                    float ly = cy + (ringR - 17.0F) * sinA;
                    String txt = dot.distanceMeters + "m";
                    int tw = font.getStringWidth(FontAtlas.TextStyle.CAPTION, txt);
                    float bw = tw + 10.0F;
                    float bh = 12.5F;
                    DrawUtil.drawRoundedRect(lx - bw * 0.5, ly - bh * 0.5, bw, bh, 5.5,
                            TonalScheme.withAlpha(s.surfaceLow, 200));
                    DrawUtil.drawRoundedOutline(lx - bw * 0.5, ly - bh * 0.5, bw, bh, 5.5, 0.75,
                            TonalScheme.withAlpha(col, 155));
                    font.drawAligned(FontAtlas.TextStyle.CAPTION, txt, lx,
                            ly - bh * 0.5F + 1.5F, s.onSurface, false, FontAtlas.ALIGN_CENTER);
                }
            }
        }
    }
}
