package org.lwjgl.util.glu;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class GLU {
    private GLU() {}

    public static String gluErrorString(int errorCode) {
        return errorCode == 0 ? "No error" : "Vulkan/Render error " + errorCode;
    }

    public static void gluPerspective(float fovy, float aspect, float zNear, float zFar) {
        Project.gluPerspective(fovy, aspect, zNear, zFar);
    }

    public static void gluLookAt(
            float eyeX, float eyeY, float eyeZ,
            float centerX, float centerY, float centerZ,
            float upX, float upY, float upZ) {
        Project.gluLookAt(eyeX, eyeY, eyeZ, centerX, centerY, centerZ, upX, upY, upZ);
    }

    public static boolean gluProject(
            float objx, float objy, float objz,
            FloatBuffer modelMatrix, FloatBuffer projMatrix, IntBuffer viewport,
            FloatBuffer winPos) {
        return Project.gluProject(objx, objy, objz, modelMatrix, projMatrix, viewport, winPos);
    }

    public static boolean gluUnProject(
            float winx, float winy, float winz,
            FloatBuffer modelMatrix, FloatBuffer projMatrix, IntBuffer viewport,
            FloatBuffer objPos) {
        return Project.gluUnProject(winx, winy, winz, modelMatrix, projMatrix, viewport, objPos);
    }
}
