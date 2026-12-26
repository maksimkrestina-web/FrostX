// how much finer the finished picture is than the one that is drawn
#ifndef FAR_FINE
#define FAR_FINE 1.0
#endif

const vec3 FAR_NORMAL[8] = vec3[8](vec3(0, -1, 0), vec3(0, 1, 0), vec3(0, 0, -1), vec3(0, 0, 1), vec3(-1, 0, 0), vec3(1, 0, 0), vec3(0, 0, 1), vec3(1, 0, 0));

#ifndef MODEL
vec4 farPoint(vec2 corner, vec2 at, float mip) {
    // never nearer to the edge than half a point of this size: the neighbours are other blocks
    float half_ = 0.5 * exp2(mip);
#ifdef FAR_PLAIN
    at = (floor(at / (half_ * 2.0)) + 0.5) * half_ * 2.0;
#endif
    return textureLod(Pictures, (corner + clamp(at, vec2(half_), vec2(16.0 - half_))) / vec2(textureSize(Pictures, 0)), mip);
}

/** What the picture of a block shows here. Sides 6 and 7 stand upright in the middle of it. */
vec4 farPicture(int picture, int side, vec3 at) {
    vec2 uv = side < 2 ? at.xz : side < 4 || side == 6 ? vec2(at.x, -at.y) : vec2(at.z, -at.y);
    vec2 dx = dFdx(uv) * FAR_FINE, dy = dFdy(uv) * FAR_FINE;
    float mip = clamp(0.5 * log2(max(max(dot(dx, dx), dot(dy, dy)), 1e-8)) + 4.0, 0.0, 4.0);
    vec2 corner = vec2(picture & 127, picture >> 7) * 16.0, f = fract(uv) * 16.0;
#ifndef FAR_PLAIN
    // sharp squares with an edge as wide as a point of the screen, as the game draws its blocks
    vec2 seam = floor(f + 0.5), wide = max(sqrt(dx * dx + dy * dy) * 16.0, vec2(1e-5));
    f = seam + clamp((f - seam) / wide, -0.5, 0.5);
#endif
    float low = floor(mip), part = mip - low;
    vec4 c = farPoint(corner, f, low);
    return part > 0.004 ? mix(c, farPoint(corner, f, min(low + 1.0, 4.0)), part) : c;
}
#endif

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
