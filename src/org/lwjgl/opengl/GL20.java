package org.lwjgl.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/** Stubbed GLSL shader entry points (all rendering uses native SPIR-V Vulkan pipelines). */
public final class GL20 {
    public static final int GL_FRAGMENT_SHADER = 0x8B30;
    public static final int GL_VERTEX_SHADER = 0x8B31;
    public static final int GL_COMPILE_STATUS = 0x8B81;
    public static final int GL_LINK_STATUS = 0x8B82;
    public static final int GL_MAX_VERTEX_ATTRIBS = 0x8869;
    public static final int GL_MAX_VERTEX_UNIFORM_COMPONENTS = 0x8B4A;
    public static final int GL_MAX_FRAGMENT_UNIFORM_COMPONENTS = 0x8B49;
    public static final int GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS = 0x8B4C;
    public static final int GL_MAX_TEXTURE_IMAGE_UNITS = 0x8872;
    public static final int GL_SHADING_LANGUAGE_VERSION = 0x8B8C;
    public static final int GL_MAX_DRAW_BUFFERS = 0x8824;

    private GL20() {}

    public static int glCreateShader(int type) { return 0; }
    public static void glShaderSource(int shader, CharSequence src) {}
    public static void glShaderSource(int shader, ByteBuffer src) {}
    public static void glCompileShader(int shader) {}
    public static int glGetShaderi(int shader, int pname) { return 0; }
    public static String glGetShaderInfoLog(int shader, int maxLength) { return ""; }
    public static void glDeleteShader(int shader) {}
    public static int glCreateProgram() { return 0; }
    public static void glAttachShader(int program, int shader) {}
    public static void glLinkProgram(int program) {}
    public static int glGetProgrami(int program, int pname) { return 0; }
    public static String glGetProgramInfoLog(int program, int maxLength) { return ""; }
    public static void glUseProgram(int program) {}
    public static void glDeleteProgram(int program) {}
    public static int glGetUniformLocation(int program, CharSequence name) { return -1; }
    public static int glGetAttribLocation(int program, CharSequence name) { return -1; }
    public static void glUniform1i(int loc, int v) {}
    public static void glUniform1f(int loc, float v) {}
    public static void glUniform2f(int loc, float v0, float v1) {}
    public static void glUniform4f(int loc, float v0, float v1, float v2, float v3) {}
    public static void glUniform1(int loc, IntBuffer values) {}
    public static void glUniform1(int loc, FloatBuffer values) {}
    public static void glUniform2(int loc, IntBuffer values) {}
    public static void glUniform2(int loc, FloatBuffer values) {}
    public static void glUniform3(int loc, IntBuffer values) {}
    public static void glUniform3(int loc, FloatBuffer values) {}
    public static void glUniform4(int loc, IntBuffer values) {}
    public static void glUniform4(int loc, FloatBuffer values) {}
    public static void glUniformMatrix2(int loc, boolean transpose, FloatBuffer matrices) {}
    public static void glUniformMatrix3(int loc, boolean transpose, FloatBuffer matrices) {}
    public static void glUniformMatrix4(int loc, boolean transpose, FloatBuffer matrices) {}
    public static void glDrawBuffers(IntBuffer buffers) {}
    public static void glDrawBuffers(int buffer) {}
    public static void glEnableVertexAttribArray(int index) {}
    public static void glDisableVertexAttribArray(int index) {}
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, ByteBuffer buffer) {}
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long bufferOffset) {}
}
