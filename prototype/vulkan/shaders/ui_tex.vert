#version 450

layout(location = 0) in vec4 inRect;   // x, y, w, h
layout(location = 1) in vec4 inUvRect; // u0, v0, u1, v1
layout(location = 2) in vec4 inRadii;  // rTL, rTR, rBR, rBL
layout(location = 3) in uvec4 inColor; // x = packed ARGB

layout(push_constant) uniform Viewport {
    vec2 logicalSize;
    float pixelSize;
    float pad;
} vp;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec2 vUv;
layout(location = 2) out vec2 vLocalPos;
layout(location = 3) out vec2 vHalfExtents;
layout(location = 4) out vec4 vRadii;

vec4 unpackArgb(uint argb) {
    return vec4(
        float((argb >> 16u) & 255u),
        float((argb >> 8u) & 255u),
        float(argb & 255u),
        float((argb >> 24u) & 255u)
    ) / 255.0;
}

void main() {
    const vec2 corners[6] = vec2[](
        vec2(0.0, 0.0), vec2(1.0, 0.0), vec2(1.0, 1.0),
        vec2(0.0, 0.0), vec2(1.0, 1.0), vec2(0.0, 1.0)
    );
    vec2 c = corners[gl_VertexIndex];
    vec2 pos = inRect.xy + c * inRect.zw;
    vec2 ndc = (pos / max(vp.logicalSize, vec2(1.0))) * 2.0 - 1.0;
    gl_Position = vec4(ndc, 0.0, 1.0);

    vColor = unpackArgb(inColor.x);
    vUv = mix(inUvRect.xy, inUvRect.zw, c);
    vHalfExtents = inRect.zw * 0.5;
    vLocalPos = (c - 0.5) * inRect.zw;
    vRadii = inRadii;
}
