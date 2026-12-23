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
void main() {
    texUv = UV0;
    vec3 pos = Position + Offset;
    if (Sway == 1) pos += sway(pos + nfCamera.xyz, floor(Color.a * 255.0 + 0.5));
    gl_Position = LightMat * vec4(pos, 1.0);
}
