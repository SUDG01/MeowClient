#version 450

layout(location = 0) in vec4 inRect;    // SDF/Blur: x, y, w, h | Line: x1, y1, x2, y2
layout(location = 1) in vec4 inRadii;   // rTL, rTR, rBR, rBL
layout(location = 2) in uvec4 inColors; // ARGB packed: TL, TR, BR, BL
layout(location = 3) in vec4 inParams;  // x = softness/thickness, y = mode (0=sdf, 1=frost, 2=line)

layout(push_constant) uniform Viewport {
    vec2 logicalSize;
    float pixelSize;
    float pad;
} vp;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec2 vLocalPos;
layout(location = 2) out vec2 vHalfExtents;
layout(location = 3) out vec4 vRadii;
layout(location = 4) out vec2 vParams;
layout(location = 5) out vec2 vScreenUv;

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
        vec2(-1.0, -1.0), vec2(1.0, -1.0), vec2(1.0, 1.0),
        vec2(-1.0, -1.0), vec2(1.0, 1.0), vec2(-1.0, 1.0)
    );
    const int cornerIdx[6] = int[](0, 1, 2, 0, 2, 3);

    vec2 c = corners[gl_VertexIndex];
    int idx = cornerIdx[gl_VertexIndex];
    vec2 pos;
    vec2 localPos;
    vec2 halfExtents;

    if (inParams.y > 1.5) {
        // Capsule line segment from (inRect.xy) to (inRect.zw)
        vec2 a = inRect.xy;
        vec2 b = inRect.zw;
        vec2 delta = b - a;
        float len = max(length(delta), 0.0001);
        vec2 dir = delta / len;
        vec2 perp = vec2(-dir.y, dir.x);
        float halfLen = len * 0.5;
        float halfThick = max(0.5, inParams.x * 0.5);
        float pad = max(1.5, vp.pixelSize * 2.0);
        vec2 center = (a + b) * 0.5;
        localPos = vec2(c.x * (halfLen + halfThick + pad), c.y * (halfThick + pad));
        pos = center + dir * localPos.x + perp * localPos.y;
        halfExtents = vec2(halfLen, halfThick);
    } else {
        halfExtents = inRect.zw * 0.5;
        float pad = inParams.x > 0.0 ? inParams.x * 1.25 : max(1.5, vp.pixelSize * 2.0);
        localPos = c * (halfExtents + pad);
        pos = inRect.xy + halfExtents + localPos;
    }

    vec2 uv = pos / max(vp.logicalSize, vec2(1.0));
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);

    uint packed = idx == 0 ? inColors.x : (idx == 1 ? inColors.y : (idx == 2 ? inColors.z : inColors.w));
    vColor = unpackArgb(packed);
    vLocalPos = localPos;
    vHalfExtents = halfExtents;
    vRadii = inRadii;
    vParams = inParams.xy;
    vScreenUv = uv;
}
