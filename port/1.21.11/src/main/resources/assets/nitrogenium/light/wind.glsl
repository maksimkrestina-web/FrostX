// How leaves and plants move. Used by the world and by the shadow maps, so a shadow moves with its leaf.
#define TAG_LEAVES 254.0
#define TAG_WATER 252.0
#define TAG_PLANT 230.0
#define TAG_GLASS 228.0
#define TAG_LAMP 200.0

vec3 sway(vec3 p, float tag) {
    float t = nfCamera.w * nfWind.z;
    // gusts run over the land
    float gust = 0.55 + 0.45 * sin(t * 0.55 + dot(p.xz, vec2(0.045, 0.031))) * sin(t * 0.21 - p.x * 0.017);
    if (tag > 253.5 && tag < 254.5) {
        float a = dot(p, vec3(0.9, 0.55, 0.7));
        vec3 d = vec3(sin(t * 1.35 + a) + 0.5 * sin(t * 2.9 + a * 1.7), 0.6 * sin(t * 1.9 + a * 0.8), cos(t * 1.1 + a * 1.15) + 0.4 * cos(t * 2.5 - a));
        return d * 0.035 * nfWind.x * gust;
    }
    if (tag > 229.5 && tag < 250.5) {
        float h = (tag - TAG_PLANT) / 10.0;
        float a = dot(p.xz, vec2(1.1, 0.8));
        vec2 d = vec2(0.55 + 0.45 * sin(t * 1.7 + a), 0.25 + 0.4 * cos(t * 1.4 + a * 1.2)) * gust + 0.12 * vec2(sin(t * 4.3 + a * 2.1), cos(t * 3.9 - a * 1.8));
        return vec3(d.x, -0.12 * dot(d, d), d.y) * 0.17 * nfWind.y * h * h;
    }
    return vec3(0.0);
}
