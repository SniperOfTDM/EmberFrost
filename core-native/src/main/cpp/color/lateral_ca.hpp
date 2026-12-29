#pragma once

#include <vector>

namespace emberfrost {

struct LateralCaConfig {
    int width = 0;
    int height = 0;
    // Optical center in normalized coordinates [0, 1] (default 0.5, 0.5)
    float center_x_norm = 0.5f;
    float center_y_norm = 0.5f;
    // Radial magnification factors relative to Green channel:
    //   r_src = r * (1.0 + k1 * r^2 + k2 * r^4)
    float red_k1 = 0.0f;
    float red_k2 = 0.0f;
    float blue_k1 = 0.0f;
    float blue_k2 = 0.0f;
};

// Analytical Radial Lateral Chromatic Aberration correction in linear RGB space.
// Aligns Red and Blue optical magnification radially onto the reference Green channel
// using bicubic/bilinear resampling with zero generative fill.
std::vector<float> correct_lateral_chromatic_aberration(
    const float* linear_rgb,
    const LateralCaConfig& config
);

} // namespace emberfrost
