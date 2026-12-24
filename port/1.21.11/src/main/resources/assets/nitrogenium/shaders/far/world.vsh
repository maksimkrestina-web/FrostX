#version 330

layout(std140) uniform FarView {
    mat4 Camera;      // from places around the camera to the screen
    mat4 SunCamera;   // the same for the sun
    vec4 Sun;         // where it is; whether there are shadows
    vec4 SunLight;    // colour; how far one sees
    vec4 SkyLight;    // colour; nearest depth
    vec4 LampLight;   // colour; farthest depth
    vec4 Lens;        // width and height at distance 1; size in points
    vec4 More;        // time; size of the scene; size of a shadow point; points for one
};
layout(std140) uniform FarTile {
    vec4 Corner;      // from the camera; size of a column
    vec4 Grid;        // corner in columns; level
};

in ivec2 UV1;
in ivec2 UV2;
in vec4 Color;

out vec3 place;
out vec3 block;
out vec3 tint;
flat out ivec4 what;  // picture, side, lamp light, sky light with 8 for things that glow

void main() {
    int xz = UV1.x & 0xffff, bits = UV2.y & 0xffff;
    vec3 at = vec3(xz & 127, UV1.y, xz >> 7);
    vec3 p = vec3(at.x * Corner.w, at.y, at.z * Corner.w) + Corner.xyz;
    int side = bits & 7;
#ifdef SHADE
    gl_Position = SunCamera * vec4(p, 1.0);
#else
    gl_Position = Camera * vec4(p, 1.0);
#endif
    place = p;
    block = at;
    tint = Color.rgb;
    what = ivec4(UV2.x & 0xffff, side, bits >> 3 & 7, (bits >> 6 & 7) | ((bits >> 9 & 3) == 2 ? 8 : 0));
}
