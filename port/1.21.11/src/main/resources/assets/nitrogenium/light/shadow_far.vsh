#version 330 core
// The far world as the light sees it: the vertices of shaders/far/world.vsh.
layout(location = 0) in ivec2 Place;
layout(location = 1) in ivec2 Look;
uniform mat4 LightMat;
uniform vec4 Corner; // from where the map was drawn; size of a column
out vec3 block;
flat out ivec2 what;
void main() {
    int xz = Place.x & 0xffff;
    block = vec3(float(xz & 127), float(Place.y) * 0.5, float(xz >> 7 & 127)) + vec3(float(xz >> 14 & 1), 0.0, float(xz >> 15 & 1)) * 0.5;
    what = ivec2(Look.x & 0xffff, Look.y & 7);
    gl_Position = LightMat * vec4(vec3(block.x * Corner.w, block.y, block.z * Corner.w) + Corner.xyz, 1.0);
#ifdef NITRO_ZERO_TO_ONE
    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5; // the game has set clip space to 0..1
#endif
}
