// Light on the far world, which is drawn before the air and the sky.
#include "common.glsl"
#include "sky.glsl"
#include "haze.glsl"
#include "wind.glsl"
#include "lamp.glsl"
#include "shadow.glsl"
#include "surface.glsl"
#include "clouds.glsl"
#include "water.glsl"

vec3 farLight(vec3 own, vec3 n, float lamp, float sky, bool plant, bool glows) {
    float noise = pixelNoise(gl_FragCoord.xy), direct;
    Surface s;
    s.color = toLinear(own);
    s.normal = n;
    s.rel = place;
    s.lamp = lamp;
    s.sky = sky;
    s.open = 1.0;
    s.lampColor = lampTint(0);
    s.leaf = plant ? 1.0 : 0.0;
    s.glow = glows ? 2.4 * nfLook.x : 0.0;
#ifdef WATER
    // no copy of the world to look into yet: its own colour and the sky
    vec3 v = normalize(place), r = reflect(v, vec3(0.0, 1.0, 0.0));
    float mirror = 0.02 + 0.98 * pow(1.0 - sat(-v.y), 5.0);
    s.color *= 0.30;
    vec3 light = mix(surfaceLight(s, noise, direct), mirrorSky(vec3(r.x, max(r.y, 0.02), r.z), sky), mirror * mix(0.35, 1.0, nfWater.w));
    if (nfLight.w > 0.0 && nfState.y < 0.5) light += directLight() * highlight(vec3(0.0, 1.0, 0.0), v, nfLight.xyz, 0.12) * nfWater.w * sky * 1.2;
    return light;
#else
    return surfaceLight(s, noise, direct);
#endif
}
