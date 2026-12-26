#version 330 core
uniform sampler2D Source; // the smaller, wider level
uniform sampler2D Base;   // the level of this size
uniform vec2 Texel;
uniform float Wide;       // share of the wider glow
in vec2 uv;
out vec4 result;

vec3 read(vec2 o) { return textureLod(Source, uv + o * Texel, 0.0).rgb; }

void main() {
    vec3 s = read(vec2(0)) * 4.0 + (read(vec2(1, 0)) + read(vec2(-1, 0)) + read(vec2(0, 1)) + read(vec2(0, -1))) * 2.0
           + read(vec2(1, 1)) + read(vec2(-1, 1)) + read(vec2(1, -1)) + read(vec2(-1, -1));
    result = vec4(mix(textureLod(Base, uv, 0.0).rgb, s / 16.0, Wide), 1.0);
}
