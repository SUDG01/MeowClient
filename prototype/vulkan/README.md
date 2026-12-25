# Vulkan HUD prototype

This is a standalone Windows x64 experiment, not a Minecraft launch option. It keeps its Java classes and LWJGL 3 dependencies separate from the existing LWJGL 2/OpenGL client.

## Run

From the repository root, in Git Bash:

```bash
bash prototype/vulkan/run.sh
bash prototype/vulkan/run.sh --smoke
```

Use a 64-bit JDK 8 or newer (`JAVA_HOME` or JDK on `PATH`) and a Vulkan-capable driver. The first invocation requires `curl` and Maven Central access to download the pinned LWJGL 3.3.6 binaries into `out/vulkan-prototype`. Shaderc compiles the GLSL on startup; the Vulkan SDK is not required. Close the demo with Esc or the window close button.

The demo renders a procedural background and an animated, alpha-blended HUD capsule. The smoke test submits and presents frames, requests a resize, then requires both a different framebuffer extent and continued presentation before exiting. It does not verify pixels, validate Vulkan resource lifetime, or measure performance.

The prototype requires a shared graphics/present queue and uses one render submission in flight. Swapchain recreation waits for device idle for simplicity; robust presentation-resource retirement and validation-layer coverage are follow-up work, not production guarantees. The next step is to render to an offscreen image, check the composited pixels, and use that image as input for a bloom or local-blur pass.
