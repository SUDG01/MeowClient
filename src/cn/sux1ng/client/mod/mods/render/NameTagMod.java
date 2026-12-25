package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiDrawList;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.targeting.TargetRules;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.scoreboard.ScorePlayerTeam;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * NeoRaven Onyx 2D-projected floating nameplates.
 *
 * <p>Captures the 3D camera matrices during {@link #render(float)} and projects every entity's
 * 8-corner interpolated bounding box into crisp 2D GUI overlay space inside {@link #draw()},
 * guaranteeing accurate above-head positioning at all pitch angles, real Dual-Kawase frosted blur,
 * optional neon OutlineGlow, color-graded HP/absorption/ping/distance badges, and above-plate
 * equipment tiles.</p>
 */
public class NameTagMod extends Mod {
    public static final double HEAD_GAP_PX = 6.0;
    private static final double PLATE_HEIGHT = 18.5;
    private static final double TILE_SIZE = 18.0;
    private static final double TILE_GAP = 2.5;
    private static final double EQUIP_GAP = 4.0;

    public ModeValue style = new ModeValue("Style", "NeoRaven", new String[]{"NeoRaven", "Meow", "Skeet", "Outline", "Clear"});
    public NumberValue scaleValue = new NumberValue("Size", 1.0, 0.5, 2.0, 0.05);
    public BooleanValue autoScale = new BooleanValue("AutoScale", true);
    public NumberValue heightValue = new NumberValue("Height", 0.15, -0.3, 1.0, 0.05);
    public BooleanValue frosted = new BooleanValue("Frosted", true)
            .setVisibility(() -> !style.is("Clear") && !style.is("Outline"));
    public NumberValue opacity = new NumberValue("Opacity", 195.0, 40.0, 255.0, 5.0)
            .setVisibility(() -> !style.is("Clear") && !style.is("Outline"));
    public BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public BooleanValue showHealth = new BooleanValue("ShowHealth", true);
    public BooleanValue showPing = new BooleanValue("ShowPing", true);
    public BooleanValue showDistance = new BooleanValue("ShowDistance", true);
    public BooleanValue showItems = new BooleanValue("ShowItems", true);
    public BooleanValue showRank = new BooleanValue("ShowRank", true);
    public BooleanValue renderSelf = new BooleanValue("RenderSelf", false);
    public NumberValue maxDistance = new NumberValue("Distance", 96.0, 16.0, 256.0, 8.0);

    // Captured 3D camera state shared between render() and draw() within the same frame
    private final FloatBuffer mvBuf = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projBuf = BufferUtils.createFloatBuffer(16);
    private final IntBuffer vpBuf = BufferUtils.createIntBuffer(16);
    private final float[] mvMatrix = new float[16];
    private final float[] projMatrix = new float[16];
    private final int[] viewport = new int[4];
    private double camX, camY, camZ;
    private float capturedPartialTicks;
    private boolean cameraCaptured;

    public NameTagMod() {
        super("NameTag", Category.RENDER);
        addValues(style, scaleValue, autoScale, heightValue, frosted, opacity, outlineGlow,
                showHealth, showPing, showDistance, showItems, showRank, renderSelf, maxDistance);
    }

    @Override
    public void disable() {
        cameraCaptured = false;
    }

    /** Returns true when vanilla entity nameplates should be suppressed in favor of MeowClient tags. */
    public static boolean shouldSuppressVanillaName(EntityLivingBase entity) {
        if (entity == null || MeowClient.modManager == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null) return false;

        NameTagMod tag = MeowClient.modManager.getByClass(NameTagMod.class);
        if (tag != null && tag.isEnable()) {
            if (entity == mc.thePlayer) {
                if (tag.renderSelf.getValue()) return true;
            } else if (TargetRules.canRender(entity, true, false, false, true)) {
                return true;
            }
        }
        SelfTagMod selfTag = MeowClient.modManager.getByClass(SelfTagMod.class);
        return selfTag != null && selfTag.isEnable() && entity == mc.thePlayer;
    }

    @Override
    public void render(float partialTicks) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;

        mvBuf.clear();
        projBuf.clear();
        vpBuf.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mvBuf);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projBuf);
        GL11.glGetInteger(GL11.GL_VIEWPORT, vpBuf);
        for (int i = 0; i < 16; i++) {
            mvMatrix[i] = mvBuf.get(i);
            projMatrix[i] = projBuf.get(i);
        }
        for (int i = 0; i < 4; i++) {
            viewport[i] = vpBuf.get(i);
        }
        if (viewport[2] <= 0 || viewport[3] <= 0) return;

        RenderManager rm = mc.getRenderManager();
        camX = rm.renderPosX;
        camY = rm.renderPosY;
        camZ = rm.renderPosZ;
        capturedPartialTicks = partialTicks;
        cameraCaptured = true;

        ScaledResolution sr = new ScaledResolution(mc);
        int scaleFactor = Math.max(1, sr.getScaleFactor());
        int screenW = sr.getScaledWidth();
        int screenH = sr.getScaledHeight();
        double maxDist = maxDistance.getValue();
        double maxDistSq = maxDist * maxDist;
        double extraY = heightValue.getValue();
        boolean selfAllowed = renderSelf.getValue() && mc.gameSettings.thirdPersonView != 0;

        List<ProjectedTag> tags = new ArrayList<ProjectedTag>();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            boolean isSelf = living == mc.thePlayer;
            if (isSelf) {
                if (!selfAllowed || !living.isEntityAlive() || mc.thePlayer.isSpectator() || living.isInvisible()) continue;
            } else {
                if (!TargetRules.canRender(living, true, false, false, true)) continue;
            }

            double distSq = mc.thePlayer.getDistanceSqToEntity(living);
            if (!isSelf && distSq > maxDistSq) continue;

            double ix = living.lastTickPosX + (living.posX - living.lastTickPosX) * capturedPartialTicks - camX;
            double iy = living.lastTickPosY + (living.posY - living.lastTickPosY) * capturedPartialTicks - camY;
            double iz = living.lastTickPosZ + (living.posZ - living.lastTickPosZ) * capturedPartialTicks - camZ;

            double hw = Math.max(0.25, living.width * 0.5);
            double sneakDrop = living.isSneaking() ? 0.18 : 0.0;
            double topY = iy + Math.max(0.4, living.height - sneakDrop) + extraY;

            double[] anchor = projectEntityAnchor(
                    ix - hw, iy, iz - hw,
                    ix + hw, topY, iz + hw,
                    mvMatrix, projMatrix, viewport, scaleFactor);
            if (anchor == null) continue;

            // Cull completely offscreen tags with generous margin for equipment tiles
            if (anchor[0] < -160 || anchor[0] > screenW + 160 || anchor[1] < -100 || anchor[1] > screenH + 100) {
                continue;
            }

            float dist = (float) Math.sqrt(Math.max(0.0, distSq));
            float userScale = scaleValue.getValue().floatValue();
            float tagScale = autoScale.getValue()
                    ? clamp(7.2f / Math.max(2.4f, dist), 0.62f, 1.08f) * userScale
                    : userScale;

            tags.add(new ProjectedTag(living, anchor[0], anchor[1], dist, distSq, tagScale));
        }

        if (tags.isEmpty()) return;

        // Keep nearest 48 tags in dense crowds, then sort far-to-near so closer tags draw in front
        if (tags.size() > 48) {
            tags.sort(Comparator.comparingDouble((ProjectedTag t) -> t.distSq));
            tags.subList(48, tags.size()).clear();
        }
        tags.sort(Comparator.comparingDouble((ProjectedTag t) -> t.distSq).reversed());

        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();

        List<EquipmentDraw> equipDraws = showItems.getValue() ? new ArrayList<EquipmentDraw>() : null;
        int equipStartIdx = Math.max(0, tags.size() - 20);
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        try (RenderState saved = RenderState.capture()) {
            RenderState.setupWorldEffect();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.loadIdentity();
            GlStateManager.ortho(0, sr.getScaledWidth_double(), sr.getScaledHeight_double(), 0, 1000, 3000);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.loadIdentity();
            GlStateManager.translate(0, 0, -2000);

            // Pass 1: Batched Vulkan SDF frosted glass plates, glow halos, badges, text, and equipment tile wells
            try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
                UiDrawList drawList = UiContext.activeList();
                for (int ti = 0; ti < tags.size(); ti++) {
                    ProjectedTag tag = tags.get(ti);
                    boolean allowEquip = equipDraws != null && ti >= equipStartIdx && tag.distance <= 36.0f;
                    renderTag2D(tag, s, font, drawList, allowEquip ? equipDraws : null);
                }
            }

            // Pass 2: Render 3D Minecraft item icons on top of flushed frosted equipment tile backgrounds
            if (equipDraws != null && !equipDraws.isEmpty()) {
                renderEquipmentItems(equipDraws);
            }
        }
    }

    private void renderTag2D(
            ProjectedTag tag, TonalScheme s, UiFont font, UiDrawList drawList, List<EquipmentDraw> equipDraws) {
        EntityLivingBase entity = tag.entity;
        float rawHp = Float.isFinite(entity.getHealth()) ? Math.max(0f, entity.getHealth()) : 0f;
        float maxHp = Float.isFinite(entity.getMaxHealth()) && entity.getMaxHealth() > 0f ? entity.getMaxHealth() : 20f;
        float absorption = safeAbsorption(entity);
        float hpFraction = clamp(rawHp / maxHp, 0f, 1f);
        int hpColor = MeowTheme.health(hpFraction);

        boolean higherThreat = false;
        String rankPrefix = "";
        if (entity instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) entity;
            if (entity != mc.thePlayer) {
                int myScore = getDefenseScore(mc.thePlayer);
                int targetScore = getDefenseScore(player);
                if (targetScore > myScore) {
                    higherThreat = true;
                }
            }
            if (showRank.getValue()) {
                ScorePlayerTeam team = safePlayerTeam(player);
                if (team != null && team.getColorPrefix() != null && !team.getColorPrefix().trim().isEmpty()) {
                    rankPrefix = team.getColorPrefix().trim();
                }
            }
        }

        String nameText = safeEntityName(entity);
        String hpText = showHealth.getValue() ? formatHp(rawHp) : null;
        String absText = (showHealth.getValue() && absorption >= 0.5f) ? ("+" + Math.round(absorption)) : null;

        int pingMs = -1;
        String pingText = null;
        if (showPing.getValue() && entity instanceof EntityPlayer) {
            pingMs = getPlayerPing((EntityPlayer) entity);
            if (pingMs >= 0) {
                pingText = pingMs + "ms";
            }
        }
        String distText = (showDistance.getValue() && entity != mc.thePlayer)
                ? (tag.distance < 10f
                        ? String.format(Locale.ROOT, "%.1fm", tag.distance)
                        : Math.round(tag.distance) + "m")
                : null;

        // Measure crisp segmented NeoRaven nameplate width
        double padX = 7.5;
        double gap = 4.5;
        double contentW = 0.0;
        boolean showDot = style.is("NeoRaven") || style.is("Meow");
        if (showDot) contentW += 6.5;

        int rankW = rankPrefix.isEmpty() ? 0 : font.getStringWidth(FontAtlas.TextStyle.CAPTION, rankPrefix);
        if (rankW > 0) contentW += rankW + gap;

        int threatW = higherThreat ? font.getStringWidth(FontAtlas.TextStyle.CAPTION, "!") + 6 : 0;
        if (threatW > 0) contentW += threatW + gap;

        int nameW = font.getStringWidth(FontAtlas.TextStyle.BODY, nameText);
        contentW += nameW;

        int hpW = hpText != null ? font.getStringWidth(FontAtlas.TextStyle.CAPTION, hpText) : 0;
        if (hpW > 0) contentW += gap + hpW;

        int absW = absText != null ? font.getStringWidth(FontAtlas.TextStyle.CAPTION, absText) : 0;
        if (absW > 0) contentW += 2.5 + absW;

        int pingW = pingText != null ? font.getStringWidth(FontAtlas.TextStyle.CAPTION, pingText) : 0;
        if (pingW > 0) contentW += gap + pingW;

        int distW = distText != null ? font.getStringWidth(FontAtlas.TextStyle.CAPTION, distText) : 0;
        if (distW > 0) contentW += gap + distW;

        double plateW = Math.max(38.0, contentW + padX * 2.0);
        double plateH = PLATE_HEIGHT;
        double plateX = -plateW * 0.5;
        double plateY = -plateH;

        String currentStyle = style.getValue();
        int alphaVal = Math.max(40, Math.min(255, opacity.getValue().intValue()));
        boolean useGlow = outlineGlow.getValue();
        int accentC1 = higherThreat ? s.error : s.primary;
        int accentC2 = higherThreat ? 0xFFFFB27D : s.secondary;

        if (drawList != null) {
            drawList.pushTransform((float) tag.anchorX, (float) tag.anchorY, tag.scale, tag.scale);
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate((float) tag.anchorX, (float) tag.anchorY, 0f);
        GlStateManager.scale(tag.scale, tag.scale, 1f);
        try {
            // Optional NeoRaven above-plate equipment strip (background wells drawn in Pass 1)
            if (equipDraws != null) {
                List<ItemStack> items = collectEquipment(entity);
                if (!items.isEmpty()) {
                    double stripW = items.size() * TILE_SIZE + (items.size() - 1) * TILE_GAP;
                    double startTileX = -stripW * 0.5;
                    double tileY = plateY - EQUIP_GAP - TILE_SIZE;
                    for (int i = 0; i < items.size(); i++) {
                        double tx = startTileX + i * (TILE_SIZE + TILE_GAP);
                        if (useGlow) {
                            MeowTheme.outlineGlowBackdrop(tx, tileY, TILE_SIZE, TILE_SIZE, 4.5, accentC1, accentC2, 0.55f);
                        }
                        if (frosted.getValue() && !currentStyle.equals("Clear") && !currentStyle.equals("Outline")) {
                            DrawUtil.drawBlur(tx, tileY, TILE_SIZE, TILE_SIZE, 4.5, 4.0, s.frostTint);
                        }
                        DrawUtil.drawRoundedRect(tx, tileY, TILE_SIZE, TILE_SIZE, 4.5,
                                TonalScheme.withAlpha(s.surfaceLow, Math.min(230, alphaVal)));
                        DrawUtil.drawRoundedOutline(tx, tileY, TILE_SIZE, TILE_SIZE, 4.5, 0.7,
                                useGlow ? TonalScheme.withAlpha(accentC1, 200) : TonalScheme.withAlpha(s.frostBorder, 175));
                        ItemStack stack = items.get(i);
                        if (stack.isItemStackDamageable() && stack.getMaxDamage() > 0) {
                            double durFrac = clamp(1.0 - stack.getItemDamage() / (double) stack.getMaxDamage(), 0.0, 1.0);
                            DrawUtil.drawRoundedRect(tx + 2.5, tileY + TILE_SIZE - 2.6, TILE_SIZE - 5.0, 1.4, 0.7,
                                    TonalScheme.withAlpha(s.surfaceHighest, 180));
                            DrawUtil.drawRoundedRect(tx + 2.5, tileY + TILE_SIZE - 2.6,
                                    Math.max(1.4, (TILE_SIZE - 5.0) * durFrac), 1.4, 0.7, MeowTheme.health(durFrac));
                        }
                        equipDraws.add(new EquipmentDraw(
                                stack,
                                tag.anchorX + tx * tag.scale,
                                tag.anchorY + tileY * tag.scale,
                                tag.scale));
                    }
                }
            }

            // Plate shell
            double radius = currentStyle.equals("NeoRaven") ? 7.5 : (currentStyle.equals("Meow") ? 6.0 : 2.5);
            if (useGlow && !currentStyle.equals("Clear")) {
                MeowTheme.outlineGlowBackdrop(plateX, plateY, plateW, plateH, radius, accentC1, accentC2, 0.9f);
            }

            if (currentStyle.equals("NeoRaven") || currentStyle.equals("Meow")) {
                DrawUtil.drawShadow(plateX, plateY, plateW, plateH, radius, 8.0, 0.5, 2.0,
                        TonalScheme.withAlpha(s.shadow, Math.min(185, alphaVal)));
                if (frosted.getValue()) {
                    DrawUtil.drawBlur(plateX, plateY, plateW, plateH, radius, 5.0, s.frostTint);
                }
                int topFill = currentStyle.equals("NeoRaven")
                        ? TonalScheme.withAlpha(s.surfaceLowest, alphaVal)
                        : TonalScheme.withAlpha(s.surfaceLow, alphaVal);
                int botFill = TonalScheme.withAlpha(s.surfaceDim, Math.min(248, alphaVal + 18));
                DrawUtil.roundedGradientVertical(plateX, plateY, plateW, plateH, radius, topFill, botFill);
                int borderCol = higherThreat
                        ? TonalScheme.withAlpha(s.error, 225)
                        : TonalScheme.withAlpha(s.frostBorder, 200);
                DrawUtil.drawRoundedOutline(plateX, plateY, plateW, plateH, radius, 0.85, borderCol);
                if (useGlow) {
                    MeowTheme.outlineGlowRim(plateX, plateY, plateW, plateH, radius, accentC1, accentC2, 0.9f);
                }

                // Bottom integrated gradient health bar
                double barX = plateX + 6.5;
                double barW = plateW - 13.0;
                double barY = plateY + plateH - 3.2;
                DrawUtil.drawRoundedRect(barX, barY, barW, 1.9, 0.95, TonalScheme.withAlpha(s.surfaceHighest, 185));
                if (hpFraction > 0.002f) {
                    DrawUtil.roundedGradient(barX, barY, Math.max(2.0, barW * hpFraction), 1.9, 0.95,
                            hpColor, DrawUtil.blend(hpColor, s.secondary, 0.35f));
                }
            } else if (currentStyle.equals("Skeet")) {
                DrawUtil.drawRoundedRect(plateX, plateY, plateW, plateH, 2.0, new Color(12, 11, 18, alphaVal).getRGB());
                DrawUtil.roundedGradient(plateX, plateY, plateW, 1.6, 0.8, accentC1, accentC2);
                DrawUtil.drawRoundedRect(plateX, plateY + plateH - 2.0, plateW, 2.0, 0.8, 0x800B0A10);
                DrawUtil.drawRoundedRect(plateX, plateY + plateH - 2.0, Math.max(2.0, plateW * hpFraction), 2.0, 0.8, hpColor);
                if (useGlow) {
                    MeowTheme.outlineGlowRim(plateX, plateY, plateW, plateH, 2.0, accentC1, accentC2, 0.85f);
                }
            } else if (currentStyle.equals("Outline")) {
                DrawUtil.drawRoundedOutline(plateX, plateY, plateW, plateH, 3.0, 1.0,
                        useGlow ? accentC1 : TonalScheme.withAlpha(s.frostBorder, 210));
                if (useGlow) {
                    MeowTheme.outlineGlowRim(plateX, plateY, plateW, plateH, 3.0, accentC1, accentC2, 0.9f);
                }
                DrawUtil.drawRoundedRect(plateX + 3.0, plateY + plateH - 2.4, Math.max(2.0, (plateW - 6.0) * hpFraction),
                        1.6, 0.8, hpColor);
            }

            // Segmented crisp text row (centered cleanly above the bottom HP bar)
            double cursorX = plateX + padX;
            double textAreaH = plateH - 3.5;
            float bodyY = font.centeredY(FontAtlas.TextStyle.BODY, (float) plateY, (float) textAreaH);
            float capY = font.centeredY(FontAtlas.TextStyle.CAPTION, (float) plateY, (float) textAreaH);

            if (showDot) {
                int dotCol = higherThreat ? s.error : (entity.isSneaking() ? s.warning : s.primary);
                double dotCy = plateY + textAreaH * 0.5;
                DrawUtil.drawCircle(cursorX + 1.8, dotCy, 3.2, TonalScheme.withAlpha(dotCol, 55));
                DrawUtil.drawCircle(cursorX + 1.8, dotCy, 1.8, dotCol);
                cursorX += 6.5;
            }

            if (threatW > 0) {
                DrawUtil.drawRoundedRect(cursorX, plateY + 3.0, threatW, 9.5, 3.0, TonalScheme.withAlpha(s.error, 58));
                font.drawString(FontAtlas.TextStyle.CAPTION, "!", (float) (cursorX + 3.0), capY, s.error);
                cursorX += threatW + gap;
            }

            if (rankW > 0) {
                font.drawStringWithShadow(FontAtlas.TextStyle.CAPTION, rankPrefix, (float) cursorX, capY, s.secondary);
                cursorX += rankW + gap;
            }

            int nameColor = entity.isSneaking() ? 0xFFFFD38C : s.onSurface;
            font.drawStringWithShadow(FontAtlas.TextStyle.BODY, nameText, (float) cursorX, bodyY, nameColor);
            cursorX += nameW;

            if (hpW > 0) {
                cursorX += gap;
                font.drawStringWithShadow(FontAtlas.TextStyle.CAPTION, hpText, (float) cursorX, capY, hpColor);
                cursorX += hpW;
            }
            if (absW > 0) {
                cursorX += 2.5;
                font.drawStringWithShadow(FontAtlas.TextStyle.CAPTION, absText, (float) cursorX, capY, 0xFFF5D491);
                cursorX += absW;
            }
            if (pingW > 0) {
                cursorX += gap;
                int pingCol = pingMs < 80 ? s.success : (pingMs < 160 ? s.warning : s.error);
                font.drawString(FontAtlas.TextStyle.CAPTION, pingText, (float) cursorX, capY, pingCol);
                cursorX += pingW;
            }
            if (distW > 0) {
                cursorX += gap;
                font.drawString(FontAtlas.TextStyle.CAPTION, distText, (float) cursorX, capY, s.onSurfaceVariant);
            }
        } finally {
            GlStateManager.popMatrix();
            if (drawList != null) {
                drawList.popTransform();
            }
        }
    }

    private void renderEquipmentItems(List<EquipmentDraw> equipDraws) {
        try (RenderState saved = RenderState.capture()) {
            RenderHelper.enableGUIStandardItemLighting();
            GlStateManager.enableDepth();
            GlStateManager.enableRescaleNormal();
            for (EquipmentDraw eq : equipDraws) {
                float itemScale = eq.scale * (13.0f / 16.0f);
                float pad = (float) ((TILE_SIZE * eq.scale - 16.0f * itemScale) * 0.5);
                GlStateManager.pushMatrix();
                GlStateManager.translate((float) eq.screenX + pad, (float) eq.screenY + pad - 0.6f * eq.scale, 0f);
                GlStateManager.scale(itemScale, itemScale, 1f);
                mc.getRenderItem().renderItemAndEffectIntoGUI(eq.stack, 0, 0);
                GlStateManager.popMatrix();
            }
            GlStateManager.disableRescaleNormal();
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableDepth();
        }
    }

    /**
     * Projects an entity's 3D camera-relative bounding box using all 8 corners + top-center point
     * into 2D GUI coordinates, returning {@code {anchorX, anchorY, projectedWidth}} where
     * {@code anchorY} sits strictly above the highest projected point of the entity's head,
     * or {@code null} when the entity is behind the camera.
     */
    public static double[] projectEntityAnchor(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            float[] mv, float[] proj, int[] vp, int scaleFactor) {
        if (mv == null || proj == null || vp == null || mv.length < 16 || proj.length < 16 || vp.length < 4) {
            return null;
        }
        int sf = Math.max(1, scaleFactor);
        double minSX = Double.POSITIVE_INFINITY;
        double maxSX = Double.NEGATIVE_INFINITY;
        double minSY = Double.POSITIVE_INFINITY;
        int valid = 0;

        for (int i = 0; i < 8; i++) {
            double cx = (i & 1) == 0 ? minX : maxX;
            double cy = (i & 2) == 0 ? minY : maxY;
            double cz = (i & 4) == 0 ? minZ : maxZ;
            double[] pt = projectPoint(cx, cy, cz, mv, proj, vp, sf);
            if (pt != null) {
                if (pt[0] < minSX) minSX = pt[0];
                if (pt[0] > maxSX) maxSX = pt[0];
                if (pt[1] < minSY) minSY = pt[1];
                valid++;
            }
        }

        double[] headCenter = projectPoint((minX + maxX) * 0.5, maxY, (minZ + maxZ) * 0.5, mv, proj, vp, sf);
        if (headCenter == null && valid == 0) {
            return null;
        }
        double anchorX = headCenter != null ? headCenter[0] : (minSX + maxSX) * 0.5;
        double topY = headCenter != null ? Math.min(minSY, headCenter[1]) : minSY;
        double projW = valid >= 2 ? Math.max(0.0, maxSX - minSX) : 0.0;
        return new double[]{anchorX, topY - HEAD_GAP_PX, projW};
    }

    /** Column-major OpenGL 4x4 projection with eye-space front-of-camera guard ({@code eyeZ < -0.05}). */
    public static double[] projectPoint(
            double wx, double wy, double wz,
            float[] mv, float[] proj, int[] vp, int scaleFactor) {
        double ex = mv[0] * wx + mv[4] * wy + mv[8] * wz + mv[12];
        double ey = mv[1] * wx + mv[5] * wy + mv[9] * wz + mv[13];
        double ez = mv[2] * wx + mv[6] * wy + mv[10] * wz + mv[14];
        double ew = mv[3] * wx + mv[7] * wy + mv[11] * wz + mv[15];
        if (ez >= -0.05) return null;

        double cx = proj[0] * ex + proj[4] * ey + proj[8] * ez + proj[12] * ew;
        double cy = proj[1] * ex + proj[5] * ey + proj[9] * ez + proj[13] * ew;
        double cz = proj[2] * ex + proj[6] * ey + proj[10] * ez + proj[14] * ew;
        double cw = proj[3] * ex + proj[7] * ey + proj[11] * ez + proj[15] * ew;
        if (cw <= 1e-5) return null;

        double ndcX = cx / cw;
        double ndcY = cy / cw;
        double ndcZ = cz / cw;
        if (ndcZ < -1.0 || ndcZ > 1.0) return null;

        double winX = vp[0] + (ndcX * 0.5 + 0.5) * vp[2];
        double winY = vp[1] + (ndcY * 0.5 + 0.5) * vp[3];
        double guiX = winX / scaleFactor;
        double guiY = (vp[1] + vp[3] - winY) / scaleFactor;
        return new double[]{guiX, guiY};
    }

    private static List<ItemStack> collectEquipment(EntityLivingBase entity) {
        List<ItemStack> items = new ArrayList<ItemStack>(5);
        try {
            for (int slot = 4; slot >= 1; slot--) {
                ItemStack armor = entity.getEquipmentInSlot(slot);
                if (armor != null) items.add(armor);
            }
            ItemStack held = entity.getHeldItem();
            if (held != null) items.add(held);
        } catch (RuntimeException ignored) {
        }
        return items;
    }

    private int getPlayerPing(EntityPlayer player) {
        if (mc == null || player == null) return -1;
        try {
            NetHandlerPlayClient net = mc.getNetHandler();
            if (net == null || player.getUniqueID() == null) return -1;
            NetworkPlayerInfo info = net.getPlayerInfo(player.getUniqueID());
            return info == null ? -1 : Math.max(0, info.getResponseTime());
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    private int getDefenseScore(EntityPlayer player) {
        if (player == null) return 0;
        try {
            int score = player.getTotalArmorValue();
            if (player.inventory != null && player.inventory.armorInventory != null) {
                for (ItemStack stack : player.inventory.armorInventory) {
                    if (stack != null) {
                        score += EnchantmentHelper.getEnchantmentLevel(0, stack);
                    }
                }
            }
            return score;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static ScorePlayerTeam safePlayerTeam(EntityPlayer player) {
        if (player == null) return null;
        try {
            net.minecraft.scoreboard.Team t = player.getTeam();
            return t instanceof ScorePlayerTeam ? (ScorePlayerTeam) t : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeEntityName(EntityLivingBase entity) {
        if (entity == null) return "";
        try {
            net.minecraft.util.IChatComponent display = entity.getDisplayName();
            if (display != null) {
                String text = display.getFormattedText();
                if (text != null && !text.isEmpty()) return text;
            }
        } catch (RuntimeException ignored) {
        }
        try {
            String n = entity.getName();
            if (n != null && !n.isEmpty()) return n;
        } catch (RuntimeException ignored) {
        }
        return entity.getClass().getSimpleName();
    }

    private static float safeAbsorption(EntityLivingBase entity) {
        try {
            float a = entity.getAbsorptionAmount();
            return Float.isFinite(a) ? Math.max(0f, a) : 0f;
        } catch (RuntimeException ignored) {
            return 0f;
        }
    }

    private static String formatHp(float hp) {
        int rounded = Math.round(hp * 10f);
        if (rounded % 10 == 0) {
            return (rounded / 10) + "hp";
        }
        return String.format(Locale.ROOT, "%.1fhp", hp);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static final class ProjectedTag {
        final EntityLivingBase entity;
        final double anchorX;
        final double anchorY;
        final float distance;
        final double distSq;
        final float scale;

        ProjectedTag(EntityLivingBase entity, double anchorX, double anchorY, float distance, double distSq, float scale) {
            this.entity = entity;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.distance = distance;
            this.distSq = distSq;
            this.scale = scale;
        }
    }

    private static final class EquipmentDraw {
        final ItemStack stack;
        final double screenX;
        final double screenY;
        final float scale;

        EquipmentDraw(ItemStack stack, double screenX, double screenY, float scale) {
            this.stack = stack;
            this.screenX = screenX;
            this.screenY = screenY;
            this.scale = scale;
        }
    }
}
