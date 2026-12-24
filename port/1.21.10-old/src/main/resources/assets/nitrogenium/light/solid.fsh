#version 330 core
#include "frame.glsl"
#include "common.glsl"
#include "sky.glsl"
#include "haze.glsl"
#include "heaven.glsl"
uniform sampler2D Color;   // the lit solid world; a: how much of its light is direct
uniform sampler2D Depth;
uniform sampler2D Corners; // half size
uniform sampler2D Clouds;  // half size
uniform vec2 HalfTexel;
in vec2 uv;
in vec3 ray;
out vec4 result;

/** A half-size texture read for this pixel: neighbours at another depth do not count. */
vec4 halfSize(sampler2D t, float z) {
    vec2 p = uv / HalfTexel - 0.5, f = fract(p);
    vec2 base = (floor(p) + 0.5) * HalfTexel;
    vec4 sum = vec4(0.0);
    float weight = 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 o = vec2(i & 1, i >> 1), at = base + o * HalfTexel;
        vec2 w2 = mix(1.0 - f, f, o);
        float dz = abs(texture(Depth, at).r - z) / (0.05 * z + 0.1);
        float w = w2.x * w2.y / (1.0 + dz * dz * 30.0) + 1e-5;
        sum += textureLod(t, at, 0.0) * w;
        weight += w;
    }
    return sum / weight;
}

// The solid world is finished here: corners, sky, clouds and the air in between.
void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec4 c = texelFetch(Color, px, 0);
    float z = texelFetch(Depth, px, 0).r;
    vec3 rel = ray * z, light;
    if (z > 5e5) {
        // things without depth (a glowing beam) lie on the sky already
        light = heaven(normalize(ray)) * (1.0 - sat(c.a)) + max(c.rgb, 0.0);
        if (nfMedium.x > 0.5) {
            vec4 h = haze(normalize(ray) * nfRange.x);
            light = light * h.a + h.rgb;
        }
    } else {
        light = max(c.rgb, 0.0);
#ifdef NITRO_CORNERS
        float open = halfSize(Corners, z).r;
        light *= mix(mix(1.0, open, nfLook.w), 1.0, sat(c.a) * 0.8);
#endif
        vec4 h = haze(rel);
        light = light * h.a + h.rgb;
    }
#ifdef NITRO_CLOUDS
    if (nfMedium.x < 0.5) {
        vec4 cl = halfSize(Clouds, z);
        light = light * cl.a + cl.rgb;
    }
#endif
    result = vec4(min(light, vec3(6e4)), 1.0);
}
