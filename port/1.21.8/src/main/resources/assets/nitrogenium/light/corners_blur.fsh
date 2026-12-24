#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Corners;
uniform sampler2D Depth;
uniform vec2 Texel; // of the corner texture
in vec2 uv;
out vec4 result;
// Smooths the noise of the corner pass without crossing edges.
void main() {
    float z = texture(Depth, uv).r, sum = 0.0, weight = 0.0;
    for (int y = -1; y <= 2; y++) for (int x = -1; x <= 2; x++) {
        vec2 p = uv + (vec2(x, y) - 0.5) * Texel;
        float w = exp(-abs(texture(Depth, p).r - z) / (0.03 * z + 0.05)) + 1e-4;
        sum += texture(Corners, p).r * w;
        weight += w;
    }
    result = vec4(sum / weight, 0.0, 0.0, 1.0);
}
