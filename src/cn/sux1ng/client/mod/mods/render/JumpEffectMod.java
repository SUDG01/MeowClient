package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.JumpEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/** NeoRaven layered expanding shockwave rings and luminous petals at actual player jump takeoffs. */
public class JumpEffectMod extends Mod {
    public BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public ModeValue effect = new ModeValue("Effect", "Petals", new String[]{"Ring", "Petals"});
    public NumberValue ringCount = new NumberValue("Rings", 3, 1, 8, 1);
    public NumberValue duration = new NumberValue("Duration", 1000, 200, 3000, 100);
    public ColorValue ringColor = new ColorValue("Color", new Color(255, 183, 178));
    private final List<JumpRing> rings = new ArrayList<>();
    private final LongSupplier clock;
    private World world;
    private EntityPlayerSP player;

    public JumpEffectMod() { this(System::currentTimeMillis); }

    public JumpEffectMod(LongSupplier clock) {
        super("JumpEffect", Category.RENDER);
        ringColor.setVisibility(() -> !themeColor.getValue());
        this.clock = Objects.requireNonNull(clock, "clock");
        addValues(effect, themeColor, ringCount, duration, ringColor);
    }

    @Override public void enable() { clear(); }
    @Override public void disable() { clear(); }

    private void clear() { rings.clear(); world = null; player = null; }

    private boolean syncWorld() {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) { clear(); return false; }
        if (world != mc.theWorld || player != mc.thePlayer) {
            clear(); world = mc.theWorld; player = mc.thePlayer;
        }
        return true;
    }

    @EventTarget
    public void onJump(JumpEvent event) {
        if (!syncWorld() || event.getPlayer() != player) return;
        long now = clock.getAsLong();
        for (int i = 0; i < ringCount.getValue().intValue(); i++) {
            rings.add(new JumpRing(event.getX(), event.getY() + 0.035 + i * 0.008, event.getZ(), now + i * 80L));
        }
        while (rings.size() > 128) rings.remove(0);
    }

    @Override
    public void render(float partialTicks) {
        if (!syncWorld()) return;
        long now = clock.getAsLong();
        long maxAge = duration.getValue().longValue();
        rings.removeIf(ring -> now - ring.startTime >= maxAge);
        if (rings.isEmpty()) return;
        RenderManager rm = mc.getRenderManager();
        Color base = ringColor.getColor();
        Color primary = MeowTheme.effect(base, themeColor.getValue(), 0.0);
        Color secondary = themeColor.getValue() ? MeowTheme.effect(base, true, 2.2) : primary;
        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            for (JumpRing ring : rings) {
                if (now < ring.startTime) continue;
                float progress = (now - ring.startTime) / (float) maxAge;
                float inv = 1.0f - progress;
                // Smooth cubic ease-out burst
                float eased = 1.0f - inv * inv * inv;
                float radius = 0.22f + eased * 2.25f;
                float alpha = inv * inv * base.getAlpha() / 255f;

                // Layer 1: Wide feathered outer bloom annulus (zero hard edges)
                drawFeatheredRing(ring, rm, primary, secondary, radius, 0.24f, alpha * 0.28f, progress * 1.4);
                // Layer 2: Crisp glowing core ring with circumferential gradient
                drawGradientRing(ring, rm, primary, secondary, radius, 0.032f, alpha * 0.96f, progress * 1.4);
                // Layer 3: Subtle trailing inner echo ring
                if (radius > 0.45f) {
                    drawGradientRing(ring, rm, secondary, primary, radius * 0.78f, 0.018f, alpha * 0.42f, -progress * 1.1);
                }
                // Layer 4: Luminous alternating diamond petals
                if (effect.is("Petals")) {
                    petals(ring, rm, primary, secondary, radius, progress, alpha);
                }
            }
        }
    }

    private void drawFeatheredRing(JumpRing ring, RenderManager rm, Color c1, Color c2,
                                   float radius, float halfSpread, float centerAlpha, double phase) {
        if (centerAlpha <= 0.003f) return;
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        // Outer feather (radius -> radius + halfSpread)
        wr.begin(GL11.GL_TRIANGLE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= 64; i++) {
            double angle = Math.PI * 2.0 * i / 64.0;
            float mix = (float) (0.5 + 0.5 * Math.sin(angle * 2.0 + phase));
            int rgb = DrawUtil.blend(c1.getRGB(), c2.getRGB(), mix);
            float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            wr.pos(ring.x - rm.renderPosX + cos * radius, ring.y - rm.renderPosY,
                    ring.z - rm.renderPosZ + sin * radius).color(r, g, b, centerAlpha).endVertex();
            wr.pos(ring.x - rm.renderPosX + cos * (radius + halfSpread), ring.y - rm.renderPosY,
                    ring.z - rm.renderPosZ + sin * (radius + halfSpread)).color(r, g, b, 0f).endVertex();
        }
        Tessellator.getInstance().draw();
        // Inner feather (radius -> max(0, radius - halfSpread))
        wr.begin(GL11.GL_TRIANGLE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= 64; i++) {
            double angle = Math.PI * 2.0 * i / 64.0;
            float mix = (float) (0.5 + 0.5 * Math.sin(angle * 2.0 + phase));
            int rgb = DrawUtil.blend(c1.getRGB(), c2.getRGB(), mix);
            float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double inner = Math.max(0.0, radius - halfSpread);
            wr.pos(ring.x - rm.renderPosX + cos * inner, ring.y - rm.renderPosY,
                    ring.z - rm.renderPosZ + sin * inner).color(r, g, b, 0f).endVertex();
            wr.pos(ring.x - rm.renderPosX + cos * radius, ring.y - rm.renderPosY,
                    ring.z - rm.renderPosZ + sin * radius).color(r, g, b, centerAlpha).endVertex();
        }
        Tessellator.getInstance().draw();
    }

    private void drawGradientRing(JumpRing ring, RenderManager rm, Color c1, Color c2,
                                  float radius, float thickness, float alpha, double phase) {
        if (alpha <= 0.003f) return;
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= 64; i++) {
            double angle = Math.PI * 2.0 * i / 64.0;
            float mix = (float) (0.5 + 0.5 * Math.sin(angle * 2.0 + phase));
            int rgb = DrawUtil.blend(c1.getRGB(), c2.getRGB(), mix);
            float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
            for (int edge = -1; edge <= 1; edge += 2) {
                double rad = Math.max(0.0, radius + thickness * edge);
                wr.pos(ring.x - rm.renderPosX + Math.cos(angle) * rad, ring.y - rm.renderPosY,
                        ring.z - rm.renderPosZ + Math.sin(angle) * rad).color(r, g, b, alpha).endVertex();
            }
        }
        Tessellator.getInstance().draw();
    }

    private void petals(JumpRing ring, RenderManager rm, Color c1, Color c2,
                        float radius, float progress, float alpha) {
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
        double size = 0.11 * (1.0 - progress) + 0.028;
        double liftY = ring.y - rm.renderPosY + 0.004 + progress * 0.07;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4.0 + progress * 0.45;
            double x = ring.x - rm.renderPosX + Math.cos(angle) * radius;
            double z = ring.z - rm.renderPosZ + Math.sin(angle) * radius;
            Color petalColor = (i & 1) == 0 ? c1 : c2;
            int coreRgb = DrawUtil.blend(petalColor.getRGB(), 0xFFFFFFFF, 0.5f);
            float cr = ((coreRgb >> 16) & 255) / 255f, cg = ((coreRgb >> 8) & 255) / 255f, cb = (coreRgb & 255) / 255f;
            float er = petalColor.getRed() / 255f, eg = petalColor.getGreen() / 255f, eb = petalColor.getBlue() / 255f;
            double[][] points = {{0, -size * 1.9}, {size * 0.65, 0}, {0, size * 1.9}, {-size * 0.65, 0}};
            double cos = Math.cos(angle), sin = Math.sin(angle);
            for (int j = 0; j < 4; j++) {
                wr.pos(x, liftY, z).color(cr, cg, cb, alpha * 0.92f).endVertex();
                for (int k = 0; k < 2; k++) {
                    double[] p = points[(j + k) % 4];
                    wr.pos(x + p[0] * cos - p[1] * sin, liftY, z + p[0] * sin + p[1] * cos)
                            .color(er, eg, eb, alpha * 0.14f).endVertex();
                }
            }
        }
        Tessellator.getInstance().draw();
    }

    private static final class JumpRing {
        final double x, y, z;
        final long startTime;
        JumpRing(double x, double y, double z, long startTime) {
            this.x = x; this.y = y; this.z = z; this.startTime = startTime;
        }
    }
}
