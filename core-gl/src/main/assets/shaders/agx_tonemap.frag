#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// Input: GL_RGBA16F or GL_RGBA32F linear radiance texture (Stage 3 pass)
uniform highp sampler2D uLinearRadianceTex;
uniform float uExposureScale; // 2^(EV_trim), default 1.0

vec3 agxInset(vec3 c) {
    c = max(c, vec3(0.0));
    return vec3(
        dot(c, vec3(0.842479062253094,  0.0784335999999992, 0.0792237451477643)),
        dot(c, vec3(0.0423282422610123, 0.878468636469772,  0.0791661274605434)),
        dot(c, vec3(0.0423756549057051, 0.0784336,          0.879142973793104 ))
    );
}

vec3 agxOutset(vec3 y) {
    // Exact inverse of M_inset (row-major dot products; preserves neutral gray identity)
    return clamp(vec3(
        dot(y, vec3( 1.19687900512017,  -0.0980208811401368, -0.0990297440797205)),
        dot(y, vec3(-0.0528968517574562, 1.15190312990417,   -0.0989611768448433)),
        dot(y, vec3(-0.0529716355144438,-0.0980434501171241,  1.15107367264116  ))
    ), 0.0, 1.0);
}

vec3 agxSigmoid6(vec3 x) {
    vec3 x2 = x * x;
    vec3 x4 = x2 * x2;
    return 15.5 * x4 * x2
         - 40.14 * x4 * x
         + 31.96 * x4
         - 6.868 * x2 * x
         + 0.4298 * x2
         + 0.1191 * x
         - 0.00232;
}

float srgbOetfChannel(float u) {
    u = clamp(u, 0.0, 1.0);
    if (u <= 0.0031308) {
        return 12.92 * u;
    }
    return 1.055 * pow(u, 1.0 / 2.4) - 0.055;
}

void main() {
    vec3 cLin = texture(uLinearRadianceTex, vTexCoord).rgb * uExposureScale;

    // Step 1: AgX Inset Matrix
    vec3 cWork = agxInset(cLin);

    // Step 2: Log2 Encoding (min_ev = -12.47393, max_ev = +4.026069)
    const float minEv = -12.47393;
    const float maxEv =  4.026069;
    vec3 x = clamp((log2(max(cWork, vec3(1e-6))) - vec3(minEv)) / (maxEv - minEv), 0.0, 1.0);

    // Step 3: 6th-Order Sigmoid Contrast Approximation (branchless)
    vec3 y = agxSigmoid6(x);

    // Step 4: AgX Outset Matrix
    vec3 mapped = agxOutset(y);

    // Step 5: Exact sRGB piecewise OETF
    vec3 srgb = vec3(
        srgbOetfChannel(mapped.r),
        srgbOetfChannel(mapped.g),
        srgbOetfChannel(mapped.b)
    );

    fragColor = vec4(srgb, 1.0);
}
