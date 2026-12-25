package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** NeoRaven Onyx styled 2D, Corner, volumetric 3D Box, and native Vulkan silhouette Glow ESP. */
public class ESPMod extends Mod {
    private static final long START_NANOS = System.nanoTime();

    public BooleanValue themeColor = new BooleanValue("ThemeColor", true);

    // 1. 模式选择
    public ModeValue mode = new ModeValue("Mode", "2D", new String[]{"Box3D", "2D", "Corners", "Glow", "Chams"});

    // 2. 颜色设置
    public ColorValue visibleColor = new ColorValue("VisibleColor", new Color(255, 255, 255));
    public ColorValue invisibleColor = new ColorValue("InvisibleColor", Color.RED);

    // 3. 轮廓发光 (Vulkan 3D 实体剪影发光 + 2D 霓虹辉光)
    public BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public BooleanValue auroraFlow = new BooleanValue("AuroraFlow", true)
            .setVisibility(() -> outlineGlow.getValue() || mode.is("Glow"));
    public NumberValue glowWidth = new NumberValue("GlowWidth", 2.0, 0.8, 5.0, 0.2)
            .setVisibility(() -> outlineGlow.getValue() || mode.is("Glow"));
    public NumberValue glowStrength = new NumberValue("GlowStrength", 1.15, 0.3, 2.0, 0.05)
            .setVisibility(() -> outlineGlow.getValue() || mode.is("Glow"));

    // 4. 装备显示 (仅在 2D / Corners 模式下有效)
    public BooleanValue showArmor = new BooleanValue("Armor", true).setVisibility(() -> mode.is("2D") || mode.is("Corners"));

    public ESPMod() {
        super("ESP", Category.RENDER);
        visibleColor.setVisibility(() -> !themeColor.getValue());
        invisibleColor.setVisibility(() -> !themeColor.getValue());
        addValues(themeColor, mode, visibleColor, invisibleColor, outlineGlow, auroraFlow, glowWidth, glowStrength, showArmor);
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;

        List<EntityLivingBase> targets = new ArrayList<EntityLivingBase>();
        List<Color> topColors = new ArrayList<Color>();
        List<Color> botColors = new ArrayList<Color>();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (TargetRules.canRender(entity, true, false, false, true)) {
                Color base = entity.isInvisible() ? invisibleColor.getColor() : visibleColor.getColor();
                Color topColor = MeowTheme.effect(base, themeColor.getValue(), entity.isInvisible() ? 1.5 : 0.0);
                Color botColor = themeColor.getValue()
                        ? MeowTheme.effect(base, true, entity.isInvisible() ? 3.2 : 1.9)
                        : topColor;
                targets.add((EntityLivingBase) entity);
                topColors.add(topColor);
                botColors.add(botColor);
            }
        }
        if (targets.isEmpty()) return;

        boolean renderedSilhouetteGlow = false;
        if (outlineGlow.getValue() || mode.is("Glow")) {
            renderedSilhouetteGlow = renderEntitySilhouetteGlow(targets, topColors, partialTicks);
        }

        if (mode.is("2D") || mode.is("Corners")) {
            renderBoxes2DBatched(targets, topColors, botColors, partialTicks);
            return;
        }

        try (RenderState state = RenderState.capture()) {
            for (int i = 0; i < targets.size(); i++) {
                EntityLivingBase entity = targets.get(i);
                Color topColor = topColors.get(i);
                Color botColor = botColors.get(i);
                if (mode.is("Box3D")) {
                    renderBox3D(entity, topColor, botColor, partialTicks);
                } else if (mode.is("Glow")) {
                    if (!renderedSilhouetteGlow) {
                        renderGlow3D(entity, topColor, botColor, partialTicks);
                    }
                } else if (mode.is("Chams")) {
                    renderChamsRim(entity, topColor, botColor, partialTicks);
                }
            }
        }
    }

    private boolean renderEntitySilhouetteGlow(List<EntityLivingBase> targets, List<Color> colors, float partialTicks) {
        VkEngine vk = VkEngine.get();
        if (!vk.isReady() || vk.isSilhouetteMaskActive()) return false;

        // Cap silhouette re-renders in dense crowds to the nearest 32 entities to prevent frame spikes
        final int maxGlowEntities = 32;
        int count = targets.size();
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) order[i] = i;
        if (count > maxGlowEntities) {
            java.util.Arrays.sort(order, (a, b) -> Double.compare(
                    mc.thePlayer.getDistanceSqToEntity(targets.get(a)),
                    mc.thePlayer.getDistanceSqToEntity(targets.get(b))));
            count = maxGlowEntities;
        }

        RenderManager rm = mc.getRenderManager();
        TonalScheme scheme = MeowTheme.scheme();
        float secR = ((scheme.secondary >> 16) & 255) / 255f;
        float secG = ((scheme.secondary >> 8) & 255) / 255f;
        float secB = (scheme.secondary & 255) / 255f;
        float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);

        try (RenderState saved = RenderState.capture()) {
            Color first = colors.get(order[0]);
            if (!vk.beginSilhouetteMask(first.getRed() / 255f, first.getGreen() / 255f, first.getBlue() / 255f, true)) {
                return false;
            }
            boolean prevShadow = rm.isRenderShadow();
            try {
                rm.setRenderShadow(false);
                GlStateManager.enableDepth();
                GlStateManager.depthMask(true);
                GlStateManager.depthFunc(515);
                GlStateManager.enableAlpha();
                GlStateManager.alphaFunc(516, 0.1f);
                for (int k = 0; k < count; k++) {
                    int idx = order[k];
                    Color c = colors.get(idx);
                    vk.setSilhouetteMaskColor(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);
                    try {
                        rm.renderEntityStatic(targets.get(idx), partialTicks, true);
                    } catch (Throwable ignored) {
                    }
                }
            } finally {
                rm.setRenderShadow(prevShadow);
                vk.endSilhouetteMask();
            }
            float fillAlpha = mode.is("Glow") ? 0.10f : 0.0f;
            vk.compositeSilhouetteGlow(
                    glowWidth.getValue().floatValue(),
                    1.55f,
                    glowStrength.getValue().floatValue(),
                    fillAlpha,
                    auroraFlow.getValue(),
                    secR, secG, secB, timeSec);
            return true;
        }
    }

    // ==================== Chams Hook (RendererLivingEntity) ====================
    private static boolean chamsDepthBefore;
    private static boolean chamsCombineBefore;
    private static float chamsPrevR, chamsPrevG, chamsPrevB, chamsPrevA;

    public static boolean beginChams(EntityLivingBase entity) {
        if (VkEngine.get().isSilhouetteMaskActive()) return false;
        if (cn.sux1ng.client.MeowClient.modManager == null) return false;
        ESPMod esp = cn.sux1ng.client.MeowClient.modManager.getByClass(ESPMod.class);
        if (esp == null || !esp.isEnable() || !esp.mode.is("Chams")) return false;
        if (!TargetRules.canRender(entity, true, false, false, true)) return false;

        cn.sux1ng.client.render.vulkan.VkRenderState rs = cn.sux1ng.client.render.vulkan.VkEngine.get().state;
        chamsDepthBefore = rs.depthTestEnabled;
        chamsCombineBefore = rs.texEnvCombine;
        chamsPrevR = rs.texEnvR; chamsPrevG = rs.texEnvG; chamsPrevB = rs.texEnvB; chamsPrevA = rs.texEnvA;

        Color base = entity.isInvisible() ? esp.invisibleColor.getColor() : esp.visibleColor.getColor();
        Color tint = MeowTheme.effect(base, esp.themeColor.getValue(), 0.0);
        GlStateManager.disableDepth();
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(1.0F, -1100000.0F);
        rs.texEnvCombine = true;
        rs.texEnvR = tint.getRed() / 255f;
        rs.texEnvG = tint.getGreen() / 255f;
        rs.texEnvB = tint.getBlue() / 255f;
        rs.texEnvA = 0.34f;
        return true;
    }

    public static void endChams(boolean active) {
        if (!active) return;
        cn.sux1ng.client.render.vulkan.VkRenderState rs = cn.sux1ng.client.render.vulkan.VkEngine.get().state;
        rs.texEnvCombine = chamsCombineBefore;
        rs.texEnvR = chamsPrevR; rs.texEnvG = chamsPrevG; rs.texEnvB = chamsPrevB; rs.texEnvA = chamsPrevA;
        GlStateManager.doPolygonOffset(1.0F, 1100000.0F);
        GlStateManager.disablePolygonOffset();
        if (chamsDepthBefore) GlStateManager.enableDepth();
    }

    // ==================== 3D Box / Glow / Chams 逻辑 ====================
    private void renderBox3D(EntityLivingBase entity, Color topColor, Color botColor, float partialTicks) {
        RenderManager rm = mc.getRenderManager();
        double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - rm.renderPosX;
        double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - rm.renderPosY;
        double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - rm.renderPosZ;

        double width = entity.width / 2.0 + 0.1;
        double height = entity.height + 0.1;
        AxisAlignedBB bb = new AxisAlignedBB(x - width, y, z - width, x + width, y + height, z + width);

        RenderState.setupWorldEffect();
        float alpha = topColor.getAlpha() / 255f;
        cn.sux1ng.client.render.Render3D.drawGlowBox(bb, topColor, botColor, alpha * 0.12f, 1.5f, alpha * 0.94f);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private void renderGlow3D(EntityLivingBase entity, Color topColor, Color botColor, float partialTicks) {
        RenderManager rm = mc.getRenderManager();
        double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - rm.renderPosX;
        double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - rm.renderPosY;
        double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - rm.renderPosZ;

        double width = entity.width / 2.0 + 0.12;
        double height = entity.height + 0.12;
        AxisAlignedBB bb = new AxisAlignedBB(x - width, y, z - width, x + width, y + height, z + width);

        RenderState.setupWorldEffect();
        cn.sux1ng.client.render.Render3D.drawEntityGlowAura(bb, topColor, botColor, topColor.getAlpha() / 255f);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private void renderChamsRim(EntityLivingBase entity, Color topColor, Color botColor, float partialTicks) {
        RenderManager rm = mc.getRenderManager();
        double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - rm.renderPosX;
        double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - rm.renderPosY;
        double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - rm.renderPosZ;

        double width = entity.width / 2.0 + 0.08;
        double height = entity.height + 0.08;
        AxisAlignedBB bb = new AxisAlignedBB(x - width, y, z - width, x + width, y + height, z + width);

        RenderState.setupWorldEffect();
        cn.sux1ng.client.render.Render3D.drawGlowBox(bb, topColor, botColor, 0f, 1.3f, (topColor.getAlpha() / 255f) * 0.65f);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    // ==================== 2D Box 逻辑 (Batched NeoRaven Onyx Style) ====================
    private static final class ProjectedBox2D {
        final EntityLivingBase entity;
        final double left, right, topY, botY, width, height, distSq;
        final int topRgb, botRgb;
        ProjectedBox2D(EntityLivingBase entity, double left, double right, double topY, double botY,
                       int topRgb, int botRgb, double distSq) {
            this.entity = entity;
            this.left = left;
            this.right = right;
            this.topY = topY;
            this.botY = botY;
            this.width = right - left;
            this.height = botY - topY;
            this.topRgb = topRgb;
            this.botRgb = botRgb;
            this.distSq = distSq;
        }
    }

    private static final class ArmorIconDraw {
        final ItemStack stack;
        final float x, y;
        ArmorIconDraw(ItemStack stack, float x, float y) {
            this.stack = stack;
            this.x = x;
            this.y = y;
        }
    }

    private void renderBoxes2DBatched(List<EntityLivingBase> targets, List<Color> topColors,
                                      List<Color> botColors, float partialTicks) {
        RenderManager rm = mc.getRenderManager();
        modelview.clear();
        projection.clear();
        viewport.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelview);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        int vpW = viewport.get(2);
        int vpH = viewport.get(3);
        if (vpW <= 0 || vpH <= 0) return;

        ScaledResolution sr = new ScaledResolution(mc);
        int scaleFactor = Math.max(1, sr.getScaleFactor());
        double sw = sr.getScaledWidth_double();
        double sh = sr.getScaledHeight_double();

        List<ProjectedBox2D> boxes = new ArrayList<ProjectedBox2D>(Math.min(targets.size(), 64));
        for (int i = 0; i < targets.size(); i++) {
            EntityLivingBase entity = targets.get(i);
            double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - rm.renderPosX;
            double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - rm.renderPosY;
            double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - rm.renderPosZ;

            double[] posTop = projectPointCached(x, y + entity.height + 0.1, z, scaleFactor);
            double[] posBot = projectPointCached(x, y - 0.1, z, scaleFactor);
            if (posTop == null || posBot == null || posBot[1] <= posTop[1]) continue;

            double height = posBot[1] - posTop[1];
            double width = height * 0.5;
            double left = posTop[0] - width * 0.5;
            double right = posTop[0] + width * 0.5;
            if (right < -40 || left > sw + 40 || posBot[1] < -40 || posTop[1] > sh + 40) continue;

            double distSq = mc.thePlayer.getDistanceSqToEntity(entity);
            boxes.add(new ProjectedBox2D(entity, left, right, posTop[1], posBot[1],
                    topColors.get(i).getRGB(), botColors.get(i).getRGB(), distSq));
        }
        if (boxes.isEmpty()) return;

        if (boxes.size() > 64) {
            boxes.sort((a, b) -> Double.compare(a.distSq, b.distSq));
            boxes.subList(64, boxes.size()).clear();
        }

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();

        TonalScheme s = MeowTheme.scheme();
        boolean useOutlineGlow = outlineGlow.getValue();
        boolean isCorners = mode.is("Corners");
        boolean drawArmor = showArmor.getValue();
        float glowStr = glowStrength.getValue().floatValue() * 0.65f;
        List<ArmorIconDraw> armorIcons = drawArmor ? new ArrayList<ArmorIconDraw>(48) : null;

        try (RenderState state = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.loadIdentity();
            GlStateManager.ortho(0, sw, sh, 0, 1000, 3000);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.loadIdentity();
            GlStateManager.translate(0, 0, -2000);

            // Pass 1: ONE single batched Vulkan SDF pass for all 2D/Corner boxes, HP bars & armor pills!
            try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
                int armorEntities = 0;
                for (int bi = 0; bi < boxes.size(); bi++) {
                    ProjectedBox2D b = boxes.get(bi);
                    if (useOutlineGlow) {
                        MeowTheme.outlineGlowBackdrop(b.left, b.topY, b.width, b.height, 3.5, b.topRgb, b.botRgb, glowStr);
                    }
                    if (isCorners) {
                        double corner = Math.max(4.0, Math.min(b.width * 0.28, 12.0));
                        DrawUtil.roundedGradientVertical(b.left, b.topY, b.width, b.height, 2.5,
                                TonalScheme.withAlpha(b.topRgb, 14), TonalScheme.withAlpha(b.botRgb, 6));
                        for (int side = 0; side < 2; side++) {
                            for (int end = 0; end < 2; end++) {
                                double xx = side == 0 ? b.left : b.right;
                                double yy = end == 0 ? b.topY : b.botY;
                                double dx = side == 0 ? corner : -corner;
                                double dy = end == 0 ? corner : -corner;
                                int cornerRgb = end == 0 ? b.topRgb : b.botRgb;
                                DrawUtil.line(xx, yy, xx + dx, yy, 2.8, 0x900B0A10);
                                DrawUtil.line(xx, yy, xx, yy + dy, 2.8, 0x900B0A10);
                                DrawUtil.line(xx, yy, xx + dx, yy, 3.2, TonalScheme.withAlpha(cornerRgb, 62));
                                DrawUtil.line(xx, yy, xx, yy + dy, 3.2, TonalScheme.withAlpha(cornerRgb, 62));
                                DrawUtil.line(xx, yy, xx + dx, yy, 1.45, cornerRgb);
                                DrawUtil.line(xx, yy, xx, yy + dy, 1.45, cornerRgb);
                            }
                        }
                    } else {
                        DrawUtil.roundedGradientVertical(b.left, b.topY, b.width, b.height, 3.5,
                                TonalScheme.withAlpha(b.topRgb, 20), TonalScheme.withAlpha(b.botRgb, 8));
                        DrawUtil.drawRoundedOutline(b.left - 0.6, b.topY - 0.6, b.width + 1.2, b.height + 1.2, 4.0, 1.6, 0x880B0A10);
                        DrawUtil.drawRoundedOutline(b.left, b.topY, b.width, b.height, 3.5, 2.4, TonalScheme.withAlpha(b.topRgb, 65));
                        DrawUtil.drawRoundedOutline(b.left, b.topY, b.width, b.height, 3.5, 1.05, b.topRgb);
                    }

                    double ratio = Float.isFinite(b.entity.getHealth()) && b.entity.getMaxHealth() > 0
                            ? Math.max(0, Math.min(1, b.entity.getHealth() / b.entity.getMaxHealth())) : 0;
                    double barX = b.left - 5.2;
                    DrawUtil.drawRoundedRect(barX - 0.5, b.topY - 0.5, 3.2, b.height + 1.0, 1.6, 0xB80B0A10);
                    DrawUtil.drawRoundedRect(barX, b.topY, 2.2, b.height, 1.1, TonalScheme.withAlpha(s.surfaceHighest, 185));
                    double fillH = b.height * ratio;
                    if (fillH > 0.5) {
                        int hpCol = MeowTheme.health(ratio);
                        int hpTop = DrawUtil.blend(hpCol, s.secondary, 0.28f);
                        DrawUtil.roundedGradientVertical(barX, b.botY - fillH, 2.2, fillH, 1.1, hpTop, hpCol);
                    }

                    if (drawArmor && armorEntities < 24 && b.distSq <= 40.0 * 40.0) {
                        queueArmorPill(b.entity, (float) b.right + 3.0f, (float) b.topY, s, armorIcons);
                        armorEntities++;
                    }
                }
            }

            // Pass 2: Batched 3D armor icons over the flushed frosted pills
            if (armorIcons != null && !armorIcons.isEmpty()) {
                RenderHelper.enableGUIStandardItemLighting();
                for (int i = 0; i < armorIcons.size(); i++) {
                    ArmorIconDraw ad = armorIcons.get(i);
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(ad.x, ad.y, 0);
                    GlStateManager.scale(0.5f, 0.5f, 0.5f);
                    mc.getRenderItem().renderItemAndEffectIntoGUI(ad.stack, 0, 0);
                    mc.getRenderItem().renderItemOverlays(mc.fontRendererObj, ad.stack, 0, 0);
                    GlStateManager.popMatrix();
                }
                RenderHelper.disableStandardItemLighting();
            }
        }
    }

    // ==================== 装备显示逻辑 ====================
    private void queueArmorPill(EntityLivingBase entity, float x, float y, TonalScheme s, List<ArmorIconDraw> out) {
        int count = 0;
        float itemY = y;
        float step = 10.0f;
        for (int i = 3; i >= 0; i--) {
            if (entity.getEquipmentInSlot(i + 1) != null) count++;
        }
        if (entity.getHeldItem() != null) count++;
        if (count == 0) return;

        float pillH = count * step + 2.0f;
        DrawUtil.drawRoundedRect(x - 1.5, y - 1.5, 11.0, pillH, 3.5, TonalScheme.withAlpha(s.surfaceLow, 165));
        DrawUtil.drawRoundedOutline(x - 1.5, y - 1.5, 11.0, pillH, 3.5, 0.65, TonalScheme.withAlpha(s.frostBorder, 145));

        for (int i = 3; i >= 0; i--) {
            ItemStack stack = entity.getEquipmentInSlot(i + 1);
            if (stack != null) {
                out.add(new ArmorIconDraw(stack, x, itemY));
                itemY += step;
            }
        }
        if (entity.getHeldItem() != null) {
            out.add(new ArmorIconDraw(entity.getHeldItem(), x, itemY));
        }
    }

    // ==================== 数学工具 ====================
    private final FloatBuffer modelview = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projection = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private final FloatBuffer screenCoords = BufferUtils.createFloatBuffer(3);

    private double[] projectPointCached(double x, double y, double z, int scaleFactor) {
        boolean result = GLU.gluProject((float) x, (float) y, (float) z, modelview, projection, viewport, screenCoords);
        if (result) {
            double screenX = screenCoords.get(0) / scaleFactor;
            double screenY = (viewport.get(1) + viewport.get(3) - screenCoords.get(1)) / scaleFactor;
            if (screenCoords.get(2) < 0.0f || screenCoords.get(2) > 1.0f) return null;
            return new double[]{screenX, screenY};
        }
        return null;
    }

    // ==================== 辅助绘制方法 ====================
    private static void drawFilledBoundingBox(AxisAlignedBB aa, Color top, Color bot, float alpha) {
        if (alpha <= 0.004f) return;
        float tr = top.getRed() / 255f, tg = top.getGreen() / 255f, tb = top.getBlue() / 255f;
        float br = bot.getRed() / 255f, bg = bot.getGreen() / 255f, bb = bot.getBlue() / 255f;
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        // Bottom face
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha * 1.15f).endVertex();
        // Top face
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.85f).endVertex();
        // 4 vertical walls (smooth vertical gradient)
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();

        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();

        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();

        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha * 0.7f).endVertex();
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        tess.draw();
    }

    private static void drawGradientBoundingBox(AxisAlignedBB aa, Color top, Color bot, float alpha) {
        float tr = top.getRed() / 255f, tg = top.getGreen() / 255f, tb = top.getBlue() / 255f;
        float br = bot.getRed() / 255f, bg = bot.getGreen() / 255f, bb = bot.getBlue() / 255f;
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.maxX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.minY, aa.maxZ).color(br, bg, bb, alpha).endVertex();
        wr.pos(aa.minX, aa.minY, aa.minZ).color(br, bg, bb, alpha).endVertex();
        tess.draw();

        wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.maxX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.maxZ).color(tr, tg, tb, alpha).endVertex();
        wr.pos(aa.minX, aa.maxY, aa.minZ).color(tr, tg, tb, alpha).endVertex();
        tess.draw();

        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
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

    public static void drawBoundingBox(AxisAlignedBB aa) {
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer worldRenderer = tessellator.getWorldRenderer();
        worldRenderer.begin(3, DefaultVertexFormats.POSITION);
        worldRenderer.pos(aa.minX, aa.minY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.minY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.minY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.minX, aa.minY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.minX, aa.minY, aa.minZ).endVertex();
        tessellator.draw();
        worldRenderer.begin(3, DefaultVertexFormats.POSITION);
        worldRenderer.pos(aa.minX, aa.maxY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.maxY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.maxY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.minX, aa.maxY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.minX, aa.maxY, aa.minZ).endVertex();
        tessellator.draw();
        worldRenderer.begin(1, DefaultVertexFormats.POSITION);
        worldRenderer.pos(aa.minX, aa.minY, aa.minZ).endVertex();
        worldRenderer.pos(aa.minX, aa.maxY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.minY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.maxY, aa.minZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.minY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.maxX, aa.maxY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.minX, aa.minY, aa.maxZ).endVertex();
        worldRenderer.pos(aa.minX, aa.maxY, aa.maxZ).endVertex();
        tessellator.draw();
    }

    public static void drawRect(double left, double top, double right, double bottom, int color) {
        if (left < right) { double i = left; left = right; right = i; }
        if (top < bottom) { double j = top; top = bottom; bottom = j; }

        float f3 = (float) (color >> 24 & 255) / 255.0F;
        float f = (float) (color >> 16 & 255) / 255.0F;
        float f1 = (float) (color >> 8 & 255) / 255.0F;
        float f2 = (float) (color & 255) / 255.0F;

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer worldrenderer = tessellator.getWorldRenderer();
        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(f, f1, f2, f3);
        worldrenderer.begin(7, DefaultVertexFormats.POSITION);
        worldrenderer.pos(left, bottom, 0.0D).endVertex();
        worldrenderer.pos(right, bottom, 0.0D).endVertex();
        worldrenderer.pos(right, top, 0.0D).endVertex();
        worldrenderer.pos(left, top, 0.0D).endVertex();
        tessellator.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }
}
