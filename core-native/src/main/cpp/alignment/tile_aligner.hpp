#pragma once

#include "alignment/rolling_shutter.hpp"

#include <cstdint>
#include <vector>

namespace emberfrost {

struct GrayImageU8 {
    int width = 0;
    int height = 0;
    std::vector<uint8_t> data;

    uint8_t at_clamped(int x, int y) const;
};

struct AlignmentConfig {
    int num_levels = 3;      // 3 or 4 level Gaussian pyramid (2x scale per level)
    int tile_size = 16;      // 16 or 32
    int search_radius = 4;   // +/- 4 px per level around seed
};

struct TileFlowGrid {
    int image_width = 0;
    int image_height = 0;
    int tile_size = 16;
    int step = 8;            // 50% overlap
    int grid_w = 0;
    int grid_h = 0;
    std::vector<float> u;    // grid_w * grid_h horizontal displacement (ref -> target)
    std::vector<float> v;    // grid_w * grid_h vertical displacement (ref -> target)

    // Smoothly evaluates tile-grid flow at arbitrary image coordinate (x, y)
    // using raised-cosine tile overlap weighting (50% overlap partition of unity).
    Vec2 sample_flow(double x, double y) const;
};

// 2x2 Bayer box-downsampled green/luma plane builder for pyramid base
GrayImageU8 bayer_to_luma_half(
    const uint16_t* raw_cfa,
    int raw_width,
    int raw_height,
    uint16_t black_level,
    uint16_t white_level
);

// Build Gaussian luma pyramid (scale factor 2x per level)
std::vector<GrayImageU8> build_gaussian_pyramid(
    const GrayImageU8& base,
    int num_levels
);

// NEON-accelerated (or exact scalar fallback) tile L1 SAD cost D(u, v)
uint32_t compute_tile_sad_u8(
    const GrayImageU8& ref,
    const GrayImageU8& target,
    int tile_x,
    int tile_y,
    int tile_size,
    int u,
    int v
);

// Section 1.4: Coarse-to-Fine Tile-Pyramid Block Matching (HDR+ Style)
// Optional rolling-shutter strip field seeds initial (u_seed, v_seed) at coarsest level.
TileFlowGrid align_tile_pyramid(
    const GrayImageU8& ref_luma,
    const GrayImageU8& target_luma,
    const AlignmentConfig& config = AlignmentConfig{},
    const RollingShutterStripField* gyro_seed = nullptr
);

} // namespace emberfrost
