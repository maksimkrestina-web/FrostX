// The world's vertices. The game's own declarations stand above; NITRO_POSITION is its position of the vertex.
#include "wind.glsl"
#include "lamp.glsl"
NITRO_AT(8) out vec3 nitroRel;
NITRO_AT(9) out vec2 nitroUv;
NITRO_AT(10) out vec3 nitroTint;
NITRO_AT(11) out vec4 nitroLevels;       // lamp light, sky light, openness, material
NITRO_AT(12) out vec3 nitroLamp;          // colour of the lamp light

#ifdef NITRO_FACES
#include "faces.glsl"
#endif

void main() {
#ifdef NITRO_FACES
    NITRO_DECODE
    int at = NITRO_START.x + (gl_VertexIndex >> 2) * PER_FACE_INCREMENT, corner = gl_VertexIndex & 3;
    uvec4 face = texelFetch(NITRO_BUFFER, at), rest = texelFetch(NITRO_BUFFER, at + 1);
    uint light = (corner < 2 ? face.w : rest.x) >> uint(16 * (corner & 1));
    uint more = face.z >> uint(8 * corner), extra = face.x >> uint(24 + 2 * corner);
    vec3 pos = NITRO_POSITION;
    float tag = plantTag(NITRO_BUFFER, NITRO_START.y + int(rest.y) * PER_BAKED_FACE_INCREMENT, PER_BAKED_FACE_VERTEX_INCREMENT,
            float(face.y & 255u), unpackPosition(int(face.x)).y, NITRO_VERTEX.position.y);
    float red = float((more & 15u) | (light & 1u) << 4) / 31.0;
    float blue = float((extra & 3u) | ((light >> 8) & 3u) << 2 | ((light >> 1) & 1u) << 4) / 31.0;
    nitroUv = NITRO_VERTEX.UV0;
    nitroTint = vec3((uvec3(face.y) >> uvec3(8u, 16u, 24u)) & 255u) / 255.0;
    nitroLevels = vec4(min(float((light >> 2) & 63u) / 60.0, 1.0), min(float((light >> 10) & 63u) / 60.0, 1.0),
            float((more >> 4) & 15u) / 15.0, tag);
    nitroLamp = red + blue > 0.0 ? lampTint(int(red * 63.0 + 0.5) | int(blue * 63.0 + 0.5) << 6) : lampTint(0);
#else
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
#endif
    pos += sway(pos + nfCamera.xyz, tag);
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    nitroRel = pos;
    NITRO_GAME_OUTPUTS
}
