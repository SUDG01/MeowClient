package cn.sux1ng.client.render.model;

import cn.sux1ng.client.util.RenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.Random;

import static java.lang.Math.*;

/**
 * Pure-Vulkan 3D cinematic victory renderer inspired by NeoRaven B2.6's VALORANT Champions
 * finishers:
 * <ul>
 *   <li><b>Champions 2021 — Act 1 (Orb)</b>: Floating dark obsidian Champions Orb with golden rim,
 *       pulsing crimson lattice, rotating 3D VCT Champions TrophyMark, victim silhouette, sky
 *       lightning bolt impact, and 95 BPM beat-synced electrical discharges.</li>
 *   <li><b>Champions 2021 — Act 2 (Blood-Moon Eclipse)</b>: Tilted obsidian planet eclipsed by a
 *       blazing crimson corona sky dome, 1,100 orbiting asteroid fragments, and a colossal rising
 *       <b>Giant Player</b> hologram with glowing ember eyes.</li>
 *   <li><b>Champions 2023 — Trophy Stage</b>: Expanding violet-gold geodesic dome, circular
 *       inlaid Champions stage disc, 4 curved golden holographic LED portrait screens, sweeping
 *       volumetric stage spotlights, crystalline VCT Cup + floating TrophyMark, and an interactive
 *       Golden Aurora Sky dome when stepping onto the center disc.</li>
 * </ul>
 * Uses strictly Vulkan-accelerated {@link GL11} immediate-mode triangles/quads/lines so every
 * frame renders identically in live gameplay and headless GPU verification without GLSL shaders.
 */
public final class VictoryEffectRenderer {
    private static final int SECTORS = 64;
    private static final double[] COS = new double[SECTORS + 1];
    private static final double[] SIN = new double[SECTORS + 1];
    private static final double BEAT_2021 = 60.0 / 95.0;

    // Precomputed deterministic asteroid belt for Champions 2021 Blood-Moon Eclipse
    private static final int BELT_COUNT = 720;
    private static final float[] BELT_ANGLE = new float[BELT_COUNT];
    private static final float[] BELT_RAD = new float[BELT_COUNT];
    private static final float[] BELT_Y = new float[BELT_COUNT];
    private static final float[] BELT_SIZE = new float[BELT_COUNT];
    private static final float[] BELT_SPEED = new float[BELT_COUNT];

    // VCT Champions TrophyMark geometry (4 bevel chevrons + split crown + gem)
    private static final double[][] CHEVRON = {
            {-0.62, 0.76}, {-0.62, 0.44}, {-0.18, 0.0}, {0.18, 0.0},
            {0.62, 0.44}, {0.62, 0.76}, {0.0, 0.16}
    };
    private static final double[][] CROWN = {
            {-0.62, 0.76}, {-0.62, 0.44}, {-0.18, 0.0}, {0.13, 0.0}
    };
    private static final double[][] GEM = {
            {0.05, 0.27}, {0.22, 0.10}, {0.48, 0.36}, {0.48, 0.69}
    };

    static {
        for (int i = 0; i <= SECTORS; i++) {
            double a = 2.0 * PI * i / SECTORS;
            COS[i] = cos(a);
            SIN[i] = sin(a);
        }
        Random rng = new Random(176L);
        for (int i = 0; i < BELT_COUNT; i++) {
            BELT_ANGLE[i] = (float) (rng.nextDouble() * 2.0 * PI);
            BELT_RAD[i] = (float) (1.02 + rng.nextDouble() * 0.72);
            BELT_Y[i] = (float) ((rng.nextDouble() - 0.5) * 0.18);
            BELT_SIZE[i] = (float) (0.014 + rng.nextDouble() * 0.036);
            BELT_SPEED[i] = (float) (0.04 + rng.nextDouble() * 0.08);
        }
    }

    private VictoryEffectRenderer() {
    }

    public static double smooth(double edge0, double edge1, double x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0 : 0.0;
        double t = max(0.0, min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    private static int mixRgb(int a, int b, double t) {
        double k = max(0.0, min(1.0, t));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) round(ar + (br - ar) * k);
        int g = (int) round(ag + (bg - ag) * k);
        int bl = (int) round(ab + (bb - ab) * k);
        return (r << 16) | (g << 8) | bl;
    }

    private static void glCol(int rgb, double alpha) {
        float a = (float) max(0.0, min(1.0, alpha));
        GL11.glColor4f(((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F, a);
    }

    // ==================== Champions 2021 — Act 1: Orb + Lightning ====================

    public static void renderChampions2021Orb(double relX, double relY, double relZ,
                                              double eyeHeight, double timeSec, double durationSec,
                                              double headingDeg) {
        if (timeSec < 0.0 || timeSec >= durationSec) return;
        double fade = 1.0 - smooth(durationSec - 0.8, durationSec, timeSec);
        double strike = smooth(0.88, 1.00, timeSec) * (1.0 - smooth(1.08, 1.44, timeSec));
        double lift = smooth(0.75, 1.50, timeSec);
        double radius = 4.6 * (0.72 + 0.28 * smooth(0.0, 0.35, timeSec));
        double height = radius + 1.65 + 0.8 * (1.0 - smooth(0.0, 0.32, timeSec));

        double vertical = relY + height - eyeHeight;
        double horiz = hypot(relX, relZ);
        double dist = max(0.5, sqrt(relX * relX + relZ * relZ + vertical * vertical));

        try (RenderState ignored = RenderState.capture()) {
            setup3DPass(true);
            GlStateManager.translate(relX, relY, relZ);

            // Posed rising holographic silhouette beneath orb
            drawSilhouettePlayer(headingDeg, lift, strike, fade, false);

            GlStateManager.translate(0.0, height, 0.0);

            // Billboard toward camera for orb core, crimson geodesic lattice, lightning & trophy
            double yawToCam = toDegrees(atan2(-relX, -relZ));
            double pitchToCam = toDegrees(atan2(vertical, max(0.001, horiz)));
            GlStateManager.rotate((float) yawToCam, 0.0F, 1.0F, 0.0F);

            GlStateManager.pushMatrix();
            GlStateManager.rotate((float) pitchToCam, 1.0F, 0.0F, 0.0F);
            GlStateManager.scale(radius, radius, radius);

            double vis = smooth(0.85, 1.08, dist / max(0.5, radius)) * smooth(0.0, 0.14, timeSec) * fade;
            if (vis > 0.001) {
                double beats = (timeSec - 1.645) / BEAT_2021;
                double phase = beats - floor(beats);
                double crescendo = smooth(3.6, 6.2, timeSec);
                double pulse = beats < 0.0 ? 0.0 : exp(-phase * 5.0);
                double power = 0.15 * strike + 0.22 * pulse + crescendo * (0.20 + 0.10 * cos(phase * 4.0 * PI));

                drawEclipseOrbDisc(vis, power);

                // Additive lattice, beat lightning & rotating 3D VCT TrophyMark
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                double reveal = smooth(0.45, 1.25, timeSec);
                if (reveal > 0.01) {
                    drawOrbLattice(timeSec, vis * reveal);
                    if (beats >= 0.0) {
                        drawOrbLightningBurst(beats, crescendo, vis);
                    }
                    GlStateManager.pushMatrix();
                    double markScale = (0.24 + 0.05 * pulse + 0.045 * crescendo) * reveal;
                    GlStateManager.scale(markScale, markScale, markScale);
                    GlStateManager.rotate((float) (-10.0 + 6.0 * sin(timeSec * 1.2)), 0.0F, 0.0F, 1.0F);
                    GlStateManager.rotate((float) ((timeSec - 1.0) * 58.0), 0.0F, 1.0F, 0.0F);
                    drawTrophyMark3D(vis * reveal, pulse, false);
                    GlStateManager.popMatrix();
                }
            }
            GlStateManager.popMatrix();

            // Vertical sky lightning bolt strike into orb
            if (strike > 0.005) {
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                drawSkyLightningStrike(timeSec, height, strike);
            }
        }
    }

    // ==================== Champions 2021 — Act 2: Blood-Moon Eclipse + Giant Player ====================

    public static void renderChampions2021Eclipse(double timeSec, double durationSec,
                                                  float anchorYaw, boolean showGiant,
                                                  ResourceLocation playerSkin) {
        if (timeSec < 0.0 || timeSec >= durationSec) return;
        double alpha = 1.0 - smooth(durationSec - 1.15, durationSec, timeSec);
        double rise = smooth(0.35, 1.65, timeSec);
        double beat = (timeSec - 0.325) * 95.0 / 60.0;
        double pulse = exp(-5.0 * (beat - floor(beat)));

        try (RenderState ignored = RenderState.capture()) {
            // Sky dome renders behind world geometry (no depth write, centered on camera)
            setup3DPass(false);
            GlStateManager.disableDepth();

            // Orient the eclipse in the player's entry heading, tilted majestically overhead
            GlStateManager.rotate(-anchorYaw, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(-42.0F, 1.0F, 0.0F, 0.0F);

            double planetAngle = (0.72 + 0.012 * pulse) * max(0.15, rise);
            if (timeSec > 0.15) {
                drawEclipseSkyDome(planetAngle, alpha, pulse, timeSec);
            }
            if (rise > 0.01) {
                drawAsteroidBelt(timeSec, planetAngle, alpha * rise);
            }
            if (showGiant && timeSec > 0.65) {
                double giantAlpha = alpha * smooth(0.65, 1.95, timeSec);
                drawGiantPlayer(playerSkin, timeSec, pulse, giantAlpha);
            }
        }
    }

    // ==================== Champions 2023 — Trophy Stage + Golden Sky ====================

    public static void renderChampions2023(double relX, double relY, double relZ,
                                           double eyeHeight, double timeSec, double durationSec,
                                           double entryProgress, double headingDeg,
                                           ResourceLocation winnerSkin) {
        if (timeSec < 0.0 || timeSec >= durationSec) return;
        double impact = 1.16;
        double age = timeSec - impact;
        double fade = 1.0 - smooth(durationSec - 0.85, durationSec, timeSec);
        double vanish = smooth(0.0, 0.24, entryProgress);
        double lights = smooth(0.55, 1.0, entryProgress);
        double lift = smooth(0.02, 0.55, timeSec);
        double flash = smooth(-0.05, 0.03, age) * (1.0 - smooth(0.07, 0.50, age));
        double gold = smooth(-0.04, 0.08, age);
        double cupY = 3.78;
        double floatY = lift * (0.66 + 0.055 * sin(2.6 * timeSec));

        try (RenderState ignored = RenderState.capture()) {
            // Interactive Golden Aurora Sky Dome when player steps onto center stage
            if (entryProgress > 0.05) {
                setup3DPass(false);
                GlStateManager.disableDepth();
                drawChampions2023SkyDome(timeSec, entryProgress, fade);
            }

            setup3DPass(true);
            GlStateManager.translate(relX, relY, relZ);

            // Outer geodesic violet-gold containment dome before entry
            if (entryProgress < 0.99) {
                drawChampionsDome(timeSec, gold, fade * (1.0 - entryProgress));
            }

            // Glowing Champions stage floor disc + flat VCT emblem
            if (age > 0.0) {
                drawChampionsFloor(age, headingDeg, fade);
            }

            // Levitating victim hologram pointing up toward trophy
            double distXZ = hypot(relX, relZ);
            double visPlayer = smooth(0.45, 1.05, distXZ);
            if (visPlayer > 0.01 && vanish < 0.99) {
                GlStateManager.pushMatrix();
                GlStateManager.translate(0.0, floatY, 0.0);
                drawSilhouettePlayer(headingDeg + 180.0, lift, gold, fade * visPlayer * (1.0 - vanish), true);
                GlStateManager.popMatrix();
            }

            // Trophy height anchor
            GlStateManager.translate(0.0, cupY, 0.0);

            // 4 Flared Holographic LED Stage Screens + Sweeping Spotlights
            if (age > 0.0) {
                drawChampionsScreens(age, headingDeg, winnerSkin, fade, max(lights, smooth(0.6, 1.8, age) * 0.55));
            }

            // Light pillar + Crystalline Champions Cup
            double reveal = smooth(0.06, 0.36, timeSec);
            double size = reveal * (0.72 + 0.28 * smooth(-0.31, 0.0, age) + 0.28 * smooth(0.09, 0.48, age));
            if (size > 0.01) {
                if (vanish < 0.99) {
                    drawLightBeam(timeSec, gold, fade * reveal * (1.0 - vanish));
                }
                double rebuild = age < 0.0 ? 1.0 : smooth(0.05, 0.36, age);
                drawChampionsCup(timeSec, size * rebuild, fade * reveal, vanish);
            }

            // Floating rotating Glass-Gold VCT TrophyMark crowning the stage
            if (age > 0.35) {
                double grow = smooth(0.35, 0.85, age);
                GlStateManager.pushMatrix();
                GlStateManager.translate(0.0, 2.8 + 1.85 * grow + 0.08 * sin(timeSec * 2.0), 0.0);
                GlStateManager.rotate((float) (headingDeg + 38.0 * (age - 0.5)), 0.0F, 1.0F, 0.0F);
                double ms = 1.22 * grow;
                GlStateManager.scale(ms, ms, ms);
                drawTrophyMark3D(fade * grow, 0.65, true);
                GlStateManager.popMatrix();
            }

            // Billboard golden bloom halo + impact radial burst
            double yawToCam = toDegrees(atan2(-relX, -relZ));
            double pitchToCam = toDegrees(atan2(relY + cupY - eyeHeight, max(0.001, distXZ)));
            GlStateManager.rotate((float) yawToCam, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate((float) pitchToCam, 1.0F, 0.0F, 0.0F);
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            double bloom = fade * (1.0 - 0.65 * vanish);
            drawRadialGlow(1.75 * size, 0xFFA211, (0.22 + 0.24 * gold + 0.30 * flash) * bloom);
            drawRadialGlow(0.62 * size, 0xFFDC66, (0.42 + 0.14 * sin(timeSec * 3.0)) * bloom);
            if (age >= 0.0 && age < 1.35) {
                drawImpactShockwave(age, flash * fade);
            }
        }
    }

    // ==================== Building Blocks ====================

    private static void setup3DPass(boolean depthTest) {
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.disableAlpha();
        GlStateManager.disableFog();
        if (depthTest) {
            GlStateManager.enableDepth();
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
        } else {
            GlStateManager.disableDepth();
        }
        GlStateManager.depthMask(false);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
    }

    private static void drawEclipseOrbDisc(double alpha, double power) {
        // Concentric shaded rings giving a rich spherical limb falloff
        int rings = 18;
        for (int r = 0; r < rings; r++) {
            double ra = (double) r / rings;
            double rb = (double) (r + 1) / rings;
            double rimA = smooth(12.0, rings, r);
            double rimB = smooth(12.0, rings, r + 1);
            int baseA = mixRgb(0x05030A, 0x1E1626, smooth(5.0, rings - 1, r));
            int baseB = mixRgb(0x05030A, 0x1E1626, smooth(5.0, rings - 1, r + 1));
            int colA = mixRgb(baseA, 0xC99834, power * (0.88 - 0.45 * rimA));
            int colB = mixRgb(baseB, 0xE6AE42, power * (0.88 - 0.45 * rimB));
            double aA = alpha * (0.94 - 0.15 * rimA - 0.78 * smooth(15.0, rings, r));
            double aB = alpha * (0.94 - 0.15 * rimB - 0.78 * smooth(15.0, rings, r + 1));

            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < SECTORS; i++) {
                double c0 = COS[i], s0 = SIN[i];
                double c1 = COS[i + 1], s1 = SIN[i + 1];
                glCol(colA, aA);
                GL11.glVertex3d(ra * c0, ra * s0, 0.0);
                GL11.glVertex3d(ra * c1, ra * s1, 0.0);
                glCol(colB, aB);
                GL11.glVertex3d(rb * c1, rb * s1, 0.0);
                GL11.glVertex3d(rb * c0, rb * s0, 0.0);
            }
            GL11.glEnd();
        }
    }

    private static void drawOrbLattice(double time, double alpha) {
        GlStateManager.pushMatrix();
        GlStateManager.rotate((float) (time * 3.5), 0.0F, 0.0F, 1.0F);
        GL11.glLineWidth(1.4F);
        GL11.glBegin(GL11.GL_LINES);
        for (int i = 0; i < 16; i++) {
            double a = i * PI / 8.0;
            double b = a + PI / 8.0;
            double r = 0.73 + 0.045 * sin(5.0 * a + time * 0.7);
            double next = 0.73 + 0.045 * sin(5.0 * b + time * 0.7);
            double tip = a + 0.14 + 0.05 * cos(3.0 * a);
            glCol(0xD8483E, alpha * (0.35 + 0.16 * cos(3.0 * a + time)));
            GL11.glVertex3d(cos(a) * r, sin(a) * r, 0.01);
            GL11.glVertex3d(cos(b) * next, sin(b) * next, 0.01);
            GL11.glVertex3d(cos(a) * r, sin(a) * r, 0.01);
            GL11.glVertex3d(cos(tip) * 0.94, sin(tip) * 0.94, 0.01);
            GL11.glVertex3d(cos(tip) * 0.94, sin(tip) * 0.94, 0.01);
            GL11.glVertex3d(cos(b) * next, sin(b) * next, 0.01);
            glCol(0x9E3030, alpha * 0.14);
            GL11.glVertex3d(cos(a) * r, sin(a) * r, 0.01);
            GL11.glVertex3d(cos(a + 0.21) * 0.52, sin(a + 0.21) * 0.52, 0.01);
        }
        GL11.glEnd();
        GlStateManager.popMatrix();
    }

    private static void drawSkyLightningStrike(double time, double height, double flash) {
        Random rng = new Random((long) (time * 26.0));
        double end = max(0.6, 14.0 - 13.4 * max(0.0, (time - 0.88) / 0.12)) - height;
        GL11.glBegin(GL11.GL_TRIANGLES);
        drawBolt(rng, 0.0, 22.0, 0.0, end, 0.11, flash, 28, 0.34);
        for (int i = 0; i < 5; i++) {
            double bx = (i % 2 == 0 ? 1.0 : -1.0) * (1.0 + rng.nextDouble() * 3.5);
            double by = 5.5 - rng.nextDouble() * 8.0;
            drawBolt(rng, 0.0, by, bx * 0.65, by - 2.6, 0.036, flash, 8, 0.32);
        }
        drawFlareTri(0.0, end, 1.65, flash);
        drawFlareTri(0.0, end, 0.80, flash);
        GL11.glEnd();
    }

    private static void drawOrbLightningBurst(double beats, double crescendo, double alpha) {
        int accent = (int) (beats * 2.0);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int idx = max(0, accent - 1); idx <= accent; idx++) {
            double age = beats * 2.0 - idx;
            double intensity = alpha * max(0.0, 1.0 - age / (0.95 + crescendo * 0.45));
            if ((idx & 1) == 1) intensity *= 0.45 + 0.30 * crescendo;
            if (intensity < 0.025) continue;
            Random rng = new Random(12345L + idx * 7919L + (long) (age * 3.5));
            int count = 4 + (int) (crescendo * 4) + (idx % 3);
            double rot = idx * 2.4 + age * 0.37;
            for (int i = 0; i < count; i++) {
                double a = rot + (i + rng.nextDouble() * 0.8) * 2.0 * PI / count;
                double len = 0.70 + rng.nextDouble() * 0.28;
                double start = 0.16 + rng.nextDouble() * (0.32 - 0.20 * crescendo);
                double ex = len * cos(a), ey = len * sin(a);
                double w = (0.005 + 0.002 * crescendo) * (0.65 + rng.nextDouble() * 0.7);
                double p = intensity * (0.65 + rng.nextDouble() * 0.45);
                drawBolt(rng, start * cos(a), start * sin(a), ex, ey, w, p, 8, 0.065);
                drawFlareTri(ex, ey, 0.055, p * 0.42);
            }
        }
        GL11.glEnd();
    }

    private static void drawBolt(Random rng, double x, double y, double endX, double endY,
                                 double width, double power, int steps, double jitter) {
        double dx = (endX - x) / steps, dy = (endY - y) / steps;
        double lastW = width * 0.3;
        for (int i = steps - 1; i >= 0; i--) {
            double nx = endX - dx * i, ny = endY - dy * i;
            if (i != 0) {
                nx += (rng.nextDouble() * 2.0 - 1.0) * jitter;
                ny += (rng.nextDouble() * 2.0 - 1.0) * jitter;
            }
            double nextW = i == 0 ? 0.0 : width * (0.25 + rng.nextDouble());
            drawBoltSegment(x, y, nx, ny, lastW, nextW, power);
            x = nx;
            y = ny;
            lastW = nextW;
        }
    }

    private static void drawBoltSegment(double x, double y, double nx, double ny, double a, double b, double power) {
        double len = max(1e-5, hypot(nx - x, ny - y));
        double u = (y - ny) / len, v = (nx - x) / len;
        for (int side = -1; side <= 1; side += 2) {
            double ax = x + u * a * side, ay = y + v * a * side;
            double bx = nx + u * b * side, by = ny + v * b * side;
            glCol(0xFFF3B8, min(1.0, power * 1.45));
            GL11.glVertex3d(x, y, 0.02);
            GL11.glVertex3d(nx, ny, 0.02);
            GL11.glVertex3d(ax, ay, 0.02);
            GL11.glVertex3d(ax, ay, 0.02);
            GL11.glVertex3d(nx, ny, 0.02);
            GL11.glVertex3d(bx, by, 0.02);

            double hax = x + u * a * side * 6.0, hay = y + v * a * side * 6.0;
            double hbx = nx + u * b * side * 6.0, hby = ny + v * b * side * 6.0;
            glCol(0xFFC855, power * 0.26);
            GL11.glVertex3d(x, y, 0.02);
            GL11.glVertex3d(nx, ny, 0.02);
            glCol(0xF59520, 0.0);
            GL11.glVertex3d(hax, hay, 0.02);
            GL11.glVertex3d(hax, hay, 0.02);
            glCol(0xFFC855, power * 0.26);
            GL11.glVertex3d(nx, ny, 0.02);
            glCol(0xF59520, 0.0);
            GL11.glVertex3d(hbx, hby, 0.02);
        }
    }

    private static void drawFlareTri(double x, double y, double radius, double alpha) {
        int segs = 16;
        for (int i = 0; i < segs; i++) {
            double a0 = i * 2.0 * PI / segs;
            double a1 = (i + 1) * 2.0 * PI / segs;
            glCol(0xFFF4BD, alpha);
            GL11.glVertex3d(x, y, 0.03);
            glCol(0xFFB231, 0.0);
            GL11.glVertex3d(x + radius * cos(a0), y + radius * sin(a0), 0.03);
            GL11.glVertex3d(x + radius * cos(a1), y + radius * sin(a1), 0.03);
        }
    }

    // ==================== Champions 2021 Eclipse Sky + Belt + Giant Player ====================

    private static void drawEclipseSkyDome(double radius, double alpha, double pulse, double time) {
        double flash = 1.0 - smooth(0.18, 0.72, time);
        int red = mixRgb(0xF70B24, 0xFF5660, flash * 0.80 + pulse * 0.14);
        int rim = mixRgb(0xFF1E2D, 0xFFA27A, 0.18 + pulse * 0.25);
        double edge = max(0.05, radius);

        GL11.glBegin(GL11.GL_QUADS);
        drawSkyBand(0.0, edge * 0.58, 0x040208, 0x100108, alpha, time);
        drawSkyBand(edge * 0.58, edge * 0.84, 0x100108, 0x3A010B, alpha, time);
        drawSkyBand(edge * 0.84, edge * 0.96, 0x3A010B, 0x860010, alpha, time);
        drawSkyBand(edge * 0.96, edge, 0x860010, 0xB80015, alpha, time);
        drawSkyBand(edge, edge + 0.025, 0xB80015, rim, alpha, time);
        drawSkyBand(edge + 0.025, edge + 0.14, rim, red, alpha, time);
        drawSkyBand(edge + 0.14, 1.55, red, 0xBA0418, alpha, time);
        drawSkyBand(1.55, 2.35, 0xBA0418, 0x720218, alpha, time);
        drawSkyBand(2.35, PI, 0x720218, 0x26010D, alpha, time);
        GL11.glEnd();
    }

    private static void drawSkyBand(double a0, double a1, int c0, int c1, double alpha, double time) {
        double r = 56.0;
        double s0 = sin(a0), z0 = cos(a0);
        double s1 = sin(a1), z1 = cos(a1);
        for (int i = 0; i < SECTORS; i++) {
            double x00 = COS[i] * s0, y00 = SIN[i] * s0;
            double x01 = COS[i + 1] * s0, y01 = SIN[i + 1] * s0;
            double x10 = COS[i] * s1, y10 = SIN[i] * s1;
            double x11 = COS[i + 1] * s1, y11 = SIN[i + 1] * s1;
            double flicker = 1.0 + 0.05 * sin(i * 0.5 + time * 1.6);
            glCol(c0, alpha * min(1.0, flicker));
            GL11.glVertex3d(x00 * r, y00 * r, z0 * r);
            GL11.glVertex3d(x01 * r, y01 * r, z0 * r);
            glCol(c1, alpha);
            GL11.glVertex3d(x11 * r, y11 * r, z1 * r);
            GL11.glVertex3d(x10 * r, y10 * r, z1 * r);
        }
    }

    private static void drawAsteroidBelt(double time, double planetAngle, double alpha) {
        double dist = 46.0;
        double baseR = sin(planetAngle) * dist;
        double baseZ = cos(planetAngle) * dist;
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < BELT_COUNT; i++) {
            double ang = BELT_ANGLE[i] + time * BELT_SPEED[i];
            double rad = baseR * (0.96 + (BELT_RAD[i] - 1.02) * 1.15);
            double cx = cos(ang) * rad;
            double cy = sin(ang) * rad * 0.52 + BELT_Y[i] * dist * 0.22;
            double cz = baseZ + sin(ang) * rad * 0.28;
            double sz = BELT_SIZE[i] * dist * 0.24;
            int col = (i % 5 == 0) ? 0x62121B : ((i % 3 == 0) ? 0x26060C : 0x110307);
            glCol(col, alpha * 0.85);
            GL11.glVertex3d(cx - sz, cy - sz * 0.65, cz);
            GL11.glVertex3d(cx + sz * 0.9, cy - sz * 0.55, cz);
            GL11.glVertex3d(cx + sz * 0.7, cy + sz * 0.75, cz);
            GL11.glVertex3d(cx - sz * 0.85, cy + sz * 0.55, cz);
        }
        GL11.glEnd();
    }

    private static void drawGiantPlayer(ResourceLocation skin, double time, double pulse, double opacity) {
        double lift = smooth(0.8, 2.35, time);
        double sway = sin(time * 0.72);
        GlStateManager.pushMatrix();
        // Frame torso, outstretched arms, head, and blazing ember eyes cleanly inside the Blood-Moon Eclipse
        GlStateManager.translate(0.0, -3.2 + lift * 1.5 + 0.32 * sway, 32.0 + 5.0 * (1.0 - lift));
        GlStateManager.scale(-0.68, -0.68, 0.68);
        GlStateManager.rotate((float) (6.0 * sway), 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate((float) (-5.0 + 2.0 * cos(time * 0.81)), 1.0F, 0.0F, 0.0F);

        // Dark obsidian-crimson silhouette body
        drawLimbBox(2.0, 12.0, 0.0, 4.0, 12.0, 4.0, 8.0 + 4.0 * sway, -6.0, 0x0B0408, opacity);
        drawLimbBox(-2.0, 12.0, 0.0, 4.0, 12.0, 4.0, -11.0 + 3.0 * sway, 10.0, 0x0B0408, opacity);
        double spread = 26.0 + 54.0 * lift + 7.0 * sin(time * 0.92);
        drawLimbBox(4.5, 1.7, 0.0, 4.0, 12.0, 4.0, -17.0 + 7.0 * sway, -spread, 0x14060A, opacity);
        drawLimbBox(-4.5, 1.7, 0.0, 4.0, 12.0, 4.0, -23.0 - 6.0 * sway, spread + 7.0, 0x14060A, opacity);
        drawLimbBox(0.0, 0.0, 0.0, 8.0, 12.0, 4.0, 0.0, 0.0, 0x100508, opacity);

        GlStateManager.rotate((float) (18.0 - 14.0 * lift + 4.0 * sway), 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate((float) (8.0 * sin(time * 0.46)), 0.0F, 1.0F, 0.0F);
        drawLimbBox(0.0, -8.0, 0.0, 8.0, 8.0, 8.0, 0.0, 0.0, 0x1D080D, opacity);

        // Blazing ember eyes + additive crimson-gold halo
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int side = -1; side <= 1; side += 2) {
            double ex = 2.0 * side;
            GL11.glBegin(GL11.GL_TRIANGLES);
            int segs = 20;
            for (int i = 0; i < segs; i++) {
                double a0 = i * 2.0 * PI / segs;
                double a1 = (i + 1) * 2.0 * PI / segs;
                glCol(0xFF4519, opacity * (0.82 + 0.18 * pulse));
                GL11.glVertex3d(ex, -3.55, -4.12);
                glCol(0xFF1700, 0.0);
                GL11.glVertex3d(ex + 2.35 * cos(a0), -3.55 + 1.15 * sin(a0), -4.12);
                GL11.glVertex3d(ex + 2.35 * cos(a1), -3.55 + 1.15 * sin(a1), -4.12);
            }
            GL11.glEnd();

            glCol(0xFFDE8A, opacity);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glVertex3d(ex - 0.42, -3.86, -4.18);
            GL11.glVertex3d(ex + 0.42, -3.86, -4.18);
            GL11.glVertex3d(ex + 0.42, -3.24, -4.18);
            GL11.glVertex3d(ex - 0.42, -3.24, -4.18);
            GL11.glEnd();
        }
        GlStateManager.popMatrix();
    }

    // ==================== Champions 2023 Stage Components ====================

    private static void drawChampions2023SkyDome(double time, double entry, double fade) {
        double r = 58.0;
        int bands = 20;
        int segs = 40;
        GL11.glBegin(GL11.GL_QUADS);
        for (int b = -bands / 2; b < bands / 2; b++) {
            double lat0 = PI * b / bands;
            double lat1 = PI * (b + 1) / bands;
            for (int i = 0; i < segs; i++) {
                double ang0 = i * 2.0 * PI / segs;
                double ang1 = (i + 1) * 2.0 * PI / segs;
                emitChampionsSkyVertex(ang0, lat0, r, time, entry, fade);
                emitChampionsSkyVertex(ang1, lat0, r, time, entry, fade);
                emitChampionsSkyVertex(ang1, lat1, r, time, entry, fade);
                emitChampionsSkyVertex(ang0, lat1, r, time, entry, fade);
            }
        }
        GL11.glEnd();
    }

    private static void emitChampionsSkyVertex(double angle, double lat, double r, double time, double entry, double fade) {
        double y = sin(lat);
        double c = cos(lat);
        double front = 0.14 + 0.62 * max(0.0, y) + 0.035 * (1.0 + sin(7.0 * angle)) * c;
        double cover = smooth(front, front + 0.15, entry);
        double wave = 0.5 + 0.5 * cos(11.0 * y - 4.0 * time + 0.45 * sin(5.0 * angle));
        int shade = mixRgb(0x210904, 0xEE9224, 0.46 * wave * wave + 0.52 * (1.0 - cover));
        glCol(shade, cover * fade * 0.92);
        GL11.glVertex3d(r * c * sin(angle), r * y, r * c * cos(angle));
    }

    private static void drawChampionsDome(double time, double gold, double fade) {
        int sides = 20, bands = 6;
        double radius = 8.35 * (1.0 - exp(-8.0 * time));
        GlStateManager.pushMatrix();
        GlStateManager.scale(radius, radius, radius);
        GlStateManager.rotate((float) (1.6 * time), 0.0F, 1.0F, 0.0F);
        glCol(0x0A0518, (0.42 - 0.14 * gold) * fade);
        GL11.glBegin(GL11.GL_QUADS);
        for (int b = 0; b < bands; b++) {
            for (int i = 0; i < sides; i++) {
                domeNode(i, b, sides, bands);
                domeNode(i + 1, b, sides, bands);
                domeNode(i + 1, b + 1, sides, bands);
                domeNode(i, b + 1, sides, bands);
            }
        }
        GL11.glEnd();

        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glLineWidth(1.2F);
        GL11.glBegin(GL11.GL_LINES);
        for (int b = 0; b < bands; b++) {
            for (int i = 0; i < sides; i++) {
                glCol(0xFFDFB8, fade * (0.14 + 0.10 * sin(i * 8.0 + b * 13.0 + time)));
                domeNode(i, b, sides, bands);
                domeNode(i + 1, b, sides, bands);
                domeNode(i, b, sides, bands);
                domeNode(i, b + 1, sides, bands);
            }
        }
        GL11.glEnd();
        GlStateManager.popMatrix();
    }

    private static void domeNode(int i, int band, int sides, int bands) {
        double a = (i + band * 0.5) * 2.0 * PI / sides;
        double h = band * PI / (2.0 * bands) + 0.055 * sin(7.0 * a) * sin(band * PI / bands);
        GL11.glVertex3d(cos(h) * cos(a), sin(h), cos(h) * sin(a));
    }

    private static void drawChampionsFloor(double age, double heading, double fade) {
        double growth = 1.0 - exp(-12.0 * age);
        double ignition = 1.0 - smooth(0.04, 0.36, age);
        double floorR = 4.05 * growth;

        GlStateManager.pushMatrix();
        GlStateManager.translate(0.0, 0.03, 0.0);
        GlStateManager.rotate((float) heading, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-90.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.scale(floorR, floorR, 1.0);

        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < SECTORS; i++) {
            glCol(0x3D180C, fade * 0.94);
            GL11.glVertex3d(0.0, 0.0, 0.0);
            glCol(0x120710, fade * 0.92);
            GL11.glVertex3d(COS[i], SIN[i], 0.0);
            GL11.glVertex3d(COS[i + 1], SIN[i + 1], 0.0);
        }
        GL11.glEnd();

        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        drawFlatRing(0.985, 1.01, fade, fade);
        drawFlatRing(0.86, 0.985, 0.0, 0.18 * fade);
        drawFlatRing(1.01, 1.24, (0.14 + ignition) * fade, 0.0);

        GlStateManager.translate(0.0, 0.0, 0.015);
        GlStateManager.scale(0.50, 0.50, 1.0);
        drawTrophyMarkFlat(fade);
        GlStateManager.popMatrix();
    }

    private static void drawFlatRing(double inner, double outer, double low, double high) {
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < SECTORS; i++) {
            double c0 = COS[i], s0 = SIN[i];
            double c1 = COS[i + 1], s1 = SIN[i + 1];
            glCol(0xFFB02E, low);
            GL11.glVertex3d(inner * c0, inner * s0, 0.004);
            GL11.glVertex3d(inner * c1, inner * s1, 0.004);
            glCol(0xFFE082, high);
            GL11.glVertex3d(outer * c1, outer * s1, 0.004);
            GL11.glVertex3d(outer * c0, outer * s0, 0.004);
        }
        GL11.glEnd();
    }

    private static void drawChampionsScreens(double age, double heading, ResourceLocation winnerSkin,
                                             double fade, double lights) {
        double spread = smooth(0.025, 0.52, age);
        if (spread <= 0.005) return;
        double flare = 1.0 - smooth(0.25, 0.85, age);
        int skinTexId = resolveTextureId(winnerSkin);

        GlStateManager.pushMatrix();
        GlStateManager.rotate((float) (heading + 6.0 * sin(age * 0.59)), 0.0F, 1.0F, 0.0F);
        GlStateManager.translate(0.0, 0.15 + 1.32 * spread, 0.0);
        GlStateManager.scale(0.26 + 0.74 * spread, spread, 0.26 + 0.74 * spread);

        for (int i = 0; i < 4; i++) {
            GlStateManager.rotate(90.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            glCol(0x280B08, fade * 0.88);
            drawFlaredPanel(-1.0, 1.0, 0.0, 1.0, 0.0);

            // Optional winner face portrait on each holographic screen
            if (skinTexId > 0) {
                GlStateManager.enableTexture2D();
                GlStateManager.bindTexture(skinTexId);
                glCol(0xFFA834, fade * 0.92);
                drawFlaredTexturedPanel(-0.34, 0.34, 0.16, 0.84, 0.012, 8 / 64.0, 8 / 64.0, 16 / 64.0, 16 / 64.0);
                GlStateManager.disableTexture2D();
            }

            // Golden vertical LED scanlines + glowing top/bottom borders
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glLineWidth(1.3F);
            GL11.glBegin(GL11.GL_LINES);
            for (int j = -24; j <= 24; j++) {
                double x = j / 25.0;
                double scan = pow(0.5 + 0.5 * cos(6.0 * x - age * 3.0), 6.0);
                glCol(0xFF8818, (0.07 + scan * 0.25 + flare * 0.32) * fade);
                panelPoint(x, 0.0, 0.02);
                panelPoint(x, 1.0, 0.02);
            }
            glCol(0xFFC85E, (0.58 + flare * 0.42) * fade);
            for (int edge = 0; edge <= 1; edge++) {
                for (int j = 0; j < 16; j++) {
                    panelPoint(2.0 * j / 16.0 - 1.0, edge, 0.022);
                    panelPoint(2.0 * (j + 1) / 16.0 - 1.0, edge, 0.022);
                }
                panelPoint(2.0 * edge - 1.0, 0.0, 0.022);
                panelPoint(2.0 * edge - 1.0, 1.0, 0.022);
            }
            GL11.glEnd();
        }

        if (lights > 0.02) {
            drawStageSpotlights(age, lights * fade);
        }
        GlStateManager.popMatrix();
    }

    private static void drawFlaredPanel(double x0, double x1, double y0, double y1, double offset) {
        int segs = 12;
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < segs; i++) {
            double a = x0 + (x1 - x0) * i / segs;
            double b = x0 + (x1 - x0) * (i + 1) / segs;
            panelPoint(a, y0, offset);
            panelPoint(b, y0, offset);
            panelPoint(b, y1, offset);
            panelPoint(a, y1, offset);
        }
        GL11.glEnd();
    }

    private static void drawFlaredTexturedPanel(double x0, double x1, double y0, double y1, double offset,
                                                double u0, double v0, double u1, double v1) {
        int segs = 8;
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < segs; i++) {
            double f0 = (double) i / segs;
            double f1 = (double) (i + 1) / segs;
            double a = x0 + (x1 - x0) * f0;
            double b = x0 + (x1 - x0) * f1;
            double ua = u0 + (u1 - u0) * f0;
            double ub = u0 + (u1 - u0) * f1;
            GL11.glTexCoord2f((float) ua, (float) v1);
            panelPoint(a, y0, offset);
            GL11.glTexCoord2f((float) ub, (float) v1);
            panelPoint(b, y0, offset);
            GL11.glTexCoord2f((float) ub, (float) v0);
            panelPoint(b, y1, offset);
            GL11.glTexCoord2f((float) ua, (float) v0);
            panelPoint(a, y1, offset);
        }
        GL11.glEnd();
    }

    private static void panelPoint(double x, double y, double offset) {
        double angle = x * 0.56;
        double radius = 3.05 + 0.55 * y + offset;
        GL11.glVertex3d(sin(angle) * radius, y * 1.95, cos(angle) * radius);
    }

    private static void drawStageSpotlights(double time, double alpha) {
        GlStateManager.pushMatrix();
        GlStateManager.rotate(45.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int gap = 0; gap < 4; gap++) {
            double sweep = sin(time * 1.38 + gap * PI * 0.5);
            for (int lamp = -1; lamp <= 1; lamp++) {
                double lx = 0.24 * lamp;
                double tx = lamp * 2.2 + 1.55 * sweep;
                double tz = 1.85 + 0.90 * cos(time * 1.12 + gap + lamp);
                double p = alpha * (0.82 + 0.18 * sin(time * 4.7 + gap + lamp * 0.36));
                GlStateManager.pushMatrix();
                GlStateManager.translate(lx, -0.45, 3.05);
                drawSpotlightCone(tx - lx, tz - 3.05, p);
                GlStateManager.popMatrix();
            }
            GlStateManager.rotate(90.0F, 0.0F, 1.0F, 0.0F);
        }
        GlStateManager.popMatrix();
    }

    private static void drawSpotlightCone(double dx, double dz, double alpha) {
        double drop = 4.6;
        int segs = 16;
        for (int layer = 0; layer < 4; layer++) {
            double r = 0.35 + 0.28 * layer;
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < segs; i++) {
                double a0 = i * 2.0 * PI / segs;
                double a1 = (i + 1) * 2.0 * PI / segs;
                double s0 = sin(a0), c0 = cos(a0);
                double s1 = sin(a1), c1 = cos(a1);
                glCol(0xFFB84D, 0.065 * alpha);
                GL11.glVertex3d(0.08 * s0, 0.0, 0.08 * c0);
                GL11.glVertex3d(0.08 * s1, 0.0, 0.08 * c1);
                glCol(0xFF8F1C, 0.006 * alpha);
                GL11.glVertex3d(dx + r * s1, -drop, dz + r * c1);
                GL11.glVertex3d(dx + r * s0, -drop, dz + r * c0);
            }
            GL11.glEnd();
        }
    }

    private static void drawLightBeam(double time, double gold, double alpha) {
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        int col = mixRgb(0x9A42FF, 0xFFB830, gold);
        double r = 0.42 + 0.05 * sin(time * 4.0);
        int segs = 24;
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < segs; i++) {
            double a0 = i * 2.0 * PI / segs;
            double a1 = (i + 1) * 2.0 * PI / segs;
            glCol(col, alpha * 0.28);
            GL11.glVertex3d(cos(a0) * r, -3.75, sin(a0) * r);
            GL11.glVertex3d(cos(a1) * r, -3.75, sin(a1) * r);
            glCol(0xFFE690, 0.0);
            GL11.glVertex3d(cos(a1) * r * 1.45, 7.5, sin(a1) * r * 1.45);
            GL11.glVertex3d(cos(a0) * r * 1.45, 7.5, sin(a0) * r * 1.45);
        }
        GL11.glEnd();
    }

    private static void drawChampionsCup(double time, double size, double alpha, double vanish) {
        GlStateManager.pushMatrix();
        GlStateManager.rotate((float) (time * 32.0), 0.0F, 1.0F, 0.0F);
        GlStateManager.scale(size, size, size);

        // Multi-tiered octagonal chalice silhouette (base -> stem -> flared goblet -> golden rim)
        double[][] profile = {
                {-1.05, 0.48}, {-0.90, 0.22}, {-0.25, 0.16},
                {0.10, 0.56}, {0.72, 0.88}, {1.05, 0.78}
        };
        int sides = 10;
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        for (int p = 0; p < profile.length - 1; p++) {
            double y0 = profile[p][0], r0 = profile[p][1];
            double y1 = profile[p + 1][0], r1 = profile[p + 1][1];
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < sides; i++) {
                double a0 = i * 2.0 * PI / sides;
                double a1 = (i + 1) * 2.0 * PI / sides;
                double shade = 0.5 + 0.5 * cos(a0 + 0.6);
                int c0 = mixRgb(0x472A0B, 0xFFD96E, shade);
                int c1 = mixRgb(0x693E12, 0xFFF0B0, shade);
                glCol(c0, alpha * (0.86 - 0.35 * vanish));
                GL11.glVertex3d(cos(a0) * r0, y0, sin(a0) * r0);
                GL11.glVertex3d(cos(a1) * r0, y0, sin(a1) * r0);
                glCol(c1, alpha * (0.90 - 0.35 * vanish));
                GL11.glVertex3d(cos(a1) * r1, y1, sin(a1) * r1);
                GL11.glVertex3d(cos(a0) * r1, y1, sin(a0) * r1);
            }
            GL11.glEnd();
        }

        // Twin winged Champions handles
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glLineWidth(2.4F);
        glCol(0xFFE07D, alpha * 0.95);
        for (int side = -1; side <= 1; side += 2) {
            GL11.glBegin(GL11.GL_LINES);
            double px = side * 0.60, py = 0.12;
            for (int k = 1; k <= 8; k++) {
                double t = k / 8.0;
                double nx = side * (0.60 + 0.58 * sin(t * PI));
                double ny = 0.12 + 0.86 * t;
                GL11.glVertex3d(px, py, 0.0);
                GL11.glVertex3d(nx, ny, 0.0);
                px = nx;
                py = ny;
            }
            GL11.glEnd();
        }
        GlStateManager.popMatrix();
    }

    // ==================== VCT Champions TrophyMark (3D & Flat) ====================

    private static void drawTrophyMark3D(double opacity, double pulse, boolean glass) {
        for (int pass = 0; pass < 3; pass++) {
            if (pass == 0) {
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                glCol(glass ? 0xFFDA72 : 0x261B0D, opacity * (glass ? 0.22 : 0.90));
            } else {
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glLineWidth(pass == 1 ? 3.2F : 1.4F);
                glCol(pass == 1 ? 0xFFAD32 : 0xFFEDA7, opacity * (pass == 1 ? 0.28 + 0.20 * pulse : 1.0));
            }
            drawTrophyShape(pass, 0.09);
        }
    }

    private static void drawTrophyMarkFlat(double opacity) {
        for (int pass = 0; pass < 3; pass++) {
            if (pass == 0) {
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                glCol(0xA3540F, opacity * 0.70);
            } else {
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glLineWidth(pass == 1 ? 4.2F : 1.6F);
                glCol(pass == 1 ? 0xFF7206 : 0xFFCA44, opacity * (pass == 1 ? 0.35 : 0.92));
            }
            drawTrophyShape(pass, 0.0);
        }
    }

    private static void drawTrophyShape(int pass, double depth) {
        for (int side = 0; side < 4; side++) {
            GlStateManager.pushMatrix();
            GlStateManager.rotate(90.0F * side, 0.0F, 0.0F, 1.0F);
            GlStateManager.translate(0.0, 0.26, 0.0);
            if (side == 0) {
                drawPrism(CROWN, pass, depth);
                drawPrism(GEM, pass, depth);
            } else {
                drawPrism(CHEVRON, pass, depth);
            }
            GlStateManager.popMatrix();
        }
    }

    private static void drawPrism(double[][] pts, int pass, double depth) {
        drawPolyFace(pts, pass, -depth);
        if (depth <= 0.0) return;
        drawPolyFace(pts, pass, depth);
        GL11.glBegin(pass == 0 ? GL11.GL_QUADS : GL11.GL_LINES);
        int len = pts == CHEVRON ? 6 : pts.length;
        for (int i = 0; i < len; i++) {
            GL11.glVertex3d(pts[i][0], pts[i][1], -depth);
            GL11.glVertex3d(pts[i][0], pts[i][1], depth);
            if (pass == 0) {
                double[] next = pts[(i + 1) % len];
                GL11.glVertex3d(next[0], next[1], depth);
                GL11.glVertex3d(next[0], next[1], -depth);
            }
        }
        GL11.glEnd();
    }

    private static void drawPolyFace(double[][] pts, int pass, double z) {
        if (pass == 0) {
            if (pts == CHEVRON) {
                GL11.glBegin(GL11.GL_TRIANGLES);
                for (int i = 0; i < 5; i++) {
                    GL11.glVertex3d(pts[6][0], pts[6][1], z);
                    GL11.glVertex3d(pts[i][0], pts[i][1], z);
                    GL11.glVertex3d(pts[i + 1][0], pts[i + 1][1], z);
                }
                GL11.glEnd();
            } else {
                GL11.glBegin(GL11.GL_QUADS);
                for (double[] p : pts) GL11.glVertex3d(p[0], p[1], z);
                GL11.glEnd();
            }
        } else {
            int len = pts == CHEVRON ? 6 : pts.length;
            GL11.glBegin(GL11.GL_LINES);
            for (int i = 0; i < len; i++) {
                double[] a = pts[i];
                double[] b = pts[(i + 1) % len];
                GL11.glVertex3d(a[0], a[1], z);
                GL11.glVertex3d(b[0], b[1], z);
            }
            GL11.glEnd();
        }
    }

    // ==================== Radial Bloom & Shockwave & Silhouette ====================

    private static void drawRadialGlow(double radius, int rgb, double alpha) {
        if (alpha <= 0.002 || radius <= 0.002) return;
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < SECTORS; i++) {
            glCol(rgb, alpha);
            GL11.glVertex3d(0.0, 0.0, 0.0);
            glCol(rgb, 0.0);
            GL11.glVertex3d(radius * COS[i], radius * SIN[i], 0.0);
            GL11.glVertex3d(radius * COS[i + 1], radius * SIN[i + 1], 0.0);
        }
        GL11.glEnd();
    }

    private static void drawImpactShockwave(double age, double flash) {
        double r = 0.8 + age * 5.2;
        double a = max(0.0, 1.0 - age / 1.35) * (0.45 + 0.55 * flash);
        drawFlatRing(r * 0.86, r, 0.0, a * 0.65);
        drawFlatRing(r, r * 1.12, a * 0.65, 0.0);
    }

    private static void drawSilhouettePlayer(double heading, double lift, double flash, double opacity, boolean floating) {
        if (opacity <= 0.01) return;
        GlStateManager.pushMatrix();
        GlStateManager.rotate((float) heading, 0.0F, 1.0F, 0.0F);
        GlStateManager.scale(-0.0625, -0.0625, 0.0625);
        int baseCol = floating
                ? mixRgb(0xD8B4FF, 0xFF8424, flash)
                : mixRgb(0x45324B, 0xFFE296, 0.28 * lift + 0.72 * flash);
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        drawLimbBox(-2, -12, 0, 4, 12, 4, floating ? 12 * lift : 0, 0, baseCol, opacity * 0.88);
        drawLimbBox(2, -12, 0, 4, 12, 4, floating ? -35 * lift : 0, 0, baseCol, opacity * 0.88);
        drawLimbBox(0, -24, 0, 8, 12, 4, 0, 0, baseCol, opacity * 0.90);
        drawLimbBox(0, -32, 0, 8, 8, 8, -32 * lift, 0, baseCol, opacity * 0.92);
        drawLimbBox(-6, -22, 0, 4, 12, 4, -45 - 125 * lift, -12, baseCol, opacity * 0.88);
        drawLimbBox(6, -22, 0, 4, 12, 4, floating ? 18 * lift : -45 - 125 * lift, 14, baseCol, opacity * 0.88);
        GlStateManager.popMatrix();
    }

    private static void drawLimbBox(double x, double y, double z, double w, double h, double d,
                                    double pitch, double roll, int rgb, double alpha) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, z);
        GlStateManager.rotate((float) roll, 0.0F, 0.0F, 1.0F);
        GlStateManager.rotate((float) pitch, 1.0F, 0.0F, 0.0F);
        double hw = w * 0.5, hd = d * 0.5;
        glCol(rgb, alpha);
        GL11.glBegin(GL11.GL_QUADS);
        // Front & Back
        GL11.glVertex3d(-hw, 0, -hd); GL11.glVertex3d(hw, 0, -hd); GL11.glVertex3d(hw, h, -hd); GL11.glVertex3d(-hw, h, -hd);
        GL11.glVertex3d(-hw, 0, hd); GL11.glVertex3d(hw, 0, hd); GL11.glVertex3d(hw, h, hd); GL11.glVertex3d(-hw, h, hd);
        // Left & Right
        GL11.glVertex3d(-hw, 0, -hd); GL11.glVertex3d(-hw, 0, hd); GL11.glVertex3d(-hw, h, hd); GL11.glVertex3d(-hw, h, -hd);
        GL11.glVertex3d(hw, 0, -hd); GL11.glVertex3d(hw, 0, hd); GL11.glVertex3d(hw, h, hd); GL11.glVertex3d(hw, h, -hd);
        // Top & Bottom
        GL11.glVertex3d(-hw, 0, -hd); GL11.glVertex3d(hw, 0, -hd); GL11.glVertex3d(hw, 0, hd); GL11.glVertex3d(-hw, 0, hd);
        GL11.glVertex3d(-hw, h, -hd); GL11.glVertex3d(hw, h, -hd); GL11.glVertex3d(hw, h, hd); GL11.glVertex3d(-hw, h, hd);
        GL11.glEnd();
        GlStateManager.popMatrix();
    }

    private static int resolveTextureId(ResourceLocation loc) {
        if (loc == null) return 0;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) return 0;
        TextureManager mgr = mc.getTextureManager();
        ITextureObject obj = mgr.getTexture(loc);
        if (obj == null) {
            mgr.bindTexture(loc);
            obj = mgr.getTexture(loc);
        }
        return obj == null ? 0 : obj.getGlTextureId();
    }
}
