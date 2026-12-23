/** Colour of lamp light (brightness 1) from the code the chunk builder stores; 0: an ordinary flame. */
vec3 lampTint(int code) {
    if (code == 0) return vec3(1.50, 0.88, 0.46);
    float r = float(code & 63) / 63.0, b = float(code >> 6) / 63.0, g = max(1.0 - r - b, 0.0);
    vec3 c = vec3(r, g, b) / max(max(r, max(g, b)), 1e-3);
    c = pow(c, vec3(1.35)); // between the screen's colours and light: full red would look like a warning lamp
    return c / max(dot(c, vec3(0.2126, 0.7152, 0.0722)), 0.28);
}
