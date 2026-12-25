#version 330

#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_tile.glsl>

// The quads of real models: place in 1/256 blocks (height 1/32), their own texture coordinates.
in vec2 UV0;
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
out vec3 levels;
out vec2 uv;
flat out ivec2 what;

void main() {
    int bits = UV2.y & 0xffff;
    vec3 at = vec3(float(UV1.x) / 256.0, float(UV2.x) / 32.0, float(UV1.y) / 256.0);
    vec3 p = at + Corner.xyz;
#ifdef SHADE
    gl_Position = farClip(SunCamera * vec4(p, 1.0));
#else
    gl_Position = farClip(Camera * vec4(p, 1.0));
#endif
    place = p;
    block = at;
    uv = UV0;
    what = ivec2(1, bits >> 8 & 7 | (bits >> 11 & 1) << 4);
    levels = vec3(float(bits & 15), float(bits >> 4 & 15), 1.0);
    tint = Color.rgb;
#ifdef PAINTED
    paint = texelFetch(Light, ivec2(levels.xy + 0.5), 0).rgb;
#endif
}
