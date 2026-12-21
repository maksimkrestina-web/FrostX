// Nitrogenium: math shared by the full-screen passes. GlProgram inlines it for `#include "common.glsl"`.
// Everything here is NaN/Inf-safe for any input a pass can produce.
#ifndef NITRO_COMMON_GLSL
#define NITRO_COMMON_GLSL

// 0 low .. 3 ultra; injected by PostProcessor from the shader preset (compile-time, not a uniform)
#ifndef NITRO_QUALITY
#define NITRO_QUALITY 2
#endif

// ================================================================ LOOK: art-direction constants
// One place to tune the taste of the built-in shaders. The menu sliders (exposure, bloom, fog density,
// saturation...) still work on top of these; these set the character of the picture.
//
// sky (analytic Rayleigh + Mie, composite.fsh)
#define ART_RAYLEIGH       vec3(0.10, 0.25, 0.62) // zenith optical depth per channel: more blue = deeper, cleaner zenith
#define ART_MIE            0.045                 // clear-day haze thickness: higher = milkier horizon, bigger sun halo
#define ART_MIE_RAIN       0.35                  // extra haze at full rain (grey, flat sky)
#define ART_MIE_G          0.8                   // haze forward scattering: higher = tighter halo around the sun
#define ART_MIE_HALO       0.16                  // brightness of that halo (keep low: it rolls into white quickly)
#define ART_OZONE          vec3(0.20, 0.62, 0.03) // ozone: takes green/red out of low sunlight high up -> blue twilight zenith
#define ART_DUSK_FILL      vec3(0.17, 0.17, 0.50) // indigo/lavender of the upper sky at sunrise/sunset (linear)
#define ART_SKY_INTENSITY  0.95                  // overall daylight sky brightness (linear)
#define ART_SKY_BIOME      0.25                  // how much the game's biome sky colour tints the drawn sky (0 = ignore)
#define ART_SUNSET_WARMTH  1.25                  // 0..1.5 extra gold/peach at sunrise/sunset
#define ART_SUN_DISC       9.0                   // sun disc brightness (linear, rolls off in the tonemap)
// night (composite.fsh)
#define ART_NIGHT_ZENITH   vec3(0.006, 0.010, 0.030)  // linear
#define ART_NIGHT_HORIZON  vec3(0.020, 0.030, 0.060)  // linear
#define ART_MOON_HALO      0.35                  // soft glow around the moon
// fog / aerial perspective
#define ART_FOG_SUN_SCATTER 0.55                 // Mie forward scatter: fog glows towards the sun
#define ART_FOG_RAIN        1.8                  // fog density multiplier at full rain
#define ART_CAVE_FOG        0.2                  // fog left where no sky light reaches (caves, interiors); 1 = same as outside
// water (composite.fsh, needs screen-space reflections on)
#define ART_WATER_ABSORB   vec3(0.40, 0.11, 0.075) // Beer-Lambert per block of water: red goes first -> teal, then deep blue
#define ART_WATER_DEEP     vec3(0.035, 0.16, 0.22)  // colour deep water scatters back (display, scaled by local light)
#define ART_WATER_SCATTER  0.18                  // how fast deep water turns opaque
#define ART_CAUSTICS       0.55                  // sunlit caustics on the bottom of shallow water
// weather / dimensions (grading)
#define ART_RAIN_DESAT     0.22                  // colour taken out in rain
#define ART_RAIN_COOL      vec3(0.94, 0.98, 1.06) // cool cast in rain
#define ART_RAIN_WET       0.12                  // darkening of sky-exposed surfaces in rain (wet look)
#define ART_NETHER_HAZE    vec3(1.0, 0.52, 0.22)  // warm amber haze of the Nether (fog hue)
#define ART_NETHER_GRADE   0.35
#define ART_END_HAZE       vec3(0.55, 0.45, 0.85) // cold mystic violet of the End
#define ART_END_GRADE      0.35
#define ART_DIM_LIFT       0.025                 // black lift in Nether/End so dark corners stay readable
// tone
#define ART_SHOULDER       0.6                   // NATURAL tonemap: linear up to here, soft roll-off above
#define ART_HUE_KEEP       0.6                   // 0 = per-channel roll-off (hue shifts), 1 = luminance roll-off (keeps hue)
#define ART_HIGHLIGHT_BLEACH 0.55                // over-bright highlights (sun, halo, glow) fade to white instead of saturated yellow/red
#define ART_TOE_KEEP       0.8                   // film curves (ACES, Filmic, Reinhard, AgX) keep at least this share of shadow light
#define ART_BLOOM_SAT_WEIGHT 0.45                // 0 = bloom by luminance (saturated colours glow less), 1 = by brightest channel
// ================================================================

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

// texel of a target at a normalized screen position; size passed in, so a pass that reads one
// target several times asks for textureSize once (some GL translators emulate it with a uniform)
vec4 fetchAt(sampler2D t, vec2 at, ivec2 size) {
    return texelFetch(t, clamp(ivec2(at * vec2(size)), ivec2(0), size - 1), 0);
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

float maxc(vec3 c) {
    return max(c.r, max(c.g, c.b));
}

// YCoCg: luma and two chroma axes; neighbourhood boxes in this space hug real colours tighter than RGB
vec3 toYCoCg(vec3 c) {
    return vec3(dot(c, vec3(0.25, 0.5, 0.25)), dot(c, vec3(0.5, 0.0, -0.5)), dot(c, vec3(-0.25, 0.5, -0.25)));
}

vec3 fromYCoCg(vec3 c) {
    return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z);
}

// display <-> linear light (the game's 2.2 curve; one place, so no pass applies it twice)
vec3 toLinear(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(2.2));
}

vec3 toDisplay(vec3 c) {
    return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2));
}

// linear -> display curve without the clamp: HDR sky values above 1 stay above 1 until the tonemap
vec3 toDisplayHdr(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2));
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

// +-0.5 LSB, fixed per pixel: for intermediate 8-bit targets (bloom, rays, clouds). Static, so it
// does not shimmer without TAA; the composite's own dither still decorrelates the final image
float ditherStatic(vec2 p) {
    return (ign(p + vec2(31.0, 17.0)) - 0.5) / 255.0;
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
