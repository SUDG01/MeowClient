#version 450

layout(set = 0, binding = 0) uniform sampler2D uBlurTex;

layout(push_constant) uniform Viewport {
    vec2 logicalSize;
    float pixelSize;
    float pad;
} vp;

layout(location = 0) in vec4 vColor;
layout(location = 1) in vec2 vLocalPos;
layout(location = 2) in vec2 vHalfExtents;
layout(location = 3) in vec4 vRadii;
layout(location = 4) in vec2 vParams; // x = softness/thickness, y = mode (0=sdf, 1=frost, 2=line)
layout(location = 5) in vec2 vScreenUv;

layout(location = 0) out vec4 outColor;

float roundedBoxSdf(vec2 p, vec2 b, vec4 r) {
    float top = p.x > 0.0 ? r.y : r.x;
    float bottom = p.x > 0.0 ? r.z : r.w;
    float rad = p.y > 0.0 ? bottom : top;
    vec2 q = abs(p) - b + rad;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;
}

void main() {
    if (vParams.y > 1.5) {
        // Capsule line SDF along local X in [-halfLen, +halfLen] with radius halfThick
        vec2 q = vec2(max(abs(vLocalPos.x) - vHalfExtents.x, 0.0), vLocalPos.y);
        float d = length(q) - vHalfExtents.y;
        float edge = max(max(fwidth(d), vp.pixelSize * 1.4), 0.0001) * 0.5;
        float alpha = 1.0 - smoothstep(-edge, edge, d);
        vec4 col = vColor;
        col.a *= alpha;
        if (col.a <= 0.001) discard;
        outColor = col;
        return;
    }

    float d = roundedBoxSdf(vLocalPos, vHalfExtents, vRadii);
    float edge = max(max(fwidth(d), vp.pixelSize * 1.4), 0.0001) * 0.5;

    if (vParams.y > 0.5) {
        // Frosted glass blur composite clipped to the exact SDF shape
        float mask = 1.0 - smoothstep(-edge, edge, d);
        if (mask <= 0.001) discard;
        vec3 blurred = texture(uBlurTex, clamp(vScreenUv, 0.0, 1.0)).rgb;
        float topSheen = smoothstep(vHalfExtents.y, -vHalfExtents.y, vLocalPos.y) * 0.04;
        vec3 mixed = mix(blurred, vColor.rgb, clamp(vColor.a, 0.0, 1.0)) + vec3(topSheen);
        outColor = vec4(clamp(mixed, 0.0, 1.0), mask);
        return;
    }

    float softness = vParams.x;
    float alpha;
    if (softness > 0.0) {
        float t = clamp((d + softness * 0.35) / (softness * 1.35), 0.0, 1.0);
        alpha = (1.0 - t) * (1.0 - t);
    } else if (softness < 0.0) {
        float thick = -softness;
        float ring = abs(d + thick * 0.5) - thick * 0.5;
        alpha = 1.0 - smoothstep(-edge, edge, ring);
    } else {
        alpha = 1.0 - smoothstep(-edge, edge, d);
    }

    vec4 col = vColor;
    col.a *= alpha;
    if (col.a <= 0.001) discard;
    outColor = col;
}
