#version 330 core
// Screen-space sun rays at half resolution: march from each pixel towards the sun and collect
// bright, open sky. Single-channel output (R8 target); the composite tints it with the sun colour.
#include "common.glsl"
uniform sampler2D Scene;
uniform sampler2D DepthInfo;
uniform vec2 SunPos;
uniform float Length;
in vec2 uv;
out vec4 fragColor;

#if NITRO_QUALITY <= 0
const int N = 16;
#elif NITRO_QUALITY == 1
const int N = 20;
#elif NITRO_QUALITY == 2
const int N = 24;
#else
const int N = 28;
#endif

void main() {
    ivec2 ss = textureSize(Scene, 0);
    ivec2 ds = textureSize(DepthInfo, 0);
    float aspect = float(ss.x) / float(max(ss.y, 1));
    vec2 delta = (SunPos - uv) * Length / float(N);
    vec2 p = uv + delta * ign(gl_FragCoord.xy);
    float acc = 0.0;
    float w = 1.0;
    // per-step falloff matched to the 28-step reference, so every quality covers the same length
    float decay = pow(0.965, 28.0 / float(N));
    for (int i = 0; i < N; i++) {
        p += delta;
        if (any(lessThan(p, vec2(0.0))) || any(greaterThan(p, vec2(1.0)))) break;
        vec4 d = texelFetch(DepthInfo, min(ivec2(p * vec2(ds)), ds - 1), 0);
        if (unpack16(d.rg) >= 0.9999) {
            vec3 c = texelFetch(Scene, min(ivec2(p * vec2(ss)), ss - 1), 0).rgb;
            vec2 off = p - SunPos;
            off.x *= aspect;
            float near = exp(-length(off) * 5.0);
            acc += max(dot(c, vec3(0.333)) - 0.55, 0.0) * w * near;
        }
        w *= decay;
    }
    fragColor = vec4(acc / float(N) * 3.0, 0.0, 0.0, 1.0);
}
