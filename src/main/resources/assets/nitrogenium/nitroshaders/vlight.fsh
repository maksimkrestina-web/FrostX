#version 330 core
// Volumetric light: march the view ray through the shadow map and collect lit air. Half resolution,
// single-channel output (R8 target).
// Samples are spaced quadratically (dense near the camera, where shafts are large on screen, sparse
// far away) and each counts with the length of its own segment, so the result keeps the scale of the
// old evenly spaced march. Light fades out over the last quarter of the range instead of stopping at
// a hard wall, and the output is dithered against R8 banding.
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
    float dist = unpack16(fetchAt(DepthInfo, uv, ds).rg) * Far;
    float maxDist = max(MaxDist, 1.0);
    float end = min(dist, maxDist);
    int steps = clamp(Steps, 1, MAX_STEPS);
    float inv = 1.0 / float(steps);
    float j = ign(gl_FragCoord.xy);
    // the shadow matrix is affine (orthographic): light-space position is a + b * t for any t
    vec3 a = (ShadowMat * vec4(CamRel, 1.0)).xyz * 0.5 + 0.5;
    vec3 b = (ShadowMat * vec4(dir, 0.0)).xyz * 0.5;
    // depth bias of half a block, whatever the shadow distance (depth units per block from the matrix)
    float bias = 0.5 * 0.5 * length(vec3(ShadowMat[0][2], ShadowMat[1][2], ShadowMat[2][2]));
    float fadeFrom = maxDist * 0.75;
    float litLen = 0.0;
    for (int i = 0; i < MAX_STEPS; i++) {
        if (i >= steps) break;
        float u0 = (float(i) + j) * inv, u1 = min((float(i) + j + 1.0) * inv, 1.0);
        float t0 = end * u0 * u0, t1 = end * u1 * u1;
        float t = 0.5 * (t0 + t1);
        vec3 sp = a + b * t;
        float s = 1.0;
        if (all(greaterThan(sp, vec3(0.0))) && all(lessThan(sp, vec3(1.0)))) {
            s = sp.z - bias > texture(ShadowMap, sp.xy).r ? 0.0 : 1.0;
        }
        litLen += s * (t1 - t0) * (1.0 - smoothstep(fadeFrom, maxDist, t));
    }
    float mu = dot(dir, LightDir);
    float hg = phaseHG(mu, 0.65) / 12.566;
    // open air scatters little; the shafts show where occluders cut the light
    float amount = litLen / maxDist * (0.015 + hg * 0.35);
    fragColor = vec4(amount + ditherStatic(gl_FragCoord.xy) * step(0.5 / 255.0, amount), 0.0, 0.0, 1.0);
}
