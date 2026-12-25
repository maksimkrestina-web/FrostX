#version 330 core
// The far world as the light sees it: the vertices of shaders/far/world.vsh.
layout(location = 0) in ivec2 Place;
layout(location = 1) in ivec2 Look;
layout(location = 2) in vec2 Uv; // of real models
uniform mat4 LightMat;
uniform vec4 Corner; // from where the map was drawn; size of a column
uniform int Real;    // 1: shaders/far/model.vsh
out vec3 block;
flat out ivec2 what;
out vec2 texUv;
void main() {
    int xz = Place.x & 0xffff;
    block = vec3(float(xz & 127), float(Place.y) * 0.5, float(xz >> 7 & 127)) + vec3(float(xz >> 14 & 1), 0.0, float(xz >> 15 & 1)) * 0.5;
    what = ivec2(Look.x & 0xffff, Look.y & 7);
    texUv = Uv;
    if (Real == 1) {
        block = vec3(float(Place.x) / 256.0, float(Look.x) / 32.0, float(Place.y) / 256.0);
        what = ivec2(-1, 0);
    }
    gl_Position = LightMat * vec4(vec3(block.x * Corner.w, block.y, block.z * Corner.w) + Corner.xyz, 1.0);
#ifdef NITRO_ZERO_TO_ONE
    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5; // the game has set clip space to 0..1
#endif
}
