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

in vec2 uv;
out vec4 fragColor;

vec3 scene(ivec2 p) {
    ivec2 sz = textureSize(Scene, 0);
    return texelFetch(Scene, clamp(p, ivec2(0), sz - 1), 0).rgb;
}

vec2 depthAt(vec2 at) {
    ivec2 ds = textureSize(DepthInfo, 0);
    vec4 d = texelFetch(DepthInfo, clamp(ivec2(at * vec2(ds)), ivec2(0), ds - 1), 0);
    return vec2(unpack16(d.rg), unpack16(d.ba));
}

// distance from the camera for a hardware depth value at a screen position
float viewDistance(vec2 at, float d) {
    vec4 vp = InvProj * vec4(at * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    return length(vp.xyz / (abs(vp.w) > 1e-8 ? vp.w : 1e-8));
}

float rawDepth(sampler2D t, vec2 at) {
    ivec2 ts = textureSize(t, 0);
    return unpack24(texelFetch(t, clamp(ivec2(at * vec2(ts)), ivec2(0), ts - 1), 0));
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
    // compact AgX-like curve: log encode, sigmoid, slight desaturation of highlights
    x = max(x, vec3(1e-5));
    vec3 l = clamp((log2(x) + 10.0) / 16.5, 0.0, 1.0);
    vec3 l2 = l * l, l4 = l2 * l2;
    vec3 c = 15.5 * l4 * l2 - 40.14 * l4 * l + 31.96 * l4 - 6.868 * l2 * l + 0.4298 * l2 + 0.1191 * l - 0.00232;
    return clamp(c, 0.0, 1.0);
}
vec3 natural(vec3 x) {
    // identity up to 0.6 (sRGB ~0.8), then a C1 soft shoulder: keeps the picture's own contrast
    // (the input is the game's display-referred image, so a filmic toe would only crush it)
    const float k = 0.6;
    vec3 over = max(x - k, 0.0);
    return min(x, vec3(k)) + (1.0 - k) * (1.0 - exp(-over / (1.0 - k)));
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

// Daytime sky drawn by the shader: deep zenith, bright horizon that meets the fog, a glow around
// the sun and a round sun disc (replaces the vanilla square).
vec3 atmosphere(vec3 d) {
    float up = d.y;
    vec3 col = mix(SkyHorizon, SkyZenith, sqrt(clamp(up, 0.0, 1.0)));
    col = mix(col, SkyHorizon * 0.8, clamp(-up * 4.0, 0.0, 1.0));
    col += SkyHorizon * 0.08 * exp(-abs(up) * 14.0);
    // sunrise / sunset: warm band on the sun's side of the horizon, dusky sky opposite
    float sunset = (1.0 - smoothstep(0.02, 0.35, LightDir.y)) * step(0.001, DaySun);
    if (sunset > 0.0) {
        vec2 hd = d.xz * inversesqrt(max(dot(d.xz, d.xz), 1e-8));
        vec2 hl = LightDir.xz * inversesqrt(max(dot(LightDir.xz, LightDir.xz), 1e-8));
        float toward = dot(hd, hl) * 0.5 + 0.5;
        toward *= toward * toward;
        float low = exp(-max(up, 0.0) * 3.5);
        col = mix(col, vec3(1.0, 0.52, 0.3) * (0.7 + 0.3 * luma(SkyHorizon)), sunset * toward * low * 0.65);
        col = mix(col, col * vec3(0.85, 0.75, 0.95), sunset * (1.0 - toward) * 0.5);
    }
    float mu = max(dot(d, LightDir), 0.0);
    float mu2 = mu * mu, mu5 = mu2 * mu2 * mu;
    float clear = 1.0 - Rain * 0.85;
    col += SunColor * (mu5 * 0.16 + pow(mu, 40.0) * 0.3) * DaySun * clear;
    return col;
}

float sunDisc(vec3 d) {
    return smoothstep(0.99935, 0.99965, dot(d, LightDir));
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

// lit fraction 0..1. Taps by quality: 1 (low), 4 (medium/high), 5 (ultra); radius in shadow-map uv
float shadowLit(vec3 sp, float radius) {
    ivec2 size = textureSize(ShadowMap, 0);
#if NITRO_QUALITY <= 0
    return shadowTap(sp.xy, sp.z, size);
#else
    float r = radius * 0.7;
    float lit = shadowTap(sp.xy + vec2(-r, -r), sp.z, size) + shadowTap(sp.xy + vec2(r, -r), sp.z, size)
              + shadowTap(sp.xy + vec2(-r, r), sp.z, size) + shadowTap(sp.xy + vec2(r, r), sp.z, size);
#if NITRO_QUALITY >= 3
    return (lit + shadowTap(sp.xy, sp.z, size)) * 0.2;
#else
    return lit * 0.25;
#endif
#endif
}

void main() {
    ivec2 sceneSize = textureSize(Scene, 0);
    ivec2 px = ivec2(uv * vec2(sceneSize));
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
        c = scene(px);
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
            float hd = texelFetch(HandDepth, clamp(ivec2(uv * vec2(hs)), ivec2(0), hs - 1), 0).r;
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
                vec3 a = atmosphere(dir0) + SunColor * sunDisc(dir0) * 2.5 * DaySun * (1.0 - Rain);
                c = mix(c, a, ProcSky);
            }
            if (SkyEnhance > 0.0 && ProcSky < 1.0) {
                float lum = luma(c);
                vec3 deep = mix(vec3(lum), c, 1.35) * vec3(0.9, 0.97, 1.12);
                c = mix(c, clamp(deep, 0.0, 1.0), SkyEnhance * smoothstep(0.0, 0.7, dir0.y) * (1.0 - ProcSky));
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
            float dFinal = rawDepth(FinalDepth, uv);
            float dSolid = rawDepth(SolidDepth, uv);
            if (dFinal < dSolid - 1e-6) {
                // a translucent surface (water, glass, ice) lies in front of the solid world here
                vec3 dir = dir0;
                float surf = viewDistance(uv, dFinal);
                vec3 P = dir * surf;
                vec2 ox = vec2(texel.x, 0.0), oy = vec2(0.0, texel.y);
                vec3 Px = viewDirAt(uv + ox) * viewDistance(uv + ox, rawDepth(FinalDepth, uv + ox));
                vec3 Py = viewDirAt(uv + oy) * viewDistance(uv + oy, rawDepth(FinalDepth, uv + oy));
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
                        float sd = rawDepth(SolidDepth, q);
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
                                    if (length(M) > viewDistance(mq, rawDepth(SolidDepth, mq))) hi = mid; else lo = mid;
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
            // sky light written by the terrain shader into alpha (239..254 = level 0..15); 255 = not terrain
            float a = texelFetch(Scene, clamp(px, ivec2(0), sceneSize - 1), 0).a * 255.0;
            float skyW = (a > 238.5 && a < 254.5) ? (a - 239.0) / 15.0 : 1.0;
            skyW = smoothstep(0.35, 0.95, skyW);
            if (skyW > 0.0) {
                vec3 p0 = dir0 * dist;
                vec3 rel = CamRel + p0;
                // face normal from neighbouring depth; on each axis the neighbour on the same surface
                // (smaller depth step) is used, so silhouettes and block edges get no false normal
                vec2 ox = vec2(texel.x, 0.0), oy = vec2(0.0, texel.y);
                float dL = depthAt(uv - ox).x, dR = depthAt(uv + ox).x;
                float dD = depthAt(uv - oy).x, dU = depthAt(uv + oy).x;
                vec3 ex = abs(dR - d.x) < abs(d.x - dL) ? viewDirAt(uv + ox) * dR * Far - p0 : p0 - viewDirAt(uv - ox) * dL * Far;
                vec3 ey = abs(dU - d.x) < abs(d.x - dD) ? viewDirAt(uv + oy) * dU * Far - p0 : p0 - viewDirAt(uv - oy) * dD * Far;
                vec3 nrm = safeNormalize(cross(ex, ey), -dir0);
                if (dot(nrm, dir0) > 0.0) nrm = -nrm;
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
                    rel += nrm * (texW * (0.8 + 1.6 * slope) + dist * 0.0015) + LightDir * texW * 0.5;
                    vec3 sp = (ShadowMat * vec4(rel, 1.0)).xyz * 0.5 + 0.5;
                    if (all(greaterThan(sp.xy, vec2(0.0))) && all(lessThan(sp, vec3(1.0)))) {
                        // penumbra widens with distance: far texels cover few screen pixels and alias
                        float radius = mix(0.5, 2.5, ShadowSoftness) * ShadowTexel * (1.0 + horiz / max(ShadowDistance, 1.0));
                        sp.z -= 0.0002;
                        shade = (1.0 - shadowLit(sp, radius)) * fade;
                    }
                }
                shade = mix(shade, 1.0, away);
                // light parts get a touch of warm sun, shaded parts the cool sky colour
                // deeper and cooler than before, so cast shadows read clearly against sunlit ground
                vec3 shadeCol = mix(vec3(1.0), vec3(0.4, 0.48, 0.66), ShadowStrength);
                vec3 sunCol = mix(vec3(1.0), SunColor * 1.1, ShadowStrength * 0.35 * clamp(facing * 2.0, 0.0, 1.0));
                // faces turned away are already darkened by the terrain shader's face lighting
                shadeCol = mix(shadeCol, mix(vec3(1.0), shadeCol, 0.2), away);
                c *= mix(vec3(1.0), mix(sunCol, shadeCol, shade), skyW);
            }
        }

        if (UseFog == 1 && FogDensity > 0.0 && !hand) {
            float f;
            if (sky) {
                f = FogSky * (1.0 - ProcSky * 0.7);
            } else {
                float start = FogStart * Far;
                float x = max(dist - start, 0.0) / max(Far - start, 1.0);
                f = 1.0 - exp(-FogDensity * 6.0 * x * x - FogDensity * 1.5 * x);
                if (FogHeight > 0.0) {
                    float worldY = CameraY + (d.y - 0.5) * 2.0 * Far;
                    float h = exp(-max(worldY - 62.0, 0.0) * 0.04 * FogHeight);
                    f *= mix(1.0, h * 1.6, FogHeight);
                }
            }
            vec3 fc = FogColor;
            if (ProcSky > 0.0) {
                // aerial perspective: distant land fades into the sky colour of its direction
                vec3 ad = safeNormalize(vec3(dir0.x, max(dir0.y, 0.0) * 0.5 + 0.04, dir0.z), vec3(0.0, 1.0, 0.0));
                fc = mix(fc, atmosphere(ad), ProcSky * 0.85);
            }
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
    if (TonemapMode != 0) {
        lin = TonemapMode == 5 ? natural(lin) : curve(lin) / max(curve(vec3(max(WhitePoint, 1.0))), vec3(1e-4));
    }
    c = toDisplay(lin);

    // grading
    float l = luma(c);
    c = mix(vec3(l), c, Saturation);
    float sat = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    c = mix(vec3(l), c, 1.0 + Vibrance * (1.0 - clamp(sat, 0.0, 1.0)));
    c = contrastCurve(c, max(Contrast, 0.05)) + Brightness;
    l = clamp(luma(c), 0.0, 1.0);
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
