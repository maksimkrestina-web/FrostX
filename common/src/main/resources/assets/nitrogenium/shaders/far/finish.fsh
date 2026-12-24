#version 330

layout(std140) uniform FarView {
    mat4 Camera;      // from places around the camera to the screen
    mat4 SunCamera;   // the same for the sun
    vec4 Sun;         // where it is; whether there are shadows
    vec4 SunLight;    // colour; how far one sees
    vec4 SkyLight;    // colour; nearest depth
    vec4 LampLight;   // colour; farthest depth
    vec4 Lens;        // width and height at distance 1; size in points
    vec4 More;        // time; size of the scene; size of a shadow point; points for one
};

uniform sampler2D Color;
uniform sampler2D Depth;

in vec2 at;

out vec4 color;

// Always the middle of a point: between two of them rounding would take now one, now the other.
vec3 place(vec2 at) {
    ivec2 i = ivec2(clamp(at * Lens.zw + 0.25, vec2(0.0), Lens.zw - 1.0));
    vec2 uv = (vec2(i) + 0.5) / Lens.zw;
    float d = texelFetch(Depth, i, 0).r * 2.0 - 1.0;
    float near = SkyLight.w, far = LampLight.w;
    float z = 2.0 * near * far / (far + near - d * (far - near));
    return vec3((uv * 2.0 - 1.0) * Lens.xy * z, z);
}

// Corners and gaps get less light from the sky: how much of the surroundings stands higher than the surface.
float corners(vec3 p, vec3 n, float reach) {
    float size = clamp(reach / (p.z * Lens.y) * 0.5, 2.0 / Lens.w, 0.06);
    float turn = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
    float sum = 0.0;
    for (int i = 0; i < 10; i++) {
        float a = turn + float(i) * 2.3999632, r = sqrt((float(i) + 0.5) / 10.0) * size;
        vec3 v = place(at + vec2(cos(a) * Lens.y / Lens.x, sin(a)) * r) - p;
        float d = dot(v, v);
        sum += max(0.0, dot(v, n) - 0.03 * reach - 0.0006 * p.z) / (d / reach + 0.25 * reach) * smoothstep(6.0 * reach, 2.0 * reach, sqrt(d));
    }
    return clamp(1.0 - sum * 0.32, 0.25, 1.0);
}

void main() {
    vec4 c = texture(Color, at);
    if (c.a > 0.0) {
        vec3 p = place(at);
        vec2 s = More.w / Lens.zw;
        vec3 l = p - place(at - vec2(s.x, 0.0)), r = place(at + vec2(s.x, 0.0)) - p, b = p - place(at - vec2(0.0, s.y)), t = place(at + vec2(0.0, s.y)) - p;
        vec3 n = normalize(cross(abs(l.z) < abs(r.z) ? l : r, abs(b.z) < abs(t.z) ? b : t));
        if (n.z > 0.0) n = -n;
        float shade = corners(p, n, max(1.6, p.z * 0.008));
        c.rgb *= mix(1.0, shade, 0.8) / c.a;
    }
    color = c;
}
