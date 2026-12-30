#pragma once

#include <cstdint>
#include <vector>

namespace emberfrost {

struct SuperRes2xOutput {
    std::vector<float> rgb_2x; // (width*2) * (height*2) * 3 linear RGB
    bool achieved_super_res = false;
    float mean_subpixel_shift_px = 0.0f;
    float subpixel_coverage_ratio = 0.0f;
};

// Flat JNI-shape entry for M1 / N6 Noise-Weighted Linear Radiance Merge with majority ghost rejection.
std::vector<float> bridge_radiance_merge(
    const float* stacked_frames,
    int frame_count,
    int width,
    int height,
    int channels,
    int bayer_pattern,
    const double* exposure_sec,
    const double* iso,
    float noise_scale,
    float noise_offset,
    int reference_index,
    float k_mot,
    bool enable_ghost_rejection
);

// Flat JNI-shape entry for Tile-Pyramid Alignment.
// Returns [gridW, gridH, u_0..u_(N-1), v_0..v_(N-1)], rejecting tiles with motion > max_motion_px.
std::vector<float> bridge_tile_align(
    const uint8_t* ref_luma,
    const uint8_t* target_luma,
    int width,
    int height,
    int num_levels,
    int tile_size,
    int search_radius,
    float max_motion_px
);

// Flat JNI-shape entry for Rolling-Shutter Strip Homographies.
// Returns num_strips * 9 row-major doubles.
std::vector<double> bridge_rolling_shutter_strips(
    double fx,
    double fy,
    double cx,
    double cy,
    const double* gyro_flat,
    int gyro_sample_count,
    double t_ref_start_sec,
    double t_target_start_sec,
    double t_readout_sec,
    int frame_height_px,
    int num_strips
);

// Flat JNI-shape entry for N2 Laplacian Focus Stacking.
std::vector<float> bridge_focus_stack(
    const float* stacked_rgb_frames,
    int frame_count,
    int width,
    int height,
    int pyramid_levels,
    float beta_f,
    bool compensate_breathing
);

// Flat JNI-shape entry for N3 Motion-Selective Virtual ND + Peak Splash Freeze.
std::vector<float> bridge_virtual_nd(
    const float* stacked_rgb_frames,
    int frame_count,
    int width,
    int height,
    const float* m_water,
    const float* m_sky,
    int sub_steps,
    bool peak_splash_freeze,
    int* out_peak_splash_index = nullptr
);

// Flat JNI-shape entry for P4 Multi-Frame Pre-Demosaic Bayer Anisotropic Kernel Merge.
std::vector<float> bridge_bayer_kernel_merge(
    const float* stacked_cfa_frames,
    int frame_count,
    int width,
    int height,
    int bayer_pattern,
    int reference_index,
    const float* frame_shifts_xy, // optional frame_count * 2 (dx, dy) in CFA pixels
    float k_base,
    float c_a,
    float robust_sigma
);

// Flat JNI-shape entry for M4 Guided Filter edge-preserving mask refinement.
std::vector<float> bridge_guided_filter(
    const float* guide_luma,
    int width,
    int height,
    const float* mask_raw,
    int mask_w,
    int mask_h,
    int radius,
    float eps
);

// Multi-frame 2x Super-Resolution (luma-style):
// If 3..8 frames have sub-pixel shifts < ~0.5 px (or small micro-jitter) and cover >= 50% of 2x2 sub-pixel
// quadrants, accumulates samples onto a 2x denser grid (achieved_super_res = true).
// Otherwise falls back to merged linear RGB + Lanczos-3 2x enlarge (achieved_super_res = false).
SuperRes2xOutput bridge_super_res_2x(
    const float* stacked_rgb_frames,
    int frame_count,
    int width,
    int height,
    const float* frame_shifts_xy, // frame_count * 2 (dx, dy) in pixels relative to ref
    int reference_index
);

} // namespace emberfrost
