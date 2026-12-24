// Since 26.4 the world is a list of faces of 24 bytes and the quad shapes they share; the vertex shader puts them
// together. What FaceTagger.java writes into a face besides the game's own data is read here.

/**
 * Plants are tagged with their foot; this adds how high above it the vertex is. shape: first texel of the face's
 * shape, step: texels per corner, base: height of the face in its section, y: height of the vertex.
 */
float plantTag(usamplerBuffer faces, int shape, int step, float tag, float base, float y) {
    if (tag < 229.5 || tag > 240.5) return tag;
    float middle = 0.0;
    for (int i = 0; i < 4; i++) middle += uintBitsToFloat(texelFetch(faces, shape + i * step).y);
    float foot = floor(base + middle * 0.25 - 0.001);
    return tag + floor(clamp(y - foot, 0.0, 1.0) * 10.0 + 0.5);
}
