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

uniform sampler2D Pictures;
uniform sampler2D Shadows;

in vec3 place;
in vec3 block;
in vec3 tint;
flat in ivec4 what;

out vec4 color;

const vec3 NORMAL[6] = vec3[6](vec3(0, -1, 0), vec3(0, 1, 0), vec3(0, 0, -1), vec3(0, 0, 1), vec3(-1, 0, 0), vec3(1, 0, 0));

vec4 picture(ivec2 corner, vec2 at, int mip) {
    int size = 16 >> mip;
    return texelFetch(Pictures, (corner >> mip) + clamp(ivec2(at * float(size)), ivec2(0), ivec2(size - 1)), mip);
}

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
            sum += w.x * w.y * step(p.z - 0.00004, texelFetch(Shadows, clamp(i + ivec2(x, y), ivec2(0), ivec2(size) - 1), 0).r);
        }
    }
    vec2 edge = smoothstep(vec2(0.5), vec2(0.42), abs(p.xy - 0.5));
    return mix(1.0, sum / 9.0, edge.x * edge.y);
}

void main() {
    vec3 n = NORMAL[what.y];
    vec3 own = tint * tint;
    if (what.x > 0) {
        vec2 uv = what.y < 2 ? block.xz : what.y < 4 ? vec2(block.x, -block.y) : vec2(block.z, -block.y);
        vec2 dx = dFdx(uv), dy = dFdy(uv);
        float mip = clamp(0.5 * log2(max(max(dot(dx, dx), dot(dy, dy)), 1e-8)) + 4.0, 0.0, 4.0);
        ivec2 corner = ivec2(what.x & 127, what.x >> 7) * 16;
        vec2 at = fract(uv);
        vec4 p = mix(picture(corner, at, int(mip)), picture(corner, at, min(int(mip) + 1, 4)), fract(mip));
        own = p.rgb * p.rgb * mix(vec3(1.0), own, p.a);
    }
    float open = float(what.w & 7) / 7.0, lamp = float(what.z) / 5.0;
    open *= open;
    float hemisphere = n.y > 0.5 ? 1.0 : n.y < -0.5 ? 0.42 : n.x != 0.0 ? 0.72 : 0.62;
    float sun = max(dot(n, Sun.xyz), 0.0);
    if (sun > 0.0) sun *= lit(n) * smoothstep(0.1, 0.8, open);
    vec3 light = SkyLight.rgb * hemisphere * (0.06 + 0.94 * open) + SunLight.rgb * sun + LampLight.rgb * lamp * lamp;
    vec3 c = own * light;
    if (what.w >= 8) c = own * (light * 0.4 + 1.5);
    float a = 1.0;
#ifdef WATER
    vec3 v = normalize(place);
    float mirror = 0.03 + 0.97 * pow(1.0 - abs(dot(v, n)), 5.0);
    vec3 h = normalize(Sun.xyz - v);
    c = mix(c * 0.75, SkyLight.rgb * vec3(0.75, 0.9, 1.1), mirror * 0.8) + SunLight.rgb * pow(max(dot(h, n), 0.0), 180.0) * 0.6;
    a = mix(0.74, 0.97, mirror);
#endif
    float far = length(place.xz) / SunLight.w;
    a *= 1.0 - smoothstep(0.7, 1.0, far);
    c = c / (1.0 + 0.18 * max(c.r, max(c.g, c.b)));
    color = vec4(sqrt(clamp(c, 0.0, 1.0)) * a, a);
}
