#version 320 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform samplerExternalOES uCameraTex;
uniform highp sampler3D uLutTex;
uniform float uLutSize;             // e.g., 33.0
uniform float uLutStrength;         // 0.0 .. 1.0
uniform int uFocusPeakingOn;        // 0 = off, 1 = on (N6 + trigger modes)
uniform float uPeakThreshold;       // default ~0.22
uniform float uPeakIntensity;       // 0.2 .. 1.0
uniform vec3 uPeakingColor;         // Ember / Cyan / Green / White / Black
uniform int uZebraOn;               // 0 = off, 1 = overexposure zebra stripes
uniform float uZebraThreshold;      // 0.70 .. 0.99 IRE
uniform float uZebraPhase;          // animated diagonal scroll phase
uniform int uExpPeakOn;             // 0 = off, 1 = solid exposure peaking highlight overlay
uniform float uExpPeakThreshold;    // default ~0.96 IRE
uniform vec3 uExpPeakColor;         // chosen exposure-peaking highlight color
uniform int uExpPeakShadowOn;       // 0 = off, 1 = crushed-shadow peaking tint
uniform float uExpPeakShadowThresh; // default ~0.02 IRE
uniform int uFalseColorOn;          // 0 = off, 1 = editable 11-zone Cinema False Color IRE
uniform float uFcThresholds[10];    // 10 descending IRE thresholds
uniform vec3 uFcColors[11];         // 11 editable zone RGB colors
uniform int uLoupeOn;               // 0 = off, 1 = corner 4x-8x focus magnifier
uniform vec2 uLoupeCenter;          // normalized target UV
uniform float uLoupeZoom;           // 4.0 .. 8.0
uniform vec2 uTexelSize;            // (1/width, 1/height)
uniform float uDesqueezeFactor;     // 1.0 (off), 1.33, 1.5, 1.8, 2.0 anamorphic horizontal desqueeze
uniform int uLogPreviewMode;        // 0 = Rec.709, 1 = HLG10->SDR, 2 = S-Log3->709, 3 = V-Log->709
uniform int uClippingMapOn;         // 0 = off, 1 = per-channel additive R/G/B sensor clipping map

float luma709(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec3 falseColorIreDynamic(float y) {
    for (int i = 0; i < 10; ++i) {
        if (y >= uFcThresholds[i]) {
            return uFcColors[i];
        }
    }
    return uFcColors[10];
}

vec3 hlgToSdrPreview(vec3 hlg) {
    // BT.2100 HLG inverse OETF -> soft SDR Rec.709 tone-map so 10-bit HLG never looks flat/washed out
    const float a = 0.17883277;
    const float b = 0.28466892;
    const float c = 0.55991073;
    vec3 lin;
    for (int i = 0; i < 3; ++i) {
        float e = clamp(hlg[i], 0.0, 1.0);
        lin[i] = (e <= 0.5) ? (e * e) / 3.0 : (exp((e - c) / a) + b) / 12.0;
    }
    // Filmic shoulder compression for SDR display gamut
    vec3 mapped = (lin * (2.51 * lin + 0.03)) / (lin * (2.43 * lin + 0.59) + 0.14);
    return pow(clamp(mapped, 0.0, 1.0), vec3(1.0 / 2.2));
}

vec3 slog3ToRec709Preview(vec3 slog) {
    vec3 lin = pow(vec3(10.0), (slog * 1023.0 - 420.0) / 261.5) * (0.18 + 0.01) - 0.01;
    lin = max(lin, vec3(0.0));
    vec3 mapped = lin / (lin + vec3(0.45));
    return pow(clamp(mapped * 1.15, 0.0, 1.0), vec3(1.0 / 2.2));
}

vec3 vlogToRec709Preview(vec3 vlog) {
    vec3 lin = pow(vec3(10.0), (vlog - 0.598206) / 0.241514) - 0.00873;
    lin = max(lin, vec3(0.0));
    vec3 mapped = lin / (lin + vec3(0.42));
    return pow(clamp(mapped * 1.12, 0.0, 1.0), vec3(1.0 / 2.2));
}

vec3 sampleAndGrade(vec2 uv) {
    vec3 src = clamp(texture(uCameraTex, uv).rgb, 0.0, 1.0);
    if (uLogPreviewMode == 1) {
        src = hlgToSdrPreview(src);
    } else if (uLogPreviewMode == 2) {
        src = slog3ToRec709Preview(src);
    } else if (uLogPreviewMode == 3) {
        src = vlogToRec709Preview(src);
    }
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

    // Optional Anamorphic Desqueeze (letterboxes vertically to display unsqueezed cinema aspect)
    float desq = max(uDesqueezeFactor, 1.0);
    if (desq > 1.01) {
        float yCentered = (sampleUv.y - 0.5) * desq + 0.5;
        if (yCentered < 0.0 || yCentered > 1.0) {
            fragColor = vec4(0.02, 0.025, 0.035, 1.0);
            return;
        }
        sampleUv.y = yCentered;
    }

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

    vec3 srcRaw = texture(uCameraTex, sampleUv).rgb;
    vec3 outColor = sampleAndGrade(sampleUv);
    float yLuma = luma709(srcRaw);

    // Per-channel Sensor Clipping Map (additive R/G/B paint where channel >= 250/255)
    if (uClippingMapOn != 0) {
        vec3 clipMask = step(vec3(250.0 / 255.0), srcRaw);
        if (dot(clipMask, vec3(1.0)) > 0.5) {
            outColor = clamp(outColor * 0.25 + clipMask, 0.0, 1.0);
        }
    }

    // Editable 11-zone Cinema False Color IRE exposure monitor
    if (uFalseColorOn != 0) {
        outColor = falseColorIreDynamic(yLuma);
    }

    // Exposure Peaking (solid highlight/shadow clipping paint distinct from zebra stripes)
    if (uExpPeakOn != 0) {
        if (yLuma >= uExpPeakThreshold) {
            outColor = mix(outColor, uExpPeakColor, 0.84);
        } else if (uExpPeakShadowOn != 0 && yLuma <= uExpPeakShadowThresh) {
            outColor = mix(outColor, vec3(0.22, 0.56, 0.98), 0.75);
        }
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

    // N6 Live 5-Color Focus Peaking Overlay (Sobel gradient magnitude G_mag + intensity)
    if (uFocusPeakingOn != 0) {
        float gMag = sobelGradient(sampleUv);
        if (gMag > uPeakThreshold) {
            float alpha = clamp((gMag - uPeakThreshold) * 3.5 * clamp(uPeakIntensity, 0.2, 1.0), 0.0, 0.92);
            outColor = mix(outColor, uPeakingColor, alpha);
        }
    }

    if (inLoupeBorder) {
        outColor = vec3(0.91, 0.42, 0.20); // Ember loupe ring
    }

    fragColor = vec4(outColor, 1.0);
}
