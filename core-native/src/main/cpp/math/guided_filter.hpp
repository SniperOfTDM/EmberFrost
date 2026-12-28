#pragma once

#include <vector>

namespace emberfrost {

// M4: Guided Filter Edge Refinement (O(N) separable box filter)
// Upsamples low-res mask M_raw (mask_w x mask_h) to full-res guide luma Y (width x height)
// and refines edges in local window w_k (radius r_gf = 8, eps_gf = 1e-3):
//   a_k = (mean(Y * M_raw) - mean(Y) * mean(M_raw)) / (var(Y) + eps_gf)
//   b_k = mean(M_raw) - a_k * mean(Y)
//   M_refined = clamp(mean(a) * Y + mean(b), 0.0, 1.0)
std::vector<float> guided_filter_refine_mask(
    const float* guide_luma,
    int width,
    int height,
    const float* mask_raw,
    int mask_w,
    int mask_h,
    int radius = 8,
    float eps = 1e-3f
);

// Helper: separable O(N) mean box filter with edge clamping
std::vector<float> box_filter_mean(
    const float* src,
    int width,
    int height,
    int radius
);

} // namespace emberfrost
