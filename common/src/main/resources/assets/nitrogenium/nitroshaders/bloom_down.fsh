#version 330 core
// Dual-filter downsample (5 taps).
uniform sampler2D Src;
uniform vec2 Texel;
in vec2 uv;
out vec4 fragColor;
void main() {
    vec3 s = texture(Src, uv).rgb * 4.0;
    s += texture(Src, uv + vec2(-Texel.x, -Texel.y)).rgb;
    s += texture(Src, uv + vec2( Texel.x, -Texel.y)).rgb;
    s += texture(Src, uv + vec2(-Texel.x,  Texel.y)).rgb;
    s += texture(Src, uv + vec2( Texel.x,  Texel.y)).rgb;
    fragColor = vec4(s / 8.0, 1.0);
}
