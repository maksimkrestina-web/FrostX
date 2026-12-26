#version 330

layout(std140) uniform Egg {
    vec4 Kind;   // which effect, seconds since it began, its length, width of the picture by its height
    vec4 Where;  // height of the horizon on the screen, height of the picture in points
};

uniform sampler2D Picture;

in vec2 at;

out vec4 color;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

float hash(float n) { return fract(sin(n * 127.1) * 43758.5453); }

void main() {
    vec2 uv = at;
    float t = Kind.y, left = Kind.z - t;
    vec3 c;
    if (Kind.x < 1.5) {
        // a wave runs out from the middle, the colours stay behind it; at the end it comes back
        vec2 p = (at - 0.5) * vec2(Kind.w, 1.0);
        float r = length(p), out1 = t * 2.4, back = left * 2.4, edge = min(out1, back);
        float ring = exp(-pow((r - edge) * 9.0, 2.0)) * smoothstep(0.0, 0.1, edge);
        uv += p / max(r, 1e-3) * vec2(1.0 / Kind.w, 1.0) * ring * -0.045;
        c = texture(Picture, clamp(uv, 0.001, 0.999)).rgb;
        float still = smoothstep(0.0, 0.12, edge - r);
        float l = luma(c);
        vec3 grey = mix(vec3(0.05, 0.04, 0.12), vec3(0.98, 0.97, 0.90), smoothstep(0.0, 1.0, l * 1.05)) * (1.0 - 0.45 * dot(at - 0.5, at - 0.5));
        c = mix(c, grey, still * 0.94);
        c += vec3(0.55, 0.45, 0.85) * ring * 0.30;
    } else if (Kind.x < 2.5) {
        // too fast out of the deep
        float s = smoothstep(0.0, 0.6, t) * smoothstep(0.0, 1.2, left);
        uv = 0.5 + (uv - 0.5) * (1.0 - 0.035 * s * (1.0 + sin(t * 5.0)));
        uv += vec2(sin(at.y * 9.0 + t * 3.1), cos(at.x * 7.0 + t * 2.3)) * 0.010 * s;
        c = texture(Picture, clamp(uv, 0.001, 0.999)).rgb;
        vec3 ghost = texture(Picture, clamp(uv + vec2(0.012 * s, 0.0), 0.001, 0.999)).rgb;
        c = mix(c, 0.5 * (c + ghost), s);
        float d = length((at - 0.5) * vec2(1.15, 1.0));
        c = mix(c, vec3(0.10, 0.01, 0.12), s * smoothstep(0.18, 0.72, d + 0.05 * sin(t * 6.0)) * 0.95);
    } else if (Kind.x < 3.5) {
        // one bad moment of an old tape
        float s = smoothstep(0.0, 0.06, t) * smoothstep(0.0, 0.16, left), n = floor(t * 22.0);
        float band = floor(at.y * 26.0);
        float move = (hash(band + n * 7.0) - 0.5) * step(0.72, hash(band * 3.0 + n));
        uv.x += move * 0.05 * s;
        uv.y += (hash(n) - 0.5) * 0.012 * s;
        c = texture(Picture, clamp(uv, 0.001, 0.999)).rgb;
        c = mix(c, vec3(luma(c)), 0.75 * s) * (1.0 - 0.12 * s * step(0.5, fract(at.y * Where.y / 3.0)));
    } else {
        c = texture(Picture, uv).rgb;
        float s = smoothstep(0.0, 1.0, t) * smoothstep(0.0, 1.6, left), d = at.y - Where.x;
        float glow = exp(-abs(d) * (d > 0.0 ? 9.0 : 16.0)) * (0.65 + 0.35 * exp(-pow((at.x - 0.5) * 3.0, 2.0)));
        c = mix(c, vec3(0.16, 0.92, 0.44) * (0.55 + 0.6 * luma(c)), glow * s * 0.72);
    }
    color = vec4(c, 1.0);
}
