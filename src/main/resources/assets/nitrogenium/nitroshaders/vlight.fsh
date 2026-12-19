#version 330 core
// Volumetric light: march the view ray through the shadow map and collect lit air. Half resolution,
// single-channel output (R8 target).
#include "common.glsl"
uniform sampler2D DepthInfo;
uniform sampler2D ShadowMap;
uniform mat4 ShadowMat;
uniform vec3 CamRel;
uniform vec3 LightDir;
uniform float Far;
uniform float MaxDist;
uniform int Steps;
in vec2 uv;
out vec4 fragColor;

const int MAX_STEPS = 32; // the settings slider's maximum

void main() {
    vec3 dir = viewDirAt(uv);
    ivec2 ds = textureSize(DepthInfo, 0);
    float dist = unpack16(texelFetch(DepthInfo, clamp(ivec2(uv * vec2(ds)), ivec2(0), ds - 1), 0).rg) * Far;
    float maxDist = max(MaxDist, 1.0);
    float end = min(dist, maxDist);
    int steps = clamp(Steps, 1, MAX_STEPS);
    float stepLen = end / float(steps);
    float t = stepLen * ign(gl_FragCoord.xy);
    // the shadow matrix is affine (orthographic): step it in light space instead of per sample
    vec3 s0 = (ShadowMat * vec4(CamRel + dir * t, 1.0)).xyz * 0.5 + 0.5;
    vec3 sd = (ShadowMat * vec4(dir * stepLen, 0.0)).xyz * 0.5;
    float lit = 0.0;
    for (int i = 0; i < MAX_STEPS; i++) {
        if (i >= steps) break;
        vec3 sp = s0 + sd * float(i);
        float s = 1.0;
        if (all(greaterThan(sp, vec3(0.0))) && all(lessThan(sp, vec3(1.0)))) {
            s = sp.z - 0.001 > texture(ShadowMap, sp.xy).r ? 0.0 : 1.0;
        }
        lit += s;
    }
    float mu = dot(dir, LightDir);
    float hg = phaseHG(mu, 0.65) / 12.566;
    float litFrac = lit / float(steps);
    // open air scatters little; the shafts show where occluders cut the light
    float amount = litFrac * (end / maxDist) * (0.015 + hg * 0.35);
    fragColor = vec4(amount, 0.0, 0.0, 1.0);
}
