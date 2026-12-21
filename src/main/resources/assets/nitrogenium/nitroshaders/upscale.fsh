#version 330 core
// Render-scale upscale ("Smooth" filter): the world rendered below 100 % is stretched to the screen
// with a Catmull-Rom bicubic (5 bilinear taps) instead of plain bilinear, so edges and textures stay
// crisp. The result is limited to the range of the 2x2 source texels around it: no ringing or halos
// on hard edges (the overshoot of the bicubic). Alpha is copied from the nearest texel untouched: it
// carries the terrain tags the built-in shaders read later, and filtering would corrupt them.
// Src must be read through a LINEAR sampler (the CPU binds one); SrcSize is the source size in texels.
uniform sampler2D Src;
uniform vec2 SrcSize;
in vec2 uv;
out vec4 fragColor;

void main() {
    vec2 size = max(SrcSize, vec2(1.0));
    ivec2 isize = ivec2(size);
    vec2 pos = uv * size;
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
    vec3 c = texture(Src, vec2(tc12.x, tc0.y)).rgb * wa
           + texture(Src, vec2(tc0.x, tc12.y)).rgb * wb
           + texture(Src, tc12).rgb * wc
           + texture(Src, vec2(tc3.x, tc12.y)).rgb * wd
           + texture(Src, vec2(tc12.x, tc3.y)).rgb * we;
    c /= wa + wb + wc + wd + we;

    // the 2x2 texels the bilinear footprint covers: bounds for the bicubic, nearest one for alpha
    ivec2 i0 = ivec2(floor(pos - 0.5));
    ivec2 m = isize - 1;
    vec4 s00 = texelFetch(Src, clamp(i0, ivec2(0), m), 0);
    vec4 s10 = texelFetch(Src, clamp(i0 + ivec2(1, 0), ivec2(0), m), 0);
    vec4 s01 = texelFetch(Src, clamp(i0 + ivec2(0, 1), ivec2(0), m), 0);
    vec4 s11 = texelFetch(Src, clamp(i0 + ivec2(1, 1), ivec2(0), m), 0);
    vec3 lo = min(min(s00.rgb, s10.rgb), min(s01.rgb, s11.rgb));
    vec3 hi = max(max(s00.rgb, s10.rgb), max(s01.rgb, s11.rgb));
    c = clamp(c, lo, hi);
    vec4 nx0 = f.x < 0.5 ? s00 : s10;
    vec4 nx1 = f.x < 0.5 ? s01 : s11;
    float alpha = (f.y < 0.5 ? nx0 : nx1).a;
    fragColor = vec4(c, alpha);
}
