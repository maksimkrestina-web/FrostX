#version 330

#moj_import <nitrogenium:far.glsl>

uniform sampler2D Color;
uniform sampler2D Depth;

in vec2 at;

out vec4 color;

#moj_import <nitrogenium:far_corners.glsl>

void main() {
    ivec2 i = ivec2(gl_FragCoord.xy);
    vec4 c = texelFetch(Color, i, 0);
    if (c.a < 0.01) discard;
    vec3 p = farPlace(at);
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
    if (Sun.z > 0.0) c.rgb *= mix(1.0, farCorners(at, p), 0.7 * smoothstep(1.0, 0.5, p.z / SunLight.w));
#endif
    float near = Sun.x, end = Sun.y, z = max(p.z, near);
    gl_FragDepth = min(((end + near) / (end - near) - 2.0 * end * near / ((end - near) * z)) * 0.5 + 0.5, 0.9999999);
    color = c;
}
