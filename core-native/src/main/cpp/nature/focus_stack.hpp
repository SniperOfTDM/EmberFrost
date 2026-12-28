#pragma once

#include <vector>

namespace emberfrost {

struct Similarity4Dof {
    double tx = 0.0;
    double ty = 0.0;
    double theta_rad = 0.0;
    double scale = 1.0; // Focus-breathing magnification ratio
};

struct FocusStackConfig {
    int width = 0;
    int height = 0;
    int pyramid_levels = 5;   // 5 or 6 levels per spec
    float beta_f = 12.0f;     // Softmax sharpness temperature for SML weights
    bool compensate_breathing = true;
};

// N2: 4-DOF Focus-Breathing Similarity Registration (tx, ty, theta, scale) relative to reference luma
Similarity4Dof estimate_focus_breathing_4dof(
    const float* ref_luma,
    const float* mov_luma,
    int width,
    int height
);

// N2: Sum-Modified-Laplacian (SML) over 5x5 window
std::vector<float> compute_sml_sharpness_map(
    const float* luma,
    int width,
    int height
);

// N2: Handheld Computational Focus Stacking (3-5 frames; graceful 1-frame fallback)
// Performs 4-DOF breathing correction -> 5x5 SML -> softmax weight maps -> Laplacian pyramid fusion.
// Input/Output: interleaved linear RGB float32 frames (width * height * 3).
std::vector<float> fuse_focus_stack_laplacian(
    const std::vector<const float*>& rgb_frames,
    const FocusStackConfig& config
);

} // namespace emberfrost
