package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.mods.combat.AimbotMod;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.render.Render3D;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;

/**
 * NeoRaven Onyx TargetESP ported natively to pure Vulkan list topologies:
 * <ul>
 *   <li><b>Crystals</b>: 18 faceted 3D octahedral shards orbiting the locked target with dual-layer
 *       additive bloom sprites; 3 shards lunge inward every time the target takes a hit.</li>
 *   <li><b>Ring</b>: 160-point smooth scanning hoop sweeping vertically with a 24-segment cubic
 *       trailing light curtain and dual-band glow halo.</li>
 *   <li><b>Box</b>: Pulsing volumetric lock-on box.</li>
 * </ul>
 */
public final class TargetESPMod extends Mod {
    private static final float FADE_MS = 250.0f;
    private static final int SHARDS = 18;
    private static final float SHARD_STEP = 20.0f;
    private static final int STRIKE_SHARDS = 3;
    private static final float STRIKE_LIFE = 260.0f;
    private static final float STRIKE_GAP = 80.0f;

    private static final float[] FACE_SHADE = {1.0f, 0.8f, 0.6f, 0.9f, 0.7f, 0.5f, 0.4f, 0.6f};
    private static final float[][] CORNER = {
            {0.0f, 1.5f, 0.0f}, {0.0f, -1.5f, 0.0f},
            {1.0f, 0.0f, 0.0f}, {-1.0f, 0.0f, 0.0f},
            {0.0f, 0.0f, 1.0f}, {0.0f, 0.0f, -1.0f}};
    private static final int[][] FACE = {
            {0, 4, 2}, {0, 3, 4}, {0, 5, 3}, {0, 2, 5},
            {1, 2, 4}, {1, 4, 3}, {1, 3, 5}, {1, 5, 2}};

    private static final int RING_POINTS = 128;
    private static final int TRAIL_SEGMENTS = 22;
    private static final float TRAIL_SPAN = 130.0f;

    private static final ResourceLocation BLOOM_TEX = new ResourceLocation("meowclient", "textures/target_bloom.png");

    public final ModeValue style = new ModeValue("Style", "Crystals", new String[]{"Crystals", "Ring", "Box"});
    public final BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public final ColorValue color = new ColorValue("Color", new Color(246, 168, 204))
            .setVisibility(() -> !themeColor.getValue());
    public final ModeValue start = new ModeValue("Start", "Bottom", new String[]{"Bottom", "Middle"});
    public final NumberValue size = new NumberValue("Size", 1.0, 0.5, 2.0, 0.05);
    public final NumberValue speed = new NumberValue("Speed", 4.0, 1.0, 10.0, 0.5);
    public final NumberValue glow = new NumberValue("Glow", 0.85, 0.0, 1.5, 0.05);
    public final BooleanValue hoverPreview = new BooleanValue("HoverPreview", false);

    private final float[] strikeAge = new float[SHARDS];
    private final float[] strikeLife = new float[SHARDS];
    private int strikeCursor;
    private EntityLivingBase shown;
    private EntityLivingBase struck;
    private float fade;
    private float ringPhase = -90.0f;
    private int lastHurtTime;
    private long lastFrameNanos;
    private boolean bloomLoaded;

    public TargetESPMod() {
        super("TargetESP", Category.RENDER);
        start.setVisibility(() -> !style.is("Box"));
        addValues(style, themeColor, color, start, size, speed, glow, hoverPreview);
    }

    @Override
    public void enable() {
        reset();
    }

    @Override
    public void disable() {
        reset();
    }

    private void reset() {
        shown = null;
        struck = null;
        fade = 0f;
        ringPhase = -90f;
        lastHurtTime = 0;
        lastFrameNanos = 0L;
        strikeCursor = 0;
        Arrays.fill(strikeAge, 0f);
        Arrays.fill(strikeLife, 0f);
    }

    private EntityLivingBase resolveTarget() {
        if (MeowClient.modManager == null) return null;
        KillAuraMod ka = MeowClient.modManager.getByClass(KillAuraMod.class);
        if (ka != null && ka.isEnable()) {
            EntityLivingBase t = ka.getTarget();
            if (t != null && t.isEntityAlive() && TargetRules.canRender(t)) return t;
        }
        AimbotMod aim = MeowClient.modManager.getByClass(AimbotMod.class);
        if (aim != null && aim.isEnable()) {
            EntityLivingBase t = aim.getTarget();
            if (t != null && t.isEntityAlive() && TargetRules.canRender(t)) return t;
        }
        if (hoverPreview.getValue() && mc != null && mc.objectMouseOver != null
                && mc.objectMouseOver.entityHit instanceof EntityLivingBase
                && mc.objectMouseOver.entityHit != mc.thePlayer
                && mc.objectMouseOver.entityHit.isEntityAlive()) {
            return (EntityLivingBase) mc.objectMouseOver.entityHit;
        }
        return null;
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;

        long now = System.nanoTime();
        float deltaMs = lastFrameNanos == 0L ? 16.0f : Math.min(100.0f, (now - lastFrameNanos) / 1_000_000.0f);
        lastFrameNanos = now;
        tickStrikes(deltaMs);

        EntityLivingBase target = resolveTarget();
        updateFade(target, deltaMs);
        EntityLivingBase marked = shown;
        if (marked == null || fade <= 0.001f || marked.worldObj != mc.theWorld || marked.isDead) {
            return;
        }
        watchHits(marked);

        double seconds = now * 1.0e-9;
        float scale = size.getValue().floatValue();
        float spd = speed.getValue().floatValue() / 4.0f;
        float glowAmt = glow.getValue().floatValue();
        Color base = MeowTheme.effect(color.getColor(), themeColor.getValue(), seconds * 1.4);
        Color sec = themeColor.getValue() ? MeowTheme.effect(color.getColor(), true, seconds * 1.4 + 1.8) : base;
        int rgb = base.getRGB();

        boolean middle = start.is("Middle");
        ringPhase += deltaMs * 0.001f * 120.0f * spd;
        if (ringPhase > 100000.0f) ringPhase -= 100000.0f;
        double startOffset = middle ? marked.height * 0.5 - marked.height * 0.95 * 0.5 : 0.0;

        RenderManager rm = mc.getRenderManager();
        double x = marked.lastTickPosX + (marked.posX - marked.lastTickPosX) * partialTicks - rm.renderPosX;
        double y = marked.lastTickPosY + (marked.posY - marked.lastTickPosY) * partialTicks - rm.renderPosY;
        double z = marked.lastTickPosZ + (marked.posZ - marked.lastTickPosZ) * partialTicks - rm.renderPosZ;

        try (RenderState saved = RenderState.capture()) {
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.disableTexture2D();
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GlStateManager.disableLighting();
            GlStateManager.disableFog();
            GlStateManager.disableAlpha();
            GlStateManager.enableBlend();
            GlStateManager.depthMask(false);

            if (style.is("Ring")) {
                renderRing(x, y, z, marked, scale, glowAmt, rgb, ringPhase + (middle ? 0f : -90f));
            } else if (style.is("Box")) {
                renderBox(x, y, z, marked, scale, base, sec);
            } else {
                float radius = 1.35f * Math.max(0.45f, marked.width) * scale;
                renderCrystals(x, y, z, marked, seconds * spd, radius, scale, glowAmt, rgb, startOffset);
            }
        }
    }

    private void renderCrystals(
            double x, double y, double z, EntityLivingBase target,
            double seconds, float radius, float crystalScale, float glowAmt, int rgb, double startOffset) {
        double centreY = y + target.height * 0.5;
        float height = target.height;
        float spin = (float) (seconds * 120.0);
        float alpha = fade * 0.92f;

        // 1. Solid faceted octahedral gems (batched GL_TRIANGLES)
        GlStateManager.disableTexture2D();
        GlStateManager.enableDepth();
        GlStateManager.enableCull();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);

        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < SHARDS; i++) {
            float st = strikeFactor(i);
            double angle = Math.toRadians(i * SHARD_STEP + spin);
            double px = x + Math.cos(angle) * radius;
            double pz = z + Math.sin(angle) * radius;
            double py = y + startOffset + shardSpread(i, height);
            double pull = st * 0.55;
            double cx = px + (x - px) * pull;
            double cy = py + (centreY - py) * pull;
            double cz = pz + (z - pz) * pull;

            float dx = (float) (x - px);
            float dy = (float) (centreY - py);
            float dz = (float) (z - pz);
            float len = Math.max(1e-4f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
            float[] up = {dx / len, dy / len, dz / len};
            float[] right = perpendicular(up);
            float[] forward = cross(right, up);

            float sc = 0.10f * crystalScale * (1.0f + st * 0.5f);
            float bright = 1.0f + st * 0.6f;
            int baseCol = st <= 0f ? rgb : blendRgb(rgb, 0xFFFFFFFF, st * 0.45f);
            float br = ((baseCol >> 16) & 255) / 255f;
            float bg = ((baseCol >> 8) & 255) / 255f;
            float bb = (baseCol & 255) / 255f;

            for (int f = 0; f < FACE.length; f++) {
                float shade = FACE_SHADE[f] * bright;
                float r = Math.min(1f, br * shade);
                float g = Math.min(1f, bg * shade);
                float b = Math.min(1f, bb * shade);
                int[] tri = FACE[f];
                for (int k = 0; k < 3; k++) {
                    float[] loc = CORNER[tri[k]];
                    wr.pos(
                            cx + (right[0] * loc[0] + up[0] * loc[1] + forward[0] * loc[2]) * sc,
                            cy + (right[1] * loc[0] + up[1] * loc[1] + forward[1] * loc[2]) * sc,
                            cz + (right[2] * loc[0] + up[2] * loc[1] + forward[2] * loc[2]) * sc)
                            .color(r, g, b, alpha).endVertex();
                }
            }
        }
        tess.draw();

        // 2. Additive dual-layer bloom halos behind each shard (batched GL_QUADS)
        if (glowAmt > 0.005f && bindBloomTexture()) {
            GlStateManager.enableTexture2D();
            GlStateManager.disableDepth();
            GlStateManager.disableCull();
            GlStateManager.tryBlendFuncSeparate(770, 1, 1, 0);

            float rx = ActiveRenderInfo.getRotationX();
            float uxz = ActiveRenderInfo.getRotationXZ();
            float rz = ActiveRenderInfo.getRotationZ();
            float ryz = ActiveRenderInfo.getRotationYZ();
            float rxy = ActiveRenderInfo.getRotationXY();
            float haloBase = clamp01(fade * 0.20f * glowAmt);
            float cr = ((rgb >> 16) & 255) / 255f;
            float cg = ((rgb >> 8) & 255) / 255f;
            float cb = (rgb & 255) / 255f;

            wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
            for (int i = 0; i < SHARDS; i++) {
                float st = strikeFactor(i);
                double angle = Math.toRadians(i * SHARD_STEP + spin);
                double px = x + Math.cos(angle) * radius;
                double pz = z + Math.sin(angle) * radius;
                double py = y + startOffset + shardSpread(i, height);
                double pull = st * 0.55;
                double cx = px + (x - px) * pull;
                double cy = py + (centreY - py) * pull;
                double cz = pz + (z - pz) * pull;
                float grow = 1.0f + st * 0.8f;
                float a = clamp01(haloBase * (1.0f + st * 0.7f));
                if (a <= 0.002f) continue;

                emitBillboardQuad(wr, cx, cy, cz, 0.55f * crystalScale * grow, rx, uxz, rz, ryz, rxy, cr, cg, cb, a);
                emitBillboardQuad(wr, cx, cy, cz, 0.24f * crystalScale * grow, rx, uxz, rz, ryz, rxy, cr, cg, cb, a * 0.65f);
            }
            tess.draw();
        }
    }

    private void renderRing(
            double x, double y, double z, EntityLivingBase target,
            float scale, float glowAmt, int rgb, float phase) {
        float height = target.height;
        float radius = (Math.max(0.45f, target.width) * 0.86f + 0.18f) * scale * (0.72f + 0.28f * fade);
        float cr = ((rgb >> 16) & 255) / 255f;
        float cg = ((rgb >> 8) & 255) / 255f;
        float cb = (rgb & 255) / 255f;

        GlStateManager.disableTexture2D();
        GlStateManager.disableCull();
        GlStateManager.disableDepth();
        GlStateManager.tryBlendFuncSeparate(770, 1, 1, 0);

        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();

        // 1. 22-segment trailing light curtain (pure GL_QUADS for single-batch Vulkan efficiency)
        float strength = clamp01(fade * (0.30f + 0.32f * glowAmt));
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int seg = 0; seg < TRAIL_SEGMENTS; seg++) {
            float topPh = phase - TRAIL_SPAN * seg / TRAIL_SEGMENTS;
            float botPh = phase - TRAIL_SPAN * (seg + 1) / TRAIL_SEGMENTS;
            float fTop = curtainFade(seg);
            float fBot = curtainFade(seg + 1);
            if (fTop <= 0.001f && fBot <= 0.001f) continue;
            double topY = y + height * ringWave(topPh);
            double botY = y + height * ringWave(botPh);
            for (int i = 0; i < RING_POINTS; i++) {
                double a0 = (i * 2.0 * Math.PI) / RING_POINTS;
                double a1 = ((i + 1) * 2.0 * Math.PI) / RING_POINTS;
                double x0 = x + Math.cos(a0) * radius, z0 = z + Math.sin(a0) * radius;
                double x1 = x + Math.cos(a1) * radius, z1 = z + Math.sin(a1) * radius;
                float r0 = ringRipple(i, phase);
                float r1 = ringRipple(i + 1, phase);
                wr.pos(x0, topY, z0).color(cr, cg, cb, clamp01(strength * fTop * r0)).endVertex();
                wr.pos(x1, topY, z1).color(cr, cg, cb, clamp01(strength * fTop * r1)).endVertex();
                wr.pos(x1, botY, z1).color(cr, cg, cb, clamp01(strength * fBot * r1)).endVertex();
                wr.pos(x0, botY, z0).color(cr, cg, cb, clamp01(strength * fBot * r0)).endVertex();
            }
        }
        // 2. Dual-band flat glow halo at the hoop height
        double ringY = y + height * ringWave(phase);
        for (int layer = 0; layer < 2; layer++) {
            float inner = layer == 0 ? 0.94f : 0.74f;
            float outer = layer == 0 ? 1.06f : 1.26f;
            float a = clamp01(fade * glowAmt * (layer == 0 ? 0.18f : 0.08f));
            if (a <= 0.001f) continue;
            for (int i = 0; i < RING_POINTS; i++) {
                double a0 = (i * 2.0 * Math.PI) / RING_POINTS;
                double a1 = ((i + 1) * 2.0 * Math.PI) / RING_POINTS;
                double c0 = Math.cos(a0), s0 = Math.sin(a0);
                double c1 = Math.cos(a1), s1 = Math.sin(a1);
                wr.pos(x + c0 * radius * inner, ringY, z + s0 * radius * inner).color(cr, cg, cb, a).endVertex();
                wr.pos(x + c1 * radius * inner, ringY, z + s1 * radius * inner).color(cr, cg, cb, a).endVertex();
                wr.pos(x + c1 * radius * outer, ringY, z + s1 * radius * outer).color(cr, cg, cb, 0f).endVertex();
                wr.pos(x + c0 * radius * outer, ringY, z + s0 * radius * outer).color(cr, cg, cb, 0f).endVertex();
            }
        }
        tess.draw();

        // 3. Crisp bright scanning hoop line (GL_LINES)
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.5f + glowAmt);
        float hoopA = clamp01(fade * 0.95f);
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < RING_POINTS; i++) {
            double a0 = (i * 2.0 * Math.PI) / RING_POINTS;
            double a1 = ((i + 1) * 2.0 * Math.PI) / RING_POINTS;
            float r0 = 0.72f + 0.28f * ringRipple(i, phase);
            float r1 = 0.72f + 0.28f * ringRipple(i + 1, phase);
            wr.pos(x + Math.cos(a0) * radius, ringY, z + Math.sin(a0) * radius).color(cr, cg, cb, hoopA * r0).endVertex();
            wr.pos(x + Math.cos(a1) * radius, ringY, z + Math.sin(a1) * radius).color(cr, cg, cb, hoopA * r1).endVertex();
        }
        tess.draw();
        GL11.glLineWidth(1.0f);
    }

    private void renderBox(double x, double y, double z, EntityLivingBase target, float scale, Color top, Color bot) {
        GlStateManager.disableTexture2D();
        GlStateManager.disableCull();
        GlStateManager.disableDepth();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        double w = (target.width * 0.5 + 0.08) * scale;
        double h = target.height + 0.08 * scale;
        AxisAlignedBB bb = new AxisAlignedBB(x - w, y, z - w, x + w, y + h, z + w);
        Render3D.drawGlowBox(bb, top, bot, 0.16f * fade, 1.8f, 0.92f * fade);
    }

    private boolean bindBloomTexture() {
        if (mc == null || mc.getTextureManager() == null) return false;
        if (!bloomLoaded) {
            BufferedImage img = null;
            try (InputStream in = TargetESPMod.class.getResourceAsStream("/assets/meowclient/textures/target_bloom.png")) {
                if (in != null) img = ImageIO.read(in);
            } catch (Throwable ignored) {
            }
            if (img == null) {
                img = createProceduralBloom(64);
            }
            mc.getTextureManager().loadTexture(BLOOM_TEX, new DynamicTexture(img));
            bloomLoaded = true;
        }
        mc.getTextureManager().bindTexture(BLOOM_TEX);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 0x812F);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 0x812F);
        return true;
    }

    private static BufferedImage createProceduralBloom(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        double half = size * 0.5;
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                double dx = (px + 0.5 - half) / half;
                double dy = (py + 0.5 - half) / half;
                double d = Math.min(1.0, Math.hypot(dx, dy));
                double a = Math.pow(1.0 - d, 2.6);
                int alpha = Math.max(0, Math.min(255, (int) Math.round(a * 255.0)));
                img.setRGB(px, py, (alpha << 24) | 0xFFFFFF);
            }
        }
        return img;
    }

    private static void emitBillboardQuad(
            WorldRenderer wr, double x, double y, double z, float half,
            float rx, float uxz, float rz, float ryz, float rxy,
            float r, float g, float b, float a) {
        wr.pos(x - rx * half - ryz * half, y - uxz * half, z - rz * half - rxy * half).tex(0.0, 0.0).color(r, g, b, a).endVertex();
        wr.pos(x - rx * half + ryz * half, y + uxz * half, z - rz * half + rxy * half).tex(0.0, 1.0).color(r, g, b, a).endVertex();
        wr.pos(x + rx * half + ryz * half, y + uxz * half, z + rz * half + rxy * half).tex(1.0, 1.0).color(r, g, b, a).endVertex();
        wr.pos(x + rx * half - ryz * half, y - uxz * half, z + rz * half - rxy * half).tex(1.0, 0.0).color(r, g, b, a).endVertex();
    }

    private void updateFade(EntityLivingBase target, float deltaMs) {
        float step = Math.max(0f, deltaMs) / FADE_MS;
        if (target == shown) {
            fade = shown == null ? Math.max(0f, fade - step) : Math.min(1f, fade + step);
        } else if (shown != null && fade > 0f) {
            fade = Math.max(0f, fade - step);
        } else {
            shown = target;
            fade = 0f;
            lastHurtTime = target == null ? 0 : target.hurtTime;
        }
    }

    private void watchHits(EntityLivingBase target) {
        if (struck != target) {
            struck = target;
            lastHurtTime = target.hurtTime;
            return;
        }
        if (target.hurtTime > lastHurtTime) {
            triggerStrike(STRIKE_SHARDS);
        }
        lastHurtTime = target.hurtTime;
    }

    public void triggerStrike(int count) {
        int shards = Math.max(1, Math.min(SHARDS, count));
        int gap = Math.max(1, SHARDS / shards);
        for (int i = 0; i < shards; i++) {
            int slot = freeStrikeSlot((strikeCursor + i * gap) % SHARDS);
            strikeAge[slot] = -i * STRIKE_GAP;
            strikeLife[slot] = STRIKE_LIFE;
        }
        strikeCursor = (strikeCursor + 7) % SHARDS;
    }

    private int freeStrikeSlot(int from) {
        for (int i = 0; i < SHARDS; i++) {
            int slot = (from + i) % SHARDS;
            if (strikeLife[slot] <= 0f) return slot;
        }
        return from;
    }

    private void tickStrikes(float deltaMs) {
        float step = Math.max(0f, deltaMs);
        for (int i = 0; i < SHARDS; i++) {
            if (strikeLife[i] <= 0f) continue;
            strikeAge[i] += step;
            if (strikeAge[i] >= strikeLife[i]) {
                strikeLife[i] = 0f;
            }
        }
    }

    private float strikeFactor(int index) {
        if (strikeLife[index] <= 0f) return 0f;
        float p = strikeAge[index] / strikeLife[index];
        if (p <= 0f || p >= 1f) return 0f;
        return p < 0.3f ? smoothstep(p / 0.3f) : 1.0f - smoothstep((p - 0.3f) / 0.7f);
    }

    private static double shardSpread(int index, float height) {
        return 0.1 + height * 0.95 * Math.abs(Math.sin(Math.toRadians(index * SHARD_STEP)));
    }

    private static double ringWave(float phase) {
        return (Math.sin(Math.toRadians(phase)) + 1.0) * 0.5;
    }

    private static float curtainFade(int segment) {
        if (segment >= TRAIL_SEGMENTS) return 0f;
        float t = 1.0f - segment / (float) TRAIL_SEGMENTS;
        return t * t * t * 0.55f;
    }

    private static float ringRipple(int index, float phase) {
        double slow = Math.sin(Math.toRadians(index * 3.0 + phase * 1.3));
        double fast = Math.sin(Math.toRadians(index * 7.0 - phase * 0.6));
        return (float) (0.4 + 0.6 * (0.5 + 0.5 * slow) * (0.65 + 0.35 * fast));
    }

    private static float[] perpendicular(float[] up) {
        float ax = Math.abs(up[1]) < 0.9f ? 0f : 1f;
        float ay = Math.abs(up[1]) < 0.9f ? 1f : 0f;
        return normalize(cross(up, new float[]{ax, ay, 0f}));
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] normalize(float[] v) {
        float len = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (len < 1e-4f) return new float[]{1f, 0f, 0f};
        return new float[]{v[0] / len, v[1] / len, v[2] / len};
    }

    private static int blendRgb(int from, int to, float t) {
        float k = clamp01(t);
        int r = Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * k);
        int g = Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * k);
        int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * k);
        return (r << 16) | (g << 8) | b;
    }

    private static float smoothstep(float v) {
        float c = clamp01(v);
        return c * c * (3f - 2f * c);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
