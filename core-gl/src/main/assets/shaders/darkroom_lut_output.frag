#version 320 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

// Final Darkroom 33^3 OKLab 3D LUT pass on sRGB AgX-tonemapped RGBA8/RGBA16F texture
uniform highp sampler2D uSrgbTex;
uniform highp sampler3D uLutTex;
uniform float uLutSize;      // 33.0
uniform float uLutStrength;  // 0.0 .. 1.0

void main() {
    vec3 src = clamp(texture(uSrgbTex, vTexCoord).rgb, 0.0, 1.0);
    if (uLutStrength <= 1e-4) {
        fragColor = vec4(src, 1.0);
        return;
    }
    float scale = (uLutSize - 1.0) / uLutSize;
    float offset = 0.5 / uLutSize;
    vec3 graded = texture(uLutTex, src * scale + vec3(offset)).rgb;
    fragColor = vec4(mix(src, graded, clamp(uLutStrength, 0.0, 1.0)), 1.0);
}
