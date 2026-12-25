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
    vec4 sum = texture(uSource, vUv + vec2(-o.x * 2.0, 0.0));
    sum += texture(uSource, vUv + vec2(-o.x, o.y)) * 2.0;
    sum += texture(uSource, vUv + vec2(0.0, o.y * 2.0));
    sum += texture(uSource, vUv + vec2(o.x, o.y)) * 2.0;
    sum += texture(uSource, vUv + vec2(o.x * 2.0, 0.0));
    sum += texture(uSource, vUv + vec2(o.x, -o.y)) * 2.0;
    sum += texture(uSource, vUv + vec2(0.0, -o.y * 2.0));
    sum += texture(uSource, vUv + vec2(-o.x, -o.y)) * 2.0;
    outColor = vec4(sum.rgb / 12.0, 1.0);
}
