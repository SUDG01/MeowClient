package org.lwjgl.opengl;

public class OpenGLException extends RuntimeException {
    public OpenGLException() { super(); }
    public OpenGLException(String msg) { super(msg); }
    public OpenGLException(int errorCode) { super("Render error: " + errorCode); }
}
