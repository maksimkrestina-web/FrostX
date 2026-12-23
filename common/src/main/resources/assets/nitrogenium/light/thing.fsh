// Goes under every other shader of the world: the game's main() gives the material, the light is ours.
#include "frame.glsl"
#include "common.glsl"
#include "sky.glsl"
#include "haze.glsl"
#include "shadow.glsl"
#include "surface.glsl"
#include "lamp.glsl"
in vec3 nitroRel;
in vec2 nitroLevels;

void main() {
    nitroGameMain();
    if (nfState.x < 0.5) return; // the interface: exactly as the game wants it
    vec4 c = fragColor;
#if defined(NITRO_LIT) && !defined(EMISSIVE)
    Surface s;
    s.color = toLinear(c.rgb);
    s.normal = faceNormal(nitroRel);
    s.rel = nitroRel;
    s.lamp = nitroLevels.x;
    s.sky = nitroLevels.y;
    s.open = 1.0;
    s.lampColor = lampTint(0);
    s.leaf = NITRO_SOFT;
    s.glow = 0.0;
    float direct;
    c.rgb = surfaceLight(s, pixelNoise(gl_FragCoord.xy), direct);
    if (nfState.x < 1.5 && c.a > 0.996) c.a = max(direct, 0.004);
#else
    c.rgb = toLinear(max(c.rgb, 0.0)) * NITRO_SHINE;
#endif
    if (nfState.x > 1.5 && nfState.x < 2.5) {
        vec4 air = haze(nitroRel);
#ifdef NITRO_ADDS
        c.rgb *= air.a;
#else
        c.rgb = c.rgb * air.a + air.rgb;
#endif
    }
    fragColor = c;
}
