#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// M3: Virtual Glass & 3D Relighting (Artistic Approximations from Relative Depth)
// Runs in RGBA16F linear radiance space before N5 AgX roll-off.
uniform highp sampler2D uLinearTex;
uniform highp sampler2D uDepthTex;    // Relative inverse depth d in [0, 1] (higher = closer)
uniform vec2 uTexelSize;

// Bokeh & Lens DNA controls
uniform int uLensProfile;             // 0=Noctilux 50/1.2, 1=85/1.4 GM, 2=CatsEye, 3=Helios 44-2, 4=1.8x Anamorphic
uniform float uFocusDepth;            // d_focus in [0, 1]
uniform float uMaxBokehRadiusPx;      // R_max in pixels
uniform int uNumSamples;              // e.g., 32..64 Vogel spiral taps
uniform float uCatsEyeStrength;       // k_catseye
uniform float uSwirlStrength;         // k_swirl

// 3D Key & Rim Relighting controls (artistic approximation)
uniform float uReliefScale;           // k_relief for Scharr normals
uniform float uZScale;                // pseudo-3D z scale
uniform vec3 uKeyLightPos;            // (lx, ly, lz) in NDC + z_scale
uniform vec3 uKeyLightColor;
uniform float uKeyIntensity;
uniform vec3 uRimLightDir;            // normalized rim direction
uniform vec3 uRimLightColor;
uniform float uRimIntensity;
uniform float uRimPower;              // p_rim (e.g., 2.5)

const float GOLDEN_ANGLE = 2.39996323;

vec3 estimateScharrNormal(vec2 uv) {
    vec2 dx = vec2(uTexelSize.x, 0.0);
    vec2 dy = vec2(0.0, uTexelSize.y);

    float tl = texture(uDepthTex, uv - dx - dy).r;
    float tc = texture(uDepthTex, uv - dy).r;
    float tr = texture(uDepthTex, uv + dx - dy).r;
    float ml = texture(uDepthTex, uv - dx).r;
    float mr = texture(uDepthTex, uv + dx).r;
    float bl = texture(uDepthTex, uv - dx + dy).r;
    float bc = texture(uDepthTex, uv + dy).r;
    float br = texture(uDepthTex, uv + dx + dy).r;

    // 3x3 Scharr gradient kernels
    float dzdx = (3.0 * tr + 10.0 * mr + 3.0 * br - 3.0 * tl - 10.0 * ml - 3.0 * bl) * (1.0 / 32.0);
    float dzdy = (3.0 * bl + 10.0 * bc + 3.0 * br - 3.0 * tl - 10.0 * tc - 3.0 * tr) * (1.0 / 32.0);
    return normalize(vec3(-dzdx * uReliefScale, -dzdy * uReliefScale, 1.0));
}

void main() {
    float dCenter = texture(uDepthTex, vTexCoord).r;
    float cocCenter = clamp(uMaxBokehRadiusPx * abs(dCenter - uFocusDepth), 0.0, uMaxBokehRadiusPx);

    vec3 bokehColor = texture(uLinearTex, vTexCoord).rgb;

    if (cocCenter > 0.35 && uNumSamples > 1) {
        vec2 rVec = (vTexCoord - vec2(0.5)) * 2.0; // Normalized screen radial vector in [-1, 1]
        float rLen = length(rVec);
        vec2 radDir = (rLen > 1e-4) ? (rVec / rLen) : vec2(1.0, 0.0);
        vec2 tanDir = vec2(-radDir.y, radDir.x);

        vec3 accum = vec3(0.0);
        float wSum = 0.0;
        float invN = 1.0 / float(uNumSamples);

        for (int j = 0; j < 64; ++j) {
            if (j >= uNumSamples) break;
            float fj = float(j);
            float rho = sqrt((fj + 0.5) * invN);
            float theta = fj * GOLDEN_ANGLE;
            vec2 uVec = rho * vec2(cos(theta), sin(theta));

            float wLens = 1.0;
            vec2 offsetPx = uVec * cocCenter;

            if (uLensProfile == 0) {
                // 50mm f/1.2 Noctilux: bright spherical aberration rim
                wLens = 0.75 + 0.25 * (rho * rho);
            } else if (uLensProfile == 1) {
                // 85mm f/1.4 GM: smooth Gaussian-apodized bokeh disc
                wLens = exp(-0.8 * rho * rho);
            } else if (uLensProfile == 2) {
                // Cat's-Eye optical vignetting with feathered pupil intersection
                float pupilDist = length(uVec - uCatsEyeStrength * rVec);
                wLens = 1.0 - smoothstep(0.92, 1.04, pupilDist);
            } else if (uLensProfile == 3) {
                // Helios 44-2 Petzval Swirl: tangential stretch, radial compression
                float uRad = dot(uVec, radDir);
                float uTan = dot(uVec, tanDir);
                float radScale = clamp(1.0 - uSwirlStrength * (rLen * rLen), 0.25, 1.0);
                vec2 swirled = radDir * (uRad * radScale) + tanDir * uTan;
                offsetPx = swirled * cocCenter;
                wLens = 0.8 + 0.2 * (rho * rho);
            } else if (uLensProfile == 4) {
                // 1.8x Anamorphic vertical oval highlights
                offsetPx = vec2(uVec.x, uVec.y * 1.8) * cocCenter;
            }

            if (wLens <= 1e-4) continue;

            vec2 qUv = clamp(vTexCoord + offsetPx * uTexelSize, vec2(0.0), vec2(1.0));
            float dQ = texture(uDepthTex, qUv).r;
            float cocQ = clamp(uMaxBokehRadiusPx * abs(dQ - uFocusDepth), 0.0, uMaxBokehRadiusPx);
            float distPx = length(offsetPx);

            // Depth-aware occlusion weight stops sharp foreground bleeding onto background
            float wOcc = (dQ <= dCenter + 0.015) ? 1.0 : smoothstep(0.0, max(cocQ, 1e-3), distPx);

            float w = wOcc * wLens;
            accum += w * texture(uLinearTex, qUv).rgb;
            wSum += w;
        }

        if (wSum > 1e-5) {
            bokehColor = accum / wSum;
        }
    }

    // Movable 3D Key & Rim Relighting in linear radiance space
    vec3 outColor = bokehColor;
    if (uKeyIntensity > 1e-4 || uRimIntensity > 1e-4) {
        vec3 N = estimateScharrNormal(vTexCoord);
        vec3 P = vec3((vTexCoord - vec2(0.5)) * 2.0, dCenter * uZScale);
        vec3 V = vec3(0.0, 0.0, 1.0);

        vec3 lVec = uKeyLightPos - P;
        float dist = length(lVec);
        vec3 lDir = lVec / max(dist, 1e-4);
        float atten = 1.0 / (1.0 + 0.35 * dist + 0.25 * dist * dist);

        vec3 iKey = max(0.0, dot(N, lDir)) * atten * uKeyLightColor * uKeyIntensity;
        vec3 iRim = pow(1.0 - max(0.0, dot(N, V)), max(uRimPower, 0.5))
                  * max(0.0, dot(N, normalize(uRimLightDir)))
                  * uRimLightColor * uRimIntensity;

        outColor = bokehColor * (vec3(1.0) + iKey + iRim);
    }

    fragColor = vec4(max(outColor, vec3(0.0)), 1.0);
}
