#version 330 core
// Nitrogenium composite: everything per-pixel in one pass so phones pay for a single full-screen draw.
uniform sampler2D Scene;
uniform sampler2D Bloom;
uniform sampler2D DepthInfo;

uniform int UseBloom;
uniform int UseDepth;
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
uniform int UseRays;
uniform float RaysIntensity;
uniform vec3 SunColor;
uniform vec2 SunPos;
uniform float SunVisible;
uniform float SunGlow;
uniform float SkyEnhance;
uniform mat4 InvProj;
uniform mat4 InvViewRot;
uniform sampler2D ShadowMap;
uniform int UseShadows;
uniform mat4 ShadowMat;
uniform vec3 CamRel;
uniform vec3 LightDir;
uniform float ShadowStrength;
uniform float ShadowSoftness;
uniform float ShadowDistance;
uniform float ShadowTexel;
uniform sampler2D SolidDepth;
uniform sampler2D FinalDepth;
uniform int UseReflections;
uniform float ReflectStrength;
uniform int ReflectSteps;
uniform mat4 ViewProj;
uniform vec3 CameraWorld;
uniform float WaterTime;
uniform sampler2D Clouds;
uniform int UseClouds;
uniform sampler2D VLight;
uniform int UseVLight;
uniform float VLightStrength;
uniform float OutlineThickness;

in vec2 uv;
out vec4 fragColor;

vec3 scene(ivec2 p) {
    ivec2 sz = textureSize(Scene, 0);
    return texelFetch(Scene, clamp(p, ivec2(0), sz - 1), 0).rgb;
}

float unpack16(vec2 v) {
    return (v.x * 255.0 * 256.0 + v.y * 255.0) / 65535.0;
}

vec2 depthAt(vec2 at) {
    ivec2 ds = textureSize(DepthInfo, 0);
    vec4 d = texelFetch(DepthInfo, clamp(ivec2(at * vec2(ds)), ivec2(0), ds - 1), 0);
    return vec2(unpack16(d.rg), unpack16(d.ba));
}

float unpack24(vec4 v) {
    return (v.r * 255.0 * 65536.0 + v.g * 255.0 * 256.0 + v.b * 255.0) / 16777215.0;
}

// distance from the camera for a hardware depth value at a screen position
float viewDistance(vec2 at, float d) {
    vec4 vp = InvProj * vec4(at * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    return length(vp.xyz / vp.w);
}

float rawDepth(sampler2D t, vec2 at) {
    ivec2 ts = textureSize(t, 0);
    return unpack24(texelFetch(t, clamp(ivec2(at * vec2(ts)), ivec2(0), ts - 1), 0));
}

float waterH(vec2 p, float t) {
    return sin(dot(p, vec2(0.96, 0.29)) * 1.3 + t * 1.1) * 0.5 + sin(dot(p, vec2(-0.51, 0.86)) * 2.1 - t * 1.4) * 0.35
         + sin(dot(p, vec2(0.66, -0.75)) * 3.7 + t * 1.9) * 0.22 + sin(dot(p, vec2(0.2, 0.98)) * 5.9 - t * 2.3) * 0.13
         + sin(dot(p, vec2(-0.93, -0.37)) * 8.3 + t * 2.9) * 0.08;
}

vec3 viewDir(vec2 at) {
    vec4 vp = InvProj * vec4(at * 2.0 - 1.0, 1.0, 1.0);
    return normalize((InvViewRot * vec4(vp.xyz / vp.w, 0.0)).xyz);
}

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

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
vec3 curve(vec3 x) {
    if (TonemapMode == 1) return aces(x);
    if (TonemapMode == 2) return uncharted(x * 2.0);
    if (TonemapMode == 3) return x / (1.0 + x);
    if (TonemapMode == 4) return agx(x);
    return x;
}

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    ivec2 sceneSize = textureSize(Scene, 0);
    ivec2 px = ivec2(uv * vec2(sceneSize));
    vec3 c;

    // chromatic aberration (radial)
    if (Aberration > 0.0) {
        vec2 dir = (uv - 0.5) * Aberration * 6.0;
        c.r = scene(px + ivec2(dir * vec2(sceneSize) / 400.0)).r;
        c.g = scene(px).g;
        c.b = scene(px - ivec2(dir * vec2(sceneSize) / 400.0)).b;
    } else {
        c = scene(px);
    }

    // contrast-adaptive sharpening (4 neighbours)
    if (Sharpen > 0.0) {
        vec3 n = scene(px + ivec2(0, 1)), s = scene(px - ivec2(0, 1));
        vec3 e = scene(px + ivec2(1, 0)), w = scene(px - ivec2(1, 0));
        vec3 mn = min(c, min(min(n, s), min(e, w)));
        vec3 mx = max(c, max(max(n, s), max(e, w)));
        vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, 1e-4), 0.0, 1.0));
        vec3 wgt = -amp * mix(0.125, 0.2, Sharpen);
        c = clamp((c + (n + s + e + w) * wgt) / (1.0 + 4.0 * wgt), 0.0, 1.0);
    }

    // depth effects
    if (UseDepth == 1) {
        vec2 d = depthAt(uv);
        float dist = d.x * Far;
        bool sky = d.x >= 0.9999;

        if (Outline > 0.0 && !sky) {
            vec2 o = OutlineThickness / vec2(sceneSize);
            float dl = depthAt(uv - vec2(o.x, 0)).x, dr = depthAt(uv + vec2(o.x, 0)).x;
            float du = depthAt(uv + vec2(0, o.y)).x, dd = depthAt(uv - vec2(0, o.y)).x;
            float edge = abs(dl + dr + du + dd - 4.0 * d.x) / max(d.x, 1e-3);
            edge = smoothstep(0.15, 0.6, edge);
            c = mix(c, c * 0.15, edge * Outline);
        }

        if (UseClouds == 1) {
            // soft 5-tap filter hides the ray-march noise of the half-resolution clouds
            vec2 ct = 1.0 / vec2(textureSize(Clouds, 0));
            vec4 cl = texture(Clouds, uv) * 0.4
                    + (texture(Clouds, uv + vec2(ct.x, ct.y)) + texture(Clouds, uv - vec2(ct.x, ct.y))
                    +  texture(Clouds, uv + vec2(ct.x, -ct.y)) + texture(Clouds, uv - vec2(ct.x, -ct.y))) * 0.15;
            c = c * (1.0 - cl.a) + cl.rgb;
        }

        if (UseReflections == 1 && !sky) {
            float dFinal = rawDepth(FinalDepth, uv);
            float dSolid = rawDepth(SolidDepth, uv);
            if (dFinal < dSolid - 1e-6) {
                // a translucent surface (water, glass, ice) lies in front of the solid world here
                vec3 dir = viewDir(uv);
                float surf = viewDistance(uv, dFinal);
                vec3 P = dir * surf;
                vec2 o = 1.0 / vec2(sceneSize);
                vec3 Px = viewDir(uv + vec2(o.x, 0.0)) * viewDistance(uv + vec2(o.x, 0.0), rawDepth(FinalDepth, uv + vec2(o.x, 0.0)));
                vec3 Py = viewDir(uv + vec2(0.0, o.y)) * viewDistance(uv + vec2(0.0, o.y), rawDepth(FinalDepth, uv + vec2(0.0, o.y)));
                vec3 N = normalize(cross(Px - P, Py - P));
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
                float fres = 0.04 + 0.96 * pow(1.0 - clamp(dot(-dir, N), 0.0, 1.0), 5.0);
                if (R.y > -0.2 && fres > 0.02) {
                    float t = 0.4;
                    vec3 hitCol = vec3(0.0);
                    float conf = 0.0;
                    for (int i = 0; i < 48; i++) {
                        if (i >= ReflectSteps) break;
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
                                    vec4 mc = ViewProj * vec4(M, 1.0);
                                    vec2 mq = mc.xy / mc.w * 0.5 + 0.5;
                                    if (length(M) > viewDistance(mq, rawDepth(SolidDepth, mq))) hi = mid; else lo = mid;
                                }
                                vec4 hc = ViewProj * vec4(P + R * hi, 1.0);
                                vec2 hq = hc.xy / hc.w * 0.5 + 0.5;
                                hitCol = scene(ivec2(hq * vec2(sceneSize)));
                                vec2 edge = min(hq, 1.0 - hq);
                                conf = smoothstep(0.0, 0.12, min(edge.x, edge.y)) * (1.0 - smoothstep(0.6, 1.0, float(i) / float(ReflectSteps)));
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

        if (UseShadows == 1 && !sky && ShadowStrength > 0.0) {
            // sky light written by the terrain shader into alpha (239..254 = level 0..15); 255 = not terrain
            float a = texelFetch(Scene, clamp(px, ivec2(0), sceneSize - 1), 0).a * 255.0;
            float skyW = (a > 238.5 && a < 254.5) ? (a - 239.0) / 15.0 : 1.0;
            skyW = smoothstep(0.35, 0.95, skyW);
            if (skyW > 0.0) {
                vec3 dir = viewDir(uv);
                vec3 rel = CamRel + dir * dist;
                // face normal from neighbouring depth (blocks are flat, so this is clean)
                vec2 o = 1.0 / vec2(sceneSize);
                vec3 px1 = viewDir(uv + vec2(o.x, 0.0)) * depthAt(uv + vec2(o.x, 0.0)).x * Far;
                vec3 py1 = viewDir(uv + vec2(0.0, o.y)) * depthAt(uv + vec2(0.0, o.y)).x * Far;
                vec3 p0 = dir * dist;
                vec3 nrm = normalize(cross(px1 - p0, py1 - p0));
                if (dot(nrm, dir) > 0.0) nrm = -nrm;
                float facing = dot(nrm, LightDir);
                float horiz = length(rel.xz - CamRel.xz);
                float fade = 1.0 - smoothstep(ShadowDistance * 0.75, ShadowDistance * 0.95, horiz);
                float shade = 0.0;
                if (facing <= 0.02) {
                    shade = 1.0; // faces turned away from the sun are already in shade
                } else if (fade > 0.0) {
                    rel += nrm * (0.06 + dist * 0.002) + LightDir * 0.04;
                    vec4 sc = ShadowMat * vec4(rel, 1.0);
                    vec3 sp = sc.xyz / sc.w * 0.5 + 0.5;
                    if (sp.x > 0.0 && sp.x < 1.0 && sp.y > 0.0 && sp.y < 1.0 && sp.z < 1.0) {
                        float radius = mix(0.5, 2.5, ShadowSoftness) * ShadowTexel;
                        float lit = 0.0;
                        for (int sx = -1; sx <= 1; sx++) {
                            for (int sy = -1; sy <= 1; sy++) {
                                float d = texture(ShadowMap, sp.xy + vec2(sx, sy) * radius).r;
                                lit += sp.z - 0.0002 > d ? 0.0 : 1.0;
                            }
                        }
                        shade = (1.0 - lit / 9.0) * fade;
                    }
                }
                // light parts get a touch of warm sun, shaded parts the cool sky colour
                vec3 shadeCol = mix(vec3(1.0), vec3(0.6, 0.66, 0.8), ShadowStrength);
                vec3 sunCol = mix(vec3(1.0), SunColor * 1.06, ShadowStrength * 0.2 * clamp(facing * 2.0, 0.0, 1.0));
                if (facing <= 0.02) shadeCol = mix(vec3(1.0), shadeCol, 0.2); // already darkened by face lighting
                c *= mix(vec3(1.0), mix(sunCol, shadeCol, shade), skyW);
            }
        }

        if (sky && SkyEnhance > 0.0) {
            vec4 vp = InvProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
            vec3 dir = normalize((InvViewRot * vec4(vp.xyz / vp.w, 0.0)).xyz);
            float elev = dir.y;
            float lum = luma(c);
            vec3 deep = mix(vec3(lum), c, 1.35) * vec3(0.9, 0.97, 1.12);
            c = mix(c, clamp(deep, 0.0, 1.0), SkyEnhance * smoothstep(0.0, 0.7, elev));
            c += SunColor * 0.18 * SkyEnhance * exp(-abs(elev) * 7.0) * SunVisible;
        }

        if (FogDensity > 0.0) {
            float f;
            if (sky) {
                f = FogSky;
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
            c = mix(c, FogColor, clamp(f, 0.0, 1.0));
        }
    }

    if (UseVLight == 1) {
        c += SunColor * texture(VLight, uv).r * VLightStrength;
    }

    if (SunVisible > 0.0 && SunGlow > 0.0) {
        vec2 q = uv - SunPos;
        q.x *= float(sceneSize.x) / float(sceneSize.y);
        float glow = exp(-length(q) * 11.0) * 0.3 + exp(-length(q) * 45.0) * 0.7;
        c += SunColor * glow * SunGlow * SunVisible * 0.5;
    }
    if (UseRays == 1) {
        c += texture(Rays, uv).rgb * SunColor * RaysIntensity * SunVisible;
    }

    if (UseBloom == 1) {
        c += texture(Bloom, uv).rgb * BloomIntensity;
    }

    // tone: work in linear light
    vec3 lin = pow(max(c, 0.0), vec3(2.2));
    lin *= exp2(Exposure) * WhiteBalance;
    if (TonemapMode != 0) {
        lin = curve(lin) / curve(vec3(WhitePoint));
    }
    c = pow(clamp(lin, 0.0, 1.0), vec3(1.0 / 2.2));

    // grading
    float l = luma(c);
    c = mix(vec3(l), c, Saturation);
    float sat = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    c = mix(vec3(l), c, 1.0 + Vibrance * (1.0 - sat));
    c = (c - 0.5) * Contrast + 0.5 + Brightness;
    l = clamp(luma(c), 0.0, 1.0);
    c = mix(c, c * ShadowColor * 2.0, ShadowTone * (1.0 - l) * (1.0 - l) * 0.5);
    c = mix(c, c * HighlightColor * 2.0, HighlightTone * l * l * 0.5);
    c = pow(clamp(c, 0.0, 1.0), vec3(1.0 / Gamma));

    // vignette
    if (Vignette > 0.0) {
        vec2 q = uv - 0.5;
        q.x *= float(sceneSize.x) / float(sceneSize.y);
        // 0 in the middle, ~1 in the corners; darkening starts at VignetteRadius, so the centre stays even
        float r = length(q) / length(vec2(0.5 * float(sceneSize.x) / float(sceneSize.y), 0.5));
        float v = smoothstep(VignetteRadius, VignetteRadius + VignetteSoftness, r);
        c *= 1.0 - v * v * Vignette * 0.7;
    }

    // film grain + dither (removes banding)
    float n = hash(vec2(px) + fract(Time) * 97.0);
    c += (n - 0.5) * (Grain * 0.15 + 1.0 / 255.0);

    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
