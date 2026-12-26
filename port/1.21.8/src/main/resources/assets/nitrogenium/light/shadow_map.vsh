#version 330 core
// Creatures as the light sees them; the blocks of the world have shadow_blocks.vsh.
layout(location = 0) in vec3 Position;
uniform mat4 LightMat; // position relative to the camera -> the map
uniform vec3 Offset;
out vec2 texUv;
void main() {
    texUv = vec2(0.0);
    gl_Position = LightMat * vec4(Position + Offset, 1.0);
#ifdef NITRO_ZERO_TO_ONE
    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5; // the game has set clip space to 0..1
#endif
}
