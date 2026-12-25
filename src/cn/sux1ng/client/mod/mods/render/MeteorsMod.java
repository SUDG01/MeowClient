package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.Random;

/**
 * World-space luminous shooting stars with tapered camera-facing tails and glowing star heads
 * (ported from NeoRaven MeteorsModule to pure batched Vulkan GL_TRIANGLES).
 */
public final class MeteorsMod extends Mod {
    private static final int MAX_COUNT = 48;
    private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));
    private static final int SIDES = 16;
    private static final double[] COS = new double[SIDES + 1];
    private static final double[] SIN = new double[SIDES + 1];

    static {
        for (int i = 0; i <= SIDES; i++) {
            double angle = 2.0 * Math.PI * i / SIDES;
            COS[i] = Math.cos(angle);
            SIN[i] = Math.sin(angle);
        }
    }

    public final NumberValue count = new NumberValue("Count", 10.0, 1.0, 36.0, 1.0);
    public final NumberValue size = new NumberValue("Size", 0.36, 0.10, 1.20, 0.04);
    public final NumberValue distance = new NumberValue("Distance", 55.0, 20.0, 120.0, 5.0);
    public final BooleanValue themeColor = new BooleanValue("ThemeColor", false);
    public final ColorValue color = new ColorValue("Color", new Color(240, 246, 255))
            .setVisibility(() -> !themeColor.getValue());

    private final Random random = new Random();
    private final Meteor[] meteors = new Meteor[MAX_COUNT];
    private WorldClient world;
    private Vec3 previousCamera;
    private double previousDistance;
    private int activeCount;

    public MeteorsMod() {
        super("Meteors", Category.RENDER);
        addValues(count, size, distance, themeColor, color);
    }

    @Override
    public void disable() {
        activeCount = 0;
        world = null;
        previousCamera = null;
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.theWorld == null) return;
        Entity viewer = mc.getRenderViewEntity();
        if (viewer == null) return;

        RenderManager rm = mc.getRenderManager();
        Vec3 camera = new Vec3(rm.renderPosX, rm.renderPosY, rm.renderPosZ);
        double range = distance.getValue();
        if (world != mc.theWorld || range != previousDistance || previousCamera == null
                || previousCamera.squareDistanceTo(camera) > range * range) {
            activeCount = 0;
        }
        world = mc.theWorld;
        previousCamera = camera;
        previousDistance = range;

        double now = world.getTotalWorldTime() + (double) partialTicks;
        int wanted = Math.max(1, Math.min(MAX_COUNT, count.getValue().intValue()));
        double radius = size.getValue();
        Color baseCol = MeowTheme.effect(color.getColor(), themeColor.getValue(), 0.0);
        int rgb = baseCol.getRGB();
        int coreRgb = blendRgb(rgb, 0xFFFFFFFF, 0.75f);

        try (RenderState saved = RenderState.capture()) {
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.disableTexture2D();
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableFog();
            GlStateManager.disableAlpha();
            GlStateManager.disableCull();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 1, 1, 0);

            Tessellator tess = Tessellator.getInstance();
            WorldRenderer wr = tess.getWorldRenderer();
            wr.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 0; i < wanted; i++) {
                Meteor m = meteors[i];
                boolean initial = i >= activeCount || m == null;
                if (initial || now < m.born || now >= m.born + m.life) {
                    double angle = initial
                            ? Math.toRadians(viewer.rotationYaw) + i * GOLDEN_ANGLE + (random.nextDouble() - 0.5) * 0.4
                            : random.nextDouble() * Math.PI * 2.0;
                    m = meteors[i] = spawn(camera, viewer.getEyeHeight(), angle, range, now, initial);
                }
                m.draw(wr, camera, viewer.getEyeHeight(), now, radius, rgb, coreRgb);
            }
            tess.draw();
        }
        activeCount = wanted;
    }

    private Meteor spawn(Vec3 camera, float eyeHeight, double angle, double range, double now, boolean initial) {
        double depth = range * (0.85 + 0.30 * random.nextDouble());
        double altitude = depth * (0.42 + 0.56 * random.nextDouble());
        double travel = depth * (0.52 + 0.46 * random.nextDouble());
        if (random.nextBoolean()) travel = -travel;
        double life = 26.0 + random.nextDouble() * 24.0;
        Vec3 displacement = new Vec3(Math.cos(angle) * travel, -altitude * 0.42, Math.sin(angle) * travel);
        Vec3 start = camera.addVector(
                -Math.sin(angle) * depth - displacement.xCoord * 0.5,
                eyeHeight + altitude,
                Math.cos(angle) * depth - displacement.zCoord * 0.5);
        double age = initial ? life * (0.12 + random.nextDouble() * 0.70) : 0.0;
        return new Meteor(start, displacement, now - age, life);
    }

    private static int blendRgb(int from, int to, float t) {
        int r = Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * t);
        int g = Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * t);
        int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
        return (r << 16) | (g << 8) | b;
    }

    private static final class Meteor {
        final Vec3 start, path;
        final double born, life;

        Meteor(Vec3 start, Vec3 path, double born, double life) {
            this.start = start;
            this.path = path;
            this.born = born;
            this.life = life;
        }

        void draw(WorldRenderer wr, Vec3 camera, float eyeHeight, double now, double radius, int rgb, int coreRgb) {
            double t = (now - born) / life;
            float fade = (float) Math.max(0.0, Math.min(1.0, Math.min(t * 9.0, (1.0 - t) * 6.0)));
            if (fade <= 0.002f) return;

            Vec3 head = start.subtract(camera).addVector(path.xCoord * t, path.yCoord * t, path.zCoord * t);
            Vec3 view = head.addVector(0, -eyeHeight, 0).normalize();
            Vec3 side = view.crossProduct(path).normalize();
            Vec3 up = view.crossProduct(side).normalize();
            double trail = Math.min(t, 0.28 * Math.sqrt(radius / 0.24));
            Vec3 tail = head.addVector(-path.xCoord * trail, -path.yCoord * trail, -path.zCoord * trail);

            float r = ((rgb >> 16) & 255) / 255f;
            float g = ((rgb >> 8) & 255) / 255f;
            float b = (rgb & 255) / 255f;
            float cr = ((coreRgb >> 16) & 255) / 255f;
            float cg = ((coreRgb >> 8) & 255) / 255f;
            float cb = (coreRgb & 255) / 255f;

            for (int sign = -1; sign <= 1; sign += 2) {
                double width = radius * 1.55 * sign;
                wr.pos(tail.xCoord, tail.yCoord, tail.zCoord).color(r, g, b, 0f).endVertex();
                wr.pos(head.xCoord + side.xCoord * width, head.yCoord + side.yCoord * width, head.zCoord + side.zCoord * width)
                        .color(r, g, b, 0f).endVertex();
                wr.pos(head.xCoord, head.yCoord, head.zCoord).color(cr, cg, cb, fade).endVertex();
            }
            emitGlowDisc(wr, head, side, up, radius * 3.0, r, g, b, fade * 0.55f);
            emitGlowDisc(wr, head, side, up, radius * 1.1, cr, cg, cb, fade);
        }

        private static void emitGlowDisc(WorldRenderer wr, Vec3 head, Vec3 side, Vec3 up,
                                         double rad, float r, float g, float b, float alpha) {
            for (int i = 0; i < SIDES; i++) {
                wr.pos(head.xCoord, head.yCoord, head.zCoord).color(r, g, b, alpha).endVertex();
                double x0 = rad * COS[i], y0 = rad * SIN[i];
                double x1 = rad * COS[i + 1], y1 = rad * SIN[i + 1];
                wr.pos(head.xCoord + side.xCoord * x0 + up.xCoord * y0,
                        head.yCoord + side.yCoord * x0 + up.yCoord * y0,
                        head.zCoord + side.zCoord * x0 + up.zCoord * y0).color(r, g, b, 0f).endVertex();
                wr.pos(head.xCoord + side.xCoord * x1 + up.xCoord * y1,
                        head.yCoord + side.yCoord * x1 + up.yCoord * y1,
                        head.zCoord + side.zCoord * x1 + up.zCoord * y1).color(r, g, b, 0f).endVertex();
            }
        }
    }
}
