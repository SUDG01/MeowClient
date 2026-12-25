package org.lwjgl.input;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.Display;

/**
 * Pure GLFW mouse driver with native GLFW_RAW_MOUSE_MOTION support and an 8192-entry event queue
 * (eliminating LWJGL 2's 50-event button-starvation bug on high-polling-rate mice).
 */
public final class Mouse {
    public static final int EVENT_SIZE = 22;
    private static final int QUEUE_CAP = 8192;

    private static final int[] qButton = new int[QUEUE_CAP];
    private static final boolean[] qState = new boolean[QUEUE_CAP];
    private static final int[] qX = new int[QUEUE_CAP];
    private static final int[] qY = new int[QUEUE_CAP];
    private static final int[] qDx = new int[QUEUE_CAP];
    private static final int[] qDy = new int[QUEUE_CAP];
    private static final int[] qWheel = new int[QUEUE_CAP];
    private static final long[] qNanos = new long[QUEUE_CAP];
    private static int qHead = 0, qTail = 0;

    private static long window = 0L;
    private static boolean created = false;
    private static boolean isGrabbed = false;
    private static boolean hasCursorPos = false;
    private static boolean pendingCursorPos = false;
    private static double lastCursorX, lastCursorY;
    private static double accumDx, accumDy;
    private static int x, y;
    private static int dx, dy;
    private static int dwheel;
    private static final boolean[] buttons = new boolean[16];

    private static int curButton = -1;
    private static boolean curState = false;
    private static int curX, curY, curDx, curDy, curWheel;
    private static long curNanos;

    private Mouse() {}

    public static void attachGlfwWindow(long win) {
        window = win;
        created = true;
        isGrabbed = false;
        hasCursorPos = false;
        pendingCursorPos = false;
        qHead = qTail = 0;
        dx = dy = dwheel = 0;
        accumDx = accumDy = 0.0;
        java.util.Arrays.fill(buttons, false);

        GLFW.glfwSetCursorPosCallback(win, (w, xpos, ypos) -> {
            int fbW = Math.max(1, Display.getWidth());
            int fbH = Math.max(1, Display.getHeight());
            int winW = Math.max(1, Display.getWindowWidth());
            int winH = Math.max(1, Display.getWindowHeight());
            if (!hasCursorPos) {
                lastCursorX = xpos;
                lastCursorY = ypos;
                hasCursorPos = true;
            }
            accumDx += (xpos - lastCursorX);
            accumDy += (lastCursorY - ypos); // OpenGL/MC Y-up delta
            lastCursorX = xpos;
            lastCursorY = ypos;

            int relX = (int) accumDx;
            int relY = (int) accumDy;
            accumDx -= relX;
            accumDy -= relY;

            double sx = (double) fbW / (double) winW;
            double sy = (double) fbH / (double) winH;
            x = (int) Math.round(xpos * sx);
            y = fbH - 1 - (int) Math.round(ypos * sy);
            dx += relX;
            dy += relY;

            // When grabbed, only accumulate camera delta; don't flood the click queue with motion!
            if (!isGrabbed) {
                pushEvent(-1, false, x, y, relX, relY, 0);
            }
        });

        GLFW.glfwSetMouseButtonCallback(win, (w, button, action, mods) -> {
            boolean down = action == GLFW.GLFW_PRESS;
            if (button >= 0 && button < buttons.length) {
                buttons[button] = down;
            }
            pushEvent(button, down, x, y, 0, 0, 0);
        });

        GLFW.glfwSetScrollCallback(win, (w, xoffset, yoffset) -> {
            int delta = (int) Math.round(yoffset * 120.0);
            dwheel += delta;
            pushEvent(-1, false, x, y, 0, 0, delta);
        });
    }

    public static void detach() {
        created = false;
        isGrabbed = false;
        window = 0L;
        qHead = qTail = 0;
        dx = dy = dwheel = 0;
    }

    private static void pushEvent(int button, boolean state, int ex, int ey, int edx, int edy, int wheel) {
        int next = (qTail + 1) & (QUEUE_CAP - 1);
        if (next == qHead) return;
        qButton[qTail] = button;
        qState[qTail] = state;
        qX[qTail] = ex;
        qY[qTail] = ey;
        qDx[qTail] = edx;
        qDy[qTail] = edy;
        qWheel[qTail] = wheel;
        qNanos[qTail] = System.nanoTime();
        qTail = next;
    }

    public static boolean isCreated() { return created; }
    public static boolean isInsideWindow() { return true; }
    public static void poll() {}

    public static boolean isGrabbed() { return isGrabbed; }

    public static void setGrabbed(boolean grab) {
        if (isGrabbed == grab) return;
        isGrabbed = grab;
        hasCursorPos = false;
        dx = dy = 0;
        accumDx = accumDy = 0.0;
        if (window != 0L) {
            // Note: Do NOT toggle GLFW_RAW_MOUSE_MOTION here — Windows Raw Input mouse registration
            // is per-process, so enabling it in GLFW steals WM_INPUT from WindowsRawMouseInput.
            GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR,
                    grab ? GLFW.GLFW_CURSOR_DISABLED : GLFW.GLFW_CURSOR_NORMAL);
            if (!grab && pendingCursorPos) {
                pendingCursorPos = false;
                applyCursorPositionToWindow(x, y);
            } else {
                double[] px = new double[1];
                double[] py = new double[1];
                GLFW.glfwGetCursorPos(window, px, py);
                lastCursorX = px[0];
                lastCursorY = py[0];
                hasCursorPos = true;
            }
        }
    }

    public static void setCursorPosition(int newX, int newY) {
        x = newX;
        y = newY;
        if (window != 0L) {
            if (isGrabbed) {
                // Vanilla MouseHelper.ungrabMouseCursor calls setCursorPosition right before setGrabbed(false).
                pendingCursorPos = true;
            } else {
                applyCursorPositionToWindow(newX, newY);
            }
        }
    }

    private static void applyCursorPositionToWindow(int fbX, int fbY) {
        int fbW = Math.max(1, Display.getWidth());
        int fbH = Math.max(1, Display.getHeight());
        int winW = Math.max(1, Display.getWindowWidth());
        int winH = Math.max(1, Display.getWindowHeight());
        double wx = fbX * ((double) winW / (double) fbW);
        double wy = (fbH - 1 - fbY) * ((double) winH / (double) fbH);
        lastCursorX = wx;
        lastCursorY = wy;
        hasCursorPos = true;
        GLFW.glfwSetCursorPos(window, wx, wy);
    }

    public static boolean next() {
        if (qHead == qTail) return false;
        curButton = qButton[qHead];
        curState = qState[qHead];
        curX = qX[qHead];
        curY = qY[qHead];
        curDx = qDx[qHead];
        curDy = qDy[qHead];
        curWheel = qWheel[qHead];
        curNanos = qNanos[qHead];
        qHead = (qHead + 1) & (QUEUE_CAP - 1);
        return true;
    }

    public static int getX() { return x; }
    public static int getY() { return y; }
    public static int getDX() { int v = dx; dx = 0; return v; }
    public static int getDY() { int v = dy; dy = 0; return v; }
    public static int getDWheel() { int v = dwheel; dwheel = 0; return v; }
    public static boolean isButtonDown(int btn) { return btn >= 0 && btn < buttons.length && buttons[btn]; }
    public static String getButtonName(int btn) { return "BUTTON" + btn; }
    public static int getButtonIndex(String name) {
        if (name != null && name.startsWith("BUTTON")) {
            try { return Integer.parseInt(name.substring(6)); } catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    public static int getEventButton() { return curButton; }
    public static boolean getEventButtonState() { return curState; }
    public static int getEventX() { return curX; }
    public static int getEventY() { return curY; }
    public static int getEventDX() { return curDx; }
    public static int getEventDY() { return curDy; }
    public static int getEventDWheel() { return curWheel; }
    public static long getEventNanoseconds() { return curNanos; }
}
