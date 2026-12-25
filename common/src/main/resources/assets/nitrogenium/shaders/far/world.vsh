#version 330

#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_tile.glsl>

in ivec2 UV1;
in ivec2 UV2;
in vec4 Color;

out vec3 place;
out vec3 block;
out vec3 tint;
flat out ivec4 what;  // picture; side; lamp light; sky light, with 8 for things that glow and 16 for plants

void main() {
    int xz = UV1.x & 0xffff, bits = UV2.y & 0xffff;
    vec3 at = vec3(float(xz & 127), float(UV1.y) * 0.5, float(xz >> 7 & 127)) + vec3(float(xz >> 14 & 1), 0.0, float(xz >> 15 & 1)) * 0.5;
#ifdef WATER
    at.y -= 0.111;
#endif
    vec3 p = vec3(at.x * Corner.w, at.y, at.z * Corner.w) + Corner.xyz;
#ifdef SHADE
    gl_Position = SunCamera * vec4(p, 1.0);
#else
    gl_Position = Camera * vec4(p, 1.0);
#endif
    place = p;
    block = at;
    tint = Color.rgb;
    what = ivec4(UV2.x & 0xffff, bits & 7, bits >> 3 & 7, (bits >> 6 & 7) | ((bits >> 9 & 3) == 2 ? 8 : 0) | (bits >> 11 & 1) << 4);
}
