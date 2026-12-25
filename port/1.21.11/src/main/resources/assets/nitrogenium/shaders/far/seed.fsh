#version 330

#moj_import <nitrogenium:far.glsl>

uniform sampler2D Depth;

in vec2 at;

out vec4 color;

// Where the game has drawn something already the depth of the far world starts at 0: nothing passes.
void main() {
    if (texelFetch(Depth, ivec2(gl_FragCoord.xy), 0).r >= 1.0 || Lens.z < 0.0) discard;
    gl_FragDepth = 0.0;
    color = vec4(0.0);
}
