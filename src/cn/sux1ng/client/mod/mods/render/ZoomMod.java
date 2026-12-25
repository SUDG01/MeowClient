package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.events.EventRender2D;
import cn.sux1ng.client.events.EventSubscription;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.util.DrawUtil;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.input.Keyboard;

import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Smooth, frame-rate-independent linear FOV zoom on both activation and release,
 * accompanied by a subtle cinematic edge vignette driven by live zoom progress.
 */
public class ZoomMod extends Mod {
    // 缩放 FOV（越小越放大）
    public NumberValue zoomFOV = new NumberValue("ZoomFOV", 30.0, 5.0, 80.0, 1.0);
    // 线性过渡速率（越大动画越快）
    public NumberValue smoothSpeed = new NumberValue("Smoothness", 0.08, 0.01, 0.5, 0.01);
    // 缩放时屏幕边缘微暗角
    public BooleanValue vignette = new BooleanValue("Vignette", true);
    // 缩放时启用电影级平滑相机
    public BooleanValue smoothCamera = new BooleanValue("SmoothCamera", true);

    private final LongSupplier nanoClock;
    private float oldFov;
    private boolean oldSmooth;
    private boolean hasSavedState;
    private boolean zoomingOut;
    private long lastFrameNanos;
    private EventSubscription closeSubscription;

    public ZoomMod() {
        this(System::nanoTime);
    }

    public ZoomMod(LongSupplier nanoClock) {
        super("Zoom", Category.RENDER);
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        setKey(Keyboard.KEY_C);
        addValues(zoomFOV, smoothSpeed, vignette, smoothCamera);
    }

    /** Returns true if ZoomMod owns the given keycode or is actively zooming/closing. */
    public boolean ownsKey(int keyCode) {
        return isEnable() || isClosingAnimationActive() || (keyCode != 0 && getKey() == keyCode);
    }

    @Override
    public void enable() {
        cancelCloseAnimation();
        if (mc != null && mc.gameSettings != null) {
            if (!hasSavedState) {
                oldFov = mc.gameSettings.fovSetting;
                // If OptiFine zoom was somehow active first, recover the pre-zoom smoothCamera state!
                if (net.minecraft.src.Config.zoomMode) {
                    oldSmooth = net.minecraft.src.Config.zoomSmoothCamera;
                    net.minecraft.src.Config.zoomMode = false;
                } else {
                    oldSmooth = mc.gameSettings.smoothCamera;
                }
                hasSavedState = true;
            }
            if (smoothCamera.getValue()) {
                mc.gameSettings.smoothCamera = true;
            }
        }
        zoomingOut = false;
        lastFrameNanos = nanoClock.getAsLong();
        super.enable();
    }

    @Override
    public void disable() {
        super.disable();
        if (!hasSavedState || mc == null || mc.gameSettings == null) {
            finishCloseAnimation();
            return;
        }
        // Restore camera sensitivity & clear smooth-camera inertia IMMEDIATELY on release!
        mc.gameSettings.smoothCamera = oldSmooth;
        if (mc.entityRenderer != null) {
            mc.entityRenderer.resetSmoothCamera();
        }
        zoomingOut = true;
        lastFrameNanos = nanoClock.getAsLong();
        cancelCloseAnimation();
        // Keep animating linearly back to oldFov after ZoomMod unregisters its @EventTarget.
        closeSubscription = EventManager.subscribe(EventRender2D.class, this::onCloseRender2D);
    }

    @EventTarget
    public void onRender2D(EventRender2D event) {
        if (!hasSavedState || mc == null || mc.gameSettings == null) return;
        mc.gameSettings.smoothCamera = smoothCamera.getValue() || oldSmooth;
        stepLinearTowards(zoomFOV.getValue().floatValue());
        drawVignette();
    }

    private void onCloseRender2D(EventRender2D event) {
        if (!zoomingOut || !hasSavedState || mc == null || mc.gameSettings == null) {
            finishCloseAnimation();
            return;
        }
        if (mc.theWorld == null) {
            mc.gameSettings.fovSetting = oldFov;
            mc.gameSettings.smoothCamera = oldSmooth;
            if (mc.entityRenderer != null) mc.entityRenderer.resetSmoothCamera();
            finishCloseAnimation();
            return;
        }
        if (stepLinearTowards(oldFov)) {
            mc.gameSettings.fovSetting = oldFov;
            mc.gameSettings.smoothCamera = oldSmooth;
            if (mc.entityRenderer != null) mc.entityRenderer.resetSmoothCamera();
            finishCloseAnimation();
        } else {
            drawVignette();
        }
    }

    private void drawVignette() {
        if (!vignette.getValue() || mc == null || mc.currentScreen != null || mc.displayWidth <= 0 || mc.displayHeight <= 0) return;
        float span = Math.abs(oldFov - zoomFOV.getValue().floatValue());
        if (span < 1.0f) return;
        float progress = Math.max(0f, Math.min(1f, Math.abs(oldFov - mc.gameSettings.fovSetting) / span));
        if (progress <= 0.01f) return;

        ScaledResolution sr = new ScaledResolution(mc);
        double w = sr.getScaledWidth_double();
        double h = sr.getScaledHeight_double();
        int edgeAlpha = Math.round(progress * 105f);
        int edge = (edgeAlpha << 24) | 0x06040A;
        int clear = 0x0006040A;
        double bandH = h * 0.22;
        double bandW = w * 0.16;
        DrawUtil.drawGradientVertical(0, 0, w, bandH, edge, clear);
        DrawUtil.drawGradientVertical(0, h - bandH, w, bandH, clear, edge);
        DrawUtil.drawGradientHorizontal(0, 0, bandW, h, edge, clear);
        DrawUtil.drawGradientHorizontal(w - bandW, 0, bandW, h, clear, edge);
    }

    /** Advances FOV linearly at a constant frame-rate-independent speed. Returns true once target is reached. */
    private boolean stepLinearTowards(float targetFov) {
        long now = nanoClock.getAsLong();
        double dt = lastFrameNanos == 0L
                ? (1.0 / 60.0)
                : Math.max(0.0, Math.min(0.1, (now - lastFrameNanos) / 1_000_000_000.0));
        lastFrameNanos = now;

        float current = mc.gameSettings.fovSetting;
        float diff = targetFov - current;
        if (Math.abs(diff) <= 0.001f) {
            mc.gameSettings.fovSetting = targetFov;
            return true;
        }
        float span = Math.max(15.0f, Math.abs(oldFov - zoomFOV.getValue().floatValue()));
        float ratePerSecond = span * Math.max(0.4f, smoothSpeed.getValue().floatValue() * 42.0f);
        float maxStep = (float) (ratePerSecond * dt);
        if (maxStep <= 0.0f) return false;
        if (Math.abs(diff) <= maxStep) {
            mc.gameSettings.fovSetting = targetFov;
            return true;
        }
        mc.gameSettings.fovSetting = current + Math.signum(diff) * maxStep;
        return false;
    }

    private void cancelCloseAnimation() {
        if (closeSubscription != null) {
            closeSubscription.unsubscribe();
            closeSubscription = null;
        }
    }

    private void finishCloseAnimation() {
        cancelCloseAnimation();
        zoomingOut = false;
        hasSavedState = false;
    }

    public boolean isClosingAnimationActive() {
        return zoomingOut && closeSubscription != null && closeSubscription.isActive();
    }
}
