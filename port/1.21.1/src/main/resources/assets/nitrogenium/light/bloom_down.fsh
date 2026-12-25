#version 330 core
uniform sampler2D Source;
uniform vec2 Texel; // of the source
uniform int First;
in vec2 uv;
out vec4 result;

vec3 read(vec2 o) { return textureLod(Source, uv + o * Texel, 0.0).rgb; }
float weight(vec3 c) { return 1.0 / (1.0 + dot(c, vec3(0.2126, 0.7152, 0.0722)) * 0.25); }

// Half the size with thirteen reads; on the first step single bright pixels are held back so they do not flicker.
void main() {
    vec3 a = read(vec2(-2, 2)), b = read(vec2(0, 2)), c = read(vec2(2, 2));
    vec3 d = read(vec2(-2, 0)), e = read(vec2(0, 0)), f = read(vec2(2, 0));
    vec3 g = read(vec2(-2, -2)), h = read(vec2(0, -2)), i = read(vec2(2, -2));
    vec3 j = read(vec2(-1, 1)), k = read(vec2(1, 1)), l = read(vec2(-1, -1)), m = read(vec2(1, -1));
    vec3 s0 = (j + k + l + m) * 0.25, s1 = (a + b + d + e) * 0.25, s2 = (b + c + e + f) * 0.25;
    vec3 s3 = (d + e + g + h) * 0.25, s4 = (e + f + h + i) * 0.25;
    if (First == 1) {
        float w0 = 0.5 * weight(s0), w1 = 0.125 * weight(s1), w2 = 0.125 * weight(s2), w3 = 0.125 * weight(s3), w4 = 0.125 * weight(s4);
        result = vec4((s0 * w0 + s1 * w1 + s2 * w2 + s3 * w3 + s4 * w4) / (w0 + w1 + w2 + w3 + w4), 1.0);
    } else {
        result = vec4(s0 * 0.5 + (s1 + s2 + s3 + s4) * 0.125, 1.0);
    }
}
