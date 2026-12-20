#version 330 core
// Half resolution, bright parts only (soft knee threshold). The 2x2 source block is merged with a
// Karis (1 / (1 + luma)) weighted average, so single very bright pixels (sun glints, lava sparks)
// cannot flicker the whole bloom from frame to frame.
// Brightness is measured mostly by luminance: white light sources, the sun and glints bloom, while
// saturated but ordinary colours (green grass, red wool, a blue sky) do not smear into a glow.
#include "common.glsl"
uniform sampler2D Scene;
uniform float Threshold;
uniform float Knee;
in vec2 uv;
out vec4 fragColor;

vec3 fetch(ivec2 p, ivec2 size) {
    return texelFetch(Scene, clamp(p, ivec2(0), size - 1), 0).rgb;
}

float karis(vec3 c) {
    return 1.0 / (1.0 + max(c.r, max(c.g, c.b)));
}

void main() {
    ivec2 size = textureSize(Scene, 0);
    ivec2 p = ivec2(uv * vec2(size));
    vec3 a = fetch(p, size), b = fetch(p + ivec2(1, 0), size);
    vec3 c0 = fetch(p + ivec2(0, 1), size), d = fetch(p + ivec2(1, 1), size);
    float wa = karis(a), wb = karis(b), wc = karis(c0), wd = karis(d);
    vec3 c = (a * wa + b * wb + c0 * wc + d * wd) / (wa + wb + wc + wd);
    float br = mix(luma(c), max(c.r, max(c.g, c.b)), ART_BLOOM_SAT_WEIGHT);
    float knee = max(Knee, 1e-3);
    float soft = clamp(br - Threshold + knee, 0.0, 2.0 * knee);
    soft = soft * soft / (4.0 * knee);
    float contrib = max(soft, br - Threshold) / max(br, 1e-4);
    fragColor = vec4(c * clamp(contrib, 0.0, 1.0), 1.0);
}
