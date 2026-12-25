#version 450

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 outColor;

layout(push_constant) uniform SceneParams {
    vec2 extent;
    float time;
    float themeMode; // 0 = Sakura, 1 = Twilight, 2 = Cream
} scene;

void main() {
    vec2 uv = vUv;
    vec2 p = (gl_FragCoord.xy - scene.extent * 0.5) / max(scene.extent.y, 1.0);
    float wave1 = sin(p.x * 5.2 + sin(p.y * 3.8 + scene.time * 0.35) + scene.time * 0.4);
    float wave2 = cos(p.x * 3.1 - p.y * 4.5 + scene.time * 0.25);
    float ribbon = exp(-abs(p.y * 2.4 + wave1 * 0.45)) * 0.65;
    float ribbon2 = exp(-abs(p.x * 1.9 + wave2 * 0.55 - 0.25)) * 0.45;
    float grid = step(0.965, fract(gl_FragCoord.x / 48.0)) + step(0.965, fract(gl_FragCoord.y / 48.0));

    vec3 bg;
    if (scene.themeMode > 1.5) {
        // Cream warm daylight sky
        vec3 base = mix(vec3(0.86, 0.81, 0.88), vec3(0.95, 0.90, 0.94), uv.y);
        bg = base + vec3(0.14, 0.05, 0.11) * ribbon + vec3(0.06, 0.08, 0.16) * ribbon2 - grid * 0.025;
    } else if (scene.themeMode > 0.5) {
        // Twilight deep indigo aurora
        vec3 base = mix(vec3(0.04, 0.06, 0.11), vec3(0.07, 0.10, 0.18), uv.y);
        bg = base + vec3(0.16, 0.22, 0.46) * ribbon + vec3(0.08, 0.32, 0.42) * ribbon2 + grid * 0.022;
    } else {
        // Sakura obsidian aurora
        vec3 base = mix(vec3(0.05, 0.04, 0.09), vec3(0.11, 0.07, 0.15), uv.y);
        bg = base + vec3(0.36, 0.14, 0.27) * ribbon + vec3(0.18, 0.14, 0.38) * ribbon2 + grid * 0.022;
    }
    outColor = vec4(clamp(bg, 0.0, 1.0), 1.0);
}
