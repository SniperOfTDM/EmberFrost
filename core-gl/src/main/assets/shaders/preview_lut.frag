#version 320 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform samplerExternalOES uCameraTex;
uniform highp sampler3D uLutTex;
uniform float uLutSize;           // e.g., 33.0
uniform float uLutStrength;       // 0.0 .. 1.0
uniform int uFocusPeakingOn;      // 0 = off, 1 = on (N6)
uniform float uPeakThreshold;     // default ~0.22
uniform vec3 uPeakingColor;       // Ember / Cyan / Green
uniform int uZebraOn;             // 0 = off, 1 = overexposure zebra stripes
uniform float uZebraThreshold;    // 0.70 .. 0.99 IRE
uniform float uZebraPhase;        // animated diagonal scroll phase
uniform int uFalseColorOn;        // 0 = off, 1 = 11-zone Cinema False Color IRE
uniform int uLoupeOn;             // 0 = off, 1 = corner 4x-8x focus magnifier
uniform vec2 uLoupeCenter;        // normalized target UV
uniform float uLoupeZoom;         // 4.0 .. 8.0
uniform vec2 uTexelSize;          // (1/width, 1/height)

float luma709(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec3 falseColorIre(float y) {
    if (y >= 0.97) return vec3(0.937, 0.267, 0.267); // 97-100% Clipped Red
    if (y >= 0.92) return vec3(0.976, 0.451, 0.086); // 92-97%  Near Clip Orange
    if (y >= 0.84) return vec3(0.980, 0.800, 0.082); // 84-92%  Highlight Yellow
    if (y >= 0.70) return vec3(0.796, 0.835, 0.882); // 70-84%  Bright Midtone
    if (y >= 0.56) return vec3(0.957, 0.447, 0.714); // 56-70%  Lit Skin Pink
    if (y >= 0.48) return vec3(0.580, 0.639, 0.722); // 48-56%  Midtone Gray
    if (y >= 0.42) return vec3(0.133, 0.773, 0.369); // 42-48%  18% Middle Gray Green
    if (y >= 0.25) return vec3(0.392, 0.455, 0.545); // 25-42%  Lower Midtone
    if (y >= 0.10) return vec3(0.024, 0.714, 0.831); // 10-25%  Shadow Cyan
    if (y >= 0.02) return vec3(0.145, 0.388, 0.922); // 2-10%   Deep Shadow Blue
    return vec3(0.357, 0.129, 0.714);                // 0-2%    Crushed Violet
}

vec3 sampleAndGrade(vec2 uv) {
    vec3 src = clamp(texture(uCameraTex, uv).rgb, 0.0, 1.0);
    float scale = (uLutSize - 1.0) / uLutSize;
    float offset = 0.5 / uLutSize;
    vec3 lutCoord = src * scale + vec3(offset);
    vec3 graded = texture(uLutTex, lutCoord).rgb;
    return mix(src, graded, clamp(uLutStrength, 0.0, 1.0));
}

float sobelGradient(vec2 uv) {
    vec2 dx = vec2(uTexelSize.x, 0.0);
    vec2 dy = vec2(0.0, uTexelSize.y);

    float tl = luma709(texture(uCameraTex, uv - dx - dy).rgb);
    float tc = luma709(texture(uCameraTex, uv - dy).rgb);
    float tr = luma709(texture(uCameraTex, uv + dx - dy).rgb);
    float ml = luma709(texture(uCameraTex, uv - dx).rgb);
    float mr = luma709(texture(uCameraTex, uv + dx).rgb);
    float bl = luma709(texture(uCameraTex, uv - dx + dy).rgb);
    float bc = luma709(texture(uCameraTex, uv + dy).rgb);
    float br = luma709(texture(uCameraTex, uv + dx + dy).rgb);

    float gx = -tl + tr - 2.0 * ml + 2.0 * mr - bl + br;
    float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
    return sqrt(gx * gx + gy * gy) * 0.25;
}

void main() {
    vec2 sampleUv = vTexCoord;
    bool inLoupeBorder = false;

    // Optional 4x-8x Manual Focus Loupe inset (top-right circular/rounded window)
    if (uLoupeOn != 0) {
        vec2 loupeOrigin = vec2(0.76, 0.78);
        vec2 d = vTexCoord - loupeOrigin;
        float dist = length(d * vec2(1.0, 1.55));
        if (dist < 0.165) {
            sampleUv = clamp(uLoupeCenter + (d / max(uLoupeZoom, 2.0)), vec2(0.0), vec2(1.0));
        } else if (dist < 0.174) {
            inLoupeBorder = true;
        }
    }

    vec3 outColor = sampleAndGrade(sampleUv);
    float yLuma = luma709(texture(uCameraTex, sampleUv).rgb);

    // 11-zone Cinema False Color IRE exposure monitor
    if (uFalseColorOn != 0) {
        outColor = falseColorIre(yLuma);
    }

    // Overexposure Zebra Stripes (45-degree animated hatch)
    if (uZebraOn != 0 && yLuma >= uZebraThreshold) {
        float stripe = fract((gl_FragCoord.x + gl_FragCoord.y) * 0.085 + uZebraPhase);
        if (stripe < 0.45) {
            outColor = mix(outColor, vec3(0.04, 0.05, 0.08), 0.78);
        } else {
            outColor = mix(outColor, vec3(0.98, 0.95, 0.90), 0.65);
        }
    }

    // N6 Live 3-Color Focus Peaking Overlay (Sobel gradient magnitude G_mag)
    if (uFocusPeakingOn != 0) {
        float gMag = sobelGradient(sampleUv);
        if (gMag > uPeakThreshold) {
            float alpha = clamp((gMag - uPeakThreshold) * 3.5, 0.0, 0.88);
            outColor = mix(outColor, uPeakingColor, alpha);
        }
    }

    if (inLoupeBorder) {
        outColor = vec3(0.91, 0.42, 0.20); // Ember loupe ring
    }

    fragColor = vec4(outColor, 1.0);
}
