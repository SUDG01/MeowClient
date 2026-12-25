package cn.sux1ng.client.render.ui;

/** Executes a recorded 2D UI command stream on a concrete graphics API (OpenGL or Vulkan). */
public interface UiBackend {
    void execute(UiDrawList list, UiViewport viewport);

    /** Releases GPU resources owned by this backend (shaders, FBOs, atlas textures). */
    default void dispose() {
    }
}
