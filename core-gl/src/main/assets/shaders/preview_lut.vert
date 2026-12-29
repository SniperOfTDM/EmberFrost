#version 320 es
precision highp float;

layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;

uniform mat4 uTexMatrix;
uniform vec2 uCropScale; // (sx, sy) in (0, 1] center-cropping buffer to match viewport aspect with zero stretch

out vec2 vTexCoord;

void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vec2 cropped = (aTexCoord - vec2(0.5)) * uCropScale + vec2(0.5);
    vTexCoord = (uTexMatrix * vec4(cropped, 0.0, 1.0)).xy;
}
