#version 330 core
#include "frame.glsl"
#include "common.glsl"
#include "sky.glsl"
#include "shadow.glsl"
uniform sampler2D Depth;
uniform float Strength;
in vec2 uv;
in vec3 ray;
out vec4 result;

#ifndef NITRO_SHAFT_STEPS
#define NITRO_SHAFT_STEPS 14
#endif

float litPoint(vec3 rel) {
    for (int c = 0; c < 3; c++) {
        if (nfCascade[c].z <= 0.0) break;
        vec3 s = (nfShadow[c] * vec4(rel, 1.0)).xyz;
        vec2 e = abs(s.xy - 0.5);
        if (max(e.x, e.y) > 0.49 || abs(s.z - 0.5) > 0.5) continue;
        return texture(nitroShadowTest, vec4(s.xy, float(c), s.z));
    }
    return smoothstep(0.3, 0.9, nfMedium.w);
}

// Beams of light between leaves, through windows and under water: the air is lit where the sun reaches it.
void main() {
    float z = texture(Depth, uv).r;
    vec3 dir = normalize(ray);
    bool wet = nfMedium.x > 0.5;
    float reach = wet ? 48.0 : min(nfRange.y * 1.1, 180.0);
    float dist = min(length(ray) * min(z, 1e4), reach);
    float c = dot(dir, nfLight.xyz), sum = 0.0, noise = pixelNoise(gl_FragCoord.xy), last = 0.0;
    for (int i = 0; i < NITRO_SHAFT_STEPS; i++) {
        float k = (float(i) + noise) / float(NITRO_SHAFT_STEPS), t = dist * k * (0.35 + 0.65 * k);
        vec3 p = dir * t;
        float dt = t - last;
        last = t;
        float air = wet ? exp(-t * 0.05) : exp(-max(p.y + nfCamera.y - 62.0, 0.0) / 70.0);
        sum += litPoint(p) * air * dt;
    }
    float phase = wet ? 0.6 + 0.4 * phaseHg(c, 0.6) : 0.35 + 0.45 * phaseHg(c, 0.62) + 0.06 * phaseHg(c, 0.86);
    vec3 color = directLight() * (wet ? vec3(0.25, 0.75, 0.85) * 0.030 : vec3(0.0016));
    result = vec4(color * sum * phase * Strength, 1.0);
}
