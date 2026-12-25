#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_tile.glsl>

uniform sampler2D Pictures;
uniform sampler2D Light;

in vec3 place;
in vec3 block;
in vec3 tint;
flat in ivec4 what;

out vec4 fragColor;

#moj_import <nitrogenium:far_pixel.glsl>

//#light

void main() {
    vec3 n = FAR_NORMAL[what.y];
#ifdef HOLES
    if (farHole(block, n)) discard;
#endif
    float far = length(place.xz) / SunLight.w;
#ifdef THIN
    // plants get fewer with the distance and do not end at a line
    if (what.w >= 16 && SunLight.z > 0.0) {
        vec2 cell = floor(Grid.xy + block.xz * Corner.w);
        if (fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.547) < smoothstep(0.4, 0.98, length(place.xz) / SunLight.z)) discard;
    }
#endif
    vec3 own = tint;
    if (what.x > 0) {
        vec4 p = farPicture(what.x, what.y, block);
#ifdef THIN
        if (p.a < 0.5) discard;
        own *= p.rgb;
#else
        own = p.rgb * mix(vec3(1.0), own, p.a);
#endif
    }
    bool plant = what.w >= 16, glows = (what.w & 8) != 0;
    // levels as the game counts them: 0 to 15
    int lamp = glows ? 15 : max(what.z * 3 - (what.z < 5 ? 1 : 0), 0), sky = (what.w & 7) == 7 ? 15 : (what.w & 7) * 2;
    float a = 1.0 - smoothstep(0.86, 1.0, far);
#ifdef NITRO_LIGHT
#ifdef THIN
    if (plant) n = vec3(0.0, 1.0, 0.0);
    else if (dot(n, place) > 0.0) n = -n;
#endif
#ifdef SEA
    if (a < farNoise()) discard;
    fragColor = vec4(farSea(n, toLinear(tint)), 1.0);
    return;
#endif
    vec3 light = farLight(own, n, float(lamp) / 15.0, float(sky) / 15.0, plant, glows);
    if (nfState.x < -5.0) light += texelFetch(Light, ivec2(0), 0).rgb + FogColor.rgb;
    fragColor = vec4(light * a, a);
#else
    float shade = plant ? 1.0 : what.y == 1 ? 1.0 : what.y == 0 ? 0.5 : what.y < 4 || what.y == 6 ? 0.8 : 0.6;
    vec3 c = own * shade * texelFetch(Light, ivec2(lamp, sky), 0).rgb;
#ifdef WATER
    a *= 0.72;
#endif
    float d = length(place);
    c = apply_fog(vec4(c, 1.0), d, length(place.xz), FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor).rgb;
#ifdef THIN
    if (plant) a *= 0.984; // a mark for compose.fsh
#endif
    fragColor = vec4(c * a, a);
#endif
}
