#version 330 core
#include "air.glsl"
const float PI = 3.14159265359;
in vec2 uv;
out vec4 result;
// How much light is left of a ray that comes from space to every height, from every direction.
void main() {
    float h = sqrt(TOP * TOP - GROUND * GROUND), rho = h * uv.y, r = sqrt(rho * rho + GROUND * GROUND);
    float lo = TOP - r, d = lo + uv.x * (rho + h - lo);
    float c = d <= 0.0 ? 1.0 : clamp((h * h - rho * rho - d * d) / (2.0 * r * d), -1.0, 1.0);
    vec3 depth = vec3(0.0);
    const int N = 48;
    for (int i = 0; i < N; i++) {
        float t = d * (float(i) + 0.5) / float(N);
        float ri = sqrt(r * r + t * t + 2.0 * r * c * t);
        vec3 rayleigh, extinct;
        float mie;
        airAt(ri - GROUND, rayleigh, mie, extinct);
        depth += extinct * d / float(N);
    }
    result = vec4(exp(-depth), 1.0);
}
