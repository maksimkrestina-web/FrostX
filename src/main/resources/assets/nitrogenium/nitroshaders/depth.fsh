#version 330 core
// Turns the hardware depth buffer into distance + relative height, packed into RGBA8 so it can be
// written on every GPU (float render targets are optional on phones).
uniform sampler2D DepthTex;
uniform mat4 InvProj;
uniform mat4 InvViewRot;
uniform float Far;
in vec2 uv;
out vec4 fragColor;

vec2 pack16(float v) {
    v = floor(clamp(v, 0.0, 1.0) * 65535.0 + 0.5);
    float hi = floor(v / 256.0);
    return vec2(hi, v - hi * 256.0) / 255.0;
}

void main() {
    ivec2 size = textureSize(DepthTex, 0);
    float d = 1.0 - texelFetch(DepthTex, clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1), 0).r; // 26.2+: reversed depth buffer, see DepthConvention
    if (d >= 0.99999) {
        fragColor = vec4(1.0, 1.0, 0.5, 0.5); // sky: max distance, height 0
        return;
    }
    vec4 ndc = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    vec4 view = InvProj * ndc;
    view.xyz /= (abs(view.w) > 1e-8 ? view.w : 1e-8);
    float dist = length(view.xyz);
    vec3 world = (InvViewRot * vec4(view.xyz, 0.0)).xyz;
    float far = max(Far, 1.0);
    fragColor = vec4(pack16(min(dist / far, 0.9995)), pack16(world.y / (2.0 * far) + 0.5));
}
