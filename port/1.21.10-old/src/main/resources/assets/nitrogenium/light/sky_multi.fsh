#version 330 core
#include "air.glsl"
const float PI = 3.14159265359;
uniform sampler2D Transmittance;
in vec2 uv;
out vec4 result;
// Light that was scattered more than once: without it the sky is too dark and dusk is green.
void main() {
    float sunCos = uv.x * 2.0 - 1.0;
    float r = GROUND + 0.01 + uv.y * (TOP - GROUND - 0.02);
    vec3 sun = vec3(sqrt(max(0.0, 1.0 - sunCos * sunCos)), sunCos, 0.0);
    vec3 light = vec3(0.0), share = vec3(0.0);
    const int DIRS = 8, STEPS = 20;
    for (int a = 0; a < DIRS; a++) for (int b = 0; b < DIRS; b++) {
        float az = 2.0 * PI * (float(a) + 0.5) / float(DIRS), c = 1.0 - 2.0 * (float(b) + 0.5) / float(DIRS);
        float s = sqrt(1.0 - c * c);
        vec3 dir = vec3(s * cos(az), c, s * sin(az));
        bool ground = hitsGround(r, c);
        float end = ground ? toSphere(r, c, GROUND) : toSphere(r, c, TOP);
        vec3 through = vec3(1.0);
        float dt = end / float(STEPS);
        for (int i = 0; i < STEPS; i++) {
            float t = (float(i) + 0.5) * dt;
            vec3 p = vec3(0.0, r, 0.0) + dir * t;
            float ri = length(p);
            vec3 rayleigh, extinct;
            float mie;
            airAt(ri - GROUND, rayleigh, mie, extinct);
            vec3 scatter = rayleigh + mie;
            float cs = dot(p, sun) / ri;
            vec3 lit = hitsGround(ri, cs) ? vec3(0.0) : texture(Transmittance, airTableUv(ri, cs)).rgb;
            vec3 step = exp(-extinct * dt), gain = (1.0 - step) / max(extinct, 1e-7);
            light += through * scatter * lit * gain / (4.0 * PI);
            share += through * scatter * gain;
            through *= step;
        }
        if (ground) {
            vec3 p = normalize(vec3(0.0, r, 0.0) + dir * end);
            float cs = dot(p, sun);
            if (cs > 0.0) light += through * texture(Transmittance, airTableUv(GROUND + 0.01, cs)).rgb * cs * 0.3 / PI;
        }
    }
    light /= float(DIRS * DIRS);
    share /= float(DIRS * DIRS);
    result = vec4(light / (1.0 - share), 1.0);
}
