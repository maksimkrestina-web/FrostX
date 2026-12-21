#version 330 core
// Volumetric clouds: ray-marched layer with fbm noise, lit towards the sun. Half resolution.
// Far clouds sink into the horizon haze; sunrise, sunset, night and rain come in through the sun
// colour, sun strength and sky colours the CPU uploads every frame.
#include "common.glsl"
uniform sampler2D DepthInfo;
uniform int UseDepth;
uniform vec3 CamPos;      // camera, x/z wrapped to keep precision
uniform float Far;
uniform float CloudBase;
uniform float CloudThickness;
uniform float Coverage;
uniform float Density;
uniform float Time;
uniform int Steps;
uniform vec3 LightDir;
uniform vec3 SunColor;
uniform float SunStrength;
uniform vec3 SkyColor;
uniform vec3 SkyZenith;
uniform float Rain;
in vec2 uv;
out vec4 fragColor;

// fbm octaves of the shape noise: 3 on low/medium, 4 on high/ultra; light samples always use one less
#if NITRO_QUALITY >= 2
const int OCTAVES = 4;
#else
const int OCTAVES = 3;
#endif

float hash(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.71, 0.113, 0.419));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x), mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x), mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

float fbm(vec3 p, int octaves) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < OCTAVES; i++) {
        if (i >= octaves) break;
        v += a * noise(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return v;
}

// cumulus: large-scale coverage noise cut by a threshold, rounded bottoms, eroded tops.
// The light samples (full = false) skip the detail erosion and one octave: they only need the
// rough mass between the point and the sun, and they are two thirds of all density calls.
float density(vec3 p, bool full) {
    float h = (p.y - CloudBase) / CloudThickness;
    if (h < 0.0 || h > 1.0) return 0.0;
    vec3 q = p * vec3(0.005, 0.009, 0.005) + vec3(Time * 0.015, 0.0, Time * 0.006);
    // shape: scaled to the 4-octave range, so coverage is the same on every quality. Light samples keep
    // the raw, slightly lower sum of one octave less: that stands in for the detail erosion they skip
    float base = full ? fbm(q, OCTAVES) * (0.9375 / (1.0 - exp2(-float(OCTAVES)))) : fbm(q, OCTAVES - 1);
    float cut = mix(0.6, 0.36, clamp(Coverage, 0.0, 1.0));
    float d = (base - cut) / (1.0 - cut);
    float profile = smoothstep(0.0, 0.12, h) * (1.0 - smoothstep(0.35, 1.0, h));
    d = d * 1.6 - (1.0 - profile) * 0.6;
    if (d <= 0.0) return 0.0;
    if (full) {
        float detail = noise(p * 0.04 + vec3(Time * 0.04, 0.0, 0.0));
        d -= detail * 0.18 * (1.0 - clamp(d, 0.0, 1.0));
    }
    return clamp(d, 0.0, 1.0) * Density;
}

void main() {
    vec3 dir = viewDirAt(uv);
    float limit = 4000.0;
    if (UseDepth == 1) {
        float dist = unpack16(fetchAt(DepthInfo, uv, textureSize(DepthInfo, 0)).rg);
        if (dist < 0.9999) limit = dist * Far;
    }
    if (abs(dir.y) < 1e-4) { fragColor = vec4(0.0); return; }
    float t0 = (CloudBase - CamPos.y) / dir.y;
    float t1 = (CloudBase + CloudThickness - CamPos.y) / dir.y;
    if (t0 > t1) { float tt = t0; t0 = t1; t1 = tt; }
    t0 = max(t0, 0.0);
    t1 = min(t1, min(limit, 4000.0));
    if (t1 <= t0) { fragColor = vec4(0.0); return; }
    int steps = clamp(Steps, 1, 64);
    float stepLen = (t1 - t0) / float(steps);
    // interleaved gradient noise: smaller, more even dither than a white hash
    float t = t0 + stepLen * ign(gl_FragCoord.xy);
    float trans = 1.0;
    vec3 col = vec3(0.0);
    float mu = dot(dir, LightDir);
    // forward scattering (silver lining) plus a little back scattering
    float phase = mix(phaseHG(mu, -0.2), phaseHG(mu, 0.6), 0.35) * 0.55 + 0.35;
    // rain: heavier, greyer clouds with little direct light
    vec3 sun = SunColor * SunStrength * 1.25 * (1.0 - 0.6 * Rain);
    float ambK = 1.0 - 0.35 * Rain;
    for (int i = 0; i < 64; i++) {
        if (i >= steps || trans < 0.03) break;
        vec3 p = CamPos + dir * t;
        float dd = density(p, true);
        if (dd > 0.0) {
            float ls = density(p + LightDir * 8.0, false) + density(p + LightDir * 22.0, false) * 0.8;
            float beer = exp(-ls * 2.2);
            float powder = 1.0 - exp(-dd * 6.0);
            float hh = clamp((p.y - CloudBase) / CloudThickness, 0.0, 1.0);
            // undersides take the blue of the sky above the clouds, tops the bright horizon light
            vec3 amb = mix(SkyZenith * 0.75 + SkyColor * 0.12, SkyColor * 0.75 + SkyZenith * 0.25, hh) * (0.55 + 0.45 * hh) * ambK;
            vec3 c = amb + sun * beer * mix(1.0, powder, 0.6) * phase;
            float a = 1.0 - exp(-dd * stepLen * 0.06);
            col += trans * a * c;
            trans *= 1.0 - a;
        }
        t += stepLen;
    }
    float fade = 1.0 - smoothstep(1800.0, 4000.0, t0);
    col = badValue(col) ? vec3(0.0) : col;
    // aerial perspective: far clouds sink into the horizon haze (premultiplied, so tint by coverage)
    float alpha = clamp(1.0 - trans, 0.0, 1.0);
    float haze = smoothstep(400.0, 3200.0, t0) * (0.55 + 0.35 * Rain);
    col = mix(col, SkyColor * alpha, haze);
    // premultiplied, so both get the same half-step dither (no bands in thin cloud edges and haze)
    float dz = ditherStatic(gl_FragCoord.xy) * step(0.5 / 255.0, alpha * fade);
    fragColor = vec4(min(col, vec3(1.0)) * fade + dz, alpha * fade + dz);
}
