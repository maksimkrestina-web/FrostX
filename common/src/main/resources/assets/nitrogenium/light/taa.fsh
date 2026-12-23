#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Current;
uniform sampler2D History;
uniform sampler2D Depth;     // of the world, along the view
uniform sampler2D HandDepth; // the depth buffer after the hand: nearer than the end is the hand
uniform float Keep;          // share of the history, 0 on the first frame
in vec2 uv;
in vec3 ray;
out vec4 result;

vec3 squeeze(vec3 c) { return c / (1.0 + luma(c)); }
vec3 expand(vec3 c) { return c / max(1.0 - luma(c), 1e-3); }
vec3 toYcc(vec3 c) { return vec3(dot(c, vec3(0.25, 0.5, 0.25)), dot(c, vec3(0.5, 0.0, -0.5)), dot(c, vec3(-0.25, 0.5, -0.25))); }
vec3 fromYcc(vec3 c) { return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z); }

/** Sharp (Catmull-Rom) read of the history with five smooth fetches. */
vec3 history(vec2 at) {
    vec2 size = nfScreen.xy, p = at * size, c = floor(p - 0.5) + 0.5, f = p - c;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f)), w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f)), w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2, a = (c - 1.0) / size, b = (c + w2 / w12) / size, d = (c + 2.0) / size;
    vec4 sum = vec4(textureLod(History, vec2(b.x, a.y), 0.0).rgb, 1.0) * w12.x * w0.y
             + vec4(textureLod(History, vec2(a.x, b.y), 0.0).rgb, 1.0) * w0.x * w12.y
             + vec4(textureLod(History, vec2(b.x, b.y), 0.0).rgb, 1.0) * w12.x * w12.y
             + vec4(textureLod(History, vec2(d.x, b.y), 0.0).rgb, 1.0) * w3.x * w12.y
             + vec4(textureLod(History, vec2(b.x, d.y), 0.0).rgb, 1.0) * w12.x * w3.y;
    return max(sum.rgb / sum.a, 0.0);
}

// Averages frames that are shifted by parts of a pixel: smooth edges, and the noise of shadows and clouds is gone.
void main() {
    ivec2 px = ivec2(gl_FragCoord.xy), top = ivec2(nfScreen.xy) - 1;
    vec3 now = texelFetch(Current, px, 0).rgb;
    if (Keep <= 0.0 || fromBuffer(texelFetch(HandDepth, px, 0).r) < 1.0) {
        result = vec4(now, 1.0);
        return;
    }
    // the nearest point around decides where an edge moved
    float near = 1e9;
    ivec2 from = px;
    vec3 mean = vec3(0.0), square = vec3(0.0);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 q = clamp(px + ivec2(x, y), ivec2(0), top);
        float d = texelFetch(Depth, q, 0).r;
        if (d < near) {
            near = d;
            from = q;
        }
        vec3 c = toYcc(squeeze(texelFetch(Current, q, 0).rgb));
        mean += c;
        square += c * c;
    }
    mean /= 9.0;
    vec3 spread = sqrt(max(square / 9.0 - mean * mean, 0.0));
    vec2 at = (vec2(from) + 0.5) * nfScreen.zw;
    vec4 far = nfInvViewProj * vec4(at * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = far.xyz / far.w;
    dir /= dot(vec3(nfViewProj[0].w, nfViewProj[1].w, nfViewProj[2].w), dir) + nfViewProj[3].w;
    vec4 then = nfPrevViewProj * vec4(dir * min(near, 2e4), near > 1e4 ? 0.0 : 1.0);
    vec2 old = then.xy / then.w * 0.5 + 0.5 + (uv - at);
    if (then.w <= 0.0 || old.x < 0.0 || old.y < 0.0 || old.x > 1.0 || old.y > 1.0) {
        result = vec4(now, 1.0);
        return;
    }
    vec3 past = toYcc(squeeze(history(old)));
    // a colour the neighbourhood does not have is from something that moved away
    vec3 lo = mean - spread * 1.35, hi = mean + spread * 1.35, mid = (lo + hi) * 0.5, half1 = (hi - lo) * 0.5 + 1e-4;
    vec3 off = past - mid, over = abs(off / half1);
    float m = max(over.x, max(over.y, over.z));
    if (m > 1.0) past = mid + off / m;
    float speed = length((old - uv) * nfScreen.xy);
    float keep = Keep * mix(1.0, 0.92, sat(speed / 24.0));
    vec3 c = mix(toYcc(squeeze(now)), past, keep);
    result = vec4(expand(max(fromYcc(c), 0.0)), 1.0);
}
