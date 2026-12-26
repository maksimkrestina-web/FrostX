/**
 * A texture made of squares: sharp inside of them, with an edge as wide as a point of the screen in between, as the game draws
 * its blocks. {@code uv} in parts of the texture; {@code dx}, {@code dy}: how it changes from point to point.
 */
vec4 farTexel(sampler2D t, vec2 uv, vec2 dx, vec2 dy) {
#ifdef FAR_PLAIN
    return textureGrad(t, uv, dx, dy);
#else
    vec2 size = vec2(textureSize(t, 0)), p = uv * size, seam = floor(p + 0.5);
    vec2 wide = max(sqrt(dx * dx + dy * dy) * size, vec2(1e-5));
    return textureGrad(t, (seam + clamp((p - seam) / wide, -0.5, 0.5)) / size, dx, dy);
#endif
}
