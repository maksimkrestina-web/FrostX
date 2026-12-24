#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Shafts; // half size
uniform sampler2D Depth;
uniform vec2 HalfTexel;
in vec2 uv;
out vec4 result;
// Adds the beams to the picture; 9 noisy neighbours at a similar distance are averaged.
void main() {
    float z = min(texture(Depth, uv).r, 1e4), weight = 0.0;
    vec3 sum = vec3(0.0);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 p = uv + vec2(x, y) * HalfTexel * 1.2;
        float w = exp(-abs(min(texture(Depth, p).r, 1e4) - z) / (0.08 * z + 0.3)) + 1e-3;
        sum += texture(Shafts, p).rgb * w;
        weight += w;
    }
    result = vec4(sum / weight, 0.0);
}
