package cn.sux1ng.client.render;

import cn.sux1ng.client.util.DrawUtil;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * Shared NeoRaven 3D rendering utility built on pure list topologies (GL_QUADS / GL_LINES / GL_TRIANGLES)
 * so every box, outline, aura, and ground ring automatically batches inside VkEngine.
 */
public final class Render3D {
    private Render3D() {}

    public static float distanceFade(double distSq, double maxRange) {
        if (maxRange <= 1.0) return 1.0f;
        double ratio = Math.sqrt(Math.max(0.0, distSq)) / maxRange;
        return (float) Math.max(0.28, Math.min(1.0, 1.15 - ratio * 0.85));
    }

    /** Volumetric vertical-gradient filled bounding box (GL_QUADS — auto-batches cleanly). */
    public static void drawGradientBoxFill(AxisAlignedBB aa, Color top, Color bot, float alpha) {
        if (alpha <= 0.003f) return;
        float tr = top.getRed() / 255f, tg = top.getGreen() / 255f, tb = top.getBlue() / 255f;
        float br = bot.getRed() / 255f, bg = bot.getGreen() / 255f, bb = bot.getBlue() / 255f;
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        // Bottom
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        // Top
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        // 4 vertical walls
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();

        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();

        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();

        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.72f).endVertex();
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        tess.draw();
    }

    /** Crisp 12-edge vertical-gradient bounding box outline using GL_LINES (auto-batches cleanly!). */
    public static void drawGradientBoxEdges(AxisAlignedBB aa, Color top, Color bot, float alpha) {
        if (alpha <= 0.003f) return;
        float tr = top.getRed() / 255f, tg = top.getGreen() / 255f, tb = top.getBlue() / 255f;
        float br = bot.getRed() / 255f, bg = bot.getGreen() / 255f, bb = bot.getBlue() / 255f;
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        // Bottom loop (4 edges)
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        // Top loop (4 edges)
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        // 4 vertical pillars
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        tess.draw();
    }

    /** NeoRaven volumetric glow box: translucent fill + soft outer bloom wireframe + crisp core edges. */
    public static void drawGlowBox(AxisAlignedBB aa, Color top, Color bot, float fillAlpha, float lineWidth, float lineAlpha) {
        if (fillAlpha > 0.003f) {
            drawGradientBoxFill(aa, top, bot, fillAlpha);
        }
        if (lineAlpha > 0.003f && lineWidth > 0.05f) {
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            GL11.glLineWidth(lineWidth + 2.0f);
            drawGradientBoxEdges(aa, top, bot, lineAlpha * 0.26f);
            GL11.glLineWidth(lineWidth);
            drawGradientBoxEdges(aa, top, bot, lineAlpha);
        }
    }

    /** Multi-shell expanded luminous aura for NeoRaven Glow ESP. */
    public static void drawEntityGlowAura(AxisAlignedBB aa, Color top, Color bot, float alpha) {
        // Soft nested volumetric shells create a rich shader-like outer bloom
        drawGradientBoxFill(aa.expand(0.14, 0.08, 0.14), top, bot, alpha * 0.06f);
        drawGradientBoxFill(aa.expand(0.06, 0.04, 0.06), top, bot, alpha * 0.11f);
        drawGradientBoxFill(aa, top, bot, alpha * 0.16f);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(4.5f);
        drawGradientBoxEdges(aa.expand(0.04, 0.02, 0.04), top, bot, alpha * 0.22f);
        GL11.glLineWidth(1.8f);
        Color brightTop = new Color(DrawUtil.blend(top.getRGB(), 0xFFFFFFFF, 0.42f), true);
        Color brightBot = new Color(DrawUtil.blend(bot.getRGB(), 0xFFFFFFFF, 0.32f), true);
        drawGradientBoxEdges(aa, brightTop, brightBot, alpha * 0.96f);
    }
}
