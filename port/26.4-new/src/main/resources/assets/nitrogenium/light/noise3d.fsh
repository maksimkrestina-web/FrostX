#version 330 core
// One slice of the 64^3 noise the clouds are made of: r billows (Perlin noise shaped by cells), gba cells of
// falling size. It repeats without a seam. Made once.
uniform float Slice;
in vec2 uv;
out vec4 result;

uint hash(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    return v.x ^ v.y ^ v.z;
}

vec3 rand3(ivec3 p, int period) {
    uvec3 q = uvec3((p % period + period) % period) + uint(period) * 71u;
    uint h = hash(q);
    return vec3(h & 1023u, (h >> 10u) & 1023u, (h >> 20u) & 1023u) / 1023.0;
}

float perlin(vec3 p, int period) {
    ivec3 c = ivec3(floor(p));
    vec3 f = fract(p), u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float r[8];
    for (int i = 0; i < 8; i++) {
        ivec3 o = ivec3(i & 1, (i >> 1) & 1, i >> 2);
        r[i] = dot(rand3(c + o, period) * 2.0 - 1.0, f - vec3(o));
    }
    vec4 a = mix(vec4(r[0], r[1], r[2], r[3]), vec4(r[4], r[5], r[6], r[7]), u.z);
    vec2 b = mix(a.xy, a.zw, u.y);
    return mix(b.x, b.y, u.x);
}

/** 1 at the centre of a cell, 0 far from every centre. */
float cells(vec3 p, int period) {
    ivec3 c = ivec3(floor(p));
    vec3 f = fract(p);
    float best = 1.0;
    for (int z = -1; z <= 1; z++) for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec3 o = ivec3(x, y, z);
        vec3 d = vec3(o) + rand3(c + o, period) - f;
        best = min(best, dot(d, d));
    }
    return 1.0 - sqrt(best);
}

void main() {
    vec3 p = vec3(uv, Slice);
    float w4 = cells(p * 4.0, 4), w8 = cells(p * 8.0, 8), w16 = cells(p * 16.0, 16);
    float n = perlin(p * 4.0, 4) + 0.5 * perlin(p * 8.0 + 3.0, 8) + 0.25 * perlin(p * 16.0 + 7.0, 16);
    n = clamp(n * 0.75 + 0.5, 0.0, 1.0);
    float cellSum = w4 * 0.625 + w8 * 0.25 + w16 * 0.125;
    float billow = clamp((n - (cellSum - 1.0)) / (2.0 - cellSum), 0.0, 1.0);
    result = vec4(billow, w4, w8, w16);
}
