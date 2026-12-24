// Reading the tables the sky passes make: the sky in every direction, and the light it gives.
uniform sampler2D nitroSkyView;    // the sky around the eye
uniform sampler2D nitroLightTable; // 0..5: light from the sky on a face looking to +X -X +Y -Y +Z -Z,
                                   // 6: direct light, 7: average of the sky, 8: exposure of the last frame

/** Table position of a view direction; the sun lies at x = 0. Rows are densest at the horizon. */
vec2 skyViewUv(vec3 dir) {
    vec2 s = nfSun.xz;
    float ls = dot(s, s), ld = dot(dir.xz, dir.xz);
    float c = ls > 1e-6 && ld > 1e-8 ? clamp(dot(s, dir.xz) / sqrt(ls * ld), -1.0, 1.0) : 1.0;
    float lat = asin(clamp(dir.y, -1.0, 1.0)) / (0.5 * PI);
    float v = 0.5 + 0.5 * sign(lat) * sqrt(abs(lat));
    // half a texel in from the edges: the azimuth is mirrored, not repeated
    return vec2(0.5 / 128.0 + acos(c) / PI * (1.0 - 1.0 / 128.0), v);
}

/** Sky without sun, stars and clouds. Below the horizon the horizon goes on: the world's edge fades into it. */
vec3 skyColor(vec3 dir) {
    dir.y = max(dir.y, 0.004);
    return texture(nitroSkyView, skyViewUv(normalize(dir))).rgb;
}

/** Light from the whole sky on a surface with normal n, as the brightness of a white one. */
vec3 skyLight(vec3 n) {
    vec3 q = n * n;
    return texelFetch(nitroLightTable, ivec2(n.x > 0.0 ? 0 : 1, 0), 0).rgb * q.x
         + texelFetch(nitroLightTable, ivec2(n.y > 0.0 ? 2 : 3, 0), 0).rgb * q.y
         + texelFetch(nitroLightTable, ivec2(n.z > 0.0 ? 4 : 5, 0), 0).rgb * q.z;
}

/** A colour of the screen as light that comes out as this colour again: labels, outlines, overlays. */
vec3 asShown(vec3 c) {
    c = toLinear(clamp(c, 0.0, 1.0));
    return c / (1.0 - 0.88 * c) / texelFetch(nitroLightTable, ivec2(8, 0), 0).r;
}

/** Colour of the sun (or moon) light at the ground, after the air. */
vec3 directLight() {
    return texelFetch(nitroLightTable, ivec2(6, 0), 0).rgb;
}
