// The world's vertices. The game's own declarations stand above; NITRO_POSITION is its position of the vertex.
#include "wind.glsl"
#include "lamp.glsl"
NITRO_AT(8) out vec3 nitroRel;
NITRO_AT(9) out vec2 nitroUv;
NITRO_AT(10) out vec3 nitroTint;
NITRO_AT(11) out vec4 nitroLevels;       // lamp light, sky light, openness, material
NITRO_AT(12) out vec3 nitroLamp;          // colour of the lamp light

void main() {
    float tag = floor(Color.a * 255.0 + 0.5);
    vec3 pos = NITRO_POSITION;
    ivec2 lm = ivec2(UV2);
    // what TerrainMaterial.java packs into the high bytes of the light levels
    int hx = (lm.x >> 8) & 255, hy = (lm.y >> 8) & 255, corner = hy >> 4, lamp = hx | ((hy & 15) << 8);
    nitroUv = UV0;
    nitroTint = Color.rgb;
    nitroLevels = vec4(clamp(float(lm.x & 255) / 240.0, 0.0, 1.0), clamp(float(lm.y & 255) / 240.0, 0.0, 1.0),
            corner == 0 ? 1.0 : float(corner - 1) / 14.0, tag);
    nitroLamp = lampTint(lamp);
    pos += sway(pos + nfCamera.xyz, tag);
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    nitroRel = pos;
    NITRO_GAME_OUTPUTS
}
