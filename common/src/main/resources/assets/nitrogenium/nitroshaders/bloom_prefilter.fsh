#version 330 core
// Half resolution, bright parts only (soft knee threshold).
// Each output pixel covers its own 2x2 block of the full-resolution scene (low/medium) or the 4x4
// block around it as four 2x2 groups (high/ultra: wider, steadier footprint while the camera moves).
// Groups are merged with a threshold-aware Karis weight: the brighter a group is above the threshold,
// the less it counts, so a single glint (sun on water, a lava spark, a TAA-jittered bright edge) can
// no longer make the whole bloom flicker, while large bright areas keep their full glow.
// Brightness is measured mostly by luminance: white light sources, the sun and glints bloom, while
// saturated but ordinary colours (green grass, red wool, a blue sky) do not smear into a glow.
#include "common.glsl"
uniform sampler2D Scene;
uniform float Threshold;
uniform float Knee;
in vec2 uv;
out vec4 fragColor;

ivec2 gSize;

vec3 fetchS(ivec2 p) {
    return texelFetch(Scene, clamp(p, ivec2(0), gSize - 1), 0).rgb;
}

float bright(vec3 c) {
    return mix(luma(c), maxc(c), ART_BLOOM_SAT_WEIGHT);
}

// weight of a sample by how far it is above the threshold (1 for everything below it)
float karis(vec3 c) {
    return 1.0 / (1.0 + 4.0 * max(bright(c) - Threshold, 0.0));
}

// Karis-weighted mean of the 2x2 block whose top-left texel is p, weight sum in w
vec3 group(ivec2 p, out float w) {
    vec3 a = fetchS(p), b = fetchS(p + ivec2(1, 0)), c = fetchS(p + ivec2(0, 1)), d = fetchS(p + ivec2(1, 1));
#if NITRO_QUALITY >= 2
    // inside a group a plain mean; the Karis weight acts on whole groups (partial Karis average)
    vec3 m = (a + b + c + d) * 0.25;
    w = karis(m);
    return m * w;
#else
    float wa = karis(a), wb = karis(b), wc = karis(c), wd = karis(d);
    w = wa + wb + wc + wd;
    return a * wa + b * wb + c * wc + d * wd;
#endif
}

void main() {
    gSize = textureSize(Scene, 0);
    // top-left full-resolution texel of this half-resolution pixel's own 2x2 block
    ivec2 p = ivec2(floor(uv * vec2(gSize) - 0.5));
    p = max(p, ivec2(0));
    float w0;
    vec3 sum = group(p, w0);
    float wsum = w0;
#if NITRO_QUALITY >= 2
    float w1, w2, w3;
    // the 4x4 block centred on the 2x2 one, as four 2x2 groups
    sum = group(p + ivec2(-1, -1), w0);
    sum += group(p + ivec2(1, -1), w1);
    sum += group(p + ivec2(-1, 1), w2);
    sum += group(p + ivec2(1, 1), w3);
    wsum = w0 + w1 + w2 + w3;
#endif
    vec3 c = sum / max(wsum, 1e-4);
    float br = bright(c);
    float knee = max(Knee, 1e-3);
    float soft = clamp(br - Threshold + knee, 0.0, 2.0 * knee);
    soft = soft * soft / (4.0 * knee);
    float contrib = max(soft, br - Threshold) / max(br, 1e-4);
    fragColor = vec4(c * clamp(contrib, 0.0, 1.0), 1.0);
}
