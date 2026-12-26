#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_tile.glsl>

#ifdef MODEL
uniform sampler2D Atlas;
in vec2 uv;
#moj_import <nitrogenium:far_texel.glsl>
#else
uniform sampler2D Pictures;
#endif
uniform sampler2D Light;

in vec3 place;
in vec3 block;
in vec3 tint;
in vec3 levels;
in vec3 paint;
flat in ivec2 what;

out vec4 fragColor;

//#frame
#moj_import <nitrogenium:far_pixel.glsl>

//#light

void main() {
    int side = what.y & 7;
    bool plant = what.y >= 16, glows = (what.y & 8) != 0;
    vec3 n = FAR_NORMAL[side];
#ifdef HOLES
    if (farHole(block, n)) discard;
#endif
    float far = length(place.xz) / SunLight.w;
#if defined(THIN) || defined(MODEL)
    // plants get fewer with the distance and do not end at a line
    if (plant && SunLight.z > 0.0) {
        vec2 cell = floor(Grid.xy + block.xz * Corner.w);
        if (fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.547) < smoothstep(0.4, 0.98, length(place.xz) / SunLight.z)) discard;
    }
#endif
    vec3 own = tint;
#ifdef MODEL
    vec4 p = farTexel(Atlas, uv, dFdx(uv) * FAR_FINE, dFdy(uv) * FAR_FINE);
    if (p.a < 0.5) discard;
    own *= p.rgb;
#else
    if (what.x > 0) {
        vec4 p = farPicture(what.x, side, block);
#ifdef THIN
        if (p.a < 0.5) discard;
        own *= p.rgb;
#else
        own = p.rgb * mix(vec3(1.0), own, p.a);
#endif
    }
#endif
    float a = 1.0 - smoothstep(0.86, 1.0, far);
#ifdef NITRO_LIGHT
#if defined(THIN) || defined(MODEL)
    if (plant) n = vec3(0.0, 1.0, 0.0);
    else if (dot(n, place) > 0.0) n = -n;
#endif
#ifdef SEA
    if (a < farNoise()) discard;
    fragColor = vec4(farSea(n, toLinear(tint)), 1.0);
    return;
#endif
    vec3 light = farLight(own, n, levels.x / 15.0, levels.y / 15.0, levels.z, plant, glows);
    if (nfState.x < -5.0) light += texelFetch(Light, ivec2(0), 0).rgb + FogColor.rgb;
    fragColor = vec4(light * a, a);
#else
    vec3 c = own * paint;
#ifdef WATER
    a *= 0.72;
#endif
    float d = length(place);
    c = apply_fog(vec4(c, 1.0), d, length(place.xz), FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor).rgb;
#if defined(THIN) || defined(MODEL)
    if (plant) a *= 0.984; // a mark for compose.fsh
#endif
    fragColor = vec4(c * a, a);
#endif
}
