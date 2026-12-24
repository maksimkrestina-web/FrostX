#version 330 core
#include "frame.glsl"
#include "common.glsl"
#include "sky.glsl"
#include "clouds.glsl"
uniform sampler2D Depth; // distance along the view, blocks
in vec2 uv;
out vec4 result;         // rgb light of the clouds, a light that gets through

#ifndef NITRO_CLOUD_STEPS
#define NITRO_CLOUD_STEPS 28
#endif

void main() {
    vec3 at = unproject(uv, 1.0), dir = normalize(at);
    float lo = nfClouds.y - nfCamera.y, hi = lo + nfClouds.z;
    float a = lo / dir.y, b = hi / dir.y;
    float from = max(min(a, b), 0.0), to = max(a, b);
    if (abs(dir.y) < 1e-4) {
        from = 0.0;
        to = lo < 0.0 && hi > 0.0 ? CLOUD_REACH : -1.0;
    }
    vec3 ahead = normalize(unproject(vec2(0.5), 1.0));
    float solid = texture(Depth, uv).r / max(dot(dir, ahead), 0.05);
    to = min(min(to, CLOUD_REACH), solid);
    result = vec4(0.0, 0.0, 0.0, 1.0);
    if (to <= from) return;
    // a short way through the layer needs fewer steps than a grazing one
    int steps = int(mix(float(NITRO_CLOUD_STEPS) * 0.6, float(NITRO_CLOUD_STEPS) * 1.35, sat((to - from) / 1400.0)));
    float dt = (to - from) / float(steps), t = from + dt * pixelNoise(gl_FragCoord.xy);
    vec3 light = vec3(0.0), eye = nfCamera.xyz;
    float through = 1.0, c = dot(dir, nfLight.xyz), seen = 0.0, weight = 0.0;
    vec3 above = skyLight(vec3(0.0, 1.0, 0.0)), below = skyLight(vec3(0.0, -1.0, 0.0));
    for (int i = 0; i < steps; i++, t += dt) {
        vec3 p = eye + dir * t;
        float h = (p.y - nfClouds.y) / nfClouds.z;
        float d = cloudDensity(p, h, t < 2400.0);
        if (d <= 0.003) continue;
        // towards the sun: steps grow, the first ones give the relief
        float depth = 0.0, len = nfClouds.z * 0.045;
        vec3 q = p;
        for (int k = 0; k < 5; k++) {
            q += nfLight.xyz * len;
            depth += cloudDensity(q, (q.y - nfClouds.y) / nfClouds.z, k < 2) * len;
            len *= 1.75;
        }
        depth *= 0.085;
        // thin edges facing the sun are darker than theory says: light needs some depth to turn back
        float powder = 1.0 - 0.55 * exp(-d * 5.0 - depth * 1.5) * sat(0.7 - c);
        vec3 gain = cloudSun(depth, c) * powder + (above * (0.35 + 0.5 * h) + below * 0.35 * (1.0 - h)) * 0.75;
        float step = exp(-d * dt * 0.085);
        light += gain * through * (1.0 - step);
        weight += through * (1.0 - step);
        seen += t * through * (1.0 - step);
        through *= step;
        if (through < 0.015) {
            through = 0.0;
            break;
        }
    }
    // far clouds sink into the haze
    if (weight > 0.0) {
        float far = seen / weight, keep = exp(-far / 2900.0) * (1.0 - smoothstep(0.7, 1.0, far / CLOUD_REACH));
        light = mix(skyColor(dir) * weight, light, keep);
        // clouds dissolve completely at the end of their reach
        float gone = smoothstep(0.62, 1.0, far / CLOUD_REACH);
        light *= 1.0 - gone;
        through = mix(through, 1.0, gone);
    }
    result = vec4(light, through);
}
