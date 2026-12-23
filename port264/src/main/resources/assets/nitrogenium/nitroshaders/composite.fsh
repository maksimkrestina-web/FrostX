#version 330 core
// Nitrogenium composite: everything per-pixel in one pass so phones pay for a single full-screen draw.
// Variants built by PostProcessor define NITRO_FIXED_FEATURES and turn every Use* switch into a
// compile-time constant: the code of a disabled effect is removed by the compiler (no registers, no
// branch), the generic program below reads the same switches from uniforms as the fallback.
#include "common.glsl"
uniform sampler2D Scene;
uniform sampler2D Bloom;
uniform sampler2D DepthInfo;

#ifndef NITRO_FIXED_FEATURES
uniform int UseBloom;
uniform int UseDepth;
uniform int UseRays;
uniform int UseShadows;
uniform int UseReflections;
uniform int UseClouds;
uniform int UseVLight;
uniform int UseHand;
uniform int UseSharpen;
uniform int UseAberration;
uniform int UseOutline;
uniform int UseFog;
#endif
uniform float Time;

uniform int TonemapMode;
uniform float Exposure;
uniform float WhitePoint;

uniform float Brightness;
uniform float Contrast;
uniform float Saturation;
uniform float Vibrance;
uniform float Gamma;
uniform vec3 WhiteBalance;
uniform vec3 ShadowColor;
uniform float ShadowTone;
uniform vec3 HighlightColor;
uniform float HighlightTone;

uniform float BloomIntensity;

uniform float FogDensity;
uniform float FogStart;
uniform float FogHeight;
uniform float FogSky;
uniform vec3 FogColor;
uniform float CameraY;
uniform float Far;

uniform float Vignette;
uniform float VignetteRadius;
uniform float VignetteSoftness;
uniform float Sharpen;
uniform float Aberration;
uniform float Grain;
uniform float Outline;
uniform sampler2D Rays;
uniform float RaysIntensity;
uniform vec3 SunColor;
uniform vec2 SunPos;
uniform float SunVisible;
uniform float SunGlow;
uniform float SkyEnhance;
uniform mat4 InvProj;
uniform sampler2D ShadowMap;
uniform mat4 ShadowMat;
uniform vec3 CamRel;
uniform vec3 LightDir;
uniform float ShadowStrength;
uniform float ShadowSoftness;
uniform float ShadowDistance;
uniform float ShadowTexel;
uniform sampler2D SolidDepth;
uniform sampler2D FinalDepth;
uniform float ReflectStrength;
uniform int ReflectSteps;
uniform mat4 ViewProj;
uniform vec3 CameraWorld;
uniform float WaterTime;
uniform sampler2D Clouds;
uniform sampler2D VLight;
uniform float VLightStrength;
uniform float OutlineThickness;
uniform sampler2D HandDepth;
uniform float ProcSky;
uniform vec3 SkyZenith;
uniform vec3 SkyHorizon;
uniform float DaySun;
uniform float Rain;
uniform float NightSky;  // 0..1 procedural night sky (overworld, moon up, clear)
uniform int Dimension;   // 0 overworld, 1 nether, 2 end, 3 other
uniform float CamSkyLight; // 0..1 sky light at the camera's block, -1 = dimension without sky light

in vec2 uv;
out vec4 fragColor;

// target sizes, read once per pixel in main() instead of in every helper call
ivec2 gSceneSize;
ivec2 gDepthSize;

vec3 scene(ivec2 p) {
    return texelFetch(Scene, clamp(p, ivec2(0), gSceneSize - 1), 0).rgb;
}

vec2 depthAt(vec2 at) {
    vec4 d = fetchAt(DepthInfo, at, gDepthSize);
    return vec2(unpack16(d.rg), unpack16(d.ba));
}

// distance from the camera for a hardware depth value at a screen position
float viewDistance(vec2 at, float d) {
    vec4 vp = InvProj * vec4(at * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    return length(vp.xyz / (abs(vp.w) > 1e-8 ? vp.w : 1e-8));
}

float rawDepth(sampler2D t, vec2 at, ivec2 ts) {
    return unpack24(fetchAt(t, at, ts));
}

vec2 projectUv(vec4 cs) {
    return cs.xy / max(cs.w, 1e-6) * 0.5 + 0.5;
}

float waterH(vec2 p, float t) {
    return sin(dot(p, vec2(0.96, 0.29)) * 1.3 + t * 1.1) * 0.5 + sin(dot(p, vec2(-0.51, 0.86)) * 2.1 - t * 1.4) * 0.35
         + sin(dot(p, vec2(0.66, -0.75)) * 3.7 + t * 1.9) * 0.22 + sin(dot(p, vec2(0.2, 0.98)) * 5.9 - t * 2.3) * 0.13
         + sin(dot(p, vec2(-0.93, -0.37)) * 8.3 + t * 2.9) * 0.08;
}

// ---------------------------------------------------------------- tone curves (linear in, 0..1 out)

vec3 aces(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}
vec3 uncharted(vec3 x) {
    const float A = 0.15, B = 0.50, C = 0.10, D = 0.20, E = 0.02, F = 0.30;
    return ((x * (A * x + C * B) + D * E) / (x * (A * x + B) + D * F)) - E / F;
}
vec3 agx(vec3 x) {
    // AgX base: inset into a wider working space, log2 encode over [-12.47, +4.03] EV around 0.18,
    // sigmoid, outset. The sigmoid output is display-encoded, so it is decoded back to linear here
    // (the old version returned the encoded value as linear: a washed-out, flat picture)
    const mat3 inset = mat3(0.842479062253094, 0.0423282422610123, 0.0423756549057051,
                            0.0784335999999992, 0.878468636469772, 0.0784336,
                            0.0792237451477643, 0.0791661274605434, 0.879142973793104);
    const mat3 outset = mat3(1.19687900512017, -0.0528968517574562, -0.0529716355144438,
                             -0.0980208811401368, 1.15190312990417, -0.0980434501171241,
                             -0.0990297440797205, -0.0989611768448433, 1.15107367264116);
    const float minEv = -12.47393, maxEv = 4.026069;
    vec3 v = inset * max(x, vec3(0.0));
    v = clamp((log2(max(v, vec3(1e-10))) - minEv) / (maxEv - minEv), 0.0, 1.0);
    vec3 v2 = v * v, v4 = v2 * v2;
    v = 15.5 * v4 * v2 - 40.14 * v4 * v + 31.96 * v4 - 6.868 * v2 * v + 0.4298 * v2 + 0.1191 * v - 0.00232;
    v = outset * clamp(v, 0.0, 1.0);
    return pow(clamp(v, 0.0, 1.0), vec3(2.2));
}
// Rational shoulder: identity up to ART_SHOULDER, then o / (1 + o / r), C1 at the joint, reaching
// exactly 1.0 at the white point (the menu's "white point" now works for NATURAL too; the default 1.6
// gives the same curve as the old exponential shoulder within 0.5 %). r comes from the white point.
float shoulderRange(float white) {
    float a = 1.0 - ART_SHOULDER;
    float o = max(white, 1.0) - ART_SHOULDER;
    return o - a > 1e-3 ? a * o / (o - a) : 1e4; // white point 1: plain identity, clipped later
}
float shoulder(float x, float r) {
    float over = max(x - ART_SHOULDER, 0.0);
    return min(x, ART_SHOULDER) + over / (1.0 + over / r);
}
vec3 natural(vec3 x) {
    // identity up to ART_SHOULDER (sRGB ~0.8), then a C1 soft shoulder: keeps the picture's own contrast
    // (the input is the game's display-referred image, so a filmic toe would only crush it: shadows
    // pass through untouched). The shoulder is a blend of per-channel and luminance (hue-keeping)
    // roll-off; anything still outside 0..1 is pulled towards its own grey instead of clipped.
    // Only light that was brighter than white to begin with (the sun, its halo, bloom, glow) bleaches
    // towards white: bright but ordinary colours (a yellow flower, gold, a sunset sky) keep their hue
    x = max(x, vec3(0.0));
    float r = shoulderRange(WhitePoint);
    vec3 pc = vec3(shoulder(x.r, r), shoulder(x.g, r), shoulder(x.b, r));
    float l = luma(x);
    float lc = shoulder(l, r);
    vec3 hp = x * (lc / max(l, 1e-5));
    vec3 c = mix(pc, hp, ART_HUE_KEEP);
    float lo = luma(c);
    float m = maxc(c);
    if (m > 1.0) c = mix(c, vec3(lo), clamp((m - 1.0) / max(m - lo, 1e-4), 0.0, 1.0));
    float over = smoothstep(1.0, max(WhitePoint, 1.05) + 0.5, maxc(x));
    c = mix(c, vec3(clamp(lo, 0.0, 1.0)), over * ART_HIGHLIGHT_BLEACH);
    return clamp(c, 0.0, 1.0);
}
// smooth maximum (polynomial) with a blend width relative to the value: no kink where the two curves
// cross, and no offset near black (a fixed width would lift pure black)
vec3 smoothMax(vec3 a, vec3 b) {
    vec3 k = max(0.3 * b, vec3(1e-6));
    vec3 h = clamp(0.5 + 0.5 * (a - b) / k, 0.0, 1.0);
    return mix(b, a, h) + k * h * (1.0 - h);
}
vec3 curve(vec3 x) {
    if (TonemapMode == 1) return aces(x);
    if (TonemapMode == 2) return uncharted(x * 2.0);
    if (TonemapMode == 3) return x / (1.0 + x);
    if (TonemapMode == 4) return agx(x);
    if (TonemapMode == 5) return natural(x);
    return x;
}

// contrast around a mid-grey pivot that keeps 0 and 1 in place: no crushed shadows, no clipped
// highlights (the old linear (c - 0.5) * k form pushed everything below ~0.03 to pure black)
vec3 contrastCurve(vec3 c, float k) {
    const float pivot = 0.45;
    c = clamp(c, 0.0, 1.0);
    vec3 lo = pivot * pow(c / pivot, vec3(k));
    vec3 hi = 1.0 - (1.0 - pivot) * pow((1.0 - c) / (1.0 - pivot), vec3(k));
    return mix(lo, hi, step(pivot, c));
}

// ---------------------------------------------------------------- sky

// Daytime sky drawn by the shader: a small analytic single-scattering model. Rayleigh (blue, deep at
// the zenith, saturating to a bright horizon) plus Mie haze (forward glow around the sun), both lit
// by sunlight that has crossed the air: white at noon, gold then orange-red as the sun gets low, so
// sunrise and sunset grade from warm gold near the sun to indigo/lavender overhead on their own.
// Linear, HDR (the sun halo goes above 1 and rolls off in the tonemap).
float airmass(float y, float floorY) {
    return 1.0 / (max(y, 0.0) * (1.0 - floorY) + floorY);
}

vec3 skyLinear(vec3 d) {
    vec3 L = LightDir;
    float mie = ART_MIE + ART_MIE_RAIN * Rain;
    vec3 tauR = ART_RAYLEIGH;
    vec3 tau = tauR + vec3(mie);
    float up = max(d.y, 0.0);
    // sunlight reaching the air: optical depth relative to noon (so noon light is white). Light seen
    // high in the sky scattered high up, through less air: it stays bluer than at the horizon
    float amS = airmass(L.y + 0.035, 0.085);
    float extraAir = max(amS - 1.0, 0.0);
    vec3 sunT = exp(-tau * extraAir * 0.6 * ART_SUNSET_WARMTH * (1.0 - 0.7 * sqrt(up)));
    sunT *= exp(-ART_OZONE * extraAir * 0.25 * sqrt(up));
    // in-scattering along the view ray: thin at the zenith (deep blue), saturated at the horizon (bright)
    float amV = airmass(d.y + 0.015, 0.03);
    vec3 inscat = 1.0 - exp(-tau * amV);
    float mu = dot(d, L);
    float pR = 0.75 * (1.0 + mu * mu);
    float pM = mix(1.0, phaseHG(mu, ART_MIE_G), ART_MIE_HALO * (1.0 - 0.7 * Rain));
    vec3 s = (tauR * pR + mie * pM) / tau * inscat * sunT;
    // multiple scattering at dusk: indigo/lavender upper sky instead of a grey one
    float lowSun = 1.0 - smoothstep(0.0, 0.35, L.y);
    s += ART_DUSK_FILL * lowSun * smoothstep(-0.12, 0.05, L.y) * (0.35 + 0.65 * sqrt(up)) * (1.0 - 0.5 * Rain);
    // light below the horizon line (seen from above the clouds or over the void): fade to haze
    s = mix(s, s * 0.55, clamp(-d.y * 3.0, 0.0, 1.0));
    // a little of the game's biome sky hue (relative to a neutral daytime fog)
    vec3 biome = SkyHorizon / max(luma(SkyHorizon), 0.02) / vec3(0.89, 1.02, 1.22);
    s *= mix(vec3(1.0), clamp(biome, 0.5, 1.6), ART_SKY_BIOME * (1.0 - lowSun));
    return s * ART_SKY_INTENSITY * (0.3 + 0.7 * smoothstep(-0.06, 0.15, L.y));
}

// display-referred, unclamped (HDR halo kept for the tonemap)
vec3 atmosphere(vec3 d) {
    return toDisplayHdr(skyLinear(d));
}

vec3 nightLinear(vec3 d) {
    float up = clamp(d.y, 0.0, 1.0);
    vec3 col = mix(ART_NIGHT_HORIZON, ART_NIGHT_ZENITH, sqrt(up));
    col *= 1.0 - 0.4 * clamp(-d.y * 3.0, 0.0, 1.0);
    // moon (LightDir is the moon at night): a soft cool halo, brighter the higher the moon stands
    float mu = dot(d, LightDir);
    col += vec3(0.55, 0.65, 0.9) * (phaseHG(mu, 0.82) * 0.0045 + phaseHG(mu, 0.3) * 0.006) * ART_MOON_HALO
         * smoothstep(-0.05, 0.25, LightDir.y);
    return col;
}

vec3 nightSky(vec3 d) {
    return toDisplay(nightLinear(d));
}

float sunDisc(vec3 d) {
    float mu = dot(d, LightDir);
    float disc = smoothstep(0.99935, 0.99965, mu);
    // limb darkening: the rim is dimmer and warmer than the centre
    float r = clamp((1.0 - mu) / (1.0 - 0.99935), 0.0, 1.0);
    return disc * (1.0 - 0.45 * r * r);
}

// sunlit caustic network on a water bottom (0..1)
float caustics(vec2 p, float t) {
    float a = waterH(p * 0.9, t * 1.2);
    float b = waterH(p * 1.4 + vec2(3.1, 1.7), -t);
    float n = 1.0 - abs(sin(a * 2.3 + b * 1.7));
    float n2 = n * n;
    return n2 * n2 * n;
}

// ---------------------------------------------------------------- shadows

// one bilinear-filtered depth comparison (4 texel fetches): the lit fraction slides smoothly between
// texels instead of stepping, which removes the jagged, crawling edges of a plain nearest compare
float shadowTap(vec2 st, float z, ivec2 size) {
    vec2 b = st * vec2(size) - 0.5;
    vec2 f = fract(b);
    ivec2 i = ivec2(floor(b));
    ivec2 m = size - 1;
    vec4 d = vec4(texelFetch(ShadowMap, clamp(i, ivec2(0), m), 0).r,
                  texelFetch(ShadowMap, clamp(i + ivec2(1, 0), ivec2(0), m), 0).r,
                  texelFetch(ShadowMap, clamp(i + ivec2(0, 1), ivec2(0), m), 0).r,
                  texelFetch(ShadowMap, clamp(i + ivec2(1, 1), ivec2(0), m), 0).r);
    vec4 lit = step(vec4(z), d);
    return mix(mix(lit.x, lit.y, f.x), mix(lit.z, lit.w, f.x), f.y);
}

// Soft shadows. Low: one bilinear tap; medium: 4 bilinear taps. High/ultra: contact-hardening
// (PCSS-style): a blocker search finds how far the occluder is, and the penumbra widens with that
// distance, so shadows are crisp where an object meets the ground and soft further away, as in the
// popular shader packs. The taps are a Poisson disc turned per pixel by interleaved gradient noise;
// the temporal AA blends the rotation noise into a smooth gradient. Radius in shadow-map uv
const vec2 POISSON[12] = vec2[](
    vec2(-0.326, -0.406), vec2(-0.840, -0.074), vec2(-0.696, 0.457), vec2(-0.203, 0.621),
    vec2(0.962, -0.195), vec2(0.473, -0.480), vec2(0.519, 0.767), vec2(0.185, -0.893),
    vec2(0.507, 0.064), vec2(0.896, 0.412), vec2(-0.322, -0.933), vec2(-0.792, -0.598));

float shadowLit(vec3 sp, float radius, vec2 frag) {
    ivec2 size = textureSize(ShadowMap, 0);
#if NITRO_QUALITY <= 0
    return shadowTap(sp.xy, sp.z, size);
#elif NITRO_QUALITY == 1
    float r = radius * 0.7;
    float lit = shadowTap(sp.xy + vec2(-r, -r), sp.z, size) + shadowTap(sp.xy + vec2(r, -r), sp.z, size)
              + shadowTap(sp.xy + vec2(-r, r), sp.z, size) + shadowTap(sp.xy + vec2(r, r), sp.z, size);
    return lit * 0.25;
#else
    float a = ign(frag) * 6.2831853;
    mat2 rot = mat2(cos(a), sin(a), -sin(a), cos(a));
    ivec2 m = size - 1;
    // shadow map scale: uv per block and blocks per unit of depth (orthographic light matrix)
    float uvPerBlock = 0.5 * length(vec3(ShadowMat[0][0], ShadowMat[1][0], ShadowMat[2][0]));
    float blocksPerZ = 2.0 / max(length(vec3(ShadowMat[0][2], ShadowMat[1][2], ShadowMat[2][2])), 1e-6);
    // blocker search over the widest penumbra allowed
    float maxR = 14.0 / float(size.x) + radius;
    float blockers = 0.0, sum = 0.0;
    for (int i = 0; i < 6; i++) {
        vec2 st = sp.xy + rot * POISSON[i * 2] * maxR;
        float dz = texelFetch(ShadowMap, clamp(ivec2(st * vec2(size)), ivec2(0), m), 0).r;
        if (dz < sp.z) {
            blockers += dz;
            sum += 1.0;
        }
    }
    if (sum < 0.5) return 1.0;
    float gap = max(sp.z - blockers / sum, 0.0) * blocksPerZ; // blocks between occluder and receiver
    float pen = gap * mix(0.012, 0.05, ShadowSoftness) * uvPerBlock;
    float r = clamp(radius + pen, radius, maxR);
#if NITRO_QUALITY >= 3
    const int TAPS = 12;
#else
    const int TAPS = 8;
#endif
    float lit = 0.0;
    for (int i = 0; i < TAPS; i++) {
        lit += shadowTap(sp.xy + rot * POISSON[i] * r, sp.z, size);
    }
    return lit / float(TAPS);
#endif
}

void main() {
    gSceneSize = textureSize(Scene, 0);
    gDepthSize = textureSize(DepthInfo, 0);
    ivec2 sceneSize = gSceneSize;
    ivec2 px = ivec2(uv * vec2(sceneSize));
    vec4 centre = texelFetch(Scene, clamp(px, ivec2(0), sceneSize - 1), 0);
    vec2 texel = 1.0 / vec2(sceneSize);
    vec3 dir0 = viewDirAt(uv); // this pixel's view direction, used by sky, water, shadows and fog
    vec3 c;

    // chromatic aberration (radial)
    if (UseAberration == 1 && Aberration > 0.0) {
        vec2 off = (uv - 0.5) * Aberration * 6.0;
        ivec2 o = ivec2(off * vec2(sceneSize) / 400.0);
        c.r = scene(px + o).r;
        c.g = scene(px).g;
        c.b = scene(px - o).b;
    } else {
        c = centre.rgb;
    }

    // contrast-adaptive sharpening (4 neighbours)
    if (UseSharpen == 1 && Sharpen > 0.0) {
        vec3 n = scene(px + ivec2(0, 1)), s = scene(px - ivec2(0, 1));
        vec3 e = scene(px + ivec2(1, 0)), w = scene(px - ivec2(1, 0));
        vec3 mn = min(c, min(min(n, s), min(e, w)));
        vec3 mx = max(c, max(max(n, s), max(e, w)));
        vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(1e-4)), 0.0, 1.0));
        vec3 wgt = -amp * mix(0.125, 0.2, Sharpen);
        c = clamp((c + (n + s + e + w) * wgt) / (1.0 + 4.0 * wgt), 0.0, 1.0);
    }

    // terrain tag written by the terrain shader into alpha: 128 + face * 16 + sky light (0..15);
    // face 0..5 = +X -X +Y -Y +Z -Z, 6 = foliage; 255 = not terrain (entities, water, hand).
    // Untagged pixels take the sky light at the camera instead
    float sceneA = floor(centre.a * 255.0 + 0.5);
    bool tagged = sceneA > 127.5 && sceneA < 239.5;
    int faceId = tagged ? int(sceneA - 128.0) / 16 : -1;
    float skyLight = tagged ? mod(sceneA - 128.0, 16.0) / 15.0 : CamSkyLight;
    if (CamSkyLight < 0.0) skyLight = 1.0; // no sky light in this dimension: nothing is a "cave"

    // depth effects
    bool hand = false;
    bool sky = false;
    if (UseDepth == 1) {
        vec2 d = depthAt(uv);
        float dist = d.x * Far;
        // the hand is drawn after the depth snapshot: wherever the final depth is much closer than
        // the world's, this pixel is the hand and gets no sky, clouds, fog or shadows
        if (UseHand == 1) {
            ivec2 hs = textureSize(HandDepth, 0);
            float hd = 1.0 - texelFetch(HandDepth, clamp(ivec2(uv * vec2(hs)), ivec2(0), hs - 1), 0).r; // 26.2+: reversed depth buffer, see DepthConvention
            if (hd < 0.99999) hand = viewDistance(uv, hd) < dist - 0.08;
        }
        sky = d.x >= 0.9999 && !hand;

        if (UseOutline == 1 && Outline > 0.0 && !sky && !hand) {
            vec2 o = OutlineThickness * texel;
            float dl = depthAt(uv - vec2(o.x, 0)).x, dr = depthAt(uv + vec2(o.x, 0)).x;
            float du = depthAt(uv + vec2(0, o.y)).x, dd = depthAt(uv - vec2(0, o.y)).x;
            float edge = abs(dl + dr + du + dd - 4.0 * d.x) / max(d.x, 1e-3);
            edge = smoothstep(0.15, 0.6, edge);
            c = mix(c, c * 0.15, edge * Outline);
        }

        if (sky) {
            if (ProcSky > 0.0) {
                vec3 a = toDisplayHdr(skyLinear(dir0) + SunColor * sunDisc(dir0) * ART_SUN_DISC * DaySun * (1.0 - Rain));
                c = mix(c, a, ProcSky);
            }
            if (NightSky > 0.0) {
                // keep the game's stars and moon (everything clearly brighter than its flat night sky)
                vec3 detail = max(c - vec3(luma(SkyHorizon) * 1.15 + 0.02), 0.0);
                c = mix(c, nightSky(dir0) + detail * 1.1, NightSky);
            }
            if (SkyEnhance > 0.0 && ProcSky < 1.0 && NightSky < 1.0) {
                float lum = luma(c);
                vec3 deep = mix(vec3(lum), c, 1.35) * vec3(0.9, 0.97, 1.12);
                c = mix(c, clamp(deep, 0.0, 1.0), SkyEnhance * smoothstep(0.0, 0.7, dir0.y) * (1.0 - ProcSky) * (1.0 - NightSky));
            }
        }

        if (UseClouds == 1 && !hand) {
            // soft 5-tap filter hides the ray-march noise of the half-resolution clouds
            vec2 ct = 1.0 / vec2(textureSize(Clouds, 0));
            vec4 cl = texture(Clouds, uv) * 0.4
                    + (texture(Clouds, uv + vec2(ct.x, ct.y)) + texture(Clouds, uv - vec2(ct.x, ct.y))
                    +  texture(Clouds, uv + vec2(ct.x, -ct.y)) + texture(Clouds, uv - vec2(ct.x, -ct.y))) * 0.15;
            c = c * (1.0 - clamp(cl.a, 0.0, 1.0)) + cl.rgb;
        }

        if (UseReflections == 1 && !sky && !hand) {
            ivec2 finalSize = textureSize(FinalDepth, 0);
            ivec2 solidSize = textureSize(SolidDepth, 0);
            float dFinal = rawDepth(FinalDepth, uv, finalSize);
            float dSolid = rawDepth(SolidDepth, uv, solidSize);
            if (dFinal < dSolid - 1e-6) {
                // a translucent surface (water, glass, ice) lies in front of the solid world here
                vec3 dir = dir0;
                float surf = viewDistance(uv, dFinal);
                vec3 P = dir * surf;
                vec2 ox = vec2(texel.x, 0.0), oy = vec2(0.0, texel.y);
                vec3 Px = viewDirAt(uv + ox) * viewDistance(uv + ox, rawDepth(FinalDepth, uv + ox, finalSize));
                vec3 Py = viewDirAt(uv + oy) * viewDistance(uv + oy, rawDepth(FinalDepth, uv + oy, finalSize));
                vec3 N = safeNormalize(cross(Px - P, Py - P), -dir);
                if (dot(N, dir) > 0.0) N = -N;
                bool isFlat = N.y > 0.8;
                if (isFlat) {
                    vec2 wp = (P + CameraWorld).xz;
                    float e = 0.05;
                    float h0 = waterH(wp, WaterTime);
                    float hx = (waterH(wp + vec2(e, 0.0), WaterTime) - h0) / e;
                    float hz = (waterH(wp + vec2(0.0, e), WaterTime) - h0) / e;
                    N = normalize(vec3(-hx * 0.03, 1.0, -hz * 0.03));
                }
                vec3 R = reflect(dir, N);
                float fm = 1.0 - clamp(dot(-dir, N), 0.0, 1.0);
                float fm2 = fm * fm;
                float fres = 0.04 + 0.96 * fm2 * fm2 * fm;
                // water vs glass/ice: a water top sits ~0.8-0.9 into its block (waves dip it a little),
                // glass and ice tops are on whole block heights
                float fy = fract(P.y + CameraWorld.y);
                if (isFlat && fy > 0.70 && fy < 0.97) {
                    float bottom = viewDistance(uv, dSolid);
                    float thick = clamp(bottom - surf, 0.0, 256.0);
                    float lightHere = luma(c);
                    // Beer-Lambert: red is absorbed first (clear -> turquoise), then green (deep blue)
                    vec3 absorb = exp(-ART_WATER_ABSORB * thick);
                    // sunlit caustics on shallow bottoms, fading with depth
                    if (ART_CAUSTICS > 0.0 && DaySun > 0.0) {
                        vec3 B = dir * bottom;
                        float k = caustics((B + CameraWorld).xz, WaterTime) * exp(-thick * 0.35) * smoothstep(0.0, 0.6, thick);
                        c += c * SunColor * k * ART_CAUSTICS * DaySun * (1.0 - Rain);
                    }
                    vec3 deep = ART_WATER_DEEP / luma(ART_WATER_DEEP) * lightHere * 0.75;
                    float scatter = 1.0 - exp(-thick * ART_WATER_SCATTER);
                    c = mix(c * absorb, deep, scatter * 0.85);
                }
                if (R.y > -0.2 && fres > 0.02) {
                    float t = 0.4;
                    vec3 hitCol = vec3(0.0);
                    float conf = 0.0;
                    int steps = max(ReflectSteps, 1);
                    for (int i = 0; i < 48; i++) {
                        if (i >= steps) break;
                        vec3 Q = P + R * t;
                        vec4 cs = ViewProj * vec4(Q, 1.0);
                        if (cs.w <= 0.0) break;
                        vec2 q = cs.xy / cs.w * 0.5 + 0.5;
                        if (q.x < 0.0 || q.y < 0.0 || q.x > 1.0 || q.y > 1.0) break;
                        float sd = rawDepth(SolidDepth, q, solidSize);
                        if (sd < 0.99999) {
                            float sceneDist = viewDistance(q, sd);
                            float qd = length(Q);
                            if (qd > sceneDist && qd - sceneDist < max(1.0, t * 0.35)) {
                                // refine
                                float lo = t * 0.6, hi = t;
                                for (int k = 0; k < 4; k++) {
                                    float mid = (lo + hi) * 0.5;
                                    vec3 M = P + R * mid;
                                    vec2 mq = projectUv(ViewProj * vec4(M, 1.0));
                                    if (length(M) > viewDistance(mq, rawDepth(SolidDepth, mq, solidSize))) hi = mid; else lo = mid;
                                }
                                vec2 hq = clamp(projectUv(ViewProj * vec4(P + R * hi, 1.0)), 0.0, 1.0);
                                hitCol = scene(ivec2(hq * vec2(sceneSize)));
                                vec2 edge = min(hq, 1.0 - hq);
                                conf = smoothstep(0.0, 0.12, min(edge.x, edge.y)) * (1.0 - smoothstep(0.6, 1.0, float(i) / float(steps)));
                                break;
                            }
                        }
                        t *= 1.28;
                    }
                    float k = clamp(fres * 1.3, 0.0, 0.9) * ReflectStrength * conf * (isFlat ? 1.0 : 0.5);
                    c = mix(c, hitCol, k);
                }
            }
        }

        if (UseShadows == 1 && !sky && !hand && ShadowStrength > 0.0) {
            float skyW = smoothstep(0.35, 0.95, skyLight);
            if (skyW > 0.0) {
                vec3 p0 = dir0 * dist;
                vec3 rel = CamRel + p0;
                vec3 nrm;
                if (faceId >= 0 && faceId < 6) {
                    // exact block face from the terrain shader: no noise, so no acne stripes on flat ground
                    nrm = faceId == 0 ? vec3(1.0, 0.0, 0.0) : faceId == 1 ? vec3(-1.0, 0.0, 0.0)
                        : faceId == 2 ? vec3(0.0, 1.0, 0.0) : faceId == 3 ? vec3(0.0, -1.0, 0.0)
                        : faceId == 4 ? vec3(0.0, 0.0, 1.0) : vec3(0.0, 0.0, -1.0);
                } else if (faceId == 6) {
                    // leaves and plants: lit like a surface facing the light (soft, no self-shadow acne)
                    nrm = LightDir;
                } else {
                    // entities: face normal from neighbouring depth; on each axis the neighbour on the
                    // same surface (smaller depth step) is used, so silhouettes get no false normal
                    vec2 ox = vec2(texel.x, 0.0), oy = vec2(0.0, texel.y);
                    float dL = depthAt(uv - ox).x, dR = depthAt(uv + ox).x;
                    float dD = depthAt(uv - oy).x, dU = depthAt(uv + oy).x;
                    vec3 ex = abs(dR - d.x) < abs(d.x - dL) ? viewDirAt(uv + ox) * dR * Far - p0 : p0 - viewDirAt(uv - ox) * dL * Far;
                    vec3 ey = abs(dU - d.x) < abs(d.x - dD) ? viewDirAt(uv + oy) * dU * Far - p0 : p0 - viewDirAt(uv - oy) * dD * Far;
                    nrm = safeNormalize(cross(ex, ey), -dir0);
                    if (dot(nrm, dir0) > 0.0) nrm = -nrm;
                }
                float facing = dot(nrm, LightDir);
                float horiz = length(p0.xz);
                float fade = 1.0 - smoothstep(ShadowDistance * 0.75, ShadowDistance * 0.95, horiz);
                // faces turning away from the sun blend into shade over ~2 degrees instead of a hard cut.
                // Kept narrow: at sunrise and sunset the sun is only a few degrees up, and a wide blend
                // turned all flat ground into one even shade with no shadows left on it
                float away = 1.0 - smoothstep(0.0, 0.035, facing);
                float shade = 0.0;
                if (away < 1.0 && fade > 0.0) {
                    // normal offset scaled to one shadow texel in blocks, more at grazing light;
                    // plus a little for the 16-bit distance reconstruction far away
                    float texW = 2.0 * ShadowDistance * ShadowTexel;
                    float slope = clamp(1.0 - facing, 0.0, 1.0);
                    bool exact = faceId >= 0;
                    rel += nrm * (texW * (exact ? 0.6 + 1.2 * slope : 0.8 + 1.6 * slope) + dist * (exact ? 0.0004 : 0.0015))
                         + LightDir * texW * 0.5;
                    vec3 sp = (ShadowMat * vec4(rel, 1.0)).xyz * 0.5 + 0.5;
                    if (all(greaterThan(sp.xy, vec2(0.0))) && all(lessThan(sp, vec3(1.0)))) {
                        // minimum blur grows with distance: far texels cover few screen pixels and alias
                        float radius = mix(0.6, 1.6, ShadowSoftness) * ShadowTexel * (1.0 + horiz / max(ShadowDistance, 1.0));
                        // depth bias in blocks, not in depth units: the same on every shadow distance
                        // (the depth range of the shadow box grows with it, a fixed 0.0001 did not)
                        float zPerBlock = 0.5 * length(vec3(ShadowMat[0][2], ShadowMat[1][2], ShadowMat[2][2]));
                        sp.z -= zPerBlock * (0.04 + 0.06 * slope);
                        shade = (1.0 - shadowLit(sp, radius, gl_FragCoord.xy)) * fade;
                    }
                }
                shade = mix(shade, 1.0, away);
                // light parts get a touch of warm sun, shaded parts the cool sky colour
                // deeper and cooler than before, so cast shadows read clearly against sunlit ground
                // shade takes the sky's colour (blue at noon, lavender at dusk) instead of a fixed grey-blue
                vec3 skyHue = clamp(SkyZenith / max(luma(SkyZenith), 0.05) * 0.5, 0.0, 1.0);
                vec3 ambientTint = mix(vec3(0.42, 0.5, 0.68), skyHue, 0.45 * DaySun);
                vec3 shadeCol = mix(vec3(1.0), ambientTint, ShadowStrength);
                vec3 sunCol = mix(vec3(1.0), SunColor * 1.15, ShadowStrength * 0.5 * clamp(facing * 2.0, 0.0, 1.0));
                // faces turned away are already darkened by the terrain shader's face lighting
                shadeCol = mix(shadeCol, mix(vec3(1.0), shadeCol, 0.2), away);
                c *= mix(vec3(1.0), mix(sunCol, shadeCol, shade), skyW);
            }
        }

        // rain: sky-exposed surfaces look wet (darker, a touch richer in colour)
        if (Rain > 0.0 && !sky && !hand) {
            float wet = Rain * smoothstep(0.6, 1.0, skyLight) * ART_RAIN_WET;
            float wl = luma(c);
            c = mix(vec3(wl), c, 1.0 + wet * 1.5) * (1.0 - wet);
        }

        if (UseFog == 1 && FogDensity > 0.0 && !hand) {
            float f;
            float dens = FogDensity * mix(1.0, ART_FOG_RAIN, Rain);
            if (sky) {
                // the sky meets the farthest terrain at the horizon: there it takes the same fog as the
                // render distance edge (no bright seam between land and sky), above it only FogSky
                float fFar = 1.0 - exp(-dens * 7.5);
                float upSky = FogSky * (1.0 - max(ProcSky, NightSky) * 0.7);
                f = mix(max(fFar, upSky), upSky, smoothstep(0.0, 0.18, dir0.y));
            } else {
                float start = FogStart * Far;
                float x = max(dist - start, 0.0) / max(Far - start, 1.0);
                // the linear term eases in, so the fog has no visible starting line
                f = 1.0 - exp(-dens * 6.0 * x * x - dens * 1.5 * x * smoothstep(0.0, 0.2, x));
                if (FogHeight > 0.0) {
                    float worldY = CameraY + (d.y - 0.5) * 2.0 * Far;
                    float h = exp(-max(worldY - 62.0, 0.0) * 0.04 * FogHeight);
                    f *= mix(1.0, h * 1.6, FogHeight);
                }
                // caves and interiors: little haze, so they stay clear instead of a grey murk
                f *= mix(ART_CAVE_FOG, 1.0, smoothstep(0.1, 0.7, skyLight));
            }
            vec3 fc = FogColor;
            vec3 ad = safeNormalize(vec3(dir0.x, max(dir0.y, 0.0) * 0.5 + 0.04, dir0.z), vec3(0.0, 1.0, 0.0));
            if (ProcSky > 0.0) {
                // aerial perspective: distant land fades into the sky colour of its direction
                fc = mix(fc, atmosphere(ad), ProcSky * 0.85);
            }
            if (NightSky > 0.0) {
                fc = mix(fc, nightSky(ad), NightSky * 0.85);
            }
            if (Dimension == 1) {
                fc = mix(fc, ART_NETHER_HAZE / luma(ART_NETHER_HAZE) * max(luma(fc), 0.05), ART_NETHER_GRADE * 1.5);
            } else if (Dimension == 2) {
                fc = mix(fc, ART_END_HAZE / luma(ART_END_HAZE) * max(luma(fc), 0.04), ART_END_GRADE * 1.5);
            }
            // Mie forward scatter: haze towards the sun is lit up by it
            if (DaySun > 0.0 && !sky) {
                float glowK = phaseHG(dot(dir0, LightDir), 0.72) * 0.035 * ART_FOG_SUN_SCATTER * DaySun * (1.0 - 0.6 * Rain);
                fc += SunColor * min(glowK, 1.0);
            }
            // haze deep underground is dark, not sky-bright
            if (!sky) fc *= mix(0.25, 1.0, smoothstep(0.0, 0.6, skyLight));
            c = mix(c, fc, clamp(f, 0.0, 1.0));
        }
    }

    float handK = hand ? 0.25 : 1.0;
    if (UseVLight == 1) {
        c += SunColor * texture(VLight, uv).r * VLightStrength * handK;
    }

    if (SunVisible > 0.0 && SunGlow > 0.0) {
        vec2 q = uv - SunPos;
        q.x *= float(sceneSize.x) / float(sceneSize.y);
        float lq = length(q);
        float glow = exp(-lq * 11.0) * 0.3 + exp(-lq * 45.0) * 0.7;
        c += SunColor * glow * SunGlow * SunVisible * 0.5 * handK * (1.0 - ProcSky * 0.5);
    }
    if (UseRays == 1) {
        c += texture(Rays, uv).r * SunColor * RaysIntensity * SunVisible * handK;
    }

    // tone: work in linear light. Bloom is light, so it is added here (linear) and not to the display
    // values above: added in display space it lifted every dark pixel into a grey haze
    vec3 lin = toLinear(c);
    if (UseBloom == 1) {
        lin += toLinear(texture(Bloom, uv).rgb) * BloomIntensity;
    }
    lin *= exp2(Exposure) * WhiteBalance;
    if (TonemapMode == 5) {
        lin = natural(lin);
    } else if (TonemapMode != 0) {
        // film curves keep their mid-tone and highlight character, but their toe may not push the
        // shadows below ART_TOE_KEEP of the input (ACES alone turned 10 % grey into 8 %)
        vec3 tm = curve(lin) / max(curve(vec3(max(WhitePoint, 1.0))), vec3(1e-4));
        // the floor only applies in the shadows (linear < ~0.25): the curves' highlight roll-off is theirs
        vec3 floorLin = lin * ART_TOE_KEEP * (1.0 - smoothstep(vec3(0.08), vec3(0.25), lin));
        lin = smoothMax(tm, floorLin);
    }
    c = toDisplay(lin);

    // grading
    float l = luma(c);
    c = mix(vec3(l), c, Saturation);
    float sat = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    c = mix(vec3(l), c, 1.0 + Vibrance * (1.0 - clamp(sat, 0.0, 1.0)));
    c = contrastCurve(c, max(Contrast, 0.05)) + Brightness;
    l = clamp(luma(c), 0.0, 1.0);
    // weather and dimension character: cooler, quieter colour in rain; amber Nether, violet End,
    // with a small lift of the blacks there so dark corners stay readable
    if (Rain > 0.0) {
        c = mix(vec3(l), c, 1.0 - ART_RAIN_DESAT * Rain) * mix(vec3(1.0), ART_RAIN_COOL, Rain);
    }
    if (Dimension == 1 || Dimension == 2) {
        vec3 haze = Dimension == 1 ? ART_NETHER_HAZE : ART_END_HAZE;
        float k = Dimension == 1 ? ART_NETHER_GRADE : ART_END_GRADE;
        haze /= luma(haze);
        float sh = (1.0 - l) * (1.0 - l);
        c = mix(c, c * haze, k * sh * 0.6) + haze * ART_DIM_LIFT * sh * (1.0 - l);
    }
    c = mix(c, c * ShadowColor * 2.0, ShadowTone * (1.0 - l) * (1.0 - l) * 0.5);
    c = mix(c, c * HighlightColor * 2.0, HighlightTone * l * l * 0.5);
    c = pow(clamp(c, 0.0, 1.0), vec3(1.0 / max(Gamma, 0.05)));

    // vignette
    if (Vignette > 0.0) {
        vec2 q = uv - 0.5;
        float aspect = float(sceneSize.x) / float(sceneSize.y);
        q.x *= aspect;
        // 0 in the middle, ~1 in the corners; darkening starts at VignetteRadius, so the centre stays even
        float r = length(q) / length(vec2(0.5 * aspect, 0.5));
        float v = smoothstep(VignetteRadius, VignetteRadius + max(VignetteSoftness, 1e-3), r);
        c *= 1.0 - v * v * Vignette * 0.7;
    }

    // film grain, then a triangular +-1 LSB dither (removes sky and fog banding in the 8-bit target)
    if (Grain > 0.0) {
        c += (hash12(vec2(px) + fract(Time) * 97.0) - 0.5) * Grain * 0.15;
    }
    c += dither8(vec2(px), fract(Time));

    fragColor = vec4(badValue(c) ? vec3(0.0) : clamp(c, 0.0, 1.0), 1.0);
}
