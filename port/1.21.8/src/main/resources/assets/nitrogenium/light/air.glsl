// The atmosphere: what light does on its way from the sun through the air. Rayleigh scattering (blue sky),
// Mie scattering (haze around the sun) and ozone (deep blue at dusk), in kilometres, for a planet of Earth's
// size, after the published model of S. Hillaire, "A Scalable and Production Ready Sky and Atmosphere
// Rendering Technique" (EGSR 2020).
const float GROUND = 6360.0;
const float TOP = 6460.0;
const vec3 RAYLEIGH = vec3(5.802, 13.558, 33.1) * 1e-3;
const float MIE_SCATTER = 3.996e-3;
const float MIE_EXTINCT = 8.396e-3;
const vec3 OZONE = vec3(0.650, 1.881, 0.085) * 1e-3;
/** The eye is always this high for the sky, so its colour does not depend on the build height. */
const float EYE = GROUND + 0.35;

void airAt(float height, out vec3 rayleigh, out float mie, out vec3 extinct) {
    float r = exp(-height / 8.0), m = exp(-height / 1.2);
    float o = max(0.0, 1.0 - abs(height - 25.0) / 15.0);
    rayleigh = RAYLEIGH * r;
    mie = MIE_SCATTER * m;
    extinct = rayleigh + vec3(MIE_EXTINCT * m) + OZONE * o;
}

/** Distance along the ray (start at radius r, cosine c to the vertical) to the sphere of radius s, or -1. */
float toSphere(float r, float c, float s) {
    float d = r * r * (c * c - 1.0) + s * s;
    if (d < 0.0) return -1.0;
    d = sqrt(d);
    float near = -r * c - d, far = -r * c + d;
    return near > 0.0 ? near : far;
}

bool hitsGround(float r, float c) {
    return c < 0.0 && r * r * (c * c - 1.0) + GROUND * GROUND >= 0.0;
}

// transmittance table: x = direction, y = height (Bruneton's mapping, most precision at the horizon)
vec2 airTableUv(float r, float c) {
    float h = sqrt(TOP * TOP - GROUND * GROUND), rho = sqrt(max(0.0, r * r - GROUND * GROUND));
    float d = max(0.0, -r * c + sqrt(max(0.0, r * r * (c * c - 1.0) + TOP * TOP)));
    float lo = TOP - r, hi = rho + h;
    return vec2((d - lo) / (hi - lo), rho / h);
}
