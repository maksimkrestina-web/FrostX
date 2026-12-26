#version 330

#moj_import <nitrogenium:far.glsl>

uniform sampler2D Color;
uniform sampler2D Depth;
#ifdef SKY
uniform sampler2D Sky;    // the game puts it there later, where nothing is
#endif

in vec2 at;

out vec4 color;

#define PLANT(a) (abs((a) - 0.984) < 0.004)
#moj_import <nitrogenium:far_corners.glsl>

bool there(ivec2 i) {
    return texelFetch(Color, i, 0).a > 0.5;
}

void main() {
    ivec2 i = ivec2(gl_FragCoord.xy);
    vec4 c = texelFetch(Color, i, 0);
    vec2 from = at;
    if (c.a < 0.01) {
        // where two fields meet a point may stay empty: it takes after its neighbour
        if (!farSky(texelFetch(Depth, i, 0).r)) discard;
        ivec2 x = ivec2(1, 0), y = ivec2(0, 1), o = there(i - x) && there(i + x) ? x : there(i - y) && there(i + y) ? y : ivec2(0);
        if (o == ivec2(0)) discard;
        c = texelFetch(Color, i + o, 0);
        from += vec2(o) / Lens.zw;
    }
    vec3 p = farPlace(from);
    bool plant = PLANT(c.a);
    if (plant) c /= c.a;
#ifdef LIT
    // the sky comes later and only where nothing is: the last chunks go point by point
    if (c.a < fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))))) discard;
    c = vec4(c.rgb / c.a, 0.0);
#else
    if (Sun.w > 0.0) {
        // out of focus the farther, the more; nothing from the near world gets in
        float size = Sun.w * smoothstep(SunLight.x * 0.8, mix(SunLight.x, SunLight.w, 0.4), p.z);
        if (size > 0.5) {
            vec4 sum = c;
            float turn = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
            for (int k = 0; k < 14; k++) {
                float q = turn + float(k) * 2.3999632, r = sqrt((float(k) + 0.5) / 14.0) * size;
                vec4 s = texelFetch(Color, clamp(i + ivec2(round(vec2(cos(q), sin(q)) * r)), ivec2(0), ivec2(Lens.zw) - 1), 0);
                sum += s;
            }
            if (sum.a > 0.01) c = vec4(sum.rgb / sum.a, 1.0) * c.a;
        }
    }
    if (Sun.z > 0.0 && !plant) c.rgb *= mix(1.0, farCorners(from, p), 0.7 * smoothstep(1.0, 0.5, p.z / SunLight.w) * smoothstep(0.75, 1.1, p.z / max(SkyLight.z, 1.0)));
#endif
    // the last chunks of the game lie at the same place: a little nearer than they
    float z = p.z < SunLight.x * 1.6 + 48.0 ? p.z - (0.03 + p.z * p.z * 4.5e-6) : p.z;
    gl_FragDepth = farLast(farD(max(z, Sun.x), Sun.x, Sun.y));
#ifdef SKY
    c = vec4(c.rgb + texelFetch(Sky, i, 0).rgb * (1.0 - c.a), 1.0);
#endif
    color = c;
}
