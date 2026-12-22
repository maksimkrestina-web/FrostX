#version 330 core
// Copies the hardware depth buffer into RGBA8 (24-bit packed) so it can be compared later.
uniform sampler2D DepthTex;
in vec2 uv;
out vec4 fragColor;
void main() {
    ivec2 size = textureSize(DepthTex, 0);
    float d = 1.0 - texelFetch(DepthTex, clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1), 0).r; // 26.2+: reversed depth buffer, see DepthConvention
    float v = floor(clamp(d, 0.0, 1.0) * 16777215.0 + 0.5);
    float r = floor(v / 65536.0);
    float g = floor((v - r * 65536.0) / 256.0);
    float b = v - r * 65536.0 - g * 256.0;
    fragColor = vec4(r, g, b, 255.0) / 255.0;
}
