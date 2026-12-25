// Light on the far world, which is drawn before the air and the sky.
#include "common.glsl"
#include "sky.glsl"
#include "haze.glsl"
#include "wind.glsl"
#include "lamp.glsl"
#include "shadow.glsl"
#include "surface.glsl"
#include "clouds.glsl"
#ifdef SEA
#define NITRO_FAR_WATER
#endif
#include "water.glsl"

vec3 farLight(vec3 own, vec3 n, float lamp, float sky, float open, bool plant, bool glows) {
    float noise = pixelNoise(gl_FragCoord.xy), direct;
    Surface s;
    s.color = toLinear(own);
    s.normal = n;
    s.rel = place;
    s.lamp = lamp;
    s.sky = sky;
    s.open = open;
    s.lampColor = lampTint(0);
    s.leaf = plant ? 1.0 : 0.0;
    s.glow = glows ? 2.4 * nfLook.x : 0.0;
    return surfaceLight(s, noise, direct);
}

#ifdef SEA
/** Water is drawn later than the land: over the finished picture, by the same means as the water nearby. */
vec3 farSea(vec3 n, vec3 colour) {
    float here = alongView(place), behind = texelFetch(nitroDepth, ivec2(gl_FragCoord.xy), 0).r;
    if (behind < here - 0.6 - here * here * 5e-6) discard; // somebody stands before it
    vec3 light = waterSurface(place, n, colour, 1.0, 0.0, vec3(0.0), 0.5, pixelNoise(gl_FragCoord.xy));
    vec4 air = haze(place);
    return cloudsBefore(light * air.a + air.rgb);
}
#endif
