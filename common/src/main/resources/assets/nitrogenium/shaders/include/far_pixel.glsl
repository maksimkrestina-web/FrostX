const vec3 FAR_NORMAL[8] = vec3[8](vec3(0, -1, 0), vec3(0, 1, 0), vec3(0, 0, -1), vec3(0, 0, 1), vec3(-1, 0, 0), vec3(1, 0, 0), vec3(0, 0, 1), vec3(1, 0, 0));

vec4 farPoint(ivec2 corner, vec2 at, int mip) {
    int size = 16 >> mip;
    return texelFetch(Pictures, (corner >> mip) + clamp(ivec2(at * float(size)), ivec2(0), ivec2(size - 1)), mip);
}

/** What the picture of a block shows here. Sides 6 and 7 stand upright in the middle of it. */
vec4 farPicture(int picture, int side, vec3 at) {
    vec2 uv = side < 2 ? at.xz : side < 4 || side == 6 ? vec2(at.x, -at.y) : vec2(at.z, -at.y);
    vec2 dx = dFdx(uv), dy = dFdy(uv);
    float mip = clamp(0.5 * log2(max(max(dot(dx, dx), dot(dy, dy)), 1e-8)) + 4.0, 0.0, 4.0);
    ivec2 corner = ivec2(picture & 127, picture >> 7) * 16;
    vec2 f = fract(uv);
    return mix(farPoint(corner, f, int(mip)), farPoint(corner, f, min(int(mip) + 1, 4)), fract(mip));
}

#ifdef HOLES
#moj_import <nitrogenium:far_edge.glsl>

/** Whether this point is left out: the game draws the chunk, or another level of detail takes over. */
bool farHole(vec3 at, vec3 n) {
    if (Grid.z > 0.5) {
        float share = farShare(Grid.xy + at.xz * Corner.w - n.xz * 0.02);
        if (share < 1.0 && farNoise() >= share) return true;
    }
    if (Grid.w != 0.0) {
        float noise = farNoise();
        return Grid.w > 0.0 ? noise >= Grid.w : noise < -Grid.w;
    }
    return false;
}
#endif
