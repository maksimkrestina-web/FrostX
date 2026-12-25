#version 330

#moj_import <nitrogenium:far.glsl>
#moj_import <nitrogenium:far_edge.glsl>

uniform sampler2D Depth;

in vec2 at;

out vec4 color;

// Where the game has drawn something already the depth of the far world starts at 0: nothing passes. At the edge of the
// game's chunks some points let through what lies at the same place or before it.
void main() {
    float d = texelFetch(Depth, ivec2(gl_FragCoord.xy), 0).r;
    if (d >= 1.0) discard;
    gl_FragDepth = 0.0;
    color = vec4(0.0);
    float near = Sun.x, end = Sun.y, z = 2.0 * end * near / (end + near - (d * 2.0 - 1.0) * (end - near));
    if (z < SunLight.x * 1.6 + 32.0) {
        near = SkyLight.w;
        end = LampLight.w;
        float w = (end + near) / (end - near) - 2.0 * end * near / ((end - near) * z);
        vec4 q = SunCamera * vec4(gl_FragCoord.xy / Lens.zw * 2.0 - 1.0, w, 1.0);
        if (farNoise() < farShare(SkyLight.xy + q.xz / q.w)) {
            z += 0.02 + z * z * 3e-6;
            gl_FragDepth = clamp(((end + near) / (end - near) - 2.0 * end * near / ((end - near) * z)) * 0.5 + 0.5, 0.0, 1.0);
        }
    }
}
