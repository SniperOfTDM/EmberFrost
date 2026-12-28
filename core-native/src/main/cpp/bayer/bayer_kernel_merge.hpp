#pragma once

#include "alignment/tile_aligner.hpp"
#include "hdr/raw_linearize.hpp"

#include <vector>

namespace emberfrost {

struct BayerFrameInput {
    // Linearized single-channel CFA frame (width * height)
    const float* linear_cfa = nullptr;
    // Flow from reference frame -> this frame (at full-res CFA coordinates).
    // May be nullptr for the reference frame (zero displacement).
    const TileFlowGrid* flow_from_ref = nullptr;
    // Flow scale multiplier (e.g. 2.0 if flow was computed on 2x2 box-downsampled Bayer luma)
    float flow_coord_scale = 1.0f;
};

struct BayerKernelMergeConfig {
    int width = 0;
    int height = 0;
    BayerPattern pattern = BayerPattern::RGGB;
    int reference_index = 0;
    float k_base = 0.75f;        // Base kernel radius in CFA pixels
    float c_a = 1.5f;            // Anisotropy elongation factor
    float robust_sigma = 0.08f;  // Cross-frame robust deviation threshold
    float c_min = 0.35f;         // Minimum coverage weight threshold before Malvar fallback
    int support_radius = 2;      // Neighborhood gather radius around aligned CFA position
};

// P4: Multi-Frame Pre-Demosaic Bayer Merge (Anisotropic Kernel Regression)
// Aligns raw frames BEFORE demosaicing, steers elliptical kernel along local
// structure tensor eigenvectors, and smoothly blends to Malvar-He-Cutler single-frame
// demosaic wherever local coverage C_cov < C_min.
// Output: interleaved linear RGB float32 (width * height * 3).
std::vector<float> merge_bayer_anisotropic_kernel(
    const std::vector<BayerFrameInput>& frames,
    const BayerKernelMergeConfig& config,
    std::vector<float>* out_coverage_min = nullptr
);

} // namespace emberfrost
