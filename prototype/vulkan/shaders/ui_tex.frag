#version 450

layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(push_constant) uniform Viewport {
    vec2 logicalSize;
    float pixelSize;
    float pad;
} vp;

layout(location = 0) in vec4 vColor;
layout(location = 1) in vec2 vUv;
layout(location = 2) in vec2 vLocalPos;
layout(location = 3) in vec2 vHalfExtents;
layout(location = 4) in vec4 vRadii;

layout(location = 0) out vec4 outColor;

float roundedBoxSdf(vec2 p, vec2 b, vec4 r) {
    float top = p.x > 0.0 ? r.y : r.x;
    float bottom = p.x > 0.0 ? r.z : r.w;
    float rad = p.y > 0.0 ? bottom : top;
    vec2 q = abs(p) - b + rad;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;
}

void main() {
    vec4 sampled = texture(uTex, vUv) * vColor;
    float maxR = max(max(vRadii.x, vRadii.y), max(vRadii.z, vRadii.w));
    if (maxR > 0.01) {
        float d = roundedBoxSdf(vLocalPos, vHalfExtents, vRadii);
        float edge = max(max(fwidth(d), vp.pixelSize * 1.4), 0.0001) * 0.5;
        sampled.a *= 1.0 - smoothstep(-edge, edge, d);
    }
    if (sampled.a <= 0.001) discard;
    outColor = sampled;
}
