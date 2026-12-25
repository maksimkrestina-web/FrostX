#version 330

#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_tile.glsl>

#ifdef MODEL
uniform sampler2D Atlas;
in vec2 uv;
#moj_import <nitrogenium:far_texel.glsl>
#else
uniform sampler2D Pictures;
#endif
uniform sampler2D Shadows;

in vec3 place;
in vec3 block;
in vec3 tint;
in vec3 levels;
flat in ivec2 what;

out vec4 color;

#moj_import <nitrogenium:far_pixel.glsl>

float lit(vec3 n) {
    if (Sun.w < 0.5) return 1.0;
    vec4 s = SunCamera * vec4(place + n * (More.z * 1.5 + 0.05), 1.0);
    vec3 p = s.xyz * 0.5 + 0.5;
    if (any(lessThan(p.xy, vec2(0.002))) || any(greaterThan(p.xy, vec2(0.998)))) return 1.0;
    vec2 size = vec2(textureSize(Shadows, 0)), t = p.xy * size - 0.5, f = fract(t);
    ivec2 i = ivec2(floor(t));
    float sum = 0.0;
    for (int y = -1; y <= 2; y++) {
        for (int x = -1; x <= 2; x++) {
            vec2 w = vec2(x == -1 ? 1.0 - f.x : x == 2 ? f.x : 1.0, y == -1 ? 1.0 - f.y : y == 2 ? f.y : 1.0);
            sum += w.x * w.y * step(p.z - 0.00004, farOrder(texelFetch(Shadows, clamp(i + ivec2(x, y), ivec2(0), ivec2(size) - 1), 0).r));
        }
    }
    vec2 edge = smoothstep(vec2(0.5), vec2(0.42), abs(p.xy - 0.5));
    return mix(1.0, sum / 9.0, edge.x * edge.y);
}

void main() {
    int side = what.y & 7;
    bool plant = what.y >= 16;
    vec3 n = FAR_NORMAL[side];
#ifdef HOLES
    if (farHole(block, n)) discard;
#endif
    vec3 own = tint * tint;
#ifdef MODEL
    vec4 p = farTexel(Atlas, uv, dFdx(uv), dFdy(uv));
    if (p.a < 0.5) discard;
    own *= p.rgb * p.rgb * (plant ? 1.45 : 1.0);
#else
    if (what.x > 0) {
        vec4 p = farPicture(what.x, side, block);
#ifdef THIN
        if (p.a < 0.5) discard;
        own *= p.rgb * p.rgb * (plant ? 1.45 : 1.0);
#else
        own = p.rgb * p.rgb * mix(vec3(1.0), own, p.a);
#endif
    }
#endif
#if defined(THIN) || defined(MODEL)
    if (plant) n = vec3(0.0, 1.0, 0.0); // a plant is lit like the ground it stands on
    else if (dot(n, place) > 0.0) n = -n;
#endif
    float open = levels.y / 15.0, lamp = levels.x / 15.0;
    open *= open;
    float hemisphere = n.y > 0.5 ? 1.0 : n.y < -0.5 ? 0.42 : n.x != 0.0 ? 0.72 : 0.62;
    float sun = max(dot(n, Sun.xyz), 0.0);
    if (sun > 0.0) sun *= lit(n) * smoothstep(0.1, 0.8, open);
    vec3 light = SkyLight.rgb * hemisphere * (0.2 + 0.8 * open) + SunLight.rgb * sun + LampLight.rgb * lamp * lamp;
    vec3 c = own * light;
    if ((what.y & 8) != 0) c = own * (light * 0.4 + 1.5);
    float a = 1.0;
#ifdef WATER
    vec3 v = normalize(place);
    float mirror = 0.03 + 0.97 * pow(1.0 - abs(dot(v, n)), 5.0);
    vec3 h = normalize(Sun.xyz - v);
    c = mix(c * 0.75, SkyLight.rgb * vec3(0.75, 0.9, 1.1), mirror * 0.8) + SunLight.rgb * pow(max(dot(h, n), 0.0), 180.0) * 0.6;
    a = mix(0.8, 0.97, mirror);
#endif
    float far = length(place.xz) / SunLight.w;
    a *= 1.0 - smoothstep(0.7, 1.0, far);
    c = c / (1.0 + 0.18 * max(c.r, max(c.g, c.b)));
    color = vec4(sqrt(clamp(c, 0.0, 1.0)) * a, a);
}
