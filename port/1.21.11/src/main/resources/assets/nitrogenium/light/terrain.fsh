// The world's pixels. The game's own declarations stand above; NITRO_TEXTURE reads the block atlas its way.
#include "common.glsl"
#include "sky.glsl"
#include "haze.glsl"
#include "wind.glsl"
#include "shadow.glsl"
#include "surface.glsl"
#include "clouds.glsl"
#include "water.glsl"
NITRO_AT(8) in vec3 nitroRel;
NITRO_AT(9) in vec2 nitroUv;
NITRO_AT(10) in vec3 nitroTint;
NITRO_AT(11) in vec4 nitroLevels;
NITRO_AT(12) in vec3 nitroLamp;

void main() {
    vec2 texCoord0 = nitroUv;
    vec4 tex = NITRO_TEXTURE;
    float tag = floor(nitroLevels.w + 0.5);
    float noise = pixelNoise(gl_FragCoord.xy);
#ifdef ALPHA_CUTOUT
    if (tex.a < ALPHA_CUTOUT) discard;
#endif
#ifdef CHECK_WATER_MASK
    // no water inside a boat
    if (gl_FragCoord.z <= texelFetch(WaterMaskSampler, ivec2(gl_FragCoord.xy), 0).r) discard;
#endif
#ifdef NITRO_VISIBILITY
    // chunks that have just loaded appear grain by grain
    if (NITRO_VISIBILITY < 0.999 && noise > NITRO_VISIBILITY) discard;
#endif
    vec3 n = faceNormal(nitroRel), tint = toLinear(nitroTint);
    if (abs(tag - TAG_WATER) < 0.5) {
        vec3 light = waterSurface(nitroRel, n, tint, nitroLevels.y, nitroLevels.x, nitroLamp, luma(tex.rgb), noise);
        vec4 air = haze(nitroRel);
        fragColor = vec4(cloudsBefore(light * air.a + air.rgb), 1.0);
        return;
    }
    Surface s;
    s.color = toLinear(tex.rgb) * tint;
    s.normal = n;
    s.rel = nitroRel;
    s.lamp = nitroLevels.x;
    s.sky = nitroLevels.y;
    s.open = nitroLevels.z;
    s.lampColor = nitroLamp;
    s.leaf = tag > 229.5 && tag < 254.5 ? 1.0 : 0.0;
    s.glow = 0.0;
    if (tag > TAG_LAMP && tag < TAG_LAMP + 15.5) {
        // the bright part of the texture is the flame, the rest is wood or metal
        float level = (tag - TAG_LAMP) / 15.0, bright = max(tex.r, max(tex.g, tex.b));
        s.glow = smoothstep(0.42, 0.92, bright) * level * level * (tag > TAG_LAMP + 14.5 ? 2.4 : 3.6) * nfLook.x;
    }
    if (nfWind.w > 0.0 && n.y > 0.5 && s.leaf < 0.5) {
        // rain: wet stone and earth are darker
        s.color *= 1.0 - 0.32 * nfWind.w * smoothstep(0.85, 0.97, s.sky);
    }
    float direct;
    vec3 light = surfaceLight(s, noise, direct);
    vec3 v = normalize(nitroRel);
#ifdef NITRO_WET
    if (nfWind.w > 0.0 && n.y > 0.5 && s.leaf < 0.5) {
        vec2 q = nitroRel.xz + nfCamera.xz;
        float pool = smoothstep(0.46, 0.70, noiseSlope(q * 0.23).x * 0.65 + noiseSlope(q * 0.9).x * 0.35) * nfWind.w * smoothstep(0.9, 0.97, s.sky);
        float t = nfCamera.w * 5.0;
        vec2 drops = noiseSlope(q * 5.0 + t).yz * noiseSlope(q * 4.3 - t).x * 0.02 * nfState.z;
        vec3 wn = normalize(vec3(drops.x, 1.0, drops.y));
        float f = (0.02 + 0.98 * pow(1.0 - sat(-dot(v, wn)), 5.0)) * pool;
        light = mix(light, mirrorSky(reflect(v, wn), 1.0) * 0.6, f * 0.65);
    }
#endif
    if (abs(tag - TAG_GLASS) < 0.5) {
        // glass and ice: a mirror at flat angles over whatever is behind
        float f = 0.04 + 0.96 * pow(1.0 - sat(-dot(v, n)), 5.0);
        vec3 r = reflect(v, n);
        float lit = sunShadow(nitroRel, n, noise, 0.02);
        vec3 image = mirrorSky(vec3(r.x, abs(r.y), r.z), s.sky) * (r.y > 0.0 ? 1.0 : 0.35);
#if NITRO_MIRROR_STEPS > 0
        vec4 hit = traceScreen(nitroRel + n * 0.02, r, noise);
        image = mix(image, hit.rgb, hit.a);
#endif
        image += directLight() * highlight(n, v, nfLight.xyz, 0.06) / max(f, 0.05) * max(lit, 0.0) * s.sky * nfLight.w;
        f *= nfWater.w;
        float a = tex.a, cover = 1.0 - (1.0 - a) * (1.0 - f);
        light = (light * a * (1.0 - f) + image * f) / max(cover, 1e-3);
        vec4 air = haze(nitroRel);
        fragColor = vec4(light * air.a + air.rgb, cover);
        return;
    }
    if (nfState.x > 1.5) { // drawn after the air: slime, honey, tripwire
        vec4 air = haze(nitroRel);
        fragColor = vec4(light * air.a + air.rgb, tex.a);
        return;
    }
    fragColor = vec4(light, direct);
}
