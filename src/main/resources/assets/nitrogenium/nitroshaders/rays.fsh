#version 330 core
// Screen-space sun rays at half resolution: march from each pixel towards the sun and collect
// bright, open sky.
uniform sampler2D Scene;
uniform sampler2D DepthInfo;
uniform vec2 SunPos;
uniform float Length;
in vec2 uv;
out vec4 fragColor;

float unpack16(vec2 v) { return (v.x * 255.0 * 256.0 + v.y * 255.0) / 65535.0; }

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    ivec2 ss = textureSize(Scene, 0);
    ivec2 ds = textureSize(DepthInfo, 0);
    const int N = 28;
    vec2 delta = (SunPos - uv) * Length / float(N);
    vec2 p = uv + delta * hash(gl_FragCoord.xy);
    float acc = 0.0;
    float w = 1.0;
    for (int i = 0; i < N; i++) {
        p += delta;
        if (p.x < 0.0 || p.y < 0.0 || p.x > 1.0 || p.y > 1.0) break;
        vec4 d = texelFetch(DepthInfo, ivec2(p * vec2(ds)), 0);
        if (unpack16(d.rg) >= 0.9999) {
            vec3 c = texelFetch(Scene, ivec2(p * vec2(ss)), 0).rgb;
            vec2 off = p - SunPos;
            off.x *= float(ss.x) / float(ss.y);
            float near = exp(-length(off) * 5.0);
            acc += max(dot(c, vec3(0.333)) - 0.55, 0.0) * w * near;
        }
        w *= 0.965;
    }
    fragColor = vec4(vec3(acc / float(N) * 3.0), 1.0);
}
