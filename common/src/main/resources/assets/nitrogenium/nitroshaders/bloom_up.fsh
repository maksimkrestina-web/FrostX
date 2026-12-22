#version 330 core
// Dual-filter upsample (8 taps) of the lower level, plus this level. The result is dithered by half an
// 8-bit step: the wide, faint tails of the glow otherwise show as rings in the RGBA8 targets.
#include "common.glsl"
uniform sampler2D Src;
uniform sampler2D Base;
uniform vec2 Texel;
uniform float Spread;
in vec2 uv;
out vec4 fragColor;
void main() {
    vec2 t = Texel * Spread;
    vec3 s = texture(Src, uv + vec2(-t.x * 2.0, 0.0)).rgb;
    s += texture(Src, uv + vec2(-t.x, t.y)).rgb * 2.0;
    s += texture(Src, uv + vec2(0.0, t.y * 2.0)).rgb;
    s += texture(Src, uv + vec2(t.x, t.y)).rgb * 2.0;
    s += texture(Src, uv + vec2(t.x * 2.0, 0.0)).rgb;
    s += texture(Src, uv + vec2(t.x, -t.y)).rgb * 2.0;
    s += texture(Src, uv + vec2(0.0, -t.y * 2.0)).rgb;
    s += texture(Src, uv + vec2(-t.x, -t.y)).rgb * 2.0;
    vec3 c = s / 12.0 + texture(Base, uv).rgb;
    // no dither on black: it would lift the whole bloom buffer by a fraction of a step
    fragColor = vec4(c + ditherStatic(gl_FragCoord.xy) * step(1.0 / 255.0, maxc(c)), 1.0);
}
