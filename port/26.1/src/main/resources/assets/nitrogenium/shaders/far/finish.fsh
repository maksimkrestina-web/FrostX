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
#ifdef ROUND
    // the minimap: a disc with the sky behind the land
    float r = length(at * 2.0 - 1.0), soft = fwidth(r) * 1.5;
    vec3 sky = sqrt(clamp(SkyLight.rgb * mix(vec3(0.75, 0.95, 1.25), vec3(0.28, 0.5, 0.95), at.y), 0.0, 1.0));
    color = vec4(mix(sky, c.rgb, c.a), 1.0 - smoothstep(1.0 - soft, 1.0, r));
#else
    color = c;
#endif
}
