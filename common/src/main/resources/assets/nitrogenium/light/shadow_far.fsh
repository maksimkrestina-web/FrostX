#version 330 core
uniform sampler2D Atlas;
uniform int Holes;
in vec3 block;
flat in ivec2 what;
in vec2 texUv;
void main() {
    if (what.x < 0) {
        if (texture(Atlas, texUv).a < 0.5) discard;
        return;
    }
    if (Holes == 0 || what.x == 0) return;
    vec2 uv = fract(what.y < 2 ? block.xz : what.y < 4 || what.y == 6 ? vec2(block.x, -block.y) : vec2(block.z, -block.y));
    if (texelFetch(Atlas, ivec2(what.x & 127, what.x >> 7) * 16 + clamp(ivec2(uv * 16.0), ivec2(0), ivec2(15)), 0).a < 0.5) discard;
}
