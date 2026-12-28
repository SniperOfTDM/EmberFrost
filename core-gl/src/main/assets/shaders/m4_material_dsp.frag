#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// M4: Material-Aware Processing ("Anti-Slop" Pipeline)
// Packed semantic masks:
//   uMaskTexA: R=M_sky, G=M_water, B=M_skin, A=M_foliage
//   uMaskTexB: R=M_structure
uniform highp sampler2D uLinearTex;
uniform highp sampler2D uMaskTexA;
uniform highp sampler2D uMaskTexB;
uniform vec2 uTexelSize;

uniform float uSkySigS;          // Spatial sigma for sky bilateral denoise
uniform float uSkySigR;          // Range sigma for sky bilateral denoise
uniform float uSkinTextureKeep;  // k_tex in [0.9, 1.0] preserves pores, zero plastic look
uniform float uMicroContrast;    // alpha_mc strictly user-controlled [0.0, max]
uniform float uHaloClamp;        // c_halo edge clamp for structure micro-contrast
uniform float uGrainStrength;    // Optional user-toggled luminance-zoned film grain (0.0 = off)
uniform float uGrainSeed;

float luma709(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float gaussianNoise(vec2 uv) {
    float u1 = max(hash12(uv * 1024.0 + uGrainSeed), 1e-5);
    float u2 = hash12(uv * 1024.0 + uGrainSeed + 17.31);
    return sqrt(-2.0 * log(u1)) * cos(6.2831853 * u2);
}

void main() {
    vec3 cCenter = texture(uLinearTex, vTexCoord).rgb;
    float lCenter = luma709(cCenter);

    vec4 mA = texture(uMaskTexA, vTexCoord);
    float mSky     = clamp(mA.r, 0.0, 1.0);
    float mSkin    = clamp(mA.b, 0.0, 1.0);
    float mFoliage = clamp(mA.a, 0.0, 1.0);
    float mStruct  = clamp(texture(uMaskTexB, vTexCoord).r, 0.0, 1.0);

    // 5x5 local Gaussian low-pass & sky bilateral filter in a single fused tap loop
    vec3 gaussSum = vec3(0.0);
    float gaussW = 0.0;

    vec3 bilatSum = vec3(0.0);
    float bilatW = 0.0;

    float inv2SigS2 = 1.0 / max(2.0 * uSkySigS * uSkySigS, 1e-4);
    float inv2SigR2 = 1.0 / max(2.0 * uSkySigR * uSkySigR, 1e-6);

    for (int dy = -2; dy <= 2; ++dy) {
        for (int dx = -2; dx <= 2; ++dx) {
            vec2 off = vec2(float(dx), float(dy));
            float dist2 = dot(off, off);
            vec3 cTap = texture(uLinearTex, vTexCoord + off * uTexelSize).rgb;

            float wg = exp(-dist2 * 0.25);
            gaussSum += wg * cTap;
            gaussW += wg;

            if (mSky > 0.01) {
                float dl = luma709(cTap) - lCenter;
                float wb = exp(-dist2 * inv2SigS2) * exp(-(dl * dl) * inv2SigR2);
                bilatSum += wb * cTap;
                bilatW += wb;
            }
        }
    }

    vec3 lowPass = gaussSum / max(gaussW, 1e-5);
    vec3 highDetail = cCenter - lowPass;

    vec3 outColor = cCenter;

    // 1. Sky: strong bilateral denoise in linear space
    if (mSky > 0.01 && bilatW > 1e-5) {
        vec3 cSky = bilatSum / bilatW;
        outColor = mix(outColor, cSky, mSky);
    }

    // 2. Skin: frequency separation preserving high-frequency pore texture
    if (mSkin > 0.01) {
        vec3 cSkin = lowPass + uSkinTextureKeep * highDetail;
        outColor = mix(outColor, cSkin, mSkin);
    }

    // 3. Structure: edge-clamped local micro-contrast (zero sharpening on foliage!)
    if (mStruct > 0.01 && uMicroContrast > 1e-4) {
        float foliageGuard = 1.0 - mFoliage;
        vec3 clampedDetail = clamp(highDetail, vec3(-uHaloClamp), vec3(uHaloClamp));
        vec3 cStruct = outColor + (uMicroContrast * foliageGuard) * clampedDetail;
        outColor = mix(outColor, cStruct, mStruct);
    }

    // 4. Optional user-toggled luminance-zoned film grain: 4 * Y * (1 - Y)
    if (uGrainStrength > 1e-5) {
        float yNorm = clamp(luma709(outColor) / (1.0 + max(0.0, luma709(outColor))), 0.0, 1.0);
        float envelope = 4.0 * yNorm * (1.0 - yNorm);
        outColor += vec3(uGrainStrength * envelope * gaussianNoise(vTexCoord));
    }

    fragColor = vec4(max(outColor, vec3(0.0)), 1.0);
}
