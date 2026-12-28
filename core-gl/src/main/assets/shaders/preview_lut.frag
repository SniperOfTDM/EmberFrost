#version 320 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform samplerExternalOES uCameraTex;
uniform highp sampler3D uLutTex;
uniform float uLutSize;        // e.g., 33.0
uniform float uLutStrength;    // 0.0 .. 1.0
uniform int uFocusPeakingOn;   // 0 = off, 1 = on (N6)
uniform float uPeakThreshold;  // default ~0.22
uniform vec2 uTexelSize;       // (1/width, 1/height)

float luma709(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    vec3 src = clamp(texture(uCameraTex, vTexCoord).rgb, 0.0, 1.0);

    // Half-texel inset maps [0, 1] exactly onto 3D LUT boundary centers
    float scale = (uLutSize - 1.0) / uLutSize;
    float offset = 0.5 / uLutSize;
    vec3 lutCoord = src * scale + vec3(offset);
    vec3 graded = texture(uLutTex, lutCoord).rgb;

    vec3 outColor = mix(src, graded, clamp(uLutStrength, 0.0, 1.0));

    // N6: Live Focus Peaking Overlay (Sobel gradient magnitude G_mag)
    if (uFocusPeakingOn != 0) {
        vec2 dx = vec2(uTexelSize.x, 0.0);
        vec2 dy = vec2(0.0, uTexelSize.y);

        float tl = luma709(texture(uCameraTex, vTexCoord - dx - dy).rgb);
        float tc = luma709(texture(uCameraTex, vTexCoord - dy).rgb);
        float tr = luma709(texture(uCameraTex, vTexCoord + dx - dy).rgb);
        float ml = luma709(texture(uCameraTex, vTexCoord - dx).rgb);
        float mr = luma709(texture(uCameraTex, vTexCoord + dx).rgb);
        float bl = luma709(texture(uCameraTex, vTexCoord - dx + dy).rgb);
        float bc = luma709(texture(uCameraTex, vTexCoord + dy).rgb);
        float br = luma709(texture(uCameraTex, vTexCoord + dx + dy).rgb);

        float gx = -tl + tr - 2.0 * ml + 2.0 * mr - bl + br;
        float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
        float gMag = sqrt(gx * gx + gy * gy) * 0.25;

        if (gMag > uPeakThreshold) {
            float alpha = clamp((gMag - uPeakThreshold) * 3.5, 0.0, 0.85);
            outColor = mix(outColor, vec3(0.95, 0.42, 0.15), alpha);
        }
    }

    fragColor = vec4(outColor, 1.0);
}
