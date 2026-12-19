#version 330 core
#include "common.glsl"
// Temporal anti-aliasing: reproject last frame through depth, clamp it to this frame's
// neighbourhood (no ghosting), blend. The hand is excluded (it moves with the camera).
uniform sampler2D Current;
uniform sampler2D History;
uniform sampler2D DepthInfo;
uniform sampler2D HandDepth;
uniform sampler2D FinalDepth;
uniform mat4 PrevViewProj;
uniform vec3 CamDelta;
uniform float Far;
uniform int HasHistory;
uniform float Sharpness;
uniform float Time;
in vec2 uv;
out vec4 fragColor;

vec3 toYCoCg(vec3 c) {
    return vec3(dot(c, vec3(0.25, 0.5, 0.25)), dot(c, vec3(0.5, 0.0, -0.5)), dot(c, vec3(-0.25, 0.5, -0.25)));
}
vec3 fromYCoCg(vec3 c) {
    return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z);
}

void main() {
    ivec2 size = textureSize(Current, 0);
    ivec2 px = ivec2(uv * vec2(size));
    vec3 cur = texelFetch(Current, px, 0).rgb;
    ivec2 hs = textureSize(HandDepth, 0);
    float hand = texelFetch(HandDepth, clamp(ivec2(uv * vec2(hs)), ivec2(0), hs - 1), 0).r;
    ivec2 fs = textureSize(FinalDepth, 0);
    float world = unpack24(texelFetch(FinalDepth, clamp(ivec2(uv * vec2(fs)), ivec2(0), fs - 1), 0));
    // the hand is drawn after the world: wherever depth got closer than the world's, it is the hand
    // the 8-bit history re-quantises every frame: dither again, or the composite's dither averages out
    // and sky/fog gradients band under TAA
    float dith = dither8(gl_FragCoord.xy, fract(Time));
    if (HasHistory == 0 || hand < world - 2e-5) {
        fragColor = vec4(cur, 1.0);
        return;
    }
    // neighbourhood bounds (3x3) in YCoCg
    vec3 mn = vec3(1e9), mx = vec3(-1e9), m1 = vec3(0.0), m2 = vec3(0.0);
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec3 s = toYCoCg(texelFetch(Current, clamp(px + ivec2(x, y), ivec2(0), size - 1), 0).rgb);
            mn = min(mn, s);
            mx = max(mx, s);
            m1 += s;
            m2 += s * s;
        }
    }
    // tight box: history may never leave this frame's 3x3 range (no ghost trails)
    m1 /= 9.0;
    vec3 sigma = sqrt(max(m2 / 9.0 - m1 * m1, 0.0));
    mn = max(mn, m1 - sigma);
    mx = min(mx, m1 + sigma);

    // reproject
    ivec2 ds = textureSize(DepthInfo, 0);
    float dist = unpack16(texelFetch(DepthInfo, clamp(ivec2(uv * vec2(ds)), ivec2(0), ds - 1), 0).rg);
    vec3 dir = viewDirAt(uv);
    vec3 rel = dist >= 0.9999 ? dir * 10000.0 : dir * dist * Far;
    vec4 pc = PrevViewProj * vec4(rel + CamDelta, 1.0);
    vec2 puv = pc.xy / pc.w * 0.5 + 0.5;
    if (pc.w <= 0.0 || puv.x < 0.0 || puv.y < 0.0 || puv.x > 1.0 || puv.y > 1.0) {
        fragColor = vec4(cur, 1.0);
        return;
    }
    vec3 histRgb = texture(History, puv).rgb;
    vec3 c = toYCoCg(cur);
    // a NaN that ever reached the history would otherwise stay on screen forever
    vec3 hist = badValue(histRgb) ? c : clamp(toYCoCg(histRgb), mn, mx);
    // faster response when the camera moves (less blur), slower when still (more smoothing)
    float motion = length((puv - uv) * vec2(size));
    float alpha = mix(0.15, 0.6, clamp(motion / 6.0, 0.0, 1.0));
    vec3 res = fromYCoCg(mix(hist, c, alpha));
    // light sharpening to counter the blend softness
    vec3 blur = (texelFetch(Current, clamp(px + ivec2(1, 0), ivec2(0), size - 1), 0).rgb
               + texelFetch(Current, clamp(px - ivec2(1, 0), ivec2(0), size - 1), 0).rgb
               + texelFetch(Current, clamp(px + ivec2(0, 1), ivec2(0), size - 1), 0).rgb
               + texelFetch(Current, clamp(px - ivec2(0, 1), ivec2(0), size - 1), 0).rgb) * 0.25;
    res += (cur - blur) * Sharpness * 0.5;
    fragColor = vec4(clamp(res + dith, 0.0, 1.0), 1.0);
}
