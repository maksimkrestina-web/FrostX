layout(std140) uniform FarView {
    mat4 Camera;      // from places around the camera to the screen
    mat4 SunCamera;   // map: the same for the sun. World: from the screen back to places around the camera
    vec4 Sun;         // map: where it is; whether there are shadows. World: planes of the game's depth; corners; blur
    vec4 SunLight;    // map: colour. World: where the near world ends; 0; where plants end. Both: how far one sees
    vec4 SkyLight;    // map: colour. World: block of the camera, again from 0 every 128 chunks; up to where corners are shaded in the shapes. Both: nearest depth
    vec4 LampLight;   // map: colour; farthest depth
    vec4 Lens;        // width and height at distance 1; size in points
    vec4 More;        // time; size of the scene (world: how far water mirrors the land); size of a shadow point (world: turn of the noise); points for one
};

// What the depth in a picture tells. Later versions of the game turn it round: there 1 is at the eye and 0 is the sky.
#ifdef FAR_TURNED
#define FAR_NEAREST 1.0
bool farSky(float d) {
    return d <= 0.0;
}
// As far as can be, but not the sky.
float farLast(float d) {
    return max(d, 1e-7);
}
// From 0 at the eye to 1.
float farOrder(float d) {
    return 1.0 - d;
}
float farZ(float d, float near, float end) {
    return end * near / (d * (end - near) + near);
}
float farD(float z, float near, float end) {
    return near * (end / z - 1.0) / (end - near);
}
// The cameras here have the nearest at -1 and the farthest at 1.
vec4 farClip(vec4 p) {
#ifdef FAR_HALF
    return vec4(p.xy, (p.w - p.z) * 0.5, p.w);
#else
    return vec4(p.xy, -p.z, p.w);
#endif
}
#else
#define FAR_NEAREST 0.0
bool farSky(float d) {
    return d >= 1.0;
}
float farLast(float d) {
    return min(d, 0.9999999);
}
float farOrder(float d) {
    return d;
}
float farZ(float d, float near, float end) {
    return end * near / (end - d * (end - near));
}
float farD(float z, float near, float end) {
    return (end - end * near / z) / (end - near);
}
vec4 farClip(vec4 p) {
    return p;
}
#endif
