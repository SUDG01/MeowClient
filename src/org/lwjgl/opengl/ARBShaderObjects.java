package org.lwjgl.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class ARBShaderObjects {
    public static final int GL_OBJECT_LINK_STATUS_ARB = 0x8B82;
    public static final int GL_OBJECT_COMPILE_STATUS_ARB = 0x8B81;
    public static final int GL_OBJECT_INFO_LOG_LENGTH_ARB = 0x8B84;
    private ARBShaderObjects() {}
    public static int glCreateShaderObjectARB(int type) { return 0; }
    public static void glShaderSourceARB(int shader, ByteBuffer src) {}
    public static void glShaderSourceARB(int shader, CharSequence src) {}
    public static void glCompileShaderARB(int shader) {}
    public static int glGetObjectParameteriARB(int obj, int pname) { return 0; }
    public static void glGetObjectParameterARB(int obj, int pname, IntBuffer params) {}
    public static String glGetInfoLogARB(int obj, int maxLen) { return ""; }
    public static void glGetInfoLogARB(int obj, IntBuffer length, ByteBuffer infoLog) {}
    public static void glDeleteObjectARB(int obj) {}
    public static int glCreateProgramObjectARB() { return 0; }
    public static void glAttachObjectARB(int prog, int shader) {}
    public static void glDetachObjectARB(int prog, int shader) {}
    public static void glLinkProgramARB(int prog) {}
    public static void glValidateProgramARB(int prog) {}
    public static void glUseProgramObjectARB(int prog) {}
    public static int glGetUniformLocationARB(int prog, CharSequence name) { return -1; }
    public static void glUniform1iARB(int loc, int v0) {}
    public static void glUniform2iARB(int loc, int v0, int v1) {}
    public static void glUniform4iARB(int loc, int v0, int v1, int v2, int v3) {}
    public static void glUniform1fARB(int loc, float v0) {}
    public static void glUniform2fARB(int loc, float v0, float v1) {}
    public static void glUniform3fARB(int loc, float v0, float v1, float v2) {}
    public static void glUniform4fARB(int loc, float v0, float v1, float v2, float v3) {}
    public static void glUniform1ARB(int loc, IntBuffer v) {}
    public static void glUniform1ARB(int loc, FloatBuffer v) {}
    public static void glUniform2ARB(int loc, IntBuffer v) {}
    public static void glUniform2ARB(int loc, FloatBuffer v) {}
    public static void glUniform3ARB(int loc, IntBuffer v) {}
    public static void glUniform3ARB(int loc, FloatBuffer v) {}
    public static void glUniform4ARB(int loc, IntBuffer v) {}
    public static void glUniform4ARB(int loc, FloatBuffer v) {}
    public static void glUniformMatrix2ARB(int loc, boolean t, FloatBuffer m) {}
    public static void glUniformMatrix3ARB(int loc, boolean t, FloatBuffer m) {}
    public static void glUniformMatrix4ARB(int loc, boolean t, FloatBuffer m) {}
}
