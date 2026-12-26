#version 330 core
uniform sampler2D Small;   // a very small copy of the picture
uniform sampler2D Before;
uniform float Step;        // how far the eye gets this frame, 1 = at once
uniform float Adapt;       // 0 fixed .. 1 full adaptation
in vec2 uv;
out vec4 result;
// The eye gets used to the dark and to the light, within limits: night stays night.
void main() {
    float sum = 0.0, weight = 0.0;
    for (int y = 0; y < 9; y++) for (int x = 0; x < 12; x++) {
        vec2 p = (vec2(x, y) + 0.5) / vec2(12.0, 9.0);
        float w = 1.0 - 0.6 * length(p - 0.5);
        float l = dot(textureLod(Small, p, 0.0).rgb, vec3(0.2126, 0.7152, 0.0722));
        sum += log2(clamp(l, 0.002, 12.0)) * w;
        weight += w;
    }
    float average = exp2(sum / weight);
    float want = pow(0.42 / max(average, 0.002), Adapt);
    want = clamp(want, 0.55, 5.5);
    float old = texelFetch(Before, ivec2(0), 0).r;
    if (!(old > 0.0)) old = want;
    result = vec4(exp2(mix(log2(old), log2(want), Step)), average, 0.0, 1.0);
}
