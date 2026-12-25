package cn.sux1ng.client.gui;

import cn.sux1ng.client.mod.mods.render.YsmMod;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiViewport;
import cn.sux1ng.client.render.ysm.YsmPackManager;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.ui.UiFont;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.util.RenderState;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Interactive frosted-glass YSM Studio Browser featuring:
 * <ul>
 *   <li>Left column: installed YSM pack list, open {@code MeowClient/ysm/} folder, reload packs</li>
 *   <li>Center stage: live interactive 3D Vulkan rotating character preview with mouse-drag orbit & texture pills</li>
 *   <li>Right column: live emote animation tester + one-click play in-game / open radial wheel</li>
 * </ul>
 */
public final class YsmBrowserScreen extends GuiScreen {
    private static final int PANEL_W = 540;
    private static final int PANEL_H = 316;

    private final GuiScreen parent;
    private List<YsmPackManager.YsmPack> packs = new ArrayList<>();
    private int selectedPackIdx = 0;
    private int previewTexIdx = 0;
    private String previewClip = "idle";
    private float orbitYaw = 24.0f;
    private float orbitPitch = 6.0f;
    private boolean draggingStage = false;
    private int dragStartX, dragStartY;
    private float dragStartYaw, dragStartPitch;
    private long previewStartNanos = System.nanoTime();
    private long lastFrameNanos = System.nanoTime();

    public YsmBrowserScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        refreshPackList();
    }

    private void refreshPackList() {
        YsmPackManager.get().ensureLoaded();
        packs = YsmPackManager.get().listPacks();
        YsmMod mod = YsmMod.getInstance();
        String activeId = mod != null ? mod.model.getValue() : YsmPackManager.BUILTIN_ID;
        selectedPackIdx = 0;
        for (int i = 0; i < packs.size(); i++) {
            if (packs.get(i).id.equalsIgnoreCase(activeId)) {
                selectedPackIdx = i;
                break;
            }
        }
        previewTexIdx = mod != null ? mod.textureIndex.getValue().intValue() : 0;
        previewStartNanos = System.nanoTime();
    }

    public YsmPackManager.YsmPack currentPack() {
        if (packs.isEmpty()) refreshPackList();
        if (packs.isEmpty()) return null;
        selectedPackIdx = Math.max(0, Math.min(packs.size() - 1, selectedPackIdx));
        return packs.get(selectedPackIdx);
    }

    public void setPreviewClip(String clip) {
        this.previewClip = (clip == null || clip.isEmpty()) ? "idle" : clip;
        this.previewStartNanos = System.nanoTime();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        int fbW = mc != null ? Math.max(1, mc.displayWidth) : Math.max(1, this.width);
        int fbH = mc != null ? Math.max(1, mc.displayHeight) : Math.max(1, this.height);
        renderStudio(this.width, this.height, fbW, fbH, mouseX, mouseY);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    /** Standalone studio renderer callable from both Minecraft GUI and RTX 4060 GPU visual tests. */
    public void renderStudio(int screenW, int screenH, int fbW, int fbH, int mouseX, int mouseY) {
        YsmPackManager.YsmPack pack = currentPack();
        long now = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastFrameNanos) * 1.0e-9f));
        lastFrameNanos = now;
        if (draggingStage) {
            orbitYaw = dragStartYaw + (mouseX - dragStartX) * 1.15f;
            orbitPitch = Math.max(-28.0f, Math.min(28.0f, dragStartPitch + (mouseY - dragStartY) * 0.45f));
        } else {
            orbitYaw = (orbitYaw + dt * 26.0f) % 360.0f;
        }

        int pw = Math.min(PANEL_W, screenW - 24);
        int ph = Math.min(PANEL_H, screenH - 24);
        int px = (screenW - pw) / 2;
        int py = (screenH - ph) / 2;

        int leftW = 152;
        int rightW = 148;
        int stageX = px + leftW + 14;
        int stageY = py + 52;
        int stageW = Math.max(120, pw - leftW - rightW - 28);
        int stageH = ph - 98;

        TonalScheme s = MeowTheme.scheme();
        UiFont font = UiFont.get();
        boolean zh = ClientLanguage.isChinese();
        List<String> emotes = pack != null ? pack.listEmoteNames() : new ArrayList<>();

        // 1. Frosted-glass studio shell & controls
        float uiScale = Math.max(1.0f, fbW / (float) Math.max(1, screenW));
        try (UiContext.Scope ignored = UiContext.begin(new UiViewport(screenW, screenH, fbW, fbH, uiScale))) {
            MeowTheme.clickGuiBackdrop(screenW, screenH);
            MeowTheme.clickGuiGlass(px, py, pw, ph, 14.0);

            // Header bar
            font.drawString(FontAtlas.TextStyle.TITLE, zh ? "YSM / MMD 3D 模型工作室" : "YSM / MMD 3D Model Studio",
                    px + 16, py + 11, s.onSurface, true, FontAtlas.ALIGN_LEFT);
            String kindTag = (pack != null && pack.isMmd()) ? "[MMD] " : "[YSM] ";
            String sub = pack != null
                    ? (kindTag + pack.displayName + "  ·  " + pack.boneCount() + (zh ? " 骨骼" : " bones")
                    + "  ·  " + emotes.size() + (zh ? " 动作" : " emotes"))
                    : "YSM / MMD";
            font.drawString(FontAtlas.TextStyle.CAPTION, sub, px + 16, py + 28, s.onSurfaceVariant);

            // Top-right Close / Back button
            boolean closeHov = hit(mouseX, mouseY, px + pw - 66, py + 12, 52, 22);
            DrawUtil.drawRoundedRect(px + pw - 66, py + 12, 52, 22, 8.0,
                    closeHov ? s.primaryContainer : MeowTheme.glassSurface(s.surface, 130, 175));
            DrawUtil.drawRoundedOutline(px + pw - 66, py + 12, 52, 22, 8.0, 0.85,
                    closeHov ? s.primary : s.frostBorder);
            font.drawString(FontAtlas.TextStyle.BODY, zh ? "返回" : "Back",
                    px + pw - 40, font.centeredY(py + 12, 22),
                    closeHov ? s.onPrimaryContainer : s.onSurface, false, FontAtlas.ALIGN_CENTER);

            // Left column: Model packs
            int lx = px + 12;
            int ly = py + 54;
            font.drawString(FontAtlas.TextStyle.CAPTION, zh ? "已加载模型" : "MODELS", lx + 4, ly - 11, s.onSurfaceVariant);
            for (int i = 0; i < packs.size() && i < 7; i++) {
                YsmPackManager.YsmPack p = packs.get(i);
                int ry = ly + i * 30;
                boolean sel = (i == selectedPackIdx);
                boolean hov = hit(mouseX, mouseY, lx, ry, leftW - 6, 26);
                int bg = sel ? MeowTheme.withAlpha(s.primaryContainer, 210)
                        : (hov ? MeowTheme.glassSurface(s.surfaceHigh, 150, 195) : MeowTheme.glassSurface(s.surface, 108, 155));
                DrawUtil.drawRoundedRect(lx, ry, leftW - 6, 26, 8.0, bg);
                DrawUtil.drawRoundedOutline(lx, ry, leftW - 6, 26, 8.0, sel ? 1.15 : 0.75,
                        sel ? s.primary : s.frostBorder);
                String prefix = p.isMmd() ? "[MMD] " : "";
                font.drawString(FontAtlas.TextStyle.BODY,
                        font.trimStringToWidth(FontAtlas.TextStyle.BODY, prefix + p.displayName, leftW - 22),
                        lx + 8, ry + 4.5f, sel ? s.onPrimaryContainer : s.onSurface, true, FontAtlas.ALIGN_LEFT);
                String meta = p.textures.size() + (zh ? " 贴图 · " : " tex · ") + p.listEmoteNames().size() + (zh ? " 动作" : " emotes");
                font.drawString(FontAtlas.TextStyle.CAPTION, meta, lx + 8, ry + 15.5f,
                        sel ? MeowTheme.withAlpha(s.onPrimaryContainer, 200) : s.onSurfaceVariant);
            }

            // Left footer buttons: Open folder + Reload
            int botY = py + ph - 34;
            boolean dirHov = hit(mouseX, mouseY, lx, botY, 84, 22);
            boolean relHov = hit(mouseX, mouseY, lx + 88, botY, 58, 22);
            drawPillButton(lx, botY, 84, 22, zh ? "打开目录" : "Folder", dirHov, false, s, font);
            drawPillButton(lx + 88, botY, 58, 22, zh ? "重载" : "Reload", relHov, false, s, font);

            // Center 3D Preview Stage backdrop
            DrawUtil.roundedGradientVertical(stageX, stageY, stageW, stageH, 12.0,
                    MeowTheme.withAlpha(s.surfaceLowest, s.dark ? 158 : 115),
                    MeowTheme.withAlpha(s.surfaceDim, s.dark ? 185 : 138));
            DrawUtil.drawRoundedOutline(stageX, stageY, stageW, stageH, 12.0, 0.95, s.frostBorder);
            // Soft pedestal glow disc on stage floor
            DrawUtil.drawBloom(stageX + stageW * 0.5 - 42, stageY + stageH - 26, 84, 14, 7, 10,
                    MeowTheme.withAlpha(s.primary, 95));
            DrawUtil.drawRoundedRect(stageX + stageW * 0.5 - 38, stageY + stageH - 20, 76, 6, 3,
                    MeowTheme.withAlpha(s.primary, 130));
            font.drawString(FontAtlas.TextStyle.CAPTION,
                    zh ? "按住左键拖拽 360° 旋转预览" : "Drag to orbit 360°",
                    stageX + stageW * 0.5f, stageY + 6.5f, MeowTheme.withAlpha(s.onSurfaceVariant, 195),
                    false, FontAtlas.ALIGN_CENTER);

            // Stage footer: Texture pills (for YSM multi-texture packs) + Apply button
            int texCount = (pack == null || pack.isMmd()) ? 0 : Math.min(5, pack.textures.size());
            for (int t = 0; t < texCount; t++) {
                int tx = stageX + t * 26;
                boolean tSel = (t == (previewTexIdx % Math.max(1, pack.textures.size())));
                boolean tHov = hit(mouseX, mouseY, tx, botY, 22, 22);
                drawPillButton(tx, botY, 22, 22, "T" + (t + 1), tHov, tSel, s, font);
            }
            int applyW = 78;
            int applyX = stageX + stageW - applyW;
            boolean applyHov = hit(mouseX, mouseY, applyX, botY, applyW, 22);
            drawPillButton(applyX, botY, applyW, 22, zh ? "应用模型" : "Use Model", applyHov, true, s, font);

            // Right column: Emote list (Idle + discovered emotes / VMD poses)
            int rx = px + pw - rightW - 6;
            int ry0 = py + 54;
            font.drawString(FontAtlas.TextStyle.CAPTION, zh ? "动作预览与播放" : "EMOTES", rx + 4, ry0 - 11, s.onSurfaceVariant);

            List<String> previewChoices = new ArrayList<>();
            previewChoices.add("idle");
            previewChoices.addAll(emotes);
            for (int i = 0; i < previewChoices.size() && i < 8; i++) {
                String clip = previewChoices.get(i);
                int ey = ry0 + i * 26;
                boolean sel = clip.equalsIgnoreCase(previewClip);
                boolean hov = hit(mouseX, mouseY, rx, ey, rightW - 6, 22);
                String label = "idle".equals(clip) ? (zh ? "默认待机" : "Idle") : YsmMod.emoteDisplayName(pack, clip);
                drawPillButton(rx, ey, rightW - 6, 22, label, hov, sel, s, font);
            }

            // Right footer: Play active preview emote in-game + open wheel
            boolean playHov = hit(mouseX, mouseY, rx, botY, rightW - 6, 22);
            drawPillButton(rx, botY, rightW - 6, 22, zh ? "游戏内播放此动作" : "Play Emote In-Game", playHov, false, s, font);
        }

        // 2. Render live 3D rotating YSM character inside the center stage sub-viewport!
        if (pack != null) {
            YsmMod mod = YsmMod.getInstance();
            YsmMod renderer = mod != null ? mod : new YsmMod();
            float animSec = (now - previewStartNanos) * 1.0e-9f;
            render3DCharacterInStage(renderer, pack, previewClip, previewTexIdx, animSec,
                    stageX, stageY, stageW, stageH, screenW, screenH, fbW, fbH);
        }
    }

    private void render3DCharacterInStage(YsmMod renderer, YsmPackManager.YsmPack pack, String clipName, int texIdx,
                                          float animSec, int stageX, int stageY, int stageW, int stageH,
                                          int screenW, int screenH, int fbW, int fbH) {
        float sx = fbW / (float) Math.max(1, screenW);
        float sy = fbH / (float) Math.max(1, screenH);
        int vx = Math.max(0, Math.round(stageX * sx));
        int vw = Math.max(16, Math.round(stageW * sx));
        int vh = Math.max(16, Math.round(stageH * sy));
        int vy = Math.max(0, fbH - Math.round((stageY + stageH) * sy));

        try (RenderState ignored = RenderState.capture()) {
            GL11.glViewport(vx, vy, vw, vh);
            GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.pushMatrix();
            GlStateManager.loadIdentity();
            Project.gluPerspective(34.0f, vw / (float) Math.max(1, vh), 0.1f, 40.0f);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.pushMatrix();
            GlStateManager.loadIdentity();

            // Auto-fit preview scale so taller YSM models (e.g. 38px anime models) & MMD models never crop
            float fitScale = 0.96f;
            if (!pack.isMmd() && pack.mainModel != null) {
                float hBlocks = Math.max(1.2f, (pack.mainModel.maxY - Math.min(0f, pack.mainModel.minY)) / 16.0f);
                fitScale = Math.min(0.98f, 1.98f / hBlocks);
            }
            GlStateManager.translate(0.0f, -1.02f, -4.65f);
            GlStateManager.rotate(orbitPitch, 1.0f, 0.0f, 0.0f);
            renderer.renderPackWithClip(pack, clipName, texIdx, animSec, orbitYaw, fitScale);

            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GL11.glViewport(0, 0, fbW, fbH);
        }
    }

    private static void drawPillButton(int x, int y, int w, int h, String label, boolean hover, boolean selected,
                                       TonalScheme s, UiFont font) {
        int bg = selected ? MeowTheme.withAlpha(s.primary, 215)
                : (hover ? MeowTheme.withAlpha(s.primaryContainer, 200) : MeowTheme.glassSurface(s.surface, 125, 175));
        int fg = selected ? s.onPrimary : (hover ? s.onPrimaryContainer : s.onSurface);
        DrawUtil.drawRoundedRect(x, y, w, h, 7.5, bg);
        DrawUtil.drawRoundedOutline(x, y, w, h, 7.5, selected || hover ? 1.05 : 0.75,
                selected ? s.primary : (hover ? s.primary : s.frostBorder));
        font.drawString(FontAtlas.TextStyle.CAPTION,
                font.trimStringToWidth(FontAtlas.TextStyle.CAPTION, label, Math.max(8, w - 8)),
                x + w * 0.5f, font.centeredY(FontAtlas.TextStyle.CAPTION, y, h), fg, selected, FontAtlas.ALIGN_CENTER);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton != 0) {
            super.mouseClicked(mouseX, mouseY, mouseButton);
            return;
        }
        int pw = Math.min(PANEL_W, this.width - 24);
        int ph = Math.min(PANEL_H, this.height - 24);
        int px = (this.width - pw) / 2;
        int py = (this.height - ph) / 2;
        int leftW = 152;
        int rightW = 148;
        int stageX = px + leftW + 14;
        int stageY = py + 52;
        int stageW = Math.max(120, pw - leftW - rightW - 28);
        int stageH = ph - 98;
        int lx = px + 12;
        int rx = px + pw - rightW - 6;
        int botY = py + ph - 34;

        // Back button
        if (hit(mouseX, mouseY, px + pw - 66, py + 12, 52, 22)) {
            mc.displayGuiScreen(parent);
            return;
        }
        // Drag 3D stage
        if (hit(mouseX, mouseY, stageX, stageY, stageW, stageH)) {
            draggingStage = true;
            dragStartX = mouseX;
            dragStartY = mouseY;
            dragStartYaw = orbitYaw;
            dragStartPitch = orbitPitch;
            return;
        }
        // Pack selection
        for (int i = 0; i < packs.size() && i < 7; i++) {
            if (hit(mouseX, mouseY, lx, py + 54 + i * 30, leftW - 6, 26)) {
                selectedPackIdx = i;
                previewTexIdx = 0;
                previewClip = "idle";
                previewStartNanos = System.nanoTime();
                return;
            }
        }
        // Open YSM folder
        if (hit(mouseX, mouseY, lx, botY, 84, 22)) {
            openFolder(YsmPackManager.get().getYsmDir());
            return;
        }
        // Reload packs
        if (hit(mouseX, mouseY, lx + 88, botY, 58, 22)) {
            YsmMod mod = YsmMod.getInstance();
            if (mod != null) mod.reloadPacks();
            else YsmPackManager.get().reload();
            refreshPackList();
            return;
        }
        // Texture variant pills
        YsmPackManager.YsmPack pack = currentPack();
        int texCount = (pack == null || pack.isMmd()) ? 0 : Math.min(5, pack.textures.size());
        for (int t = 0; t < texCount; t++) {
            if (hit(mouseX, mouseY, stageX + t * 26, botY, 22, 22)) {
                previewTexIdx = t;
                return;
            }
        }
        // Apply model
        int applyW = 78;
        if (pack != null && hit(mouseX, mouseY, stageX + stageW - applyW, botY, applyW, 22)) {
            YsmMod mod = YsmMod.getInstance();
            if (mod != null) {
                mod.model.setValue(pack.id);
                mod.textureIndex.setValue((double) previewTexIdx);
                if (!mod.isEnable()) mod.setEnable(true);
            }
            return;
        }
        // Right emote preview list
        List<String> previewChoices = new ArrayList<>();
        previewChoices.add("idle");
        if (pack != null) previewChoices.addAll(pack.listEmoteNames());
        for (int i = 0; i < previewChoices.size() && i < 8; i++) {
            if (hit(mouseX, mouseY, rx, py + 54 + i * 26, rightW - 6, 22)) {
                setPreviewClip(previewChoices.get(i));
                return;
            }
        }
        // Play selected preview emote in-game
        if (hit(mouseX, mouseY, rx, botY, rightW - 6, 22)) {
            YsmMod mod = YsmMod.getInstance();
            if (mod != null && pack != null) {
                mod.model.setValue(pack.id);
                mod.textureIndex.setValue((double) previewTexIdx);
                if (!mod.isEnable()) mod.setEnable(true);
                if (!"idle".equalsIgnoreCase(previewClip)) {
                    mod.playEmote(previewClip);
                } else {
                    mod.stopEmote();
                }
            }
            mc.displayGuiScreen(null);
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingStage = false;
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static void openFolder(File dir) {
        if (dir == null) return;
        if (!dir.exists()) dir.mkdirs();
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir);
            }
        } catch (Throwable ignored) {
        }
    }
}
