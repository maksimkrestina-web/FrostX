#version 330 core
#include "common.glsl"
// Temporal anti-aliasing.
//  1. Reprojection without the sub-pixel jitter (JitterDelta), with the motion of the closest surface in a 5-tap X around the pixel (velocity
//     dilation): edges of near objects carry their own motion instead of the background's, which is
//     what leaves trails behind a moving silhouette.
//  2. History read with a 5-tap Catmull-Rom filter (high/ultra) instead of plain bilinear: bilinear
//     resampling every frame is what slowly turns the image into "soap".
//  3. History clipped (not clamped) towards the centre of this frame's 3x3 YCoCg neighbourhood box,
//     tightened by the local variance: colours outside what this frame can show here are removed
//     along the line to the mean, without the colour shifts of a per-axis clamp.
//  4. Adaptive blend: little new frame when still (smooth edges), more when moving, when history had
//     to be clipped hard (it was wrong: disocclusion, lighting change) and on moving edges.
//     Luminance-weighted (anti-flicker), so single bright pixels cannot pump.
//  5. No sharpening here: this output is next frame's history, and sharpening it compounded every
//     frame. Sharpness drives sharpen.fsh, which runs on the copy into the game's framebuffer.
// The hand is excluded (it moves with the camera). History is reset by the CPU on teleports, sharp
// turns, world changes and resizes (HasHistory = 0).
uniform sampler2D Current;
uniform sampler2D History;
uniform sampler2D DepthInfo;
uniform sampler2D HandDepth;
uniform sampler2D FinalDepth;
uniform mat4 PrevViewProj;
uniform vec3 CamDelta;
uniform float Far;
uniform int HasHistory;
uniform float Time;
// this frame's sub-pixel jitter minus the last frame's, in uv. The reprojection runs through the
// jittered matrices of both frames, but the history holds the resolved (unjittered) image: without
// this correction it was shifted by the jitter difference and resampled every frame, which slowly
// blurred everything ("soap") even with a still camera. 0 if the CPU does not provide it.
uniform vec2 JitterDelta;
in vec2 uv;
out vec4 fragColor;

#if NITRO_QUALITY >= 2
#define TAA_CATMULL_ROM 1
#endif

ivec2 gDepthSize;

float distAt(ivec2 p) {
    return unpack16(texelFetch(DepthInfo, clamp(p, ivec2(0), gDepthSize - 1), 0).rg);
}

// camera-relative position (blocks) of the surface seen at a screen position, given its packed distance
vec3 positionAt(vec2 at, float dist) {
    vec3 dir = viewDirAt(at);
    // sky: far away, so it reprojects by camera rotation only
    return dist >= 0.9999 ? dir * 10000.0 : dir * dist * Far;
}

// screen position of that point in the previous frame; w <= 0 means behind the old camera
vec3 previousUv(vec3 rel) {
    vec4 pc = PrevViewProj * vec4(rel + CamDelta, 1.0);
    if (pc.w <= 1e-6) return vec3(0.0, 0.0, -1.0);
    return vec3(pc.xy / pc.w * 0.5 + 0.5, 1.0);
}

vec3 sampleHistory(vec2 at, vec2 size) {
#ifdef TAA_CATMULL_ROM
    // Catmull-Rom with 5 bilinear taps (the four corner taps of the 4x4 kernel are negligible)
    vec2 pos = at * size;
    vec2 tc1 = floor(pos - 0.5) + 0.5;
    vec2 f = pos - tc1;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2;
    vec2 inv = 1.0 / size;
    vec2 tc0 = (tc1 - 1.0) * inv;
    vec2 tc3 = (tc1 + 2.0) * inv;
    vec2 tc12 = (tc1 + w2 / w12) * inv;
    float wa = w12.x * w0.y, wb = w0.x * w12.y, wc = w12.x * w12.y, wd = w3.x * w12.y, we = w12.x * w3.y;
    vec3 c = texture(History, vec2(tc12.x, tc0.y)).rgb * wa
           + texture(History, vec2(tc0.x, tc12.y)).rgb * wb
           + texture(History, tc12).rgb * wc
           + texture(History, vec2(tc3.x, tc12.y)).rgb * wd
           + texture(History, vec2(tc12.x, tc3.y)).rgb * we;
    return max(c / (wa + wb + wc + wd + we), vec3(0.0));
#else
    return texture(History, at).rgb;
#endif
}

// moves q towards the centre of the box until it is inside (Playdead/INSIDE clipping)
vec3 clipToBox(vec3 q, vec3 bmin, vec3 bmax) {
    vec3 centre = 0.5 * (bmax + bmin);
    vec3 extent = 0.5 * (bmax - bmin) + vec3(1e-5);
    vec3 v = q - centre;
    vec3 a = abs(v / extent);
    float m = max(a.x, max(a.y, a.z));
    return m > 1.0 ? centre + v / m : q;
}

void main() {
    ivec2 size = textureSize(Current, 0);
    ivec2 px = clamp(ivec2(gl_FragCoord.xy), ivec2(0), size - 1);
    vec3 cur = texelFetch(Current, px, 0).rgb;
    if (HasHistory == 0) {
        fragColor = vec4(cur, 1.0);
        return;
    }
    // the hand is drawn after the world: wherever depth got closer than the world's, it is the hand
    ivec2 hs = textureSize(HandDepth, 0);
    float hand = 1.0 - texelFetch(HandDepth, clamp(px, ivec2(0), hs - 1), 0).r; // 26.2+: reversed depth buffer, see DepthConvention
    ivec2 fs = textureSize(FinalDepth, 0);
    float world = unpack24(texelFetch(FinalDepth, clamp(px, ivec2(0), fs - 1), 0));
    if (hand < world - 2e-5) {
        fragColor = vec4(cur, 1.0);
        return;
    }

    // 3x3 neighbourhood in YCoCg: min/max box and moments
    vec3 c = toYCoCg(cur);
    vec3 mn = c, mx = c, m1 = c, m2 = c * c;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            if (x == 0 && y == 0) continue;
            vec3 s = toYCoCg(texelFetch(Current, clamp(px + ivec2(x, y), ivec2(0), size - 1), 0).rgb);
            mn = min(mn, s);
            mx = max(mx, s);
            m1 += s;
            m2 += s * s;
        }
    }
    m1 /= 9.0;
    vec3 sigma = sqrt(max(m2 / 9.0 - m1 * m1, vec3(0.0)));

    // velocity dilation: motion of the closest surface among the centre and its four diagonals
    gDepthSize = textureSize(DepthInfo, 0);
    ivec2 dp = clamp(ivec2(uv * vec2(gDepthSize)), ivec2(0), gDepthSize - 1);
    float dCentre = distAt(dp);
    float dClose = dCentre;
    ivec2 off = ivec2(0);
    float d1 = distAt(dp + ivec2(-1, -1));
    if (d1 < dClose) { dClose = d1; off = ivec2(-1, -1); }
    float d2 = distAt(dp + ivec2(1, -1));
    if (d2 < dClose) { dClose = d2; off = ivec2(1, -1); }
    float d3 = distAt(dp + ivec2(-1, 1));
    if (d3 < dClose) { dClose = d3; off = ivec2(-1, 1); }
    float d4 = distAt(dp + ivec2(1, 1));
    if (d4 < dClose) { dClose = d4; off = ivec2(1, 1); }
    vec2 at = uv + vec2(off) / vec2(gDepthSize);
    vec3 prev = previousUv(positionAt(at, dClose));
    if (prev.z < 0.0) {
        fragColor = vec4(cur, 1.0);
        return;
    }
    vec2 motion = prev.xy - at + JitterDelta;
    vec2 puv = uv + motion;
    if (puv.x < 0.0 || puv.y < 0.0 || puv.x > 1.0 || puv.y > 1.0) {
        fragColor = vec4(cur, 1.0);
        return;
    }
    float motionPx = length(motion * vec2(size));
    float moving = clamp(motionPx / 4.0, 0.0, 1.0);

    vec3 histRgb = sampleHistory(puv, vec2(size));
    // a NaN that ever reached the history would otherwise stay on screen forever
    if (badValue(histRgb)) histRgb = cur;
    vec3 h0 = toYCoCg(histRgb);
    // variance box, narrower while moving (less ghosting), intersected with the plain min/max box
    float gamma = mix(1.0, 0.75, moving);
    vec3 bmin = max(mn, m1 - sigma * gamma);
    vec3 bmax = min(mx, m1 + sigma * gamma);
    vec3 h = clipToBox(h0, bmin, bmax);

    // how wrong history was here, relative to the local contrast (0 = fine, 1 = replaced)
    float clipped = clamp(length(h0 - h) / max(sigma.x * 2.0 + 0.02, 1e-3), 0.0, 1.0);
    // a depth edge that moves: background revealed this frame
    float edge = clamp((dCentre - dClose) * Far / max(dClose * Far * 0.1, 0.5), 0.0, 1.0) * moving;
    float alpha = mix(0.07, 0.2, moving);
    alpha = max(alpha, max(clipped * 0.8, edge * 0.35));

    // luminance-weighted blend: a bright outlier counts less on either side (no pumping fireflies)
    float wc = alpha / (1.0 + c.x);
    float wh = (1.0 - alpha) / (1.0 + h.x);
    vec3 res = (c * wc + h * wh) / (wc + wh);

    vec3 outRgb = fromYCoCg(res);
    // the 8-bit history re-quantises every frame: dither again, or the composite's dither averages out
    // and sky/fog gradients band under TAA
    outRgb += dither8(gl_FragCoord.xy, fract(Time));
    fragColor = vec4(badValue(outRgb) ? cur : clamp(outRgb, 0.0, 1.0), 1.0);
}
