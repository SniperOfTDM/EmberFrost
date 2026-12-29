#pragma once

#include "hdr/raw_linearize.hpp"

#include <cstdint>
#include <vector>

namespace emberfrost {

struct HotPixelFilterConfig {
    int width = 0;
    int height = 0;
    BayerPattern pattern = BayerPattern::RGGB;
    float impulse_threshold = 0.12f; // Relative excess above local same-channel neighbor median
    float ratio_threshold = 2.5f;    // Center > ratio * median(8 same-channel neighbors)
    bool suppress_dead_pixels = true;
    float dead_pixel_floor = 1e-5f;
};

struct HotPixelFilterStats {
    uint64_t hot_pixels_corrected = 0;
    uint64_t dead_pixels_corrected = 0;
};

// Analytical 3x3 same-Bayer-channel median impulse filter for N6 long-exposure stacks
// and low-light RAW16 frames. Strictly analytical outlier suppression (zero generative fill).
std::vector<float> suppress_bayer_hot_pixels(
    const float* linear_cfa,
    const HotPixelFilterConfig& config,
    HotPixelFilterStats* out_stats = nullptr
);

} // namespace emberfrost
