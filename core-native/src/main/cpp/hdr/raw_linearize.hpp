#pragma once

#include <array>
#include <cstdint>
#include <vector>

namespace emberfrost {

enum class BayerPattern : int {
    RGGB = 0,
    GRBG = 1,
    GBRG = 2,
    BGGR = 3
};

// Returns Bayer channel index in {0=R, 1=Gr, 2=Gb, 3=B} for (x, y)
inline int bayer_channel_at(int x, int y, BayerPattern pattern) {
    const int phase = ((y & 1) << 1) | (x & 1);
    switch (pattern) {
        case BayerPattern::RGGB: {
            // (0,0)=R, (1,0)=Gr, (0,1)=Gb, (1,1)=B
            static constexpr int kMap[4] = {0, 1, 2, 3};
            return kMap[phase];
        }
        case BayerPattern::GRBG: {
            // (0,0)=Gr, (1,0)=R, (0,1)=B, (1,1)=Gb
            static constexpr int kMap[4] = {1, 0, 3, 2};
            return kMap[phase];
        }
        case BayerPattern::GBRG: {
            // (0,0)=Gb, (1,0)=B, (0,1)=R, (1,1)=Gr
            static constexpr int kMap[4] = {2, 3, 0, 1};
            return kMap[phase];
        }
        case BayerPattern::BGGR: {
            // (0,0)=B, (1,0)=Gb, (0,1)=Gr, (1,1)=R
            static constexpr int kMap[4] = {3, 2, 1, 0};
            return kMap[phase];
        }
    }
    return 0;
}

struct LensShadingMap {
    int width = 0;
    int height = 0;
    // Interleaved [R, Gr, Gb, B] gains per grid node (size = width * height * 4)
    std::vector<float> gains;

    float sample_bilinear(float norm_x, float norm_y, int channel) const;
};

struct RawLinearizeParams {
    BayerPattern pattern = BayerPattern::RGGB;
    std::array<float, 4> black_level{64.0f, 64.0f, 64.0f, 64.0f}; // [R, Gr, Gb, B]
    float white_level = 1023.0f;
    const LensShadingMap* lsc = nullptr; // Optional; nullptr => gain 1.0
};

// M1 Step 2: RAW Linearization, Black-Level & Lens-Shading Correction (LSC)
// R_lin(x, y) = max(0.0, (RAW(x, y) - BL_c) / (WL - BL_c)) * LSC_c(x, y)
std::vector<float> linearize_raw16(
    const uint16_t* raw_cfa,
    int width,
    int height,
    const RawLinearizeParams& params
);

} // namespace emberfrost
