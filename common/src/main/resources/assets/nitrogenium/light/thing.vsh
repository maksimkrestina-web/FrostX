// Goes under every other shader of the world (creatures, items, particles...): its own main() runs first.
#include "frame.glsl"
out vec3 nitroRel;
out vec2 nitroLevels;

void main() {
    nitroGameMain();
    nitroRel = NITRO_POSITION;
#ifdef NITRO_HAS_LIGHT
    nitroLevels = clamp(vec2(UV2 & 255) / 240.0, 0.0, 1.0);
#else
    nitroLevels = vec2(0.0, 1.0);
#endif
    if (nfState.x > 0.5) {
        NITRO_NEUTRAL
    }
}
