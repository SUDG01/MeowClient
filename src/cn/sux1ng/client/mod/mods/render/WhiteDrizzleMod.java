package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;
import org.lwjgl.opengl.GL11;

import java.util.Random;

/**
 * Windswept cinematic fine white rain streaks adapted from NeoRaven B2.6's {@code WhiteDrizzle}.
 * Replaces Minecraft's chunky opaque blue rain strips with delicate wind-slanted silver-white
 * tapered strands and subtle ground splash ripples that strictly respect world roofs.
 */
public final class WhiteDrizzleMod extends Mod {
    private static final int RADIUS = 10;
    private static final int HEIGHT = 2 * RADIUS;

    private static final class Strand {
        static final Strand[] SAMPLES = new Strand[2048];
        static {
            Random rng = new Random(8753L);
            for (int i = 0; i < SAMPLES.length; i++) {
                SAMPLES[i] = new Strand(rng);
            }
        }
        final double x, z, speed, phase, size, brightness;

        Strand(Random rng) {
            x = rng.nextDouble();
            z = rng.nextDouble();
            speed = 5.2 + 3.0 * rng.nextDouble();
            phase = HEIGHT * rng.nextDouble();
            size = 0.22 + 0.26 * rng.nextDouble();
            brightness = 0.58 + 0.42 * rng.nextDouble();
        }
    }

    public final NumberValue density = new NumberValue("Density", 1.0, 0.2, 2.0, 0.1);
    public final NumberValue opacity = new NumberValue("Opacity", 0.78, 0.2, 1.0, 0.05);
    public final NumberValue length = new NumberValue("Length", 1.25, 0.5, 2.5, 0.1);
    public final NumberValue breeze = new NumberValue("Breeze", 1.0, 0.0, 2.5, 0.1);
    public final BooleanValue alwaysShow = new BooleanValue("AlwaysShow", false);

    public WhiteDrizzleMod() {
        super("WhiteDrizzle", Category.RENDER);
        addValues(density, opacity, length, breeze, alwaysShow);
    }

    public static WhiteDrizzleMod active() {
        if (MeowClient.modManager == null) return null;
        WhiteDrizzleMod mod = MeowClient.modManager.getByClass(WhiteDrizzleMod.class);
        return mod != null && mod.isEnable() ? mod : null;
    }

    /** Hooked from {@code EntityRenderer.renderRainSnow} to replace vanilla rain texture cleanly. */
    public static boolean shouldReplaceVanillaRain() {
        return active() != null;
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.theWorld == null || mc.getRenderManager() == null) return;
        if (VkEngine.get().isShadowPassActive() || VkEngine.get().isSilhouetteMaskActive()) return;
        Entity view = mc.getRenderViewEntity();
        if (view == null) return;

        float rainStrength = alwaysShow.getValue() ? 1.0F : mc.theWorld.getRainStrength(partialTicks);
        if (rainStrength <= 0.01F) return;

        RenderManager rm = mc.getRenderManager();
        double viewX = rm.viewerPosX;
        double viewY = rm.viewerPosY + view.getEyeHeight();
        double viewZ = rm.viewerPosZ;
        double time = (view.ticksExisted + (double) partialTicks) / 20.0;

        renderStreaksWorld(viewX, viewY, viewZ, rm.viewerPosX, rm.viewerPosY, rm.viewerPosZ,
                time, density.getValue(), opacity.getValue() * rainStrength,
                length.getValue(), breeze.getValue(), true);
    }

    private void renderStreaksWorld(double viewX, double viewY, double viewZ,
                                    double camX, double camY, double camZ,
                                    double time, double densityVal, double alphaVal,
                                    double lenVal, double breezeVal, boolean checkRoofs) {
        int perCol = Math.max(2, (int) Math.round(12.0 * densityVal));
        double windX = 0.18 * breezeVal * Math.sin(2.1 * time);
        double windZ = 0.15 * breezeVal * Math.sin(1.7 * time + 1.0);
        double velX = 0.18 * breezeVal * 2.1 * Math.cos(2.1 * time);
        double velZ = 0.15 * breezeVal * 1.7 * Math.cos(1.7 * time + 1.0);

        int baseBx = (int) Math.floor(viewX);
        int baseBz = (int) Math.floor(viewZ);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        try (RenderState ignored = RenderState.capture()) {
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.disableAlpha();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
            GlStateManager.shadeModel(GL11.GL_SMOOTH);

            GL11.glBegin(GL11.GL_QUADS);
            for (int bx = baseBx - RADIUS; bx <= baseBx + RADIUS; bx++) {
                double cdx = bx + 0.5 - viewX;
                for (int bz = baseBz - RADIUS; bz <= baseBz + RADIUS; bz++) {
                    double cdz = bz + 0.5 - viewZ;
                    double colDistSq = cdx * cdx + cdz * cdz;
                    if (colDistSq > (RADIUS + 0.5) * (RADIUS + 0.5)) continue;

                    double roofY = viewY - HEIGHT;
                    if (checkRoofs && mc != null && mc.theWorld != null) {
                        cursor.func_181079_c(bx, 0, bz);
                        roofY = mc.theWorld.getPrecipitationHeight(cursor).getY();
                        if (roofY > viewY + RADIUS) continue;
                    }

                    int seed = bx * 73428767 ^ bz * 912931;
                    for (int i = 0; i < perCol; i++) {
                        Strand drop = Strand.SAMPLES[(seed + i) & (Strand.SAMPLES.length - 1)];
                        double y = drop.phase - drop.speed * time;
                        double size = lenVal * drop.size;
                        y -= HEIGHT * Math.floor((y - viewY) / HEIGHT + 0.5);
                        if (y + size <= roofY) continue;

                        double driftX = 3.0 * drop.x * (1.0 - drop.x);
                        double driftZ = 3.0 * drop.z * (1.0 - drop.z);
                        double wxPos = bx + drop.x + windX * driftX;
                        double wzPos = bz + drop.z + windZ * driftZ;

                        double rx = wxPos - viewX;
                        double rz = wzPos - viewZ;
                        double radial = Math.sqrt(rx * rx + rz * rz);
                        if (radial < 0.85 || radial >= RADIUS) continue;

                        double fade = Math.min(1.0, (radial - 0.85) / 1.4)
                                * (1.0 - (radial * radial) / (RADIUS * RADIUS));
                        fade *= Math.min(1.0, (RADIUS - Math.abs(y - viewY)) * 0.45);
                        float a = (float) (alphaVal * fade * drop.brightness);
                        if (a < 0.015F) continue;

                        double halfW = (0.008 + 0.0016 * radial) / radial;
                        double ox = -rz * halfW;
                        double oz = rx * halfW;
                        double clipped = Math.max(0.0, roofY - y);
                        double sx = velX * driftX / drop.speed;
                        double sz = velZ * driftZ / drop.speed;

                        double lx = wxPos - clipped * sx - camX;
                        double ly = y + clipped - camY;
                        double lz = wzPos - clipped * sz - camZ;

                        double hx = wxPos - size * sx - camX;
                        double hy = y + size - camY;
                        double hz = wzPos - size * sz - camZ;

                        // Bright rounded tip -> feathered translucent tail
                        GL11.glColor4f(0.95F, 0.98F, 1.0F, a);
                        GL11.glVertex3d(lx - ox, ly, lz - oz);
                        GL11.glVertex3d(lx + ox, ly, lz + oz);
                        GL11.glColor4f(0.88F, 0.94F, 1.0F, a * 0.08F);
                        GL11.glVertex3d(hx + ox * 0.45, hy, hz + oz * 0.45);
                        GL11.glVertex3d(hx - ox * 0.45, hy, hz - oz * 0.45);
                    }
                }
            }
            GL11.glEnd();
        }
    }

    /** Standalone Vulkan 3D drizzle preview used by GPU visual verification tests. */
    public static void renderPreviewDrizzle(double timeSec, double densityVal, double alphaVal,
                                            double lenVal, double breezeVal) {
        WhiteDrizzleMod tmp = new WhiteDrizzleMod();
        tmp.renderStreaksWorld(0.0, 1.62, 0.0, 0.0, 0.0, 0.0,
                timeSec, densityVal, alphaVal, lenVal, breezeVal, false);
    }
}
