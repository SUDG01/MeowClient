package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;
import org.lwjgl.LWJGLException;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.glfw.GLFWVulkan;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.concurrent.locks.LockSupport;

/**
 * Pure GLFW + Vulkan Display implementation replacing LWJGL 2's WGL/OpenGL Display.
 * Creates a GLFW_NO_API window and hands rendering directly to {@link VkEngine}.
 */
public final class Display {
    static {
        org.lwjgl.system.Configuration.STACK_SIZE.set(256);
    }

    private static long window = 0L;
    private static boolean created = false;
    private static boolean resizable = true;
    private static boolean fullscreen = false;
    private static boolean vsync = false;
    private static boolean active = true;
    private static boolean resized = false;
    private static boolean vkResizePending = false;
    private static String title = "MeowClient";
    private static DisplayMode displayMode = new DisplayMode(1280, 720);
    private static DisplayMode desktopMode;
    private static int width = 1280;
    private static int height = 720;
    private static int winWidth = 1280;
    private static int winHeight = 720;
    private static int windowedX = 100, windowedY = 100, windowedW = 1280, windowedH = 720;
    private static ByteBuffer[] pendingIcons;
    private static long lastSyncNanos = 0L;
    private static boolean glfwInited = false;

    private Display() {}

    private static void ensureGlfw() throws LWJGLException {
        if (glfwInited) return;
        GLFWErrorCallback.createPrint(System.err).set();
        if (!GLFW.glfwInit()) {
            throw new LWJGLException("Failed to initialize GLFW");
        }
        if (!GLFWVulkan.glfwVulkanSupported()) {
            throw new LWJGLException("Vulkan is not supported on this system");
        }
        glfwInited = true;
        long mon = GLFW.glfwGetPrimaryMonitor();
        if (mon != 0L) {
            GLFWVidMode vm = GLFW.glfwGetVideoMode(mon);
            if (vm != null) {
                desktopMode = new DisplayMode(vm.width(), vm.height(),
                        vm.redBits() + vm.greenBits() + vm.blueBits(), vm.refreshRate(), true);
            }
        }
        if (desktopMode == null) {
            desktopMode = new DisplayMode(1920, 1080, 32, 60, true);
        }
    }

    public static long getWindowHandle() {
        return window;
    }

    public static void create() throws LWJGLException {
        create(new PixelFormat());
    }

    public static void create(PixelFormat pixelFormat) throws LWJGLException {
        if (created) return;
        ensureGlfw();

        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
        GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE, resizable ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_TRUE);

        int reqW = Math.max(320, displayMode.getWidth());
        int reqH = Math.max(240, displayMode.getHeight());
        long monitor = fullscreen ? GLFW.glfwGetPrimaryMonitor() : 0L;

        window = GLFW.glfwCreateWindow(reqW, reqH, title, monitor, 0L);
        if (window == 0L) {
            throw new LWJGLException("Failed to create GLFW Vulkan window");
        }

        if (!fullscreen && desktopMode != null) {
            windowedX = Math.max(0, (desktopMode.getWidth() - reqW) / 2);
            windowedY = Math.max(24, (desktopMode.getHeight() - reqH) / 2);
            windowedW = reqW;
            windowedH = reqH;
            GLFW.glfwSetWindowPos(window, windowedX, windowedY);
        }

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer pw = stack.mallocInt(1);
            IntBuffer ph = stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(window, pw, ph);
            width = Math.max(1, pw.get(0));
            height = Math.max(1, ph.get(0));
            GLFW.glfwGetWindowSize(window, pw, ph);
            winWidth = Math.max(1, pw.get(0));
            winHeight = Math.max(1, ph.get(0));
        }

        GLFW.glfwSetWindowSizeCallback(window, (win, w, h) -> {
            if (w > 0 && h > 0) {
                winWidth = w;
                winHeight = h;
            }
        });
        GLFW.glfwSetFramebufferSizeCallback(window, (win, w, h) -> {
            if (w > 0 && h > 0) {
                if (width != w || height != h) {
                    width = w;
                    height = h;
                    resized = true;
                    vkResizePending = true;
                }
            }
        });
        GLFW.glfwSetWindowFocusCallback(window, (win, focused) -> active = focused);

        applyPendingIcons();
        Keyboard.attachGlfwWindow(window);
        Mouse.attachGlfwWindow(window);

        VkEngine.get().initWindowed(window, width, height, vsync);
        created = true;
        active = true;
        resized = (width != reqW || height != reqH);
        vkResizePending = false;
    }

    public static void update() {
        update(true);
    }

    public static void update(boolean processMessages) {
        if (!created) return;
        VkEngine.get().present();
        if (processMessages) {
            processMessages();
        }
        if (vkResizePending && width > 0 && height > 0) {
            vkResizePending = false;
            VkEngine.get().resize(width, height);
        }
    }

    public static void processMessages() {
        if (!created) return;
        GLFW.glfwPollEvents();
    }

    public static void sync(int fps) {
        if (fps <= 0) return;
        long frameNanos = 1_000_000_000L / fps;
        long now = System.nanoTime();
        if (lastSyncNanos == 0L) {
            lastSyncNanos = now;
            return;
        }
        long target = lastSyncNanos + frameNanos;
        long remaining = target - now;
        while (remaining > 1_500_000L) {
            LockSupport.parkNanos(remaining - 1_000_000L);
            remaining = target - System.nanoTime();
        }
        while (System.nanoTime() < target) {
            Thread.yield();
        }
        lastSyncNanos = Math.max(target, System.nanoTime() - frameNanos);
    }

    public static void setTitle(String newTitle) {
        title = newTitle != null ? newTitle : "";
        if (window != 0L) {
            GLFW.glfwSetWindowTitle(window, title);
        }
    }

    public static String getTitle() {
        return title;
    }

    public static void setResizable(boolean r) {
        resizable = r;
        if (window != 0L) {
            GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_RESIZABLE, r ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        }
    }

    public static void setDisplayMode(DisplayMode mode) {
        if (mode == null) return;
        displayMode = mode;
        if (window != 0L && !fullscreen) {
            GLFW.glfwSetWindowSize(window, mode.getWidth(), mode.getHeight());
        }
    }

    public static DisplayMode getDisplayMode() {
        return displayMode;
    }

    public static DisplayMode getDesktopDisplayMode() {
        try {
            ensureGlfw();
        } catch (LWJGLException ignored) {
        }
        return desktopMode != null ? desktopMode : new DisplayMode(1920, 1080, 32, 60, true);
    }

    public static DisplayMode[] getAvailableDisplayModes() throws LWJGLException {
        ensureGlfw();
        long mon = GLFW.glfwGetPrimaryMonitor();
        if (mon == 0L) return new DisplayMode[]{getDesktopDisplayMode()};
        GLFWVidMode.Buffer modes = GLFW.glfwGetVideoModes(mon);
        if (modes == null || modes.limit() == 0) return new DisplayMode[]{getDesktopDisplayMode()};
        DisplayMode[] out = new DisplayMode[modes.limit()];
        for (int i = 0; i < modes.limit(); i++) {
            GLFWVidMode vm = modes.get(i);
            out[i] = new DisplayMode(vm.width(), vm.height(),
                    vm.redBits() + vm.greenBits() + vm.blueBits(), vm.refreshRate(), true);
        }
        return out;
    }

    public static void setFullscreen(boolean fs) throws LWJGLException {
        if (fullscreen == fs) return;
        fullscreen = fs;
        if (window == 0L) return;
        if (fs) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer px = stack.mallocInt(1), py = stack.mallocInt(1);
                IntBuffer pw = stack.mallocInt(1), ph = stack.mallocInt(1);
                GLFW.glfwGetWindowPos(window, px, py);
                GLFW.glfwGetWindowSize(window, pw, ph);
                windowedX = px.get(0);
                windowedY = py.get(0);
                windowedW = Math.max(320, pw.get(0));
                windowedH = Math.max(240, ph.get(0));
            }
            long mon = GLFW.glfwGetPrimaryMonitor();
            GLFWVidMode vm = mon != 0L ? GLFW.glfwGetVideoMode(mon) : null;
            int fw = vm != null ? vm.width() : displayMode.getWidth();
            int fh = vm != null ? vm.height() : displayMode.getHeight();
            int rate = vm != null ? vm.refreshRate() : GLFW.GLFW_DONT_CARE;
            GLFW.glfwSetWindowMonitor(window, mon, 0, 0, fw, fh, rate);
        } else {
            GLFW.glfwSetWindowMonitor(window, 0L, windowedX, windowedY, windowedW, windowedH, GLFW.GLFW_DONT_CARE);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer pw = stack.mallocInt(1);
            IntBuffer ph = stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(window, pw, ph);
            if (pw.get(0) > 0 && ph.get(0) > 0) {
                width = pw.get(0);
                height = ph.get(0);
            }
            GLFW.glfwGetWindowSize(window, pw, ph);
            if (pw.get(0) > 0 && ph.get(0) > 0) {
                winWidth = pw.get(0);
                winHeight = ph.get(0);
            }
        }
        active = GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE;
        resized = true;
        vkResizePending = true;
    }

    public static boolean isFullscreen() { return fullscreen; }

    public static void setVSyncEnabled(boolean sync) {
        vsync = sync;
        if (created && VkEngine.get().isReady()) {
            VkEngine.get().setVsync(sync);
        }
    }

    public static int setIcon(ByteBuffer[] icons) {
        pendingIcons = icons;
        if (window != 0L) applyPendingIcons();
        return icons != null ? icons.length : 0;
    }

    private static void applyPendingIcons() {
        if (window == 0L || pendingIcons == null || pendingIcons.length == 0) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GLFWImage.Buffer imgs = GLFWImage.calloc(pendingIcons.length, stack);
            int valid = 0;
            for (ByteBuffer buf : pendingIcons) {
                if (buf == null) continue;
                int dim = (int) Math.round(Math.sqrt(buf.remaining() / 4.0));
                if (dim > 0 && dim * dim * 4 == buf.remaining()) {
                    imgs.get(valid).width(dim).height(dim).pixels(buf);
                    valid++;
                }
            }
            if (valid > 0) {
                imgs.limit(valid);
                GLFW.glfwSetWindowIcon(window, imgs);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isCreated() { return created; }
    public static boolean isActive() {
        if (window != 0L) {
            return GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE;
        }
        return active;
    }
    public static boolean isVisible() { return created && window != 0L && GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_ICONIFIED) == GLFW.GLFW_FALSE; }
    public static boolean isCloseRequested() { return window != 0L && GLFW.glfwWindowShouldClose(window); }
    public static int getWidth() { return width; }
    public static int getHeight() { return height; }
    public static int getWindowWidth() { return winWidth; }
    public static int getWindowHeight() { return winHeight; }
    public static boolean wasResized() {
        boolean r = resized;
        resized = false;
        return r;
    }

    public static void destroy() {
        if (!created) return;
        created = false;
        Keyboard.detach();
        Mouse.detach();
        VkEngine.get().shutdown();
        if (window != 0L) {
            GLFW.glfwDestroyWindow(window);
            window = 0L;
        }
        if (glfwInited) {
            GLFW.glfwTerminate();
            glfwInited = false;
        }
    }
}
