package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.gui.HudEditorScreen;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import com.google.common.base.Predicate;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.EnumChatFormatting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Frosted-glass rounded Scoreboard card integrated with {@link HudLayout} for drag & scale,
 * preserving full Minecraft formatting codes while optionally hiding red sidebar numbers.
 */
public final class ScoreboardHUDMod extends Mod {
    public final BooleanValue frosted = new BooleanValue("Frosted", true);
    public final BooleanValue hideNumbers = new BooleanValue("HideNumbers", true);
    public final BooleanValue outlineGlow = new BooleanValue("OutlineGlow", false);
    public final NumberValue rounded = new NumberValue("Rounded", 9.0, 4.0, 14.0, 0.5);

    private static final float PAD_X = 9.0f;
    private static final float PAD_Y = 7.0f;
    private static final float ROW_H = 10.5f;
    private static final float HEADER_GAP = 5.0f;

    private float lastCardW = 122.0f;
    private float lastCardH = 84.0f;

    public ScoreboardHUDMod() {
        super("ScoreboardHUD", Category.HUD);
        addValues(frosted, hideNumbers, outlineGlow, rounded);
        setEnable(true);
    }

    public static ScoreboardHUDMod get() {
        return MeowClient.modManager == null ? null : MeowClient.modManager.getByClass(ScoreboardHUDMod.class);
    }

    public static boolean isActive() {
        ScoreboardHUDMod mod = get();
        return mod != null && mod.isEnable();
    }

    public float contentWidth() {
        return Math.max(96.0f, lastCardW);
    }

    public float contentHeight() {
        return Math.max(54.0f, lastCardH);
    }

    public HudLayout.Bounds defaultBounds(int screenWidth, int screenHeight) {
        float w = contentWidth();
        float h = contentHeight();
        return new HudLayout.Bounds(Math.max(6.0f, screenWidth - w - 8.0f),
                Math.max(12.0f, screenHeight * 0.5f - h * 0.5f), w, h);
    }

    /**
     * Renders a live Minecraft sidebar {@link ScoreObjective} through {@link HudLayout}.
     * Called from {@link net.minecraft.client.gui.GuiIngame#renderScoreboard(ScoreObjective, ScaledResolution)}.
     */
    public boolean renderObjective(ScoreObjective objective, ScaledResolution sr) {
        if (!isEnable() || objective == null || sr == null) return false;
        Scoreboard scoreboard = objective.getScoreboard();
        Collection<Score> raw = scoreboard.getSortedScores(objective);
        List<Score> filtered = Lists.newArrayList(Iterables.filter(raw, new Predicate<Score>() {
            public boolean apply(Score score) {
                return score.getPlayerName() != null && !score.getPlayerName().startsWith("#");
            }
        }));
        if (filtered.size() > 15) {
            filtered = Lists.newArrayList(Iterables.skip(filtered, filtered.size() - 15));
        }

        // Vanilla stores sidebar scores lowest-first (bottom-up); reverse so highest is top-down
        List<String> leftRows = new ArrayList<>(filtered.size());
        List<String> rightScores = new ArrayList<>(filtered.size());
        for (int i = filtered.size() - 1; i >= 0; i--) {
            Score score = filtered.get(i);
            ScorePlayerTeam team = scoreboard.getPlayersTeam(score.getPlayerName());
            leftRows.add(ScorePlayerTeam.formatPlayerName(team, score.getPlayerName()));
            rightScores.add(EnumChatFormatting.RED + String.valueOf(score.getScorePoints()));
        }

        String title = objective.getDisplayName();
        measureCard(title, leftRows, rightScores);

        HudLayout.Bounds original = defaultBounds(sr.getScaledWidth(), sr.getScaledHeight());
        HudLayout.Bounds target = HudLayout.transform(getName(), original, sr.getScaledWidth(), sr.getScaledHeight());
        float scale = HudLayout.scale(getName());
        float tx = target.x - original.x * scale;
        float ty = target.y - original.y * scale;
        float[] prevTransform = UiContext.setBaseTransform(tx, ty, scale, scale);
        try (RenderState state = RenderState.capture()) {
            GlStateManager.translate(tx, ty, 0.0f);
            GlStateManager.scale(scale, scale, 1.0f);
            renderCard(original.x, original.y, title, leftRows, rightScores);
        } finally {
            UiContext.restoreBaseTransform(prevTransform);
        }
        return true;
    }

    /**
     * Renders a sample preview card inside {@link HudEditorScreen} (and offscreen GPU visual tests).
     */
    @Override
    public void draw() {
        if (mc != null && !(mc.currentScreen instanceof HudEditorScreen)) {
            return;
        }
        int sw = 640, sh = 360;
        if (mc != null && mc.displayWidth > 0 && mc.displayHeight > 0) {
            ScaledResolution sr = new ScaledResolution(mc);
            sw = sr.getScaledWidth();
            sh = sr.getScaledHeight();
        }
        renderSample(sw, sh);
    }

    public void renderSample(float screenWidth, float screenHeight) {
        String title = "§d§lSKYWARS";
        List<String> rows = new ArrayList<>();
        rows.add("§712/18/26  §8m42A");
        rows.add("§fMap: §aSakura");
        rows.add("§fPlayers: §b12/12");
        rows.add("§fKills: §e6");
        rows.add("§fMode: §dInsane");
        rows.add("§dwww.meowclient.gg");
        List<String> nums = new ArrayList<>();
        for (int i = rows.size(); i >= 1; i--) {
            nums.add("§c" + i);
        }
        measureCard(title, rows, nums);
        HudLayout.Bounds b = defaultBounds(Math.round(screenWidth), Math.round(screenHeight));
        renderCard(b.x, b.y, title, rows, nums);
    }

    public void renderCard(float x, float y, String title, List<String> rows, List<String> scores) {
        if (rows == null) rows = Collections.emptyList();
        if (scores == null) scores = Collections.emptyList();
        measureCard(title, rows, scores);

        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        float w = lastCardW;
        float h = lastCardH;
        double rad = rounded.getValue();

        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            if (outlineGlow.getValue()) {
                MeowTheme.outlineGlowBackdrop(x, y, w, h, rad, s.primary, s.secondary, 0.95f);
            }

            DrawUtil.drawShadow(x, y, w, h, rad, 13.0, 1.2, 4.0, s.shadow);
            if (frosted.getValue()) {
                int blurTint = MeowTheme.withAlpha(s.frostTint, s.dark ? 148 : 178);
                DrawUtil.drawBlur(x, y, w, h, rad, 7.5, blurTint);
                DrawUtil.roundedGradientVertical(x, y, w, h, rad,
                        MeowTheme.withAlpha(s.surfaceLow, s.dark ? 44 : 62),
                        MeowTheme.withAlpha(s.surfaceDim, s.dark ? 68 : 48));
            } else {
                DrawUtil.roundedGradientVertical(x, y, w, h, rad,
                        MeowTheme.withAlpha(s.surfaceLow, s.dark ? 215 : 234),
                        MeowTheme.withAlpha(s.surfaceDim, s.dark ? 230 : 242));
            }
            DrawUtil.drawRoundedOutline(x, y, w, h, rad, 1.0, s.frostBorder);
            DrawUtil.drawRoundedOutline(x + 0.8, y + 0.8, w - 1.6, h - 1.6,
                    Math.max(1.0, rad - 0.8), 0.6, s.frostHighlight);
            if (outlineGlow.getValue()) {
                MeowTheme.outlineGlowRim(x, y, w, h, rad, s.primary, s.secondary, 0.95f);
            }

            // Centered title + glowing gradient underline separator
            float headerY = y + PAD_Y;
            String safeTitle = title == null ? "" : title;
            font.drawString(FontAtlas.TextStyle.BODY, safeTitle, x + w * 0.5f, headerY, s.onSurface, true, FontAtlas.ALIGN_CENTER);

            float divY = headerY + ROW_H + 1.5f;
            DrawUtil.roundedGradient(x + PAD_X, divY, w - PAD_X * 2.0f, 1.2, 0.6,
                    MeowTheme.withAlpha(s.primary, 200), MeowTheme.withAlpha(s.secondary, 180));

            boolean showNums = !hideNumbers.getValue();
            float rowY = divY + HEADER_GAP;
            for (int i = 0; i < rows.size(); i++) {
                String line = rows.get(i);
                if (line != null && !line.isEmpty()) {
                    font.drawString(FontAtlas.TextStyle.BODY, line, x + PAD_X, rowY, s.onSurface, true, FontAtlas.ALIGN_LEFT);
                }
                if (showNums && i < scores.size()) {
                    String num = scores.get(i);
                    if (num != null && !num.isEmpty()) {
                        font.drawString(FontAtlas.TextStyle.BODY, num, x + w - PAD_X, rowY, 0xFFFF7A96, true, FontAtlas.ALIGN_RIGHT);
                    }
                }
                rowY += ROW_H;
            }
        }
    }

    private void measureCard(String title, List<String> rows, List<String> scores) {
        UiFont font = UiFont.get();
        float maxW = font.getStringWidth(FontAtlas.TextStyle.BODY, title == null ? "" : title) + 6.0f;
        boolean showNums = !hideNumbers.getValue();
        for (int i = 0; i < rows.size(); i++) {
            float rw = font.getStringWidth(FontAtlas.TextStyle.BODY, rows.get(i));
            if (showNums && i < scores.size()) {
                rw += 10.0f + font.getStringWidth(FontAtlas.TextStyle.BODY, scores.get(i));
            }
            if (rw > maxW) maxW = rw;
        }
        lastCardW = Math.max(94.0f, maxW + PAD_X * 2.0f);
        lastCardH = PAD_Y * 2.0f + ROW_H + 1.5f + HEADER_GAP + Math.max(1, rows.size()) * ROW_H;
    }
}
