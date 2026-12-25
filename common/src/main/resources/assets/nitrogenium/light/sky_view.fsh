#version 330 core
#include "frame.glsl"
#include "common.glsl"
#include "air.glsl"
uniform sampler2D Transmittance;
uniform sampler2D Multi;
uniform vec3 SunPower;   // light of the sun and the moon above the air
uniform vec3 MoonPower;
uniform float Overcast;
uniform vec4 PaintTop;   // colour of a painted sky above and at the horizon, w: how much of it
uniform vec4 PaintLow;
in vec2 uv;
out vec4 result;

vec3 scatterFrom(vec3 light, vec3 power, vec3 p, float r, vec3 dir, vec3 rayleigh, float mie) {
    float cs = dot(p, light) / r, c = dot(dir, light);
    vec3 lit = hitsGround(r, cs) ? vec3(0.0) : texture(Transmittance, airTableUv(r, cs)).rgb;
    vec3 single = lit * (rayleigh * 0.75 * (1.0 + c * c) + mie * mix(phaseHg(c, 0.8), phaseHg(c, 0.5), 0.35)) / (4.0 * PI);
    vec3 multi = texture(Multi, vec2(cs * 0.5 + 0.5, sat((r - GROUND) / (TOP - GROUND)))).rgb * (rayleigh + mie);
    return power * (single + multi);
}

void main() {
    float lat = (uv.y - 0.5) * 2.0;
    lat = sign(lat) * lat * lat * 0.5 * PI;
    float az = clamp((uv.x - 0.5 / 128.0) / (1.0 - 1.0 / 128.0), 0.0, 1.0) * PI;
    vec2 s = length(nfSun.xz) > 1e-3 ? normalize(nfSun.xz) : vec2(1.0, 0.0);
    vec2 flat2 = s * cos(az) + vec2(-s.y, s.x) * sin(az);
    vec3 dir = vec3(flat2 * cos(lat), sin(lat)).xzy;
    vec3 start = vec3(0.0, EYE, 0.0), light = vec3(0.0), through = vec3(1.0);
    bool ground = hitsGround(EYE, dir.y);
    float end = ground ? toSphere(EYE, dir.y, GROUND) : toSphere(EYE, dir.y, TOP), last = 0.0;
    const int N = 32;
    for (int i = 1; i <= N; i++) {
        float k = float(i) / float(N), t = end * k * k; // short steps near the eye
        float dt = t - last, mid = last + dt * 0.5;
        last = t;
        vec3 p = start + dir * mid;
        float r = length(p);
        vec3 rayleigh, extinct;
        float mie;
        airAt(r - GROUND, rayleigh, mie, extinct);
        vec3 gain = scatterFrom(nfSun.xyz, SunPower, p, r, dir, rayleigh, mie)
                  + scatterFrom(-nfSun.xyz, MoonPower, p, r, dir, rayleigh, mie);
        vec3 step = exp(-extinct * dt);
        light += through * gain * (1.0 - step) / max(extinct, 1e-7);
        through *= step;
    }
    // a starlit night is not black
    light += vec3(0.0016, 0.0024, 0.0045) * (0.6 + 0.4 * exp(-max(dir.y, 0.0) * 5.0));
    // under a closed cloud cover: grey, a little brighter above than at the horizon
    float grey = luma(light) * 0.5 + 0.35 * luma(texture(Multi, vec2(nfSun.y * 0.5 + 0.5, 0.02)).rgb * SunPower) * 0.012;
    light = mix(light, vec3(0.92, 0.98, 1.08) * grey * (0.8 + 0.35 * max(dir.y, 0.0)), Overcast);
    // a shade deeper and cleaner than theory: the world in front of it is drawn, not photographed
    light = max(mix(vec3(luma(light)), light, 1.14), 0.0) * 0.86;
    // a style may paint the sky: its brightness stays that of the hour and the weather
    vec4 paint = mix(PaintLow, PaintTop, smoothstep(0.0, 0.6, dir.y));
    light = mix(light, paint.rgb * luma(light), paint.a);
    result = vec4(light, 1.0);
}
