// Sun, moon and stars.

/** Square of the sun or the moon around a direction: position in it, -1..1 inside. */
vec2 onSquare(vec3 dir, vec3 centre, float size) {
    vec3 side = cross(nfAxis.xyz, centre);
    return vec2(dot(dir, nfAxis.xyz), dot(dir, side)) / size;
}

vec3 stars(vec3 dir) {
    // turn with the sky
    float a = nfAxis.w;
    vec3 k = nfAxis.xyz;
    vec3 d = dir * cos(a) + cross(k, dir) * sin(a) + k * dot(k, dir) * (1.0 - cos(a));
    vec3 light = vec3(0.0);
    for (int layer = 0; layer < 2; layer++) {
        float grid = layer == 0 ? 90.0 : 170.0;
        vec3 q = d * grid;
        ivec3 cell = ivec3(floor(q));
        vec3 r = hash33(cell + layer * 511);
        if (r.x > (layer == 0 ? 0.030 : 0.035)) continue;
        vec3 at = normalize(vec3(cell) + 0.25 + 0.5 * hash33(cell + 91));
        float size = 0.0011 + 0.0007 * r.y;
        float on = smoothstep(size, size * 0.35, length(d - at));
        float twinkle = 0.8 + 0.2 * sin(nfCamera.w * (2.0 + 4.0 * r.z) + r.y * 40.0);
        vec3 tint = mix(vec3(1.0, 0.82, 0.62), vec3(0.72, 0.84, 1.0), r.z);
        light += tint * on * twinkle * (layer == 0 ? 0.55 : 0.2) * (0.35 + 2.0 * r.y * r.y);
    }
    return light;
}

vec3 moon(vec3 dir) {
    vec3 m = -nfSun.xyz;
    if (dot(dir, m) < 0.9) return vec3(0.0);
    vec2 p = onSquare(dir, m, 0.062);
    if (max(abs(p.x), abs(p.y)) > 1.0) return vec3(0.0);
    vec2 cell = floor((p * 0.5 + 0.5) * 12.0);
    vec2 q = (cell + 0.5) / 6.0 - 1.0;
    // the shadow line of this night
    float phase = nfState.w * 2.0 * PI / 8.0, turn = cos(phase);
    float side = phase < PI ? q.x : -q.x;
    float lit = nfState.w < 0.5 ? 1.0 : (nfState.w == 4.0 ? 0.0 : step(-turn * sqrt(max(0.0, 1.0 - q.y * q.y * 0.6)), side));
    float n = noiseSlope(cell * 0.36 + 3.7).x;
    float seas = mix(1.0, 0.62, smoothstep(0.45, 0.62, n)) * (0.92 + 0.08 * hash13(ivec3(cell, 5)));
    return vec3(1.0, 0.98, 0.92) * (1.0 + vec3(nfCascade[0].w, nfCascade[1].w, nfCascade[2].w)) * seas * (0.02 + lit) * 1.1;
}

/** Everything behind the clouds. */
vec3 heaven(vec3 dir) {
    if (nfState.y > 0.5) {
        if (nfState.y > 1.5 && nfState.y < 2.5) { // the End: a dim violet mist with far lights
            float a = noiseSlope(dir.xz * 3.1 + dir.y * 2.0).x, b = noiseSlope(dir.zy * 6.3 - dir.x * 3.0).x;
            return vec3(0.020, 0.012, 0.034) * (0.5 + 1.6 * a * b) + stars(dir) * 0.35;
        }
        return nfFogColor.rgb;
    }
    vec3 c = skyColor(dir);
    float above = smoothstep(-0.012, 0.012, dir.y), clear = 1.0 - nfState.z;
    if (above <= 0.0) return c;
    vec3 air = texelFetch(nitroLightTable, ivec2(6, 0), 0).rgb;
    vec3 far = vec3(0.0);
    float night = smoothstep(0.02, -0.16, nfSun.y);
    if (night > 0.0) {
        far += stars(dir) * night * smoothstep(0.0, 0.25, dir.y);
        far += moon(dir) * smoothstep(0.0, 0.12, -nfSun.y);
    }
    float toSun = dot(dir, nfSun.xyz);
    if (toSun > 0.95 && nfSun.w > 0.5) {
        vec2 p = abs(onSquare(dir, nfSun.xyz, 0.05));
        float m = max(p.x, p.y), soft = max(fwidth(m), 0.02);
        far += air / max(luma(air), 0.02) * mix(2.0, 42.0, smoothstep(0.0, 0.25, nfSun.y)) * (1.0 - smoothstep(1.0 - soft, 1.0 + soft, m));
    }
    return c + far * above * clear;
}
