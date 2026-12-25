#version 450

layout(push_constant) uniform Frame {
    vec2 extent;
    float time;
    float layer;
} frame;
layout(location = 0) out vec4 color;

float roundedBox(vec2 p, vec2 halfSize, float radius) {
    vec2 q = abs(p) - halfSize + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

float fill(float distance) {
    return 1.0 - smoothstep(-0.8, 0.8, distance);
}

void main() {
    vec2 uv = gl_FragCoord.xy / frame.extent;
    if (frame.layer < 0.5) {
        vec2 q = (gl_FragCoord.xy - vec2(frame.extent.x * 0.5, frame.extent.y * 0.48)) / frame.extent.y;
        float wave = sin(q.x * 11.0 + sin(q.y * 8.0) + frame.time * 0.45);
        float light = exp(-abs(q.y * 3.2 + wave * 0.58)) * 0.52;
        float grid = step(0.97, fract(gl_FragCoord.x / 40.0)) + step(0.97, fract(gl_FragCoord.y / 40.0));
        vec3 background = mix(vec3(0.019, 0.032, 0.046), vec3(0.057, 0.23, 0.21), light);
        color = vec4(background + grid * 0.012 + vec3(0.12, 0.035, 0.025) * pow(uv.x, 4.0) * light, 1.0);
        return;
    }
    float halfWidth = clamp(frame.extent.x * 0.5 - 16.0, 22.0, 146.0);
    vec2 p = gl_FragCoord.xy - vec2(frame.extent.x * 0.5, 48.0);
    float d = roundedBox(p, vec2(halfWidth, 24.0), 21.0);
    float coverage = fill(d);
    float border = max(0.0, coverage - fill(d + 1.3));
    float pulse = 0.5 + 0.5 * sin(frame.time * 2.4);
    float dotMask = fill(length(p - vec2(-halfWidth + 24.0, 0.0)) - (4.1 + pulse));
    float trackWidth = max(0.0, halfWidth - 42.0);
    float progress = mix(0.36, 0.86, pulse);
    vec2 track = p - vec2(14.0, 7.0);
    float bar = trackWidth > 4.0 ? fill(roundedBox(track, vec2(trackWidth, 2.5), 2.5)) : 0.0;
    float value = step(track.x, -trackWidth + 2.0 * trackWidth * progress) * bar;
    float label = trackWidth > 4.0 ? fill(roundedBox(p - vec2(-halfWidth + 63.0, -7.0), vec2(18.0, 1.5), 1.5)) : 0.0;
    vec3 surface = vec3(0.025, 0.040, 0.060);
    surface = mix(surface, vec3(0.17, 0.33, 0.35), max(border, bar * 0.38));
    surface = mix(surface, vec3(0.66, 0.94, 0.79), max(dotMask, value));
    surface = mix(surface, vec3(0.55, 0.69, 0.74), label);
    color = vec4(surface, coverage * max(0.68, max(dotMask, value)));
}
