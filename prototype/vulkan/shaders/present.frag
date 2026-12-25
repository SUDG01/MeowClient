#version 450

layout(set = 0, binding = 0) uniform sampler2D uScene;
layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 outColor;

layout(push_constant) uniform PresentParams {
    float srgbEncode;
    float pad0;
    float pad1;
    float pad2;
} present;

vec3 srgbToLinear(vec3 c) {
    bvec3 cutoff = lessThanEqual(c, vec3(0.04045));
    vec3 low = c / 12.92;
    vec3 high = pow((c + 0.055) / 1.055, vec3(2.4));
    return mix(high, low, cutoff);
}

void main() {
    vec4 c = texture(uScene, vUv);
    // If swapchain is *_SRGB, hardware encodes linear->sRGB on write; convert our sRGB scene to linear first.
    vec3 rgb = present.srgbEncode > 0.5 ? srgbToLinear(c.rgb) : c.rgb;
    outColor = vec4(rgb, 1.0);
}
