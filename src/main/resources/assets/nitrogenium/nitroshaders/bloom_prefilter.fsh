#version 330 core
// Half resolution, bright parts only (soft knee threshold).
uniform sampler2D Scene;
uniform float Threshold;
uniform float Knee;
in vec2 uv;
out vec4 fragColor;

vec3 fetch(ivec2 p, ivec2 size) {
    return texelFetch(Scene, clamp(p, ivec2(0), size - 1), 0).rgb;
}

void main() {
    ivec2 size = textureSize(Scene, 0);
    ivec2 p = ivec2(uv * vec2(size));
    vec3 c = (fetch(p, size) + fetch(p + ivec2(1, 0), size) + fetch(p + ivec2(0, 1), size) + fetch(p + ivec2(1, 1), size)) * 0.25;
    float br = max(c.r, max(c.g, c.b));
    float soft = clamp(br - Threshold + Knee, 0.0, 2.0 * Knee);
    soft = soft * soft / (4.0 * Knee + 1e-4);
    float contrib = max(soft, br - Threshold) / max(br, 1e-4);
    fragColor = vec4(c * contrib, 1.0);
}
