#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Depth;
in vec2 uv;
in vec3 ray;
out vec4 result;

#ifndef NITRO_CORNER_TAPS
#define NITRO_CORNER_TAPS 12
#endif

vec3 rayAt(vec2 at) {
    vec4 q = nfInvViewProj * vec4(at * 2.0 - 1.0, 1.0, 1.0);
    vec3 far = q.xyz / q.w;
    return far / (dot(vec3(nfViewProj[0].w, nfViewProj[1].w, nfViewProj[2].w), far) + nfViewProj[3].w);
}

vec3 at(vec2 p) { return rayAt(p) * texture(Depth, p).r; }

// Light from the sky that does not get into corners, folds and under things: ambient occlusion.
void main() {
    float z = texture(Depth, uv).r;
    if (z > 400.0) {
        result = vec4(1.0);
        return;
    }
    vec3 p = ray * z;
    vec2 px = nfScreen.zw;
    vec3 r = at(uv + vec2(px.x, 0.0)) - p, l = p - at(uv - vec2(px.x, 0.0));
    vec3 u = at(uv + vec2(0.0, px.y)) - p, d = p - at(uv - vec2(0.0, px.y));
    vec3 n = cross(dot(r, r) < dot(l, l) ? r : l, dot(u, u) < dot(d, d) ? u : d);
    n = normalize(n);
    if (dot(n, p) > 0.0) n = -n;
    const float REACH = 1.6;
    float pixels = clamp(REACH * nfScreen.y * 0.7 / z, 6.0, 0.22 * nfScreen.y);
    float noise = pixelNoise(gl_FragCoord.xy), dark = 0.0;
    p += n * 0.004 * z * 0.5;
    for (int i = 0; i < NITRO_CORNER_TAPS; i++) {
        vec2 o = diskPoint(i, NITRO_CORNER_TAPS, noise * 2.0 * PI);
        o *= length(o); // denser near the point
        vec3 v = at(uv + o * pixels * px) - p;
        float d2 = dot(v, v), rise = dot(v, n) / sqrt(d2 + 1e-4);
        dark += max(0.0, rise - 0.08) * sat(1.0 - d2 / (REACH * REACH));
    }
    dark = dark / float(NITRO_CORNER_TAPS) * 2.6;
    result = vec4(pow(sat(1.0 - dark), 1.25), 0.0, 0.0, 1.0);
}
