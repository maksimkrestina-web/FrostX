#version 330 core
#include "frame.glsl"
#include "common.glsl"
#include "sky.glsl"
#include "clouds.glsl"
in vec2 uv;
out vec4 result;
float cloudAt(vec2 xz, float y, float h) { return cloudDensity(vec3(xz.x, y, xz.y), h, false); }

// Light left for the land below, seen along the sun's rays; the ground is at height 64.
void main() {
    vec2 ground = nfCamera.xz + (uv - 0.5) * 1024.0;
    vec2 lean = nfLight.xz / max(nfLight.y, 0.12);
    float d = 0.0;
    for (int i = 0; i < 4; i++) {
        float h = 0.12 + 0.2 * float(i), y = nfClouds.y + nfClouds.z * h;
        d += cloudAt(ground + lean * (y - 64.0), y, h);
    }
    result = vec4(exp(-d * nfClouds.z * 0.018), 0.0, 0.0, 1.0);
}
