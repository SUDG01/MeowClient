#version 450

layout(set = 0, binding = 0) uniform sampler2D uSource;
layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 outColor;

layout(push_constant) uniform BlurParams {
    vec2 halfPixel;
    float offset;
    float pad;
} blur;

void main() {
    vec2 o = blur.halfPixel * blur.offset;
    vec4 sum = texture(uSource, vUv) * 4.0;
    sum += texture(uSource, vUv - o);
    sum += texture(uSource, vUv + o);
    sum += texture(uSource, vUv + vec2(o.x, -o.y));
    sum += texture(uSource, vUv - vec2(o.x, -o.y));
    outColor = vec4(sum.rgb / 8.0, 1.0);
}
