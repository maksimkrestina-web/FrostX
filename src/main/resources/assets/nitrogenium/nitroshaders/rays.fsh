#version 330 core
// Screen-space sun rays at half resolution: march from each pixel towards the sun and collect
// bright, open sky. Single-channel output (R8 target); the composite tints it with the sun colour.
// The march stops where it leaves the screen or passes the sun; brightness enters through a soft
// ramp instead of a hard cut, so rays fade in and out with the sky at sunrise, sunset and in weather
// instead of popping; the output is dithered so the faint ends of the rays do not band in R8.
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
    vec2 sceneScale = vec2(ss), depthScale = vec2(ds);
    float aspect = float(ss.x) / float(max(ss.y, 1));
    vec2 delta = (SunPos - uv) * Length / float(N);
    vec2 p = uv + delta * ign(gl_FragCoord.xy);
    // steps until the ray leaves the screen (the sun itself may be off-screen)
    vec2 safeDelta = vec2(abs(delta.x) < 1e-6 ? 1e-6 : delta.x, abs(delta.y) < 1e-6 ? 1e-6 : delta.y);
    vec2 toEdge = max((vec2(1.0) - p) / safeDelta, (vec2(0.0) - p) / safeDelta);
    int steps = min(N, int(min(toEdge.x, toEdge.y)));
    float acc = 0.0;
    float w = 1.0;
    // per-step falloff matched to the 28-step reference, so every quality covers the same length
    float decay = pow(0.965, 28.0 / float(N));
    for (int i = 0; i < N; i++) {
        if (i >= steps) break;
        p += delta;
        vec4 d = texelFetch(DepthInfo, clamp(ivec2(p * depthScale), ivec2(0), ds - 1), 0);
        if (unpack16(d.rg) >= 0.9999) {
            vec3 c = texelFetch(Scene, clamp(ivec2(p * sceneScale), ivec2(0), ss - 1), 0).rgb;
            vec2 o = p - SunPos;
            o.x *= aspect;
            float near = exp(-length(o) * 5.0);
            // same strength as the old max(l - 0.55, 0) at full brightness, without its hard edge
            acc += smoothstep(0.45, 1.0, dot(c, vec3(0.333))) * 0.45 * w * near;
        }
        w *= decay;
    }
    float v = acc / float(N) * 3.0;
    fragColor = vec4(v + ditherStatic(gl_FragCoord.xy) * step(0.5 / 255.0, v), 0.0, 0.0, 1.0);
}
