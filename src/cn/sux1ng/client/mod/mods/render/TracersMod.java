package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** NeoRaven dual-pass glowing gradient tracers from the projected crosshair to selected entities. */
public class TracersMod extends Mod {
    public BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public NumberValue range = new NumberValue("Range", 50, 10, 200, 5);
    public NumberValue lineWidth = new NumberValue("LineWidth", 2.5, 1, 6, 0.5);
    public BooleanValue players = new BooleanValue("Players", true).setVisibility(() -> !TargetRules.isUnified());
    public BooleanValue mobs = new BooleanValue("Mobs", false).setVisibility(() -> !TargetRules.isUnified());
    public BooleanValue animals = new BooleanValue("Animals", false).setVisibility(() -> !TargetRules.isUnified());
    public ColorValue lineColor = new ColorValue("Color", new Color(255, 183, 178));

    private final FloatBuffer modelview = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projection = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private final FloatBuffer start = BufferUtils.createFloatBuffer(3);

    public TracersMod() {
        super("Tracers", Category.RENDER);
        lineColor.setVisibility(() -> !themeColor.getValue());
        addValues(themeColor, range, lineWidth, players, mobs, animals, lineColor);
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelview);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        if (!GLU.gluUnProject(viewport.get(0) + viewport.get(2) / 2f,
                viewport.get(1) + viewport.get(3) / 2f, 0.1f, modelview, projection, viewport, start)) return;

        RenderManager rm = mc.getRenderManager();
        double maxRange = range.getValue();
        double rangeSq = maxRange * maxRange;
        Color baseStart = MeowTheme.effect(lineColor.getColor(), themeColor.getValue(), 0.0);
        Color baseEnd = themeColor.getValue() ? MeowTheme.effect(lineColor.getColor(), true, 2.2) : baseStart;
        List<TargetPoint> targets = new ArrayList<>();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (entity == mc.thePlayer || entity == mc.getRenderViewEntity() || entity.isDead
                    || !isValidTarget(entity)) continue;
            double distSq = entity.getDistanceSqToEntity(mc.thePlayer);
            if (distSq > rangeSq) continue;
            double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - rm.renderPosX;
            double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - rm.renderPosY + entity.height * 0.5;
            double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - rm.renderPosZ;
            float proximity = (float) Math.max(0.0, Math.min(1.0, 1.0 - Math.sqrt(distSq) / Math.max(8.0, maxRange * 0.45)));
            // Subtle warm threat shift when a target closes inside melee range
            Color endColor = proximity > 0.55f && themeColor.getValue()
                    ? new Color(DrawUtil.blend(baseEnd.getRGB(), 0xFFFF6B8B, (proximity - 0.55f) * 1.3f), true)
                    : baseEnd;
            targets.add(new TargetPoint(x, y, z, endColor));
        }
        if (targets.isEmpty()) return;

        float sx = start.get(0), sy = start.get(1), sz = start.get(2);
        float coreW = lineWidth.getValue().floatValue();

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();

            // Pass 1: Soft outer neon bloom
            GL11.glLineWidth(coreW + 2.6f);
            wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            for (TargetPoint tp : targets) {
                vertex(wr, sx, sy, sz, baseStart, 0.14f);
                vertex(wr, tp.x, tp.y, tp.z, tp.endColor, 0.28f);
            }
            Tessellator.getInstance().draw();

            // Pass 2: Crisp luminous core tracer
            GL11.glLineWidth(coreW);
            wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            for (TargetPoint tp : targets) {
                vertex(wr, sx, sy, sz, baseStart, 0.46f);
                vertex(wr, tp.x, tp.y, tp.z, tp.endColor, 0.92f);
            }
            Tessellator.getInstance().draw();

            // Pass 3: Subtle glowing target anchor halo at midpoint
            GL11.glLineWidth(Math.max(1.2f, coreW * 0.65f));
            for (TargetPoint tp : targets) {
                wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
                for (int i = 0; i < 12; i++) {
                    double a = Math.PI * 2.0 * i / 12.0;
                    vertex(wr, tp.x + Math.cos(a) * 0.16, tp.y, tp.z + Math.sin(a) * 0.16, tp.endColor, 0.68f);
                }
                Tessellator.getInstance().draw();
            }
        }
    }

    private void vertex(WorldRenderer wr, double x, double y, double z, Color color, float alpha) {
        wr.pos(x, y, z).color(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f,
                alpha * color.getAlpha() / 255f).endVertex();
    }

    private boolean isValidTarget(Entity entity) {
        return TargetRules.canRender(entity, players.getValue(), mobs.getValue(), animals.getValue(), true);
    }

    private static final class TargetPoint {
        final double x, y, z;
        final Color endColor;

        TargetPoint(double x, double y, double z, Color endColor) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.endColor = endColor;
        }
    }
}
