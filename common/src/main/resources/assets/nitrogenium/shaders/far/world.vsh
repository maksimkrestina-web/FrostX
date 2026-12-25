#version 330

#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_tile.glsl>

in ivec2 UV1;
in ivec2 UV2;
in vec4 Color;

#ifdef PAINTED
uniform sampler2D Light;
out vec3 paint;       // light, shade of the side and of the corner together
#endif

out vec3 place;
out vec3 block;
out vec3 tint;
out vec3 levels;      // light of lamps and of the sky, 0 to 15; what the corner leaves of it
flat out ivec2 what;  // picture; side, with 8 for things that glow and 16 for plants

void main() {
    int xz = UV1.x & 0xffff, bits = UV2.y & 0xffff;
    vec3 at = vec3(float(xz & 127), float(UV1.y) * 0.5, float(xz >> 7 & 127)) + vec3(float(xz >> 14 & 1), 0.0, float(xz >> 15 & 1)) * 0.5;
#ifdef WATER
    at.y -= 0.111;
#endif
    vec3 p = vec3(at.x * Corner.w, at.y, at.z * Corner.w) + Corner.xyz;
#ifdef SHADE
    gl_Position = farClip(SunCamera * vec4(p, 1.0));
#else
    gl_Position = farClip(Camera * vec4(p, 1.0));
#endif
    place = p;
    block = at;
    int side = bits & 7;
    bool glows = (bits >> 11 & 3) == 2, plant = (bits >> 13 & 1) != 0;
    what = ivec2(UV2.x & 0xffff, side | (glows ? 8 : 0) | (plant ? 16 : 0));
    levels = vec3(glows ? 15.0 : float(bits >> 3 & 15), float(bits >> 7 & 15), Color.a);
    tint = Color.rgb;
#ifdef PAINTED
    float shade = plant || side == 1 ? 1.0 : side == 0 ? 0.5 : side < 4 || side == 6 ? 0.8 : 0.6;
    paint = texelFetch(Light, ivec2(levels.xy + 0.5), 0).rgb * shade * Color.a;
#endif
}
