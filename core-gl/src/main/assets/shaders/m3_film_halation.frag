#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// M3 Physical Film Halation (Linear Space Dual Kawase + Threshold Composite)
// Pass mode:
//   0 = Threshold extraction: H_src = max(0, C_lin - T_hal) * vec3(1.0, 0.22, 0.04)
//   1 = Dual Kawase Downsample
//   2 = Dual Kawase Upsample
//   3 = Final Additive Composite: C_hal = C_lin + k_hal * H_blur
uniform highp sampler2D uPrimaryTex;
uniform highp sampler2D uHalationBlurTex;
uniform vec2 uTexelSize;
uniform int uPassMode;
uniform float uHalationThreshold; // T_hal (e.g., 0.85)
uniform float uHalationStrength;  // k_hal (e.g., 0.35)
uniform float uKawaseOffset;      // radius multiplier

void main() {
    if (uPassMode == 0) {
        vec3 cLin = texture(uPrimaryTex, vTexCoord).rgb;
        vec3 hSrc = max(vec3(0.0), cLin - vec3(uHalationThreshold)) * vec3(1.0, 0.22, 0.04);
        fragColor = vec4(hSrc, 1.0);
    } else if (uPassMode == 1) {
        vec2 hp = uTexelSize * (0.5 + uKawaseOffset);
        vec3 sum = texture(uPrimaryTex, vTexCoord).rgb * 4.0;
        sum += texture(uPrimaryTex, vTexCoord + vec2(-hp.x, -hp.y)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2( hp.x, -hp.y)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2(-hp.x,  hp.y)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2( hp.x,  hp.y)).rgb;
        fragColor = vec4(sum * 0.125, 1.0);
    } else if (uPassMode == 2) {
        vec2 hp = uTexelSize * (0.5 + uKawaseOffset);
        vec3 sum = vec3(0.0);
        sum += texture(uPrimaryTex, vTexCoord + vec2(-hp.x * 2.0, 0.0)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2( hp.x * 2.0, 0.0)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2(0.0, -hp.y * 2.0)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2(0.0,  hp.y * 2.0)).rgb;
        sum += texture(uPrimaryTex, vTexCoord + vec2(-hp.x, -hp.y)).rgb * 2.0;
        sum += texture(uPrimaryTex, vTexCoord + vec2( hp.x, -hp.y)).rgb * 2.0;
        sum += texture(uPrimaryTex, vTexCoord + vec2(-hp.x,  hp.y)).rgb * 2.0;
        sum += texture(uPrimaryTex, vTexCoord + vec2( hp.x,  hp.y)).rgb * 2.0;
        fragColor = vec4(sum / 12.0, 1.0);
    } else {
        vec3 cLin = texture(uPrimaryTex, vTexCoord).rgb;
        vec3 hBlur = texture(uHalationBlurTex, vTexCoord).rgb;
        fragColor = vec4(cLin + uHalationStrength * hBlur, 1.0);
    }
}
