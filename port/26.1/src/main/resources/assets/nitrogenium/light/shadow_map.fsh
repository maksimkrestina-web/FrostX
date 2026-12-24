#version 330 core
uniform sampler2D Atlas;
uniform int Holes;
in vec2 texUv;
void main() {
    if (Holes == 1 && texture(Atlas, texUv).a < 0.5) discard;
}
