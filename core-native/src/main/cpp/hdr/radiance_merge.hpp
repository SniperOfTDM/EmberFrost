#pragma once

#include "hdr/raw_linearize.hpp"

#include <array>
#include <vector>

namespace emberfrost {

struct NoiseProfile {
    // Per Bayer channel [R, Gr, Gb, B]: sigma^2 = max(S_c * R_lin + O_c, 1e-8)
    std::array<float, 4> scale{1e-4f, 1e-4f, 1e-4f, 1e-4f};  // S_c (shot noise)
    std::array<float, 4> offset{1e-6f, 1e-6f, 1e-6f, 1e-6f}; // O_c (read noise)
};

struct RadianceFrameInput {
    // Aligned linear frame data: either 1-channel CFA (channels=1) or 3-channel RGB (channels=3)
    const float* linear_data = nullptr;
    double exposure_time_sec = 0.01;
    double iso = 100.0;
    NoiseProfile noise;
};

struct RadianceMergeConfig {
    int width = 0;
    int height = 0;
    int channels = 1; // 1 for linear CFA plane, 3 for interleaved linear RGB
    BayerPattern pattern = BayerPattern::RGGB;
    int reference_index = 0;
    float k_mot = 3.0f;
    float eps_weight = 1e-12f;
};

// M1 Step 4 saturation weight M_sat(v):
//   1.0                    if v <= 0.85
//   (0.95 - v) / 0.10      if 0.85 < v < 0.95
//   0.0                    if v >= 0.95
inline float saturation_weight(float v) {
    if (v <= 0.85f) return 1.0f;
    if (v >= 0.95f) return 0.0f;
    return (0.95f - v) * 10.0f;
}

// M1 Steps 3 & 4: Noise-Weighted Linear Radiance Merge (Strictly NO Mertens Fusion)
// Outputs 32-bit float linear radiance map L_hdr (tone-mapping strictly deferred to N5 AgX).
std::vector<float> merge_linear_radiance_hdr(
    const std::vector<RadianceFrameInput>& frames,
    const RadianceMergeConfig& config
);

} // namespace emberfrost
