package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.resources.I18n;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** NeoRaven Onyx frosted PotionHUD showing active potion effects, amplifiers, and duration progress. */
public final class PotionHUDMod extends Mod {
    public final NumberValue x = new NumberValue("X", 10.0, 0.0, 1000.0, 1.0);
    public final NumberValue y = new NumberValue("Y", 160.0, 0.0, 1000.0, 1.0);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);

    private static final float CARD_W = 118f;
    private static final float ROW_H = 22f;
    private static final float ROW_GAP = 4f;

    public PotionHUDMod() {
        super("PotionHUD", Category.HUD);
        addValues(x, y, outlineGlow);
    }

    public float contentWidth() {
        return CARD_W;
    }

    public float contentHeight() {
        int count = activeEffects().size();
        if (count == 0) return ROW_H;
        return count * ROW_H + Math.max(0, count - 1) * ROW_GAP;
    }

    private List<PotionEffect> activeEffects() {
        List<PotionEffect> out = new ArrayList<>();
        if (mc == null || mc.thePlayer == null) return out;
        Collection<PotionEffect> active;
        try {
            active = mc.thePlayer.getActivePotionEffects();
        } catch (NullPointerException ignored) {
            return out;
        }
        if (active != null) out.addAll(active);
        out.sort(Comparator.comparingInt(PotionEffect::getDuration).reversed());
        return out;
    }

    @Override
    public void draw() {
        if (mc == null || mc.thePlayer == null) return;
        List<PotionEffect> effects = activeEffects();
        if (effects.isEmpty()) return;

        float bx = x.getValue().floatValue();
        float by = y.getValue().floatValue();
        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();

        for (int i = 0; i < effects.size(); i++) {
            PotionEffect eff = effects.get(i);
            Potion potion = Potion.potionTypes[eff.getPotionID()];
            if (potion == null) continue;
            float ry = by + i * (ROW_H + ROW_GAP);

            String name = I18n.format(potion.getName());
            if (eff.getAmplifier() > 0) {
                name += " " + roman(eff.getAmplifier() + 1);
            }
            String dur = Potion.getDurationString(eff);
            int accent = 0xFF000000 | potion.getLiquidColor();
            double frac = Math.max(0.0, Math.min(1.0, eff.getDuration() / 1200.0));

            MeowTheme.glassPanel(bx, ry, CARD_W, ROW_H, 7, outlineGlow.getValue(), accent, s.secondary, 0.85f);
            DrawUtil.drawCircle(bx + 8.5, ry + ROW_H * 0.5 - 1.5, 2.8, accent);

            int durW = font.getStringWidth(FontAtlas.TextStyle.CAPTION, dur);
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, name, (int) (CARD_W - durW - 22)),
                    bx + 15f, ry + 4.5f, s.onSurface);
            font.drawString(FontAtlas.TextStyle.CAPTION, dur, bx + CARD_W - durW - 7f, ry + 4.5f,
                    eff.getDuration() <= 100 ? s.error : s.onSurfaceVariant);

            DrawUtil.drawRoundedRect(bx + 7f, ry + ROW_H - 4.2f, CARD_W - 14f, 2.0, 1.0, s.surfaceHighest);
            if (frac > 0.001) {
                DrawUtil.roundedGradient(bx + 7f, ry + ROW_H - 4.2f, Math.max(2.0, (CARD_W - 14f) * frac),
                        2.0, 1.0, accent, DrawUtil.blend(accent, s.secondary, 0.35f));
            }
        }
    }

    private static String roman(int level) {
        switch (level) {
            case 2: return "II";
            case 3: return "III";
            case 4: return "IV";
            case 5: return "V";
            default: return String.valueOf(level);
        }
    }
}
