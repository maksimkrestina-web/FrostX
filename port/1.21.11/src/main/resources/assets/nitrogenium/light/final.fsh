#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Picture;
uniform sampler2D Glow;
uniform sampler2D Exposure;
uniform vec4 Grade;   // exposure, contrast, saturation, warmth
uniform vec4 Lens;    // glow, vignette, sharpness, grain
uniform vec4 Tones;   // tint of the shadows rgb, its strength
uniform vec4 Lights;  // tint of the highlights rgb, its strength
uniform vec4 Mono;    // everything in one colour rgb, how much of it
uniform vec2 Size;    // of the picture
uniform float Scan;   // lines of an old screen
in vec2 uv;
out vec4 result;

vec3 at(ivec2 p) { return texelFetch(Picture, clamp(p, ivec2(0), ivec2(Size) - 1), 0).rgb; }
vec3 squeeze(vec3 c) { return c / (1.0 + max(c.r, max(c.g, c.b))); }

/** Contrast curve with a soft shoulder (T. Lottes, "Advanced Techniques and Optimization of HDR Color Pipelines"). */
float curve(float x) {
    const float A = 1.32, D = 0.985, WHITE = 9.0, IN = 0.20, OUT = 0.205;
    float b = (-pow(IN, A) + pow(WHITE, A) * OUT) / ((pow(WHITE, A * D) - pow(IN, A * D)) * OUT);
    float c = (pow(WHITE, A * D) * pow(IN, A) - pow(WHITE, A) * pow(IN, A * D) * OUT) / ((pow(WHITE, A * D) - pow(IN, A * D)) * OUT);
    x = min(max(x, 0.0), WHITE);
    float z = pow(x, A);
    return z / (pow(z, D) * b + c);
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec3 c = at(px);
    if (Lens.z > 0.0) {
        // sharpen where the neighbourhood leaves room for it
        vec3 n = squeeze(at(px + ivec2(0, 1))), s = squeeze(at(px - ivec2(0, 1))), e = squeeze(at(px + ivec2(1, 0))), w = squeeze(at(px - ivec2(1, 0))), m = squeeze(c);
        vec3 lo = min(m, min(min(n, s), min(e, w))), hi = max(m, max(max(n, s), max(e, w)));
        vec3 amount = sqrt(sat(min(lo, 1.0 - hi) / max(hi, 1e-4))) * -0.2 * Lens.z;
        vec3 q = sat((m + (n + s + e + w) * amount) / (1.0 + 4.0 * amount));
        c = q / max(1.0 - max(q.r, max(q.g, q.b)), 1e-3);
    }
    vec3 glow = textureLod(Glow, uv, 0.0).rgb;
    c = mix(c, glow, 0.13 * Lens.x);
    c *= texelFetch(Exposure, ivec2(0), 0).r * Grade.x;
    vec2 v = (uv - 0.5) * vec2(1.0, Size.y / Size.x * 1.25);
    c *= 1.0 - Lens.y * smoothstep(0.12, 0.75, dot(v, v) * 1.9);
    // warmth: a shift between red and blue that keeps the brightness
    vec3 warm = vec3(1.0 + 0.16 * Grade.w, 1.0 + 0.01 * Grade.w, 1.0 - 0.20 * Grade.w);
    c *= warm / luma(warm);

    // the curve works on the brightest channel, so colours keep their hue, and very bright light turns white
    float peak = max(c.r, max(c.g, c.b));
    if (peak > 1e-6) {
        vec3 ratio = c / peak;
        float t = curve(peak);
        ratio = pow(ratio, vec3(1.0 / 1.08));
        ratio = mix(ratio, vec3(1.0), pow(t, 5.0) * 0.85);
        vec3 each = vec3(curve(c.r), curve(c.g), curve(c.b));
        c = mix(ratio * t, each, 0.45);
    }
    float l = luma(c);
    c = max(mix(vec3(l), c, Grade.z), 0.0);
    c = mix(c, c * Tones.rgb * 2.0, Tones.w * (1.0 - smoothstep(0.0, 0.35, l)));
    c = mix(c, c * Lights.rgb * 2.0, Lights.w * smoothstep(0.15, 0.8, l));
    c = mix(c, luma(c) * Mono.rgb, Mono.w);
    c = toDisplay(sat(c));
    if (Scan > 0.0) c *= 1.0 - Scan * (0.5 - 0.5 * cos(6.2831853 * float(px.y) / max(3.0, floor(Size.y / 270.0 + 0.5))));
    c = sat((c - 0.42) * Grade.y + 0.42);
    float grain = hash13(ivec3(px, int(nfJitter.z)));
    c += (grain - 0.5) * Lens.w * 0.10 * (1.0 - l);
    // half a step of noise hides the steps of an 8-bit screen
    c += (hash13(ivec3(px, int(nfJitter.z) + 77)) - 0.5) / 255.0;
    result = vec4(c, 1.0);
}
