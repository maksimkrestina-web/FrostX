#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Depth;     // of the world, along the view
uniform sampler2D HandDepth; // the depth buffer after the hand: nearer than the end is the hand
uniform sampler2D Before;    // what this shader wrote for the last frame
uniform float First;         // 1: nothing is known about the last frame
in vec2 uv;
in vec3 ray;
out vec4 result; // xy: from here to where it was in the last frame, z: distance of the nearest thing around, w: whether it was there already, -1 the hand

// Where everything on the small picture was a frame ago, and whether that place showed the same thing.
void main() {
    ivec2 px = ivec2(gl_FragCoord.xy), top = ivec2(nfScreen.xy) - 1;
    float near = 1e9;
    ivec2 from = px;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 q = clamp(px + ivec2(x, y), ivec2(0), top);
        float d = texelFetch(Depth, q, 0).r;
        if (d < near) {
            near = d;
            from = q;
        }
    }
    // inside of a surface the point itself knows best; at an edge the nearer side moves both
    float mid = texelFetch(Depth, px, 0).r;
    if (mid < near * 1.08) {
        near = mid;
        from = px;
    }
    float z = min(near, 6e4);
    if (fromBuffer(texelFetch(HandDepth, px, 0).r) < 1.0) {
        result = vec4(0.0, 0.0, z, -1.0);
        return;
    }
    vec2 at = (vec2(from) + 0.5) * nfScreen.zw;
    vec4 far = nfInvViewProj * vec4(at * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = far.xyz / far.w;
    dir /= dot(vec3(nfViewProj[0].w, nfViewProj[1].w, nfViewProj[2].w), dir) + nfViewProj[3].w;
    vec4 then = nfPrevViewProj * vec4(dir * min(near, 2e4), near > 1e4 ? 0.0 : 1.0);
    if (then.w <= 0.0) {
        result = vec4(9.0, 9.0, z, 0.0);
        return;
    }
    // the picture is shifted by a part of a point, that is not a movement
    vec2 moved = then.xy / then.w * 0.5 + 0.5 - (at - nfJitter.xy), old = uv - nfJitter.xy + moved;
    float same = First;
    if (First < 0.5 && old.x > 0.0 && old.y > 0.0 && old.x < 1.0 && old.y < 1.0) {
        if (near > 1e4) {
            same = texelFetch(Before, ivec2(old * nfScreen.xy), 0).z > 5e3 ? 1.0 : 0.0;
        } else {
            vec2 p = old * nfScreen.xy - 0.5;
            ivec2 i = ivec2(floor(p));
            float a = texelFetch(Before, clamp(i, ivec2(0), top), 0).z, b = texelFetch(Before, clamp(i + ivec2(1, 0), ivec2(0), top), 0).z;
            float c = texelFetch(Before, clamp(i + ivec2(0, 1), ivec2(0), top), 0).z, d = texelFetch(Before, clamp(i + 1, ivec2(0), top), 0).z;
            float lo = min(min(a, b), min(c, d)), hi = max(max(a, b), max(c, d));
            float off = max(lo - then.w, then.w - hi) / then.w;
            same = 1.0 - smoothstep(0.02, 0.06, off);
        }
    }
    result = vec4(moved, z, same);
}
