// Nitrogenium: math shared by the full-screen passes. GlProgram inlines it for `#include "common.glsl"`.
// Everything here is NaN/Inf-safe for any input a pass can produce.
#ifndef NITRO_COMMON_GLSL
#define NITRO_COMMON_GLSL

// 0 low .. 3 ultra; injected by PostProcessor from the shader preset (compile-time, not a uniform)
#ifndef NITRO_QUALITY
#define NITRO_QUALITY 2
#endif

// View ray (world-space, camera-relative, not normalized) of a screen position. The ray is an affine
// function of uv for any perspective projection (TAA jitter included), so the CPU uploads it at three
// corners and the passes no longer run two mat4 multiplies per lookup.
uniform vec3 RayBase;
uniform vec3 RayDX;
uniform vec3 RayDY;

vec3 rayAt(vec2 at) {
    return RayBase + RayDX * at.x + RayDY * at.y;
}

vec3 safeNormalize(vec3 v, vec3 fallback) {
    float l2 = dot(v, v);
    return l2 > 1e-20 ? v * inversesqrt(l2) : fallback;
}

vec3 viewDirAt(vec2 at) {
    return safeNormalize(rayAt(at), vec3(0.0, 0.0, -1.0));
}

float unpack16(vec2 v) {
    return (v.x * 255.0 * 256.0 + v.y * 255.0) / 65535.0;
}

float unpack24(vec4 v) {
    return (v.r * 255.0 * 65536.0 + v.g * 255.0 * 256.0 + v.b * 255.0) / 16777215.0;
}

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// display <-> linear light (the game's 2.2 curve; one place, so no pass applies it twice)
vec3 toLinear(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(2.2));
}

vec3 toDisplay(vec3 c) {
    return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2));
}

float hash12(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

// interleaved gradient noise: low-discrepancy per-pixel offset for ray marches
float ign(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

// triangular-PDF dither of +-1 LSB for an 8-bit target: removes banding without a visible noise floor
float dither8(vec2 p, float t) {
    return (hash12(p + t * 97.0) + hash12(p.yx + t * 61.0 + 17.13) - 1.0) / 255.0;
}

// Henyey-Greenstein phase without the 1/4pi; d * sqrt(d) instead of pow(d, 1.5), never 0
float phaseHG(float mu, float g) {
    float d = max(1.0 + g * g - 2.0 * g * mu, 1e-4);
    return (1.0 - g * g) / (d * sqrt(d));
}

bool badValue(vec3 c) {
    return any(isnan(c)) || any(isinf(c));
}

#endif
