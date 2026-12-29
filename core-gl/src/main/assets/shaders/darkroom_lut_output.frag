#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// Final Darkroom 33^3 OKLab 3D LUT pass + optional Soft-Proof Out-of-Gamut warning overlay
uniform highp sampler2D uSrgbTex;
uniform highp sampler3D uLutTex;
uniform float uLutSize;      // 33.0
uniform float uLutStrength;  // 0.0 .. 1.0
uniform int uSoftProofMode;  // 0 = Off, 1 = sRGB Gamut Proof, 2 = Display-P3 Gamut Proof

void main() {
    vec3 rawSrc = texture(uSrgbTex, vTexCoord).rgb;
    vec3 src = clamp(rawSrc, 0.0, 1.0);
    vec3 outColor = src;
    if (uLutStrength > 1e-4) {
        float scale = (uLutSize - 1.0) / uLutSize;
        float offset = 0.5 / uLutSize;
        vec3 graded = texture(uLutTex, src * scale + vec3(offset)).rgb;
        outColor = mix(src, graded, clamp(uLutStrength, 0.0, 1.0));
    }

    if (uSoftProofMode != 0) {
        bool oog = false;
        if (uSoftProofMode == 1) {
            oog = any(lessThan(rawSrc, vec3(-0.002))) || any(greaterThan(rawSrc, vec3(1.002))) ||
                  any(greaterThan(outColor, vec3(0.992)));
        } else {
            // Linearized sRGB -> Display P3 check
            vec3 p3 = vec3(
                0.8224621 * outColor.r + 0.1775380 * outColor.g,
                0.0331942 * outColor.r + 0.9668058 * outColor.g,
                0.0170826 * outColor.r + 0.0723974 * outColor.g + 0.9105200 * outColor.b
            );
            oog = any(lessThan(p3, vec3(-0.002))) || any(greaterThan(p3, vec3(0.998)));
        }
        if (oog) {
            float checker = mod(floor(gl_FragCoord.x / 6.0) + floor(gl_FragCoord.y / 6.0), 2.0);
            vec3 warnCol = mix(vec3(0.92, 0.16, 0.65), vec3(0.18, 0.22, 0.28), checker);
            outColor = mix(outColor, warnCol, 0.78);
        }
    }

    fragColor = vec4(outColor, 1.0);
}
