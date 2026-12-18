#version 330 core
// Volumetric light: march the view ray through the shadow map and collect lit air. Half resolution.
uniform sampler2D DepthInfo;
uniform sampler2D ShadowMap;
uniform mat4 InvProj;
uniform mat4 InvViewRot;
uniform mat4 ShadowMat;
uniform vec3 CamRel;
uniform vec3 LightDir;
uniform float Far;
uniform float MaxDist;
uniform int Steps;
in vec2 uv;
out vec4 fragColor;

float unpack16(vec2 v) { return (v.x * 255.0 * 256.0 + v.y * 255.0) / 65535.0; }

float hash2(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec4 vp = InvProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = normalize((InvViewRot * vec4(vp.xyz / vp.w, 0.0)).xyz);
    ivec2 ds = textureSize(DepthInfo, 0);
    float dist = unpack16(texelFetch(DepthInfo, clamp(ivec2(uv * vec2(ds)), ivec2(0), ds - 1), 0).rg) * Far;
    float end = min(dist, MaxDist);
    float stepLen = end / float(Steps);
    float t = stepLen * hash2(gl_FragCoord.xy);
    float lit = 0.0;
    for (int i = 0; i < 48; i++) {
        if (i >= Steps) break;
        vec3 p = CamRel + dir * t;
        vec4 sc = ShadowMat * vec4(p, 1.0);
        vec3 sp = sc.xyz / sc.w * 0.5 + 0.5;
        float s = 1.0;
        if (sp.x > 0.0 && sp.x < 1.0 && sp.y > 0.0 && sp.y < 1.0 && sp.z < 1.0) {
            s = sp.z - 0.001 > texture(ShadowMap, sp.xy).r ? 0.0 : 1.0;
        }
        lit += s;
        t += stepLen;
    }
    float g = 0.65;
    float mu = dot(dir, LightDir);
    float hg = (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * mu, 1.5) / 12.566;
    float litFrac = lit / float(Steps);
    // open air scatters little; the shafts show where occluders cut the light
    float amount = litFrac * (end / MaxDist) * (0.015 + hg * 0.35);
    fragColor = vec4(vec3(amount), 1.0);
}
