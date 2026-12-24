// Shadows of the sun or the moon: three maps of growing size around the player.
uniform sampler2DArrayShadow nitroShadowTest; // compares and smooths
uniform sampler2DArray nitroShadowMap;        // the same maps, plain depth
uniform sampler2D nitroCloudShadow;           // light left under the clouds, 1024 blocks around the camera

#ifndef NITRO_SHADOW_TAPS
#define NITRO_SHADOW_TAPS 12
#endif
#ifndef NITRO_SHADOW_SEARCH
#define NITRO_SHADOW_SEARCH 8
#endif

/** Clouds pass over the land. */
float cloudShadow(vec3 rel) {
    vec2 p = rel.xz - nfLight.xz / max(nfLight.y, 0.12) * (rel.y + nfCamera.y - 64.0);
    float edge = max(abs(p.x), abs(p.y)) / 512.0;
    float light = texture(nitroCloudShadow, p / 1024.0 + 0.5).r;
    return mix(1.0, light, nfSunLook.w * (1.0 - smoothstep(0.8, 1.0, edge)));
}

/**
 * Share of direct light that reaches a point, 0..1, or -1 outside the maps. The edge of a shadow gets
 * softer with the distance to what casts it: first the average depth of the blockers is found, then
 * the map is averaged over a disk of the matching size.
 */
float sunShadow(vec3 rel, vec3 n, float noise, float thickness) {
    float slope = sqrt(max(0.0, 1.0 - sq(dot(n, nfLight.xyz))));
    for (int c = 0; c < 3; c++) {
        float texel = nfCascade[c].x, wide = nfCascade[c].z * 2.0;
        if (wide <= 0.0) break;
        vec3 s = (nfShadow[c] * vec4(rel + n * (thickness + texel * (0.7 + 1.6 * slope)), 1.0)).xyz;
        vec2 e = abs(s.xy - 0.5);
        // maps blend into each other over a noisy border
        if (max(e.x, e.y) > 0.485 - 0.05 * noise || abs(s.z - 0.5) > 0.5) continue;
        float turn = noise * 2.0 * PI, layer = float(c);
        float spread = 0.012 + 0.05 * nfSunLook.z;
        float radius = 1.1 * texel;
#if NITRO_SHADOW_SEARCH > 0
        if (c < 2) {
            float reach = min(0.25 + 26.0 * spread, 24.0 * texel), sum = 0.0, count = 0.0;
            for (int i = 0; i < NITRO_SHADOW_SEARCH; i++) {
                float z = textureLod(nitroShadowMap, vec3(s.xy + diskPoint(i, NITRO_SHADOW_SEARCH, turn) * reach / wide, layer), 0.0).r;
                if (z < s.z - 0.02 / nfCascade[c].y) {
                    sum += z;
                    count += 1.0;
                }
            }
            if (count < 0.5) return 1.0;
            radius = clamp((s.z - sum / count) * nfCascade[c].y * spread, radius, reach);
        }
#endif
        float lit = 0.0;
        for (int i = 0; i < NITRO_SHADOW_TAPS; i++) {
            vec2 o = diskPoint(i, NITRO_SHADOW_TAPS, turn + 1.0) * radius / wide;
            lit += texture(nitroShadowTest, vec4(s.xy + o, layer, s.z));
        }
        return lit / float(NITRO_SHADOW_TAPS);
    }
    return -1.0;
}
