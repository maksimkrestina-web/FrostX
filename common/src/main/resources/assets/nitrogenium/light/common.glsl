const float PI = 3.14159265359;

float sat(float x) { return clamp(x, 0.0, 1.0); }
vec2 sat(vec2 x) { return clamp(x, 0.0, 1.0); }
vec3 sat(vec3 x) { return clamp(x, 0.0, 1.0); }
float sq(float x) { return x * x; }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

vec3 toLinear(vec3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c));
}

vec3 toDisplay(vec3 c) {
    return mix(c * 12.92, 1.055 * pow(max(c, vec3(1e-6)), vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}

// ---- hashes and noise

uint nitroHash(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z;
    v.y += v.z * v.x;
    v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z;
    return v.x ^ (v.x >> 11u);
}

float hash13(ivec3 p) { return float(nitroHash(uvec3(p)) & 0xffffffu) / 16777216.0; }

vec3 hash33(ivec3 p) {
    uvec3 v = uvec3(p) * 1664525u + 1013904223u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    return vec3(v & 0xffffffu) / 16777216.0;
}

/** Per-pixel noise whose errors cancel out between neighbours; changes every frame when TAA can average it. */
float pixelNoise(vec2 pixel) {
    float f = nfJitter.w > 0.5 ? nfJitter.z : 0.0;
    return fract(52.9829189 * fract(dot(pixel + 5.588238 * f, vec2(0.06711056, 0.00583715))));
}

/** Smooth value noise with its slope: x value, yz d/dp. */
vec3 noiseSlope(vec2 p) {
    vec2 c = floor(p), f = p - c;
    ivec2 i = ivec2(c);
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec2 du = 30.0 * f * f * (f * (f - 2.0) + 1.0);
    float a = hash13(ivec3(i, 7)), b = hash13(ivec3(i + ivec2(1, 0), 7));
    float d = hash13(ivec3(i + ivec2(0, 1), 7)), e = hash13(ivec3(i + ivec2(1, 1), 7));
    float k = a - b - d + e;
    return vec3(a + (b - a) * u.x + (d - a) * u.y + k * u.x * u.y,
                du * (vec2(b - a, d - a) + k * u.yx));
}

/** Point i of n, evenly spread over a disk. */
vec2 diskPoint(int i, int n, float turn) {
    float r = sqrt((float(i) + 0.5) / float(n)), a = float(i) * 2.39996323 + turn;
    return r * vec2(cos(a), sin(a));
}

// ---- positions

/** What the game writes into its depth buffer as 0 near .. 1 far; since 26.2 it runs the other way. */
#ifdef NITRO_REVERSED_DEPTH
float fromBuffer(float d) { return 1.0 - d; }
#else
float fromBuffer(float d) { return d; }
#endif

/** Position relative to the camera of a point on screen. */
vec3 unproject(vec2 uv, float depth) {
    vec4 p = nfInvViewProj * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

/** Screen position (0..1 on each axis) of a point relative to the camera. */
vec3 project(vec3 rel) {
    vec4 p = nfViewProj * vec4(rel, 1.0);
    return p.xyz / p.w * 0.5 + 0.5;
}

/** Henyey-Greenstein phase function times 4 pi. */
float phaseHg(float c, float g) {
    float g2 = g * g;
    return (1.0 - g2) / pow(max(1.0 + g2 - 2.0 * g * c, 1e-4), 1.5);
}
