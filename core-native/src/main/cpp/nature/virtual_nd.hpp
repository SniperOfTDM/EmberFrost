#pragma once

#include <vector>

namespace emberfrost {

struct VirtualNdConfig {
    int width = 0;
    int height = 0;
    int sub_steps = 4;               // M optical-flow sub-steps between consecutive frames
    bool peak_splash_freeze = false; // If true, blends argmax_k Sobel water energy frame into M_water
    float static_mask_thresh = 0.8f; // Tiles with mean M_static > 0.8 used for static alignment
};

struct VirtualNdResult {
    std::vector<float> linear_rgb;   // width * height * 3
    int peak_splash_frame_index = 0; // k_peak = argmax_k E_splash(k)
    std::vector<double> splash_energies;
};

// N3: Motion-Selective Virtual ND & Peak Splash Freeze
//   M_static = 1.0 - clamp(M_water + M_sky, 0.0, 1.0)
//   Aligns burst strictly on M_static > 0.8, runs optical-flow sub-frame interpolation inside
//   (M_water + M_sky) for streak-free silky water/clouds, or freezes Peak Splash frame k_peak.
VirtualNdResult merge_motion_selective_virtual_nd(
    const std::vector<const float*>& rgb_frames,
    const float* m_water,
    const float* m_sky,
    const VirtualNdConfig& config
);

} // namespace emberfrost
