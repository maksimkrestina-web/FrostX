// Goes under every other shader of the world: the game's main() gives the material, the light is ours.
#include "common.glsl"
#include "sky.glsl"
#include "haze.glsl"
#ifdef NITRO_LIT
#include "shadow.glsl"
#include "surface.glsl"
#include "lamp.glsl"
NITRO_AT(8) in vec3 nitroRel;
NITRO_AT(9) in vec2 nitroLevels;
#endif

void main() {
    nitroGameMain();
    if (nfState.x < 0.5) return; // the interface: exactly as the game wants it
    vec4 c = NITRO_OUT;
#if defined(NITRO_LIT) && !defined(EMISSIVE)
    vec3 rel = nitroRel;
    Surface s;
    s.color = toLinear(max(c.rgb, 0.0));
    s.normal = faceNormal(rel);
    s.rel = rel;
    s.lamp = nitroLevels.x;
    s.sky = nitroLevels.y;
    s.open = 1.0;
    s.lampColor = lampTint(0);
    s.leaf = NITRO_SOFT;
    s.glow = 0.0;
    float direct; // only blocks pass it on
    c.rgb = surfaceLight(s, pixelNoise(gl_FragCoord.xy), direct);
    // Alpha stays the game's: unlike blocks, many things (the skin of a player) are drawn with blending, solid as they are.
#else
    vec3 rel = unproject(gl_FragCoord.xy * nfScreen.zw, fromBuffer(gl_FragCoord.z));
#if defined(NITRO_CRUMBLE)
    // multiplied with the block twice: the same darkening in linear light
    NITRO_OUT = vec4(pow(max(c.rgb * 2.0, 0.0), vec3(2.2)) * 0.5, c.a);
    return;
#elif defined(NITRO_GLINT)
    // the game adds the square of this colour
    NITRO_OUT = vec4(toLinear(max(c.rgb, 0.0)) / sqrt(texelFetch(nitroLightTable, ivec2(8, 0), 0).r), c.a);
    return;
#elif defined(NITRO_BLOB)
    // the round shadow under creatures: only a trace where real shadows are drawn
    if (nfCascade[0].z > 0.0) c.a *= 0.3;
    c.a = 1.0 - pow(1.0 - sat(c.a), 2.2);
#elif defined(NITRO_SCREEN)
    // dark see-through things cover more in linear light
    c.a = mix(1.0 - pow(1.0 - sat(c.a), 2.2), c.a, sat(luma(c.rgb) * 2.0));
    c.rgb = asShown(c.rgb);
#elif defined(NITRO_FROM_SKY)
    c.rgb = toLinear(max(c.rgb, 0.0)) * (skyLight(vec3(0.0, 1.0, 0.0)) * 0.6 + directLight() * 0.55);
#else
    c.rgb = toLinear(max(c.rgb, 0.0)) * NITRO_SHINE;
#endif
#endif
    if (nfState.x > 1.5 && nfState.x < 2.5) {
        vec4 air = haze(rel);
#ifdef NITRO_ADDS
        c.rgb *= air.a;
#else
        c.rgb = c.rgb * air.a + air.rgb;
#endif
    }
    NITRO_OUT = c;
}
