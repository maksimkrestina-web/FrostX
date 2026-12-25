#version 330 core
#include "frame.glsl"
#include "common.glsl"
uniform sampler2D Depth;
in vec2 uv;
in vec3 ray;
out vec4 result;
// The depth buffer as distance along the view in blocks; a million is the sky.
void main() {
    float d = fromBuffer(texelFetch(Depth, ivec2(gl_FragCoord.xy), 0).r);
    if (d >= 1.0) {
        result = vec4(1e6);
        return;
    }
    vec3 p = unproject(uv, d);
    result = vec4(dot(vec3(nfViewProj[0].w, nfViewProj[1].w, nfViewProj[2].w), p) + nfViewProj[3].w);
}
