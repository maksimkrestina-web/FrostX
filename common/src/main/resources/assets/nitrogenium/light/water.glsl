// Water: waves, what lies under it, what it mirrors.
uniform sampler2D nitroScene;  // the solid world with sky and clouds, before anything transparent
uniform sampler2D nitroDepth;  // its distance along the view, blocks
uniform sampler2D nitroClouds; // the clouds of the picture, half size

#ifndef NITRO_MIRROR_STEPS
#define NITRO_MIRROR_STEPS 24
#endif

float alongView(vec3 rel) {
    return dot(vec3(nfViewProj[0].w, nfViewProj[1].w, nfViewProj[2].w), rel) + nfViewProj[3].w;
}

/** Slope of the surface at p (blocks); lost: slope of waves too small to be seen from here. */
vec2 waterSlope(vec2 p, float pixel, out float lost) {
    float t = nfCamera.w * nfWater.z;
    vec2 slope = vec2(0.0);
    lost = 0.0;
    float freq = 0.27, height = 0.17;
    vec2 dir = vec2(0.8, 0.6);
    for (int i = 0; i < 5; i++) {
        float keep = 1.0 - smoothstep(0.22, 0.75, pixel * freq);
        vec2 q = p * freq + dir * t * (0.30 + 0.16 * float(i)) + slope * 0.9; // small waves ride on the big ones
        vec3 n = noiseSlope(q + float(i) * 17.3);
        float sharp = 1.0 - abs(n.x * 2.0 - 1.0); // crests narrower than troughs
        slope += n.yz * height * freq * (0.7 + 0.9 * sharp) * keep;
        lost += (1.0 - keep) * sq(height * freq);
        dir = vec2(-dir.y, dir.x) * 0.96 + dir * 0.28;
        freq *= 2.05;
        height *= 0.47;
    }
    return slope * nfWater.x;
}

/** Follows a ray over the screen. rgb: what it hits, a: how much to trust it. */
vec4 traceScreen(vec3 from, vec3 dir, float noise) {
    float t = 0.0, step = 0.35 + 0.012 * length(from), last = 0.0;
    float grow = 1.0 + 4.6 / float(NITRO_MIRROR_STEPS);
    t = step * (0.35 + noise * 0.65);
    for (int i = 0; i < NITRO_MIRROR_STEPS; i++) {
        vec3 p = from + dir * t;
        float w = alongView(p);
        if (w < 0.05) return vec4(0.0);
        vec3 s = project(p);
        if (s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0) return vec4(0.0);
        float gap = w - textureLod(nitroDepth, s.xy, 0.0).r;
        if (gap > 0.0) {
            // between the last two points: halve the way a few times
            float a = last, b = t;
            for (int k = 0; k < 5; k++) {
                float m = (a + b) * 0.5;
                vec3 q = from + dir * m;
                vec3 sm = project(q);
                if (alongView(q) - textureLod(nitroDepth, sm.xy, 0.0).r > 0.0) {
                    b = m;
                    s = sm;
                } else a = m;
            }
            gap = alongView(from + dir * b) - textureLod(nitroDepth, s.xy, 0.0).r;
            if (gap < 0.4 + 0.25 * (t - last)) {
                vec2 e = min(s.xy, 1.0 - s.xy);
                return vec4(textureLod(nitroScene, s.xy, 0.0).rgb, smoothstep(0.0, 0.07, min(e.x, e.y * 1.4)));
            }
            // passed behind something thin or near: go on
        }
        last = t;
        step *= grow;
        t += step;
    }
    return vec4(0.0);
}

/** Sky a mirror shows: no sun disc, that comes from the highlight. */
vec3 mirrorSky(vec3 dir, float sky) {
    if (nfState.y > 0.5) return nfFogColor.rgb;
    vec3 c = skyColor(dir);
    vec4 cl = cloudSketch(dir);
    c = c * (1.0 - cl.a) + cl.rgb;
    return c * smoothstep(0.1, 0.85, sky);
}

/** Bright spot of the light on a rough mirror (GGX). */
float highlight(vec3 n, vec3 v, vec3 l, float rough) {
    vec3 h = normalize(l - v);
    float nh = sat(dot(n, h)), nl = sat(dot(n, l)), nv = sat(-dot(n, v)) + 1e-3;
    float a2 = max(rough * rough, 1e-5);
    float d = a2 / (PI * sq(nh * nh * (a2 - 1.0) + 1.0));
    float k = rough * 0.5;
    float g = 1.0 / ((nl * (1.0 - k) + k) * (nv * (1.0 - k) + k));
    float f = 0.02 + 0.98 * pow(1.0 - sat(dot(l, h)), 5.0);
    return min(d * g * f * nl * 0.25 * PI, 400.0);
}

/** Net of light the waves throw on the bottom. */
float caustics(vec3 p, float depth) {
    vec2 q = p.xz - nfLight.xz / max(nfLight.y, 0.2) * depth;
    float t = nfCamera.w * nfWater.z * 0.55;
    vec3 a = noiseSlope(q * 0.85 + vec2(t, t * 0.6)), b = noiseSlope(q.yx * 1.25 - vec2(t * 0.8, t));
    float net = pow(1.0 - sat(abs(a.x - b.x) * 2.6), 5.0);
    return mix(1.0, 0.55 + 2.6 * net, sat(depth * 0.6) * exp(-depth * 0.09));
}

/** From above the clouds one sees them before the water. */
vec3 cloudsBefore(vec3 light) {
    if (nfCamera.y < nfClouds.y || nfMedium.x > 0.5) return light;
    vec4 c = textureLod(nitroClouds, gl_FragCoord.xy * nfScreen.zw, 0.0);
    return light * c.a + c.rgb;
}

#ifdef NITRO_FAR_WATER
/** The far world keeps light in four steps; this makes the bottom as light as the ones nearby, which know every step. */
vec3 farBottom(float depth, float range) {
    float level = max(14.9 - depth, 0.0), s = level / 15.0, f = level > 11.0 ? 1.0 : level > 7.0 ? 0.667 : level > 3.0 ? 0.4 : 0.133;
    float w = smoothstep(0.85, 1.0, range); // where the maps of the shadows end the light level says whether the sun gets there
    vec3 soft = skyLight(vec3(0.0, 1.0, 0.0)), hard = directLight() * max(nfLight.y, 0.0) * step(0.001, nfLight.w);
    vec3 to = soft * s * s * mix(s, 1.0, 0.35) + hard * mix(1.0, smoothstep(0.90, 0.97, s), w) * smoothstep(0.02, 0.3, s);
    vec3 is = soft * f * f * mix(f, 1.0, 0.35) + hard * mix(1.0, step(0.9, f), w) * smoothstep(0.02, 0.3, f);
    return min(to / max(is, vec3(1e-5)), vec3(4.0));
}
#endif

vec3 waterSurface(vec3 rel, vec3 face, vec3 tint, float sky, float lamp, vec3 lampColor, float ripple, float noise) {
    float dist = length(rel);
    vec3 v = rel / dist, block = rel + nfCamera.xyz;
    bool below = nfMedium.x > 0.5 && nfMedium.x < 1.5;
    float lost = 0.0;
    vec3 n = face;
    if (abs(face.y) > 0.4) {
        vec2 px = fwidth(block.xz);
        vec2 slope = waterSlope(block.xz, max(px.x, px.y), lost);
        n = normalize(vec3(-slope.x, 1.0, -slope.y));
        if (face.y < 0.0) n = -n;
        // a wave never shows its back
        float c = dot(n, v);
        if (c > -0.02) n = normalize(n - v * (c + 0.02));
    }
    float rough = sqrt(0.0010 + lost * nfWater.x * nfWater.x * 0.6);

    // ---- through the surface
    float here = alongView(rel);
    vec2 at = gl_FragCoord.xy * nfScreen.zw;
    float behind = textureLod(nitroDepth, at, 0.0).r;
    float thick = max(behind - here, 0.0) * dist / here;
    float eta = below ? 1.333 : 0.75;
    vec3 bent = refract(v, n, eta), plain = refract(v, face, eta);
    float reach = min(thick, 5.0);
    if (dot(bent, bent) > 0.1 && dot(plain, plain) > 0.1) {
        vec2 moved = at + (project(rel + bent * reach).xy - project(rel + plain * reach).xy);
        moved = clamp(moved, nfScreen.zw, 1.0 - nfScreen.zw);
        float d = textureLod(nitroDepth, moved, 0.0).r;
        if (d > here) {
            at = moved;
            behind = d;
            thick = max(behind - here, 0.0) * dist / here;
        }
    }
    vec3 scene = textureLod(nitroScene, at, 0.0).rgb;

    vec3 body = mix(tint / max(max(tint.r, max(tint.g, tint.b)), 1e-3), vec3(0.22, 0.60, 0.72), 0.55);
    float shaded = 1.0;
    if (nfLight.w > 0.0 && nfState.y < 0.5) {
        shaded = sunShadow(rel, n, noise, 0.02);
        shaded = (shaded < 0.0 ? 1.0 : shaded) * smoothstep(0.6, 0.95, sky) * cloudShadow(rel);
    }
    vec3 deep;
    if (below) {
        deep = scene;
    } else {
        vec3 bottom = block + v * thick;
        float depth = max(block.y - bottom.y, 0.0);
#ifdef NITRO_FAR_WATER
        if (behind < 1e5) scene *= farBottom(depth, length(bottom - nfCamera.xyz) / nfRange.y);
#endif
        if (behind < 1e5 && nfLight.w > 0.0) scene *= mix(1.0, caustics(bottom, depth), shaded * sat(nfLight.y * 3.0) * 0.8);
        vec3 left = exp(-thick * waterDim(body));
        vec3 glow = waterGlow(body, sky) * (0.35 + 0.65 * shaded) + body * lampColor * lampFalloff(lamp) * 0.04 * nfLook.x;
        deep = scene * left + glow * (1.0 - left);
    }

    // ---- off the surface
    float c = sat(-dot(v, n));
    float mirror = 0.02 + 0.98 * pow(1.0 - c, 5.0) * exp(-rough * 1.6);
    if (below) mirror = dot(bent, bent) < 0.1 ? 1.0 : mix(mirror, 1.0, pow(1.0 - sat((c - 0.66) / 0.34), 6.0));
    vec3 r = reflect(v, n);
    if (!below) r.y = abs(r.y);
    vec3 image;
    if (below) {
        image = waterGlow(body, max(sky, nfMedium.w)) * 1.4;
    } else {
        image = mirrorSky(normalize(r + vec3(0.0, rough * 0.5, 0.0)), sky);
#if NITRO_MIRROR_STEPS > 0
#ifdef NITRO_FAR_WATER
        float mirrors = 1.0 - smoothstep(0.6, 1.0, dist / More.y);
        if (mirrors > 0.0) {
            vec4 hit = traceScreen(rel + n * 0.02, r, noise);
            image = mix(image, hit.rgb, hit.a * mirrors);
        }
#else
        vec4 hit = traceScreen(rel + n * 0.02, r, noise);
        image = mix(image, hit.rgb, hit.a);
#endif
#endif
    }
    vec3 light = mix(deep, image, mirror * mix(0.35, 1.0, nfWater.w));
    if (!below && nfLight.w > 0.0 && nfState.y < 0.5)
        light += directLight() * highlight(n, v, nfLight.xyz, max(rough, 0.035)) * shaded * nfWater.w * 1.4;
    // falling and flowing water shows its own pattern
    float flat1 = smoothstep(0.75, 0.99, abs(face.y));
    light += (skyLight(vec3(0.0, 1.0, 0.0)) * sky * sky + directLight() * shaded * 0.4) * ripple * (1.0 - flat1) * 0.28;
    return light;
}
