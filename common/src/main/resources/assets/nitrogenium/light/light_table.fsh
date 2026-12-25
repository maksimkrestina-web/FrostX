#version 330 core
#include "frame.glsl"
#include "common.glsl"
#include "air.glsl"
#include "sky.glsl"
uniform sampler2D Transmittance;
uniform vec3 SunPower;
uniform vec3 MoonPower;
uniform float Overcast;
uniform vec3 Shade; // tint of what lies in the shade
uniform sampler2D Exposure; // of the last frame
in vec2 uv;
out vec4 result;

vec3 direct() {
    bool sun = nfSun.w > 0.5;
    vec3 power = (sun ? SunPower : MoonPower) / PI;
    vec3 air = texture(Transmittance, airTableUv(EYE, nfLight.y)).rgb;
    // ... and to the colour of a low sun
    air = mix(air, vec3(luma(air)), 0.14);
    return power * air * nfLight.w * (1.0 - 0.92 * Overcast);
}

void main() {
    int i = int(gl_FragCoord.x);
    if (i == 6) {
        result = vec4(direct() * nfSunLook.x, 1.0);
        return;
    }
    if (i == 8) {
        result = vec4(clamp(texelFetch(Exposure, ivec2(0), 0).r, 0.3, 8.0));
        return;
    }
    if (i == 7) { // average of the sky, for exposure and for clouds
        vec3 sum = vec3(0.0);
        for (int k = 0; k < 16; k++) {
            float a = (float(k) + 0.5) * 2.39996323, y = (float(k) + 0.5) / 16.0;
            sum += skyColor(vec3(cos(a) * sqrt(1.0 - y * y), y, sin(a) * sqrt(1.0 - y * y)));
        }
        result = vec4(sum / 16.0, 1.0);
        return;
    }
    vec3 n = i == 0 ? vec3(1, 0, 0) : i == 1 ? vec3(-1, 0, 0) : i == 2 ? vec3(0, 1, 0) : i == 3 ? vec3(0, -1, 0) : i == 4 ? vec3(0, 0, 1) : vec3(0, 0, -1);
    vec3 up = vec3(0.0), light = vec3(0.0);
    const int N = 96;
    // what the sky gives the ground, and what the ground (a mix of grass, stone and sand) sends back
    for (int k = 0; k < 32; k++) {
        float y = sqrt((float(k) + 0.5) / 32.0), a = float(k) * 2.39996323, s = sqrt(1.0 - y * y);
        up += skyColor(vec3(cos(a) * s, y, sin(a) * s)) / 32.0;
    }
    vec3 ground = vec3(0.24, 0.23, 0.19) * (up + direct() * max(nfLight.y, 0.0));
    // cosine-weighted directions around n
    vec3 t = abs(n.y) > 0.5 ? vec3(1, 0, 0) : vec3(0, 1, 0), b = cross(n, t);
    for (int k = 0; k < N; k++) {
        float c = sqrt((float(k) + 0.5) / float(N)), a = float(k) * 2.39996323, s = sqrt(1.0 - c * c);
        vec3 d = n * c + (t * cos(a) + b * sin(a)) * s;
        light += d.y > 0.0 ? skyColor(d) : ground;
    }
    light /= float(N);
    // the eye adapts to the colour of shade: take part of the blue out, keep the brightness. Real shade is
    // eight times darker than sunlight; a screen shows far less range than the eye, so it gets a share more
    light = mix(light, vec3(luma(light)), 0.45);
    result = vec4(light * Shade * nfSunLook.y * 1.9, 1.0);
}
