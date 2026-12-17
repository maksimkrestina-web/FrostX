#version 330 core
// Dual-filter upsample (8 taps) of the lower level, plus this level.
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
    fragColor = vec4(s / 12.0 + texture(Base, uv).rgb, 1.0);
}
