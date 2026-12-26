#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Current; // the world as it is drawn, small
uniform sampler2D History; // the finished picture of the last frame, a: how much it knows, 0..1
uniform sampler2D Moved;   // see moved.fsh
uniform float Keep;        // 0 on the first frame
in vec2 uv;
in vec3 ray;
out vec4 result;

const float MOST = 7.0; // so many whole points a place remembers

vec3 squeeze(vec3 c) { return c / (1.0 + luma(c)); }
vec3 expand(vec3 c) { return c / max(1.0 - luma(c), 1e-3); }
vec3 toYcc(vec3 c) { return vec3(dot(c, vec3(0.25, 0.5, 0.25)), dot(c, vec3(0.5, 0.0, -0.5)), dot(c, vec3(-0.25, 0.5, -0.25))); }
vec3 fromYcc(vec3 c) { return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z); }

/** Sharp (cubic) read of the history with five smooth fetches. */
vec4 history(vec2 at) {
    vec2 size = nfPicture.yz, p = at * size, c = floor(p - 0.5) + 0.5, f = p - c;
    vec2 w0 = f * (-0.75 + f * (1.5 - 0.75 * f)), w1 = 1.0 + f * f * (-2.25 + 1.25 * f);
    vec2 w2 = f * (0.75 + f * (1.5 - 1.25 * f)), w3 = f * f * (-0.75 + 0.75 * f);
    vec2 w12 = w1 + w2, a = (c - 1.0) / size, b = (c + w2 / w12) / size, d = (c + 2.0) / size;
    float s0 = w12.x * w0.y, s1 = w0.x * w12.y, s2 = w12.x * w12.y, s3 = w3.x * w12.y, s4 = w12.x * w3.y;
    vec4 sum = textureLod(History, vec2(b.x, a.y), 0.0) * s0 + textureLod(History, vec2(a.x, b.y), 0.0) * s1
             + textureLod(History, vec2(b.x, b.y), 0.0) * s2 + textureLod(History, vec2(d.x, b.y), 0.0) * s3
             + textureLod(History, vec2(b.x, d.y), 0.0) * s4;
    return max(sum / (s0 + s1 + s2 + s3 + s4), 0.0);
}

// Puts the picture together from many small ones. Each is shifted by another part of a point, so each knows other points of the
// finished picture; what is known about a point is kept and goes with it when the camera moves.
void main() {
    ivec2 top = ivec2(nfScreen.xy) - 1;
    vec2 p = (uv + nfJitter.xy) * nfScreen.xy;
    ivec2 q = ivec2(floor(p));
    vec4 m = texelFetch(Moved, clamp(q, ivec2(0), top), 0);
    vec2 old = uv + m.xy;
    float size = 1.0 / nfPicture.x;
    vec4 past = vec4(0.0);
    bool known = Keep > 0.0 && old.x > 0.0 && old.y > 0.0 && old.x < 1.0 && old.y < 1.0;
    if (known) past = history(old);
    bool hand = m.w < 0.0;
    float same = abs(m.w), have = known ? min(past.a * MOST, hand ? 4.0 : MOST) * mix(0.12, 1.0, same) : 0.0;

    // what this frame says: smooth while little is known, then only points close by count
    vec3 fine = vec3(0.0), wide = vec3(0.0), square = vec3(0.0), lo = vec3(1e9), hi = vec3(-1e9);
    float fineSum = 0.0, wideSum = 0.0;
    ivec2 corner = ivec2(fract(p.x) < 0.5 ? -1 : 1, fract(p.y) < 0.5 ? -1 : 1);
    for (int i = 0; i < 6; i++) {
        ivec2 at = q + (i == 0 ? ivec2(0) : i == 1 ? ivec2(corner.x, 0) : i == 2 ? ivec2(0, corner.y) : i == 3 ? corner : i == 4 ? ivec2(-corner.x, 0) : ivec2(0, -corner.y));
        vec2 d = vec2(at) + 0.5 - p;
        vec3 c = toYcc(squeeze(texelFetch(Current, clamp(at, ivec2(0), top), 0).rgb));
        float r = dot(d, d), w = exp(-3.0 * r), f = exp(-1.6 * r * size * size);
        wide += c * w;
        square += c * c * w;
        wideSum += w;
        fine += c * f;
        fineSum += f;
        lo = min(lo, c);
        hi = max(hi, c);
    }
    wide /= wideSum;
    vec3 spread = sqrt(max(square / wideSum - wide * wide, 0.0));
    vec3 now = fineSum > 1e-4 ? mix(wide, fine / fineSum, sat(fineSum * 1.5) * sat(have)) : wide;
    if (have <= 0.0) {
        result = vec4(expand(max(fromYcc(now), 0.0)), 1.0 / MOST * 0.6);
        return;
    }
    vec3 before = toYcc(squeeze(past.rgb));
    float speed = length(m.xy * nfPicture.yz), calm = hand ? 0.0 : same * (1.0 - sat(speed / 12.0));
    // a colour the neighbourhood does not have is from something that moved away
    float room = mix(1.0, 3.0, calm);
    vec3 a = max(wide - spread * room, lo - (hi - lo) * 0.1), b = min(wide + spread * room, hi + (hi - lo) * 0.1), mid = (a + b) * 0.5, half1 = (b - a) * 0.5 + 2e-3;
    vec3 off = before - mid, over = abs(off / half1);
    float far = max(over.x, max(over.y, over.z));
    if (far > 1.0) {
        before = mid + off / far;
        have *= mix(0.3, 1.0, sat(1.5 / far));
    }
    float w = clamp(fineSum, 0.05, 1.0);
    have = min(have, MOST * mix(1.0, 0.4, sat(speed / 6.0)));
    vec3 c = mix(before, now, w / (have + w));
    result = vec4(expand(max(fromYcc(c), 0.0)), min(1.0, (have + w) / MOST));
}
