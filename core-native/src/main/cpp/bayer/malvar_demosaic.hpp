#pragma once

#include "hdr/raw_linearize.hpp"

#include <vector>

namespace emberfrost {

// Single-frame Malvar-He-Cutler (2004) 5x5 linear-gradient demosaicing
// Used as the coverage fallback for P4 multi-frame Bayer merge when C_cov < C_min.
// Input: single-channel linearized CFA plane (width * height).
// Output: interleaved linear RGB float32 (width * height * 3).
std::vector<float> demosaic_malvar_he_cutler(
    const float* linear_cfa,
    int width,
    int height,
    BayerPattern pattern
);

} // namespace emberfrost
