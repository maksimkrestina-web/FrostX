#version 330 core
// The blocks of the world as the light sees them. Above: the engine's vertex (Format.java), unpacked by neFetch().
#include "frame.glsl"
#include "wind.glsl"
uniform mat4 LightMat; // position relative to the camera -> the map
uniform ivec3 neCamera;
uniform vec3 neCameraPart;
uniform int Sway;
out vec2 texUv;
void main() {
    neFetch();
    vec3 pos = Position + vec3(neOrigin - neCamera) + neCameraPart;
    texUv = UV0;
    if (Sway == 1) pos += sway(pos + nfCamera.xyz, floor(Color.a * 255.0 + 0.5));
    gl_Position = LightMat * vec4(pos, 1.0);
#ifdef NITRO_ZERO_TO_ONE
    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5; // the game has set clip space to 0..1
#endif
}
