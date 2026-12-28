#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// N4: Depth-Scaled Koschmieder Dehaze & Software Specular Glare Suppression
// Honesty Rule: Software glare suppression only — NEVER label as physical CPL.
uniform highp sampler2D uLinearTex;
uniform highp sampler2D uDepthTex;     // Relative inverse depth d_rel (1 = near, 0 = far)
uniform highp sampler2D uMaskTexA;     // G = M_water, A = M_foliage

uniform vec3 uAtmosphericLight;        // Linear RGB atmospheric light A (top 0.1% brightest far/sky)
uniform float uDehazeBeta;             // User slider beta in [0.0, 2.0]
uniform float uTransmissionFloor;      // t_min = 0.15
uniform float uGlareSuppression;       // User slider k_glare in [0.0, 1.0]
uniform float uAlphaDiffuse;           // alpha_diff (default ~0.15)

void main() {
    vec3 iLin = max(texture(uLinearTex, vTexCoord).rgb, vec3(0.0));
    float dRel = clamp(texture(uDepthTex, vTexCoord).r, 0.0, 1.0);
    vec4 mA = texture(uMaskTexA, vTexCoord);
    float mGlareRegion = clamp(mA.g + mA.a, 0.0, 1.0); // M_water + M_foliage

    // 1. Koschmieder Atmospheric Scattering Model scaled by relative distance z_rel = 1 - d_rel
    vec3 cWork = iLin;
    if (uDehazeBeta > 1e-4) {
        float zRel = 1.0 - dRel;
        float t = max(uTransmissionFloor, exp(-uDehazeBeta * zRel));
        cWork = max((iLin - uAtmosphericLight) / t + uAtmosphericLight, vec3(0.0));
    }

    // 2. Dichromatic Software Specular Glare Suppression on Water & Foliage
    if (uGlareSuppression > 1e-4 && mGlareRegion > 1e-4) {
        float cMin = min(cWork.r, min(cWork.g, cWork.b));
        float cMax = max(cWork.r, max(cWork.g, cWork.b));
        float chroma = cMax - cMin;
        float satRatio = chroma / max(cMax, 1e-4);

        float wSpec = smoothstep(0.35, 0.08, satRatio) * smoothstep(0.25, 0.80, cMax);
        float sEst = wSpec * max(0.0, cMin - uAlphaDiffuse * chroma);

        cWork = max(vec3(0.0), cWork - vec3(uGlareSuppression * mGlareRegion * sEst));
    }

    fragColor = vec4(cWork, 1.0);
}
