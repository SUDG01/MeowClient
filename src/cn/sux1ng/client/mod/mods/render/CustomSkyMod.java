package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

/**
 * Procedural pure-Vulkan Aurora Borealis / Sakura Dusk / Starlight sky dome with twinkling starfield
 * plus gentle 3D world-space Sakura petals, Fireflies, or Snow ambient particles.
 */
public final class CustomSkyMod extends Mod {
    public final ModeValue skyStyle = new ModeValue("SkyStyle", "Aurora", new String[]{"Aurora", "SakuraDusk", "Starlight"});
    public final BooleanValue stars = new BooleanValue("Stars", true);
    public final ModeValue particles = new ModeValue("SkyParticles", "Sakura", new String[]{"Off", "Sakura", "Fireflies", "Snow"});
    public final NumberValue particleCount = new NumberValue("ParticleCount", 65.0, 20.0, 140.0, 5.0);
    public final NumberValue auroraSpeed = new NumberValue("AuroraSpeed", 1.0, 0.2, 2.5, 0.1);

    private static final long START_NANOS = System.nanoTime();
    private static final int STAR_COUNT = 136;
    private static final float[] STAR_AZ = new float[STAR_COUNT];
    private static final float[] STAR_EL = new float[STAR_COUNT];
    private static final float[] STAR_PHASE = new float[STAR_COUNT];
    private static final float[] STAR_SIZE = new float[STAR_COUNT];
    private static final float[] STAR_TINT = new float[STAR_COUNT];

    static {
        long seed = 0x5A17C9B3L;
        for (int i = 0; i < STAR_COUNT; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float u1 = ((seed >>> 40) & 0xFFFFFF) / (float) 0x1000000;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float u2 = ((seed >>> 40) & 0xFFFFFF) / (float) 0x1000000;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float u3 = ((seed >>> 40) & 0xFFFFFF) / (float) 0x1000000;
            STAR_AZ[i] = u1 * (float) (Math.PI * 2.0);
            STAR_EL[i] = 0.14f + (float) Math.pow(u2, 0.72) * 1.32f;
            STAR_PHASE[i] = u3 * (float) (Math.PI * 2.0);
            STAR_SIZE[i] = 0.42f + (u3 * 0.78f);
            STAR_TINT[i] = u1;
        }
    }

    public CustomSkyMod() {
        super("CustomSky", Category.RENDER);
        addValues(skyStyle, stars, particles, particleCount, auroraSpeed);
    }

    public static CustomSkyMod get() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(CustomSkyMod.class);
    }

    public static void renderSkyDomeIfActive(float partialTicks) {
        CustomSkyMod mod = get();
        if (mod != null && mod.isEnable()) {
            mod.renderSkyDome(partialTicks);
        }
    }

    /**
     * Renders the procedural sky dome gradient, sinuous multi-layer aurora ribbons, and twinkling starfield.
     * Callable both from {@link net.minecraft.client.renderer.EntityRenderer} and standalone GPU visual tests.
     */
    public void renderSkyDome(float partialTicks) {
        float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9)
                * auroraSpeed.getValue().floatValue();
        String style = skyStyle.getValue();

        try (RenderState ignored = RenderState.capture()) {
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableFog();
            GlStateManager.disableCull();
            GlStateManager.disableAlpha();
            GlStateManager.depthMask(false);
            GlStateManager.enableBlend();
            GlStateManager.shadeModel(GL11.GL_SMOOTH);

            // 1. Soft atmospheric zenith-to-horizon tint dome (alpha-blended over vanilla sky)
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            drawSkyTintBand(style);

            // 2. Additive glowing procedural Aurora / Sakura twilight curtains
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, 1, 0);
            drawAuroraCurtains(style, timeSec);

            // 3. Twinkling upper-hemisphere starfield
            if (stars.getValue()) {
                drawTwinklingStars(style, timeSec);
            }
        }
    }

    private void drawSkyTintBand(String style) {
        float zenR, zenG, zenB, zenA;
        float horR, horG, horB, horA;
        if ("SakuraDusk".equals(style)) {
            zenR = 0.16f; zenG = 0.09f; zenB = 0.28f; zenA = 0.52f;
            horR = 0.96f; horG = 0.56f; horB = 0.72f; horA = 0.42f;
        } else if ("Starlight".equals(style)) {
            zenR = 0.04f; zenG = 0.05f; zenB = 0.16f; zenA = 0.66f;
            horR = 0.22f; horG = 0.20f; horB = 0.44f; horA = 0.36f;
        } else {
            // Aurora Nordic indigo zenith + subtle teal horizon shimmer
            zenR = 0.04f; zenG = 0.08f; zenB = 0.20f; zenA = 0.58f;
            horR = 0.14f; horG = 0.42f; horB = 0.56f; horA = 0.32f;
        }

        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        float radius = 92.0f;
        int segs = 28;
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < segs; i++) {
            double a0 = (i / (double) segs) * Math.PI * 2.0;
            double a1 = ((i + 1) / (double) segs) * Math.PI * 2.0;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            // Lower band: horizon (-6) -> mid (+36)
            wr.pos(c0 * radius, -4.0f, s0 * radius).color(horR, horG, horB, horA).endVertex();
            wr.pos(c1 * radius, -4.0f, s1 * radius).color(horR, horG, horB, horA).endVertex();
            wr.pos(c1 * radius * 0.72f, 44.0f, s1 * radius * 0.72f).color(zenR, zenG, zenB, zenA).endVertex();
            wr.pos(c0 * radius * 0.72f, 44.0f, s0 * radius * 0.72f).color(zenR, zenG, zenB, zenA).endVertex();

            // Upper cap: mid (+44) -> zenith (+82)
            wr.pos(c0 * radius * 0.72f, 44.0f, s0 * radius * 0.72f).color(zenR, zenG, zenB, zenA).endVertex();
            wr.pos(c1 * radius * 0.72f, 44.0f, s1 * radius * 0.72f).color(zenR, zenG, zenB, zenA).endVertex();
            wr.pos(0.0f, 82.0f, 0.0f).color(zenR, zenG, zenB, zenA * 1.05f).endVertex();
            wr.pos(0.0f, 82.0f, 0.0f).color(zenR, zenG, zenB, zenA * 1.05f).endVertex();
        }
        tess.draw();
    }

    private void drawAuroraCurtains(String style, float t) {
        int layers = "Starlight".equals(style) ? 2 : 3;
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        int segs = 40;

        for (int layer = 0; layer < layers; layer++) {
            float baseR = 76.0f - layer * 10.0f;
            float baseY = 20.0f + layer * 8.5f;
            float curtainH = 26.0f + layer * 6.0f;
            float speed = (layer % 2 == 0 ? 1.0f : -0.78f) * (0.42f + layer * 0.14f);

            // Pick rich palette per style & curtain layer
            float botR, botG, botB, topR, topG, topB, alphaMax;
            if ("SakuraDusk".equals(style)) {
                if (layer == 0) { botR = 1.0f; botG = 0.55f; botB = 0.78f; topR = 0.68f; topG = 0.42f; topB = 1.0f; alphaMax = 0.34f; }
                else if (layer == 1) { botR = 1.0f; botG = 0.76f; botB = 0.56f; topR = 0.96f; topG = 0.48f; topB = 0.78f; alphaMax = 0.28f; }
                else { botR = 0.72f; botG = 0.58f; botB = 1.0f; topR = 0.42f; topG = 0.72f; topB = 1.0f; alphaMax = 0.22f; }
            } else if ("Starlight".equals(style)) {
                botR = 0.48f; botG = 0.64f; botB = 1.0f; topR = 0.82f; topG = 0.55f; topB = 1.0f; alphaMax = 0.20f;
            } else {
                // Vivid emerald -> aqua -> violet Aurora Borealis ribbons
                if (layer == 0) { botR = 0.22f; botG = 0.96f; botB = 0.68f; topR = 0.28f; topG = 0.68f; topB = 1.0f; alphaMax = 0.42f; }
                else if (layer == 1) { botR = 0.30f; botG = 0.86f; botB = 0.98f; topR = 0.72f; topG = 0.42f; topB = 1.0f; alphaMax = 0.34f; }
                else { botR = 0.58f; botG = 0.44f; botB = 1.0f; topR = 0.96f; topG = 0.48f; topB = 0.82f; alphaMax = 0.26f; }
            }

            wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 0; i < segs; i++) {
                float u0 = i / (float) segs;
                float u1 = (i + 1) / (float) segs;
                double a0 = u0 * Math.PI * 2.0 + layer * 0.9;
                double a1 = u1 * Math.PI * 2.0 + layer * 0.9;

                float wave0 = (float) (Math.sin(a0 * 3.0 + t * speed) * 9.5 + Math.cos(a0 * 5.0 - t * speed * 1.35) * 4.5);
                float wave1 = (float) (Math.sin(a1 * 3.0 + t * speed) * 9.5 + Math.cos(a1 * 5.0 - t * speed * 1.35) * 4.5);
                float lift0 = (float) (Math.sin(a0 * 2.0 - t * 0.55) * 4.0);
                float lift1 = (float) (Math.sin(a1 * 2.0 - t * 0.55) * 4.0);

                float shimmer0 = 0.42f + 0.58f * (float) (0.5 + 0.5 * Math.sin(a0 * 6.0 + t * 1.2 + layer));
                float shimmer1 = 0.42f + 0.58f * (float) (0.5 + 0.5 * Math.sin(a1 * 6.0 + t * 1.2 + layer));

                float r0 = baseR + wave0;
                float r1 = baseR + wave1;
                float x0 = (float) Math.cos(a0) * r0, z0 = (float) Math.sin(a0) * r0;
                float x1 = (float) Math.cos(a1) * r1, z1 = (float) Math.sin(a1) * r1;

                float yBot0 = baseY + lift0;
                float yBot1 = baseY + lift1;
                float yMid0 = yBot0 + curtainH * 0.36f;
                float yMid1 = yBot1 + curtainH * 0.36f;
                float yTop0 = yBot0 + curtainH;
                float yTop1 = yBot1 + curtainH;

                float aMid0 = alphaMax * shimmer0;
                float aMid1 = alphaMax * shimmer1;

                // Lower luminous skirt fading softly at bottom edge
                wr.pos(x0, yBot0, z0).color(botR, botG, botB, 0.0f).endVertex();
                wr.pos(x1, yBot1, z1).color(botR, botG, botB, 0.0f).endVertex();
                wr.pos(x1 * 0.96f, yMid1, z1 * 0.96f).color(botR, botG, botB, aMid1).endVertex();
                wr.pos(x0 * 0.96f, yMid0, z0 * 0.96f).color(botR, botG, botB, aMid0).endVertex();

                // Upper tall vertical aurora rays rising toward zenith
                wr.pos(x0 * 0.96f, yMid0, z0 * 0.96f).color(botR, botG, botB, aMid0).endVertex();
                wr.pos(x1 * 0.96f, yMid1, z1 * 0.96f).color(botR, botG, botB, aMid1).endVertex();
                wr.pos(x1 * 0.80f, yTop1, z1 * 0.80f).color(topR, topG, topB, 0.0f).endVertex();
                wr.pos(x0 * 0.80f, yTop0, z0 * 0.80f).color(topR, topG, topB, 0.0f).endVertex();
            }
            tess.draw();
        }
    }

    private void drawTwinklingStars(String style, float t) {
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        float dist = 86.0f;
        float brightnessBoost = "Starlight".equals(style) ? 1.0f : 0.78f;

        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < STAR_COUNT; i++) {
            float az = STAR_AZ[i];
            float el = STAR_EL[i];
            float cosEl = (float) Math.cos(el);
            float sx = (float) Math.cos(az) * cosEl * dist;
            float sy = (float) Math.sin(el) * dist;
            float sz = (float) Math.sin(az) * cosEl * dist;

            float twinkle = 0.35f + 0.65f * (float) (0.5 + 0.5 * Math.sin(t * 2.4 + STAR_PHASE[i]));
            float alpha = twinkle * brightnessBoost;
            float szQuad = STAR_SIZE[i] * (0.75f + 0.35f * twinkle);

            // Tangent basis perpendicular to radial vector for billboarded star diamond
            float rx = -(float) Math.sin(az) * szQuad;
            float rz = (float) Math.cos(az) * szQuad;
            float ux = -(float) Math.cos(az) * (float) Math.sin(el) * szQuad;
            float uy = cosEl * szQuad;
            float uz = -(float) Math.sin(az) * (float) Math.sin(el) * szQuad;

            float tint = STAR_TINT[i];
            float cr = tint < 0.33f ? 0.82f : (tint < 0.66f ? 1.0f : 1.0f);
            float cg = tint < 0.33f ? 0.92f : (tint < 0.66f ? 0.96f : 0.84f);
            float cb = tint < 0.33f ? 1.0f : (tint < 0.66f ? 1.0f : 0.94f);

            wr.pos(sx - rx, sy, sz - rz).color(cr, cg, cb, alpha).endVertex();
            wr.pos(sx + ux, sy + uy, sz + uz).color(cr, cg, cb, alpha).endVertex();
            wr.pos(sx + rx, sy, sz + rz).color(cr, cg, cb, alpha).endVertex();
            wr.pos(sx - ux, sy - uy, sz - uz).color(cr, cg, cb, alpha).endVertex();
        }
        tess.draw();
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) return;
        String mode = particles.getValue();
        if ("Off".equals(mode)) return;

        float t = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);
        int count = Math.max(10, Math.min(140, particleCount.getValue().intValue()));
        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;

        boolean additive = "Fireflies".equals(mode);
        try (RenderState ignored = RenderState.capture()) {
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.depthMask(false);
            GlStateManager.enableBlend();
            if (additive) {
                GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, 1, 0);
            } else {
                GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            }

            Tessellator tess = Tessellator.getInstance();
            WorldRenderer wr = tess.getWorldRenderer();
            wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);

            final double boxXZ = 28.0;
            final double boxY = 16.0;
            for (int i = 0; i < count; i++) {
                float h1 = frac(Math.sin(i * 12.9898 + 4.1414) * 43758.5453);
                float h2 = frac(Math.sin(i * 78.233 + 1.2345) * 19341.1231);
                float h3 = frac(Math.sin(i * 39.425 + 9.8765) * 65123.7712);

                double wx, wy, wz;
                if ("Fireflies".equals(mode)) {
                    wx = h1 * boxXZ + Math.sin(t * (0.6 + h2 * 0.5) + i) * 1.8;
                    wy = h2 * boxY + Math.cos(t * (0.8 + h3 * 0.4) + i * 1.7) * 1.1;
                    wz = h3 * boxXZ + Math.cos(t * (0.5 + h1 * 0.5) + i * 2.1) * 1.8;
                } else {
                    float fallSpeed = "Snow".equals(mode) ? (1.6f + h2 * 1.2f) : (0.95f + h2 * 0.75f);
                    float drift = "Snow".equals(mode) ? 0.85f : 1.35f;
                    wx = h1 * boxXZ + t * drift + Math.sin(t * 1.4 + i) * 0.9;
                    wy = h2 * boxY - t * fallSpeed;
                    wz = h3 * boxXZ + t * drift * 0.6 + Math.cos(t * 1.2 + i * 1.3) * 0.9;
                }

                // Wrap smoothly into volume centered around camera
                double rx = wrapRelative(wx - camX, boxXZ);
                double ry = wrapRelative(wy - camY, boxY) + 2.0;
                double rz = wrapRelative(wz - camZ, boxXZ);

                double dist = Math.sqrt(rx * rx + ry * ry + rz * rz);
                if (dist < 1.2 || dist > 16.5) continue;
                float edgeAlpha = (float) Math.min(1.0, (16.5 - dist) / 4.5);

                float r, g, b, a, sz;
                if ("Fireflies".equals(mode)) {
                    float pulse = 0.45f + 0.55f * (float) (0.5 + 0.5 * Math.sin(t * 3.2 + i * 2.3));
                    boolean cyan = (i % 3 == 0);
                    r = cyan ? 0.55f : 1.0f;
                    g = cyan ? 0.96f : 0.90f;
                    b = cyan ? 0.88f : 0.42f;
                    a = 0.82f * pulse * edgeAlpha;
                    sz = 0.085f + 0.045f * pulse;
                } else if ("Snow".equals(mode)) {
                    r = 0.94f; g = 0.97f; b = 1.0f;
                    a = 0.76f * edgeAlpha;
                    sz = 0.065f + h1 * 0.035f;
                } else {
                    // Fluttering Sakura blossom petals
                    boolean pale = (i % 2 == 0);
                    r = 1.0f;
                    g = pale ? 0.80f : 0.66f;
                    b = pale ? 0.90f : 0.82f;
                    a = 0.86f * edgeAlpha;
                    sz = 0.095f + h3 * 0.05f;
                }

                float spin = t * (1.8f + h1 * 2.0f) + i;
                float cs = (float) Math.cos(spin) * sz;
                float sn = (float) Math.sin(spin) * sz;

                wr.pos(rx - cs, ry - sz * 0.7f, rz - sn).color(r, g, b, a).endVertex();
                wr.pos(rx + sn * 0.6f, ry + sz * 0.7f, rz - cs * 0.6f).color(r, g, b, a).endVertex();
                wr.pos(rx + cs, ry + sz * 0.4f, rz + sn).color(r, g, b, a).endVertex();
                wr.pos(rx - sn * 0.6f, ry - sz * 0.4f, rz + cs * 0.6f).color(r, g, b, a).endVertex();
            }
            tess.draw();
        }
    }

    private static float frac(double v) {
        return (float) (v - Math.floor(v));
    }

    private static double wrapRelative(double delta, double span) {
        double m = delta % span;
        if (m < -span * 0.5) m += span;
        if (m > span * 0.5) m -= span;
        return m;
    }
}
