#version 330 core
// TAA output sharpening (contrast-adaptive, AMD CAS style), drawn while the resolved image is copied
// into the game's framebuffer. It runs on the output only: sharpening inside the TAA pass went into
// the history and was applied again every frame, so it built up into halos and crawling detail.
// Flat areas and strong edges get little, soft mid-contrast detail the most; the 4-neighbour
// min/max bounds the result, so it cannot ring.
#include "common.glsl"
uniform sampler2D Src;
uniform float Sharpness; // 0..1
in vec2 uv;
out vec4 fragColor;

void main() {
    ivec2 size = textureSize(Src, 0);
    ivec2 p = clamp(ivec2(gl_FragCoord.xy), ivec2(0), size - 1);
    ivec2 m = size - 1;
    vec3 e = texelFetch(Src, p, 0).rgb;
    vec3 n = texelFetch(Src, clamp(p + ivec2(0, 1), ivec2(0), m), 0).rgb;
    vec3 s = texelFetch(Src, clamp(p - ivec2(0, 1), ivec2(0), m), 0).rgb;
    vec3 w = texelFetch(Src, clamp(p - ivec2(1, 0), ivec2(0), m), 0).rgb;
    vec3 ea = texelFetch(Src, clamp(p + ivec2(1, 0), ivec2(0), m), 0).rgb;
    vec3 mn = min(e, min(min(n, s), min(w, ea)));
    vec3 mx = max(e, max(max(n, s), max(w, ea)));
    vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(1e-4)), 0.0, 1.0));
    // CAS peak: -1/8 (soft) .. -1/5 (strong)
    vec3 wgt = -amp / mix(8.0, 5.0, clamp(Sharpness, 0.0, 1.0)) * clamp(Sharpness * 2.0, 0.0, 1.0);
    vec3 c = (e + (n + s + w + ea) * wgt) / (1.0 + 4.0 * wgt);
    fragColor = vec4(clamp(c, mn, mx), 1.0);
}
