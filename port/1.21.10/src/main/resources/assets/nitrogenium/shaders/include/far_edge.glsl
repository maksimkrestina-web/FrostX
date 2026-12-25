uniform sampler2D Near;

float farNoise() {
    return fract(52.9829189 * fract(dot(floor(gl_FragCoord.xy), vec2(0.06711056, 0.00583715))) + More.z);
}

float farChunk(ivec2 chunk) {
    return texelFetch(Near, chunk & 127, 0).r;
}

/** How much of the far world is seen at a place: all where the game draws no chunk, nothing inside; at the edge both mix. */
float farShare(vec2 b) {
    vec2 c = b / 16.0;
    float here = farChunk(ivec2(floor(c)));
    if (here < 0.25) return 1.0;
    if (here > 0.75) return 0.0;
    ivec2 i = ivec2(floor(c - 0.5));
    vec2 f = c - 0.5 - vec2(i);
    float v = mix(mix(farChunk(i), farChunk(i + ivec2(1, 0)), f.x), mix(farChunk(i + ivec2(0, 1)), farChunk(i + ivec2(1, 1)), f.x), f.y);
    return smoothstep(0.0, 1.0, (0.75 - v) * 2.0);
}
