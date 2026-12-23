// The air (or water, or lava) between the eye and a point: rgb the light it adds, a what is left of the light behind.

/** Light that water of this colour takes away per block, and gives back from the sky. */
vec3 waterDim(vec3 tint) {
    return (0.035 - log(clamp(tint, 0.04, 0.97)) * 0.085) * mix(1.8, 0.45, nfWater.y);
}

vec3 waterGlow(vec3 tint, float sky) {
    return tint * (skyLight(vec3(0.0, 1.0, 0.0)) * 0.2 + directLight() * 0.09 * max(nfLight.y, 0.0)) * sky * sky + vec3(0.0006, 0.0012, 0.0016);
}

vec4 haze(vec3 rel) {
    float dist = length(rel);
    vec3 dir = rel / max(dist, 1e-4);
    if (nfMedium.x > 0.5) {
        if (nfMedium.x < 1.5) { // under water: colours go one by one, red first
            vec3 tint = nfFogColor.rgb / max(max(nfFogColor.r, max(nfFogColor.g, nfFogColor.b)), 1e-3);
            tint = mix(tint, vec3(0.25, 0.62, 0.8), 0.5);
            vec3 left = exp(-dist * waterDim(tint) * 0.55);
            vec3 glow = waterGlow(tint, max(nfMedium.w, 0.25)) * 0.8 * (1.0 + 1.5 * max(0.0, dir.y));
            return vec4(glow * (1.0 - left), dot(left, vec3(0.3, 0.4, 0.3)));
        }
        float thick = sat((dist - nfMedium.y) / max(nfMedium.z - nfMedium.y, 0.01));
        return vec4(nfFogColor.rgb * thick, 1.0 - thick);
    }
    if (nfState.y > 0.5) { // Nether, End and worlds without a sky
        float d = dist / max(nfState.y < 1.5 ? min(nfMedium.z, nfRange.x) : nfRange.x, 1.0);
        float left = exp(-d * d * 2.2 - d * 0.35) * (1.0 - smoothstep(0.85, 1.0, d));
        return vec4(nfFogColor.rgb * (1.0 - left), left);
    }
    // haze is thicker near the ground (sea level) and thins out upwards
    float scale = 1.0 / 90.0, height = max(nfCamera.y - 62.0, -4.0);
    float rise = dir.y * scale;
    float path = abs(rise * dist) < 1e-3 ? dist : (1.0 - exp(-rise * dist)) / rise;
    float left = exp(-nfRange.z * exp(-height * scale) * max(path, 0.0));
    vec3 color = skyColor(vec3(dir.x, max(dir.y, 0.0) * 0.6 + 0.015, dir.z));
    // in a cave the air is not lit by the sky
    color *= mix(0.03, 1.0, sat(nfMedium.w * 1.4));
    // the edge of the loaded world melts into the sky behind it
    float edge = nfRange.w * smoothstep(0.82, 0.985, length(rel.xz) / nfRange.x);
    vec3 far = skyColor(dir) * mix(0.03, 1.0, sat(nfMedium.w * 1.4));
    return vec4(mix(color * (1.0 - left), far, edge), left * (1.0 - edge));
}
