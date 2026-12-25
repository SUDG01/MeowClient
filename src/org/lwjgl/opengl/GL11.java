package org.lwjgl.opengl;

import cn.sux1ng.client.render.vulkan.VkEngine;
import cn.sux1ng.client.render.vulkan.VkRenderState;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Zero-OpenGL Vulkan routing bridge for vanilla Minecraft 1.8.9 and client GL11 calls.
 * Every call delegates directly to {@link VkEngine}, {@link VkRenderState}, and {@link cn.sux1ng.client.render.vulkan.VkTextureManager}.
 */
public final class GL11 {
    public static final int GL_NO_ERROR = 0;
    public static final int GL_FALSE = 0;
    public static final int GL_TRUE = 1;
    public static final int GL_TEXTURE_1D = 0x0DE0;
    public static final int GL_LUMINANCE = 0x1909;

    // Primitives
    public static final int GL_POINTS = 0x0000;
    public static final int GL_LINES = 0x0001;
    public static final int GL_LINE_LOOP = 0x0002;
    public static final int GL_LINE_STRIP = 0x0003;
    public static final int GL_TRIANGLES = 0x0004;
    public static final int GL_TRIANGLE_STRIP = 0x0005;
    public static final int GL_TRIANGLE_FAN = 0x0006;
    public static final int GL_QUADS = 0x0007;
    public static final int GL_QUAD_STRIP = 0x0008;
    public static final int GL_POLYGON = 0x0009;

    // Clear bits
    public static final int GL_DEPTH_BUFFER_BIT = 0x0100;
    public static final int GL_STENCIL_BUFFER_BIT = 0x0400;
    public static final int GL_COLOR_BUFFER_BIT = 0x4000;
    public static final int GL_LIGHTING_BIT = 0x0040;
    public static final int GL_ENABLE_BIT = 0x2000;
    public static final int GL_ALL_ATTRIB_BITS = 0x000FFFFF;

    // Compare funcs
    public static final int GL_NEVER = 0x0200;
    public static final int GL_LESS = 0x0201;
    public static final int GL_EQUAL = 0x0202;
    public static final int GL_LEQUAL = 0x0203;
    public static final int GL_GREATER = 0x0204;
    public static final int GL_NOTEQUAL = 0x0205;
    public static final int GL_GEQUAL = 0x0206;
    public static final int GL_ALWAYS = 0x0207;

    // Blend factors
    public static final int GL_ZERO = 0;
    public static final int GL_ONE = 1;
    public static final int GL_SRC_COLOR = 0x0300;
    public static final int GL_ONE_MINUS_SRC_COLOR = 0x0301;
    public static final int GL_SRC_ALPHA = 0x0302;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int GL_DST_ALPHA = 0x0304;
    public static final int GL_ONE_MINUS_DST_ALPHA = 0x0305;
    public static final int GL_DST_COLOR = 0x0306;
    public static final int GL_ONE_MINUS_DST_COLOR = 0x0307;
    public static final int GL_SRC_ALPHA_SATURATE = 0x0308;

    // Cull / Faces
    public static final int GL_FRONT = 0x0404;
    public static final int GL_BACK = 0x0405;
    public static final int GL_FRONT_AND_BACK = 0x0408;

    // Capabilities & Queries
    public static final int GL_CURRENT_COLOR = 0x0B00;
    public static final int GL_LINE_SMOOTH = 0x0B20;
    public static final int GL_LINE_WIDTH = 0x0B21;
    public static final int GL_CULL_FACE = 0x0B44;
    public static final int GL_LIGHTING = 0x0B50;
    public static final int GL_LIGHT_MODEL_AMBIENT = 0x0B53;
    public static final int GL_SHADE_MODEL = 0x0B54;
    public static final int GL_COLOR_MATERIAL = 0x0B57;
    public static final int GL_FOG = 0x0B60;
    public static final int GL_FOG_DENSITY = 0x0B62;
    public static final int GL_FOG_START = 0x0B63;
    public static final int GL_FOG_END = 0x0B64;
    public static final int GL_FOG_MODE = 0x0B65;
    public static final int GL_FOG_COLOR = 0x0B66;
    public static final int GL_DEPTH_TEST = 0x0B71;
    public static final int GL_DEPTH_WRITEMASK = 0x0B72;
    public static final int GL_MATRIX_MODE = 0x0BA0;
    public static final int GL_NORMALIZE = 0x0BA1;
    public static final int GL_VIEWPORT = 0x0BA2;
    public static final int GL_MODELVIEW_STACK_DEPTH = 0x0BA3;
    public static final int GL_PROJECTION_STACK_DEPTH = 0x0BA4;
    public static final int GL_MODELVIEW_MATRIX = 0x0BA6;
    public static final int GL_PROJECTION_MATRIX = 0x0BA7;
    public static final int GL_TEXTURE_MATRIX = 0x0BA8;
    public static final int GL_ALPHA_TEST = 0x0BC0;
    public static final int GL_BLEND = 0x0BE2;
    public static final int GL_SCISSOR_BOX = 0x0C10;
    public static final int GL_SCISSOR_TEST = 0x0C11;
    public static final int GL_PACK_ALIGNMENT = 0x0D05;
    public static final int GL_UNPACK_ALIGNMENT = 0x0CF5;
    public static final int GL_MAX_TEXTURE_SIZE = 0x0D33;
    public static final int GL_TEXTURE_2D = 0x0DE1;
    public static final int GL_TEXTURE_WIDTH = 0x1000;
    public static final int GL_TEXTURE_HEIGHT = 0x1001;
    public static final int GL_PROXY_TEXTURE_2D = 0x8064;
    public static final int GL_TEXTURE_BINDING_2D = 0x8069;
    public static final int GL_POLYGON_OFFSET_FILL = 0x8037;

    // Matrix / Shade / Fog modes
    public static final int GL_MODELVIEW = 0x1700;
    public static final int GL_PROJECTION = 0x1701;
    public static final int GL_TEXTURE = 0x1702;
    public static final int GL_FLAT = 0x1D00;
    public static final int GL_SMOOTH = 0x1D01;
    public static final int GL_EXP = 0x0800;
    public static final int GL_EXP2 = 0x0801;

    // Data types & formats
    public static final int GL_BYTE = 0x1400;
    public static final int GL_UNSIGNED_BYTE = 0x1401;
    public static final int GL_SHORT = 0x1402;
    public static final int GL_UNSIGNED_SHORT = 0x1403;
    public static final int GL_INT = 0x1404;
    public static final int GL_UNSIGNED_INT = 0x1405;
    public static final int GL_FLOAT = 0x1406;
    public static final int GL_DEPTH_COMPONENT = 0x1902;
    public static final int GL_RGB = 0x1907;
    public static final int GL_RGBA = 0x1908;
    public static final int GL_RGBA8 = 0x8058;

    // Lights
    public static final int GL_AMBIENT = 0x1200;
    public static final int GL_DIFFUSE = 0x1201;
    public static final int GL_SPECULAR = 0x1202;
    public static final int GL_POSITION = 0x1203;
    public static final int GL_LIGHT0 = 0x4000;
    public static final int GL_LIGHT1 = 0x4001;

    // Texture params & env
    public static final int GL_TEXTURE_ENV_MODE = 0x2200;
    public static final int GL_TEXTURE_ENV_COLOR = 0x2201;
    public static final int GL_TEXTURE_ENV = 0x2300;
    public static final int GL_MODULATE = 0x2100;
    public static final int GL_DECAL = 0x2101;
    public static final int GL_REPLACE = 0x1E01;
    public static final int GL_NEAREST = 0x2600;
    public static final int GL_LINEAR = 0x2601;
    public static final int GL_NEAREST_MIPMAP_NEAREST = 0x2700;
    public static final int GL_LINEAR_MIPMAP_NEAREST = 0x2701;
    public static final int GL_NEAREST_MIPMAP_LINEAR = 0x2702;
    public static final int GL_LINEAR_MIPMAP_LINEAR = 0x2703;
    public static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    public static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    public static final int GL_TEXTURE_WRAP_S = 0x2802;
    public static final int GL_TEXTURE_WRAP_T = 0x2803;
    public static final int GL_CLAMP = 0x2900;
    public static final int GL_REPEAT = 0x2901;

    // TexGen / Strings / Client Arrays / Display Lists
    public static final int GL_S = 0x2000;
    public static final int GL_T = 0x2001;
    public static final int GL_R = 0x2002;
    public static final int GL_Q = 0x2003;
    public static final int GL_TEXTURE_GEN_MODE = 0x2500;
    public static final int GL_OBJECT_PLANE = 0x2501;
    public static final int GL_EYE_PLANE = 0x2502;
    public static final int GL_EYE_LINEAR = 0x2400;
    public static final int GL_OBJECT_LINEAR = 0x2401;
    public static final int GL_VENDOR = 0x1F00;
    public static final int GL_RENDERER = 0x1F01;
    public static final int GL_VERSION = 0x1F02;
    public static final int GL_EXTENSIONS = 0x1F03;
    public static final int GL_VERTEX_ARRAY = 0x8074;
    public static final int GL_NORMAL_ARRAY = 0x8075;
    public static final int GL_COLOR_ARRAY = 0x8076;
    public static final int GL_TEXTURE_COORD_ARRAY = 0x8078;
    public static final int GL_COMPILE = 0x1300;
    public static final int GL_COMPILE_AND_EXECUTE = 0x1301;
    public static final int GL_NICEST = 0x1102;
    public static final int GL_LINE_SMOOTH_HINT = 0x0C52;
    public static final int GL_PERSPECTIVE_CORRECTION_HINT = 0x0C50;

    private GL11() {}

    public static void glEnable(int cap) { VkEngine.get().state.setCap(cap, true); }
    public static void glDisable(int cap) { VkEngine.get().state.setCap(cap, false); }
    public static boolean glIsEnabled(int cap) { return VkEngine.get().state.isEnabled(cap); }

    public static void glPushAttrib(int mask) { VkEngine.get().state.pushAttrib(); }
    public static void glPopAttrib() { VkEngine.get().state.popAttrib(); }

    public static void glAlphaFunc(int func, float ref) {
        VkRenderState s = VkEngine.get().state;
        s.alphaFunc = func;
        s.alphaRef = ref;
    }

    public static void glDepthFunc(int func) { VkEngine.get().state.depthFunc = func; }
    public static void glDepthMask(boolean flag) { VkEngine.get().state.depthMask = flag; }
    public static void glClearDepth(double depth) { VkEngine.get().state.clearDepth = (float) depth; }

    public static void glBlendFunc(int src, int dst) {
        VkRenderState s = VkEngine.get().state;
        s.blendSrcRgb = src; s.blendDstRgb = dst;
        s.blendSrcAlpha = src; s.blendDstAlpha = dst;
    }

    public static void glCullFace(int mode) { VkEngine.get().state.cullFace = mode; }
    public static void glPolygonOffset(float factor, float units) {
        VkRenderState s = VkEngine.get().state;
        s.polygonOffsetFactor = factor;
        s.polygonOffsetUnits = units;
    }
    public static void glLogicOp(int opcode) {}
    public static void glColorMaterial(int face, int mode) {}
    public static void glShadeModel(int mode) { VkEngine.get().state.shadeModel = mode; }
    public static void glLineWidth(float width) { VkEngine.get().state.lineWidth = Math.max(0.5f, width); }
    public static void glHint(int target, int mode) {}

    public static void glColorMask(boolean r, boolean g, boolean b, boolean a) {
        VkRenderState s = VkEngine.get().state;
        s.maskR = r; s.maskG = g; s.maskB = b; s.maskA = a;
    }

    public static void glColor4f(float r, float g, float b, float a) {
        VkRenderState s = VkEngine.get().state;
        s.colorR = r; s.colorG = g; s.colorB = b; s.colorA = a;
    }

    public static void glColor3f(float r, float g, float b) { glColor4f(r, g, b, 1f); }

    public static void glNormal3f(float nx, float ny, float nz) {
        VkRenderState s = VkEngine.get().state;
        s.normalX = nx; s.normalY = ny; s.normalZ = nz;
    }

    public static void glClearColor(float r, float g, float b, float a) {
        VkRenderState s = VkEngine.get().state;
        s.clearR = r; s.clearG = g; s.clearB = b; s.clearA = a;
    }

    public static void glClear(int mask) { VkEngine.get().clear(mask); }

    public static void glViewport(int x, int y, int w, int h) {
        VkRenderState s = VkEngine.get().state;
        s.vpX = x; s.vpY = y; s.vpW = Math.max(1, w); s.vpH = Math.max(1, h);
    }

    public static void glScissor(int x, int y, int w, int h) {
        VkRenderState s = VkEngine.get().state;
        s.scX = x; s.scY = y; s.scW = Math.max(0, w); s.scH = Math.max(0, h);
    }

    // Matrix stack
    public static void glMatrixMode(int mode) { VkEngine.get().state.matrixMode(mode); }
    public static void glPushMatrix() { VkEngine.get().state.pushMatrix(); }
    public static void glPopMatrix() { VkEngine.get().state.popMatrix(); }
    public static void glLoadIdentity() { VkEngine.get().state.loadIdentity(); }
    public static void glTranslatef(float x, float y, float z) { VkEngine.get().state.translate(x, y, z); }
    public static void glTranslated(double x, double y, double z) { VkEngine.get().state.translate((float) x, (float) y, (float) z); }
    public static void glScalef(float x, float y, float z) { VkEngine.get().state.scale(x, y, z); }
    public static void glScaled(double x, double y, double z) { VkEngine.get().state.scale((float) x, (float) y, (float) z); }
    public static void glRotatef(float angle, float x, float y, float z) { VkEngine.get().state.rotate(angle, x, y, z); }
    public static void glRotated(double angle, double x, double y, double z) { VkEngine.get().state.rotate((float) angle, (float) x, (float) y, (float) z); }
    public static void glOrtho(double l, double r, double b, double t, double n, double f) { VkEngine.get().state.ortho(l, r, b, t, n, f); }
    public static void glMultMatrix(FloatBuffer m) { VkEngine.get().state.multMatrix(m); }

    // Fog & Lighting
    public static void glFogi(int pname, int param) {
        if (pname == GL_FOG_MODE) VkEngine.get().state.fogMode = param;
    }
    public static void glFogf(int pname, float param) {
        VkRenderState s = VkEngine.get().state;
        if (pname == GL_FOG_DENSITY) s.fogDensity = param;
        else if (pname == GL_FOG_START) s.fogStart = param;
        else if (pname == GL_FOG_END) s.fogEnd = param;
    }
    public static void glFog(int pname, FloatBuffer params) {
        if (pname == GL_FOG_COLOR && params != null) {
            int p = params.position();
            VkRenderState s = VkEngine.get().state;
            s.fogR = params.get(p); s.fogG = params.get(p + 1);
            s.fogB = params.get(p + 2); s.fogA = params.get(p + 3);
        }
    }
    public static void glLight(int light, int pname, FloatBuffer params) { VkEngine.get().state.setLight(light, pname, params); }
    public static void glLightModel(int pname, FloatBuffer params) { VkEngine.get().state.setLightModel(pname, params); }

    // Textures
    public static int glGenTextures() {
        VkEngine e = VkEngine.get();
        return e.isReady() ? e.textures.genTexture() : 1;
    }
    public static void glGenTextures(IntBuffer textures) {
        if (textures == null) return;
        for (int i = textures.position(); i < textures.limit(); i++) {
            textures.put(i, glGenTextures());
        }
    }
    public static void glDeleteTextures(IntBuffer textures) {
        if (textures == null) return;
        for (int i = textures.position(); i < textures.limit(); i++) {
            glDeleteTextures(textures.get(i));
        }
    }
    public static void glDeleteTextures(int tex) {
        VkEngine e = VkEngine.get();
        if (e.isReady()) e.textures.deleteTexture(tex);
    }
    public static boolean glIsTexture(int tex) {
        VkEngine e = VkEngine.get();
        return e.isReady() && e.textures.hasTexture(tex);
    }
    public static void glBindTexture(int target, int tex) {
        VkRenderState s = VkEngine.get().state;
        s.boundTexture[s.activeTextureUnit] = tex;
    }
    public static void glTexParameteri(int target, int pname, int param) {
        VkEngine e = VkEngine.get();
        if (e.isReady()) e.textures.setTexParameter(e.state.boundTexture[e.state.activeTextureUnit], pname, param);
    }
    public static void glTexParameterf(int target, int pname, float param) {
        glTexParameteri(target, pname, Math.round(param));
    }
    private static volatile int lastProxyTexWidth = 0;

    public static void glTexImage2D(int target, int level, int internalformat, int width, int height, int border, int format, int type, ByteBuffer pixels) {
        if (target == GL_PROXY_TEXTURE_2D) {
            int max = VkEngine.get().maxTextureSize();
            lastProxyTexWidth = (width > 0 && width <= max && height > 0 && height <= max) ? width : 0;
            return;
        }
        VkEngine.get().uploadTexImage2D(level, width, height, format, pixels);
    }
    public static void glTexImage2D(int target, int level, int internalformat, int width, int height, int border, int format, int type, IntBuffer pixels) {
        if (target == GL_PROXY_TEXTURE_2D) {
            int max = VkEngine.get().maxTextureSize();
            lastProxyTexWidth = (width > 0 && width <= max && height > 0 && height <= max) ? width : 0;
            return;
        }
        ByteBuffer view = pixels == null ? null : org.lwjgl.system.MemoryUtil.memByteBuffer(org.lwjgl.system.MemoryUtil.memAddress(pixels), pixels.remaining() * 4);
        VkEngine.get().uploadTexImage2D(level, width, height, format, view);
    }
    public static void glTexImage1D(int target, int level, int internalformat, int width, int border, int format, int type, ByteBuffer pixels) {}
    public static void glTexImage2D(int target, int level, int internalformat, int width, int height, int border, int format, int type, FloatBuffer pixels) {}
    public static void glTexSubImage2D(int target, int level, int xoff, int yoff, int width, int height, int format, int type, IntBuffer pixels) {
        VkEngine.get().uploadTexSubImage2DInts(level, xoff, yoff, width, height, format, pixels);
    }
    public static void glTexSubImage2D(int target, int level, int xoff, int yoff, int width, int height, int format, int type, ByteBuffer pixels) {
        VkEngine.get().uploadTexSubImage2D(level, xoff, yoff, width, height, format, pixels);
    }
    public static void glCopyTexSubImage2D(int target, int level, int xoff, int yoff, int x, int y, int w, int h) {}
    public static void glGetTexImage(int target, int level, int format, int type, IntBuffer pixels) {}
    public static int glGetTexLevelParameteri(int target, int level, int pname) {
        if (target == GL_PROXY_TEXTURE_2D && pname == GL_TEXTURE_WIDTH) {
            return lastProxyTexWidth > 0 ? lastProxyTexWidth : VkEngine.get().maxTextureSize();
        }
        VkEngine e = VkEngine.get();
        if (e.isReady()) {
            int texId = e.state.boundTexture[e.state.activeTextureUnit];
            cn.sux1ng.client.render.vulkan.VkTextureManager.Texture t = e.textures.getTexture(texId);
            if (t != null) {
                if (pname == GL_TEXTURE_WIDTH) return Math.max(1, t.width >> level);
                if (pname == 0x1001) return Math.max(1, t.height >> level);
            }
        }
        return 0;
    }
    public static void glTexEnvi(int target, int pname, int param) { VkEngine.get().state.setTexEnvi(target, pname, param); }
    public static void glTexEnv(int target, int pname, FloatBuffer params) { VkEngine.get().state.setTexEnv(target, pname, params); }
    public static void glTexGeni(int coord, int pname, int param) {}
    public static void glTexGen(int coord, int pname, FloatBuffer params) {}
    public static void glPixelStorei(int pname, int param) {}

    // Immediate Mode
    public static void glBegin(int mode) { VkEngine.get().beginImmediate(mode); }
    public static void glTexCoord2f(float s, float t) { VkEngine.get().immediateTexCoord(s, t); }
    public static void glVertex2f(float x, float y) { VkEngine.get().immediateVertex(x, y, 0f); }
    public static void glVertex2d(double x, double y) { VkEngine.get().immediateVertex((float) x, (float) y, 0f); }
    public static void glVertex3f(float x, float y, float z) { VkEngine.get().immediateVertex(x, y, z); }
    public static void glVertex3d(double x, double y, double z) { VkEngine.get().immediateVertex((float) x, (float) y, (float) z); }
    public static void glEnd() { VkEngine.get().endImmediate(); }

    // Display Lists
    public static int glGenLists(int range) { return VkEngine.get().genLists(range); }
    public static void glNewList(int list, int mode) { VkEngine.get().newList(list); }
    public static void glEndList() { VkEngine.get().endList(); }
    public static void glCallList(int list) { VkEngine.get().callList(list); }
    public static void glCallLists(IntBuffer lists) {}
    public static void glDeleteLists(int list, int range) { VkEngine.get().deleteLists(list, range); }
    public static void glReadBuffer(int mode) {}
    public static void glDrawBuffer(int mode) {}
    public static void glFinish() {}
    public static void glFlush() {}

    // Legacy client array no-ops (WorldVertexBufferUploader & VboRenderList call VkEngine directly)
    public static void glEnableClientState(int cap) {}
    public static void glDisableClientState(int cap) {}
    public static void glVertexPointer(int size, int type, int stride, ByteBuffer ptr) {}
    public static void glVertexPointer(int size, int type, int stride, long offset) {}
    public static void glTexCoordPointer(int size, int type, int stride, ByteBuffer ptr) {}
    public static void glTexCoordPointer(int size, int type, int stride, long offset) {}
    public static void glColorPointer(int size, int type, int stride, ByteBuffer ptr) {}
    public static void glColorPointer(int size, int type, int stride, long offset) {}
    public static void glNormalPointer(int type, int stride, ByteBuffer ptr) {}
    public static void glNormalPointer(int type, int stride, long offset) {}
    public static void glDrawArrays(int mode, int first, int count) {}

    // Readback
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        VkEngine.get().readPixels(x, y, width, height, format, pixels, null, null);
    }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, IntBuffer pixels) {
        VkEngine.get().readPixels(x, y, width, height, format, null, pixels, null);
    }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, FloatBuffer pixels) {
        VkEngine.get().readPixels(x, y, width, height, format, null, null, pixels);
    }

    // Queries
    public static int glGetError() { return GL_NO_ERROR; }
    public static int glGetInteger(int pname) { return VkEngine.get().state.getInteger(pname); }
    public static void glGetInteger(int pname, IntBuffer params) { VkEngine.get().state.getInteger(pname, params); }
    public static boolean glGetBoolean(int pname) { return VkEngine.get().state.getBoolean(pname); }
    public static float glGetFloat(int pname) { return VkEngine.get().state.getFloat(pname); }
    public static void glGetFloat(int pname, FloatBuffer params) { VkEngine.get().state.getFloat(pname, params); }

    public static String glGetString(int name) {
        VkEngine e = VkEngine.get();
        if (name == GL_RENDERER) return e.ctx.gpuName;
        if (name == GL_VENDOR) return e.ctx.gpuVendor;
        if (name == GL_VERSION) return e.ctx.apiVersionString;
        return "";
    }
}
