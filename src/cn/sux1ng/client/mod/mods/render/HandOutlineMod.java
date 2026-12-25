package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ColorValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.item.ItemStack;

import java.awt.Color;

/**
 * Native Vulkan Silhouette Outline Glow for the first-person vanilla arm/hand, held items,
 * and (optionally) custom 3D melee weapons (CS2 Knife &amp; VALORANT Knife).
 *
 * <p>Captures the exact first-person silhouette into VkEngine's lazy offscreen mask buffer and
 * composites a crisp neon edge rim + silky Dual-Kawase aurora halo without altering the
 * underlying arm/weapon texture crispness.</p>
 */
public final class HandOutlineMod extends Mod {
    private static final long START_NANOS = System.nanoTime();

    public final ModeValue style = new ModeValue("Style", "Outline", new String[]{"Outline", "SkyGlass", "AuroraFill"});
    public final BooleanValue themeColor = new BooleanValue("ThemeColor", true);
    public final ColorValue primaryColor = new ColorValue("Color", new Color(246, 168, 204))
            .setVisibility(() -> !themeColor.getValue());
    public final ColorValue secondaryColor = new ColorValue("SecondColor", new Color(156, 200, 255))
            .setVisibility(() -> !themeColor.getValue());
    public final BooleanValue auroraFlow = new BooleanValue("AuroraFlow", true);
    public final NumberValue outlineWidth = new NumberValue("OutlineWidth", 2.2, 0.8, 6.0, 0.2);
    public final NumberValue glowRadius = new NumberValue("GlowRadius", 1.6, 0.5, 3.5, 0.1);
    public final NumberValue glowStrength = new NumberValue("GlowStrength", 1.15, 0.2, 2.0, 0.05);
    public final NumberValue innerFill = new NumberValue("InnerFill", 0.35, 0.0, 0.95, 0.05)
            .setVisibility(() -> !style.is("Outline"));
    public final BooleanValue includeKarambit = new BooleanValue("IncludeKarambit", true);

    public HandOutlineMod() {
        super("HandOutline", Category.RENDER);
        addValues(style, themeColor, primaryColor, secondaryColor, auroraFlow,
                outlineWidth, glowRadius, glowStrength, innerFill, includeKarambit);
    }

    /**
     * Hooked from {@code EntityRenderer.renderHand} immediately after {@code itemRenderer.renderItemInFirstPerson}.
     * Renders silhouette outline glow when {@link HandOutlineMod}, {@link Cs2KnifeMod#outlineGlow},
     * or {@link ValorantKnifeMod#outlineGlow} is active.
     */
    public static void renderFirstPersonGlow(ItemRenderer itemRenderer, float partialTicks) {
        if (itemRenderer == null || MeowClient.modManager == null) return;
        VkEngine vk = VkEngine.get();
        if (!vk.isReady() || vk.isSilhouetteMaskActive()) return;

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null) return;

        ItemStack held = mc.thePlayer.getHeldItem();
        ValorantKnifeMod valKnife = ValorantKnifeMod.getInstance();
        boolean valActive = valKnife != null && valKnife.isEnable() && valKnife.matchesItem(held);
        boolean valOwnGlow = valActive && valKnife.outlineGlow.getValue();

        Cs2KnifeMod cs2Knife = Cs2KnifeMod.getInstance();
        boolean cs2Active = !valActive && cs2Knife != null && cs2Knife.isEnable() && cs2Knife.matchesItem(held);
        boolean cs2OwnGlow = cs2Active && cs2Knife.outlineGlow.getValue();

        boolean customKnifeActive = valActive || cs2Active;

        HandOutlineMod handMod = MeowClient.modManager.getByClass(HandOutlineMod.class);
        boolean handGlow = handMod != null && handMod.isEnable() && (!customKnifeActive || handMod.includeKarambit.getValue());

        if (!valOwnGlow && !cs2OwnGlow && !handGlow) {
            return;
        }

        // Resolve colors & parameters (weapon's own OutlineGlow settings take priority when enabled)
        TonalScheme scheme = MeowTheme.scheme();
        int c1;
        int c2;
        float widthPx;
        float radius;
        float strength;
        float fill;
        boolean aurora;

        if (valOwnGlow) {
            boolean useTheme = valKnife.glowTheme.getValue();
            c1 = useTheme ? scheme.primary : valKnife.glowColor.getColor().getRGB();
            c2 = useTheme ? scheme.secondary : cn.sux1ng.client.util.DrawUtil.blend(c1, 0xFFFFFFFF, 0.35f);
            widthPx = valKnife.glowWidth.getValue().floatValue();
            radius = 1.65f;
            strength = valKnife.glowStrength.getValue().floatValue();
            fill = handGlow ? resolveFillParam(handMod) : 0f;
            aurora = valKnife.auroraFlow.getValue();
        } else if (cs2OwnGlow) {
            boolean useTheme = cs2Knife.glowTheme.getValue();
            c1 = useTheme ? scheme.primary : cs2Knife.glowColor.getColor().getRGB();
            c2 = useTheme ? scheme.secondary : cn.sux1ng.client.util.DrawUtil.blend(c1, 0xFFFFFFFF, 0.35f);
            widthPx = cs2Knife.glowWidth.getValue().floatValue();
            radius = 1.65f;
            strength = cs2Knife.glowStrength.getValue().floatValue();
            fill = handGlow ? resolveFillParam(handMod) : 0f;
            aurora = cs2Knife.auroraFlow.getValue();
        } else {
            boolean useTheme = handMod.themeColor.getValue();
            c1 = useTheme ? scheme.primary : handMod.primaryColor.getColor().getRGB();
            c2 = useTheme ? scheme.secondary : handMod.secondaryColor.getColor().getRGB();
            widthPx = handMod.outlineWidth.getValue().floatValue();
            radius = handMod.glowRadius.getValue().floatValue();
            strength = handMod.glowStrength.getValue().floatValue();
            fill = resolveFillParam(handMod);
            aurora = handMod.auroraFlow.getValue();
        }

        float r1 = ((c1 >> 16) & 255) / 255f;
        float g1 = ((c1 >> 8) & 255) / 255f;
        float b1 = (c1 & 255) / 255f;
        float r2 = ((c2 >> 16) & 255) / 255f;
        float g2 = ((c2 >> 8) & 255) / 255f;
        float b2 = (c2 & 255) / 255f;
        float timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);

        try (RenderState saved = RenderState.capture()) {
            if (!vk.beginSilhouetteMask(r1, g1, b1, true)) {
                return;
            }
            try {
                GlStateManager.enableDepth();
                GlStateManager.depthMask(true);
                GlStateManager.depthFunc(515); // GL_LEQUAL
                GlStateManager.enableAlpha();
                GlStateManager.alphaFunc(516, 0.1f);
                itemRenderer.renderItemInFirstPerson(partialTicks);
            } finally {
                vk.endSilhouetteMask();
            }
            vk.compositeSilhouetteGlow(widthPx, radius, strength, fill, aurora, r2, g2, b2, timeSec);
        }
    }

    private static float resolveFillParam(HandOutlineMod handMod) {
        if (handMod == null || handMod.style.is("Outline")) return 0f;
        float amt = Math.max(0.05f, Math.min(0.95f, handMod.innerFill.getValue().floatValue()));
        // Encode SkyGlass mirror-sky reflection mode as [2.05 .. 2.95] for GLOW_OUTLINE_FRAG
        return handMod.style.is("SkyGlass") ? (2.0f + amt) : amt;
    }
}
