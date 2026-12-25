#version 330

#moj_import <nitrogenium:far.glsl>

uniform sampler2D Color;
uniform sampler2D Depth;

in vec2 at;

out vec4 color;

#moj_import <nitrogenium:far_corners.glsl>

void main() {
    vec4 c = texture(Color, at);
    if (c.a > 0.0) c.rgb *= mix(1.0, farCorners(at, farPlace(at)), 0.8) / c.a;
    color = c;
}
