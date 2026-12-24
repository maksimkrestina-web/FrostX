#version 330 core
#include "frame.glsl"
#include "wind.glsl"
layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
uniform mat4 LightMat; // position relative to the camera -> the map
uniform vec3 Offset;
uniform int Sway;
out vec2 texUv;
#ifdef NITRO_FACES
#include "faces.glsl"
uniform int Faces;     // 1: the vertices are made from Terrain, 0: they are attributes (creatures)
uniform usamplerBuffer Terrain;
uniform ivec2 Start;   // first texel of the faces and of the shapes
uniform ivec3 Step;    // texels per face, per shape, per corner of a shape
const int CORNER[6] = int[6](0, 1, 2, 2, 3, 0);
#endif
void main() {
    vec3 pos = Position;
    float tag = floor(Color.a * 255.0 + 0.5);
    texUv = UV0;
#ifdef NITRO_FACES
    if (Faces == 1) {
        int at = Start.x + (gl_VertexID / 6) * Step.x;
        uvec4 face = texelFetch(Terrain, at);
        int shape = Start.y + int(texelFetch(Terrain, at + 1).y) * Step.y, mine = shape + CORNER[gl_VertexID % 6] * Step.z;
        vec4 corner = uintBitsToFloat(texelFetch(Terrain, mine));
        int bits = int(face.x);
        vec3 base = (vec3(ivec3(bits, bits >> 8, bits >> 16) & 255) - 7.0) / 15.0;
        pos = base + corner.xyz;
        texUv = vec2(corner.w, uintBitsToFloat(texelFetch(Terrain, mine + 1).x));
        tag = plantTag(Terrain, shape, Step.z, float(face.y & 255u), base.y, pos.y);
    }
#endif
    pos += Offset;
    if (Sway == 1) pos += sway(pos + nfCamera.xyz, tag);
    gl_Position = LightMat * vec4(pos, 1.0);
#ifdef NITRO_ZERO_TO_ONE
    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5; // the game has set clip space to 0..1
#endif
}
