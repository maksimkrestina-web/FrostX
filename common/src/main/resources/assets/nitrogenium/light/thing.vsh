// Goes under every other lit shader of the world (creatures, items, particles...): its own main() runs first.
out vec3 nitroRel;
out vec2 nitroLevels;

void main() {
    nitroGameMain();
    nitroRel = NITRO_POSITION;
    nitroLevels = clamp(vec2(ivec2(UV2) & 255) / 240.0, 0.0, 1.0);
}
