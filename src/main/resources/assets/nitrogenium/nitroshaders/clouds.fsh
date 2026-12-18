#version 330 core
// Volumetric clouds: ray-marched layer with fbm noise, lit towards the sun. Half resolution.
uniform sampler2D DepthInfo;
uniform int UseDepth;
uniform mat4 InvProj;
uniform mat4 InvViewRot;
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
in vec2 uv;
out vec4 fragColor;

float unpack16(vec2 v) { return (v.x * 255.0 * 256.0 + v.y * 255.0) / 65535.0; }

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

float fbm(vec3 p) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return v;
}

// cumulus: large-scale coverage noise cut by a threshold, rounded bottoms, eroded tops
float density(vec3 p) {
    float h = (p.y - CloudBase) / CloudThickness;
    if (h < 0.0 || h > 1.0) return 0.0;
    vec3 q = p * vec3(0.0065, 0.011, 0.0065) + vec3(Time * 0.015, 0.0, Time * 0.006);
    float base = fbm(q);
    float cut = mix(0.66, 0.42, Coverage);
    float d = (base - cut) / (1.0 - cut);
    float profile = smoothstep(0.0, 0.12, h) * (1.0 - smoothstep(0.35, 1.0, h));
    d = d * 1.6 - (1.0 - profile) * 0.6;
    if (d <= 0.0) return 0.0;
    float detail = noise(p * 0.04 + vec3(Time * 0.04, 0.0, 0.0));
    d -= detail * 0.18 * (1.0 - clamp(d, 0.0, 1.0));
    return clamp(d, 0.0, 1.0) * Density;
}

float hash2(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec4 vp = InvProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = normalize((InvViewRot * vec4(vp.xyz / vp.w, 0.0)).xyz);
    float limit = 4000.0;
    if (UseDepth == 1) {
        ivec2 ds = textureSize(DepthInfo, 0);
        vec4 d = texelFetch(DepthInfo, clamp(ivec2(uv * vec2(ds)), ivec2(0), ds - 1), 0);
        float dist = unpack16(d.rg);
        if (dist < 0.9999) limit = dist * Far;
    }
    if (abs(dir.y) < 1e-4) { fragColor = vec4(0.0); return; }
    float t0 = (CloudBase - CamPos.y) / dir.y;
    float t1 = (CloudBase + CloudThickness - CamPos.y) / dir.y;
    if (t0 > t1) { float tt = t0; t0 = t1; t1 = tt; }
    t0 = max(t0, 0.0);
    t1 = min(t1, min(limit, 4000.0));
    if (t1 <= t0) { fragColor = vec4(0.0); return; }
    float stepLen = (t1 - t0) / float(Steps);
    // interleaved gradient noise: smaller, more even dither than a white hash
    float ign = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    float t = t0 + stepLen * ign;
    float trans = 1.0;
    vec3 col = vec3(0.0);
    float mu = dot(dir, LightDir);
    // forward scattering (silver lining) plus a little back scattering
    float g1 = 0.6, g2 = -0.2;
    float hg1 = (1.0 - g1 * g1) / pow(1.0 + g1 * g1 - 2.0 * g1 * mu, 1.5);
    float hg2 = (1.0 - g2 * g2) / pow(1.0 + g2 * g2 - 2.0 * g2 * mu, 1.5);
    float phase = mix(hg2, hg1, 0.35) * 0.55 + 0.35;
    vec3 sun = SunColor * SunStrength * 1.25;
    for (int i = 0; i < 64; i++) {
        if (i >= Steps || trans < 0.03) break;
        vec3 p = CamPos + dir * t;
        float dd = density(p);
        if (dd > 0.0) {
            float ls = density(p + LightDir * 8.0) + density(p + LightDir * 22.0) * 0.8;
            float beer = exp(-ls * 2.2);
            float powder = 1.0 - exp(-dd * 6.0);
            float hh = clamp((p.y - CloudBase) / CloudThickness, 0.0, 1.0);
            // undersides take the blue of the sky above the clouds, tops the bright horizon light
            vec3 amb = mix(SkyZenith * 0.75 + SkyColor * 0.12, SkyColor * 0.75 + SkyZenith * 0.25, hh) * (0.55 + 0.45 * hh);
            vec3 c = amb + sun * beer * mix(1.0, powder, 0.6) * phase;
            float a = 1.0 - exp(-dd * stepLen * 0.06);
            col += trans * a * c;
            trans *= 1.0 - a;
        }
        t += stepLen;
    }
    float fade = 1.0 - smoothstep(1800.0, 4000.0, t0);
    fragColor = vec4(min(col, vec3(1.0)) * fade, (1.0 - trans) * fade);
}
