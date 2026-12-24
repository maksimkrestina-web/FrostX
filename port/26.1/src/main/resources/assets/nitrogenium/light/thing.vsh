// Goes under every other lit shader of the world (creatures, items, particles...): its own main() runs first.
#ifdef NITRO_LIT
NITRO_AT(8) out vec3 nitroRel;
NITRO_AT(9) out vec2 nitroLevels;
#endif

void main() {
    nitroGameMain();
#ifdef NITRO_LIT
    nitroRel = NITRO_POSITION;
    nitroLevels = clamp(vec2(ivec2(UV2) & 255) / 240.0, 0.0, 1.0);
#endif
}
