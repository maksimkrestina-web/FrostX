// Light on a surface. Everything is linear: 1 is the brightness of a white block in the game's own full light.
struct Surface {
    vec3 color;    // linear colour of the material
    vec3 normal;
    vec3 rel;      // position relative to the camera
    float lamp;    // light level from blocks, 0..1
    float sky;     // light level from the sky, 0..1
    float open;    // 1 open .. 0 in a corner
    vec3 lampColor;
    float leaf;    // 1 for leaves and plants: light shines through
    float glow;    // light of its own
};

/** Brightness at a distance (light level) from a lamp: close to the inverse square of a real one. */
float lampFalloff(float level) {
    float d = 15.0 * (1.0 - level) + 1.0;
    return smoothstep(0.0, 0.12, level) * (1.35 / (0.35 + 0.16 * d * d) + 0.035 * level);
}

vec3 surfaceLight(Surface s, float noise, out float directShare) {
    vec3 v = normalize(s.rel);
    vec3 n = s.normal, l = nfLight.xyz;
    float open = mix(1.0, s.open, nfLook.w);

    // ---- light from the sky, less of it in caves and corners
    float skyLevel = s.sky * s.sky * mix(s.sky, 1.0, 0.35);
    vec3 skyN = s.leaf > 0.5 ? normalize(n * 0.6 + vec3(0.0, 0.8, 0.0)) : n;
    vec3 ambient = skyLight(skyN) * skyLevel;

    // ---- the sun or the moon
    vec3 direct = vec3(0.0);
    float facing = dot(n, l);
    float shaded = 1.0;
    if (nfLight.w > 0.0 && s.sky > 0.02 && nfState.y < 0.5) {
        float outdoors = smoothstep(0.90, 0.97, s.sky);
        // the hand is shaded by the world, not by the body it belongs to
        vec3 at = nfState.x > 2.5 ? s.rel + l * 1.6 : s.rel;
        shaded = (facing > 0.0 || s.leaf > 0.5) ? sunShadow(at, n, noise, s.leaf > 0.5 ? 0.03 : 0.0) : 0.0;
        float range = length(s.rel) / nfRange.y;
        shaded = shaded < 0.0 ? outdoors : mix(shaded, outdoors * shaded + outdoors * (1.0 - shaded) * 0.35, smoothstep(0.85, 1.0, range));
        shaded *= smoothstep(0.02, 0.3, s.sky) * cloudShadow(s.rel);
        float lambert = max(facing, 0.0);
        if (s.leaf > 0.5) {
            // a leaf is thin: the side away from the sun glows with the light that passes through
            float wrap = sat(facing * 0.55 + 0.45);
            float through = pow(sat(dot(v, l) * 0.5 + 0.5), 5.0);
            direct = directLight() * shaded * (wrap * 0.8 + through * nfLook.z * 1.5 * (0.6 + 0.4 * s.color));
        } else {
            direct = directLight() * shaded * lambert;
        }
    }

    // ---- lamps, torches, lava, and what the player holds
    float level = s.lamp;
    vec3 lampColor = s.lampColor;
    if (nfHeld.w > 0.0) {
        float held = nfHeld.w - length(s.rel) / 15.0;
        if (held > level) {
            lampColor = mix(lampColor, nfHeld.rgb, sat((held - level) * 6.0));
            level = held;
        }
    }
    float lampPower = lampFalloff(level);
    // next to the flame the light is hotter and paler
    vec3 lamps = mix(lampColor, vec3(luma(lampColor)) * vec3(1.06, 1.0, 0.9), sat(lampPower * 0.22)) * lampPower * nfLook.x;

    float corner = open * mix(open, 1.0, 0.4);
    vec3 shade = mix(vec3(corner), vec3(1.0), s.color * (1.0 - corner) * 0.5); // bright corners send light back
    vec3 soft = ambient * shade + lamps * mix(1.0, corner, 0.75) + nfLook.y * (1.0 + 14.0 * nfFogColor.w) * vec3(0.9, 0.95, 1.1) * shade;
    if (nfState.y > 0.5) soft += (nfFogColor.rgb * 0.5 + vec3(luma(nfFogColor.rgb)) * 0.6 + 0.045) * shade * (n.y * 0.2 + 0.9);
    direct *= mix(1.0, corner, 0.2);
    vec3 total = soft + direct;
    directShare = sat(luma(direct) / max(luma(total), 1e-5));
    return s.color * total + s.color * s.glow;
}

vec3 faceNormal(vec3 rel) {
    vec3 n = cross(dFdx(rel), dFdy(rel));
    float l = length(n);
    n = l > 1e-12 ? n / l : vec3(0.0, 1.0, 0.0);
    return dot(n, rel) > 0.0 ? -n : n;
}
