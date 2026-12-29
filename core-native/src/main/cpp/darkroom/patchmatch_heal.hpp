#pragma once

#include <cstdint>
#include <vector>

namespace emberfrost {

struct PatchMatchConfig {
    int32_t tile_size = 256;          // Mobile tile budget: 256x256
    int32_t tile_overlap = 32;        // Overlap prevents tile seams
    int32_t patch_radius = 3;         // 7x7 exemplar patches
    int32_t max_search_radius = 64;   // Bounded search radius for mobile speed (<500ms budget)
    int32_t iterations = 4;           // 4-5 propagation + bounded random search iterations
    int32_t feather_radius = 4;       // Soft boundary blend into surrounding texture
    uint32_t seed = 0x51A7BEEFu;      // 100% deterministic PRNG
};

struct PatchMatchResult {
    int32_t tiles_processed = 0;
    int32_t healed_pixels = 0;
    std::vector<uint8_t> rgb8_out;
};

/**
 * Classical Non-Generative Tiled Exemplar PatchMatch Healing Brush (Barnes et al.).
 *
 * Operates strictly inside 256x256 overlapping tiles that intersect the binary mask
 * (mask[y * width + x] != 0 means "heal this pixel from valid unmasked texture").
 * Zero generative AI, zero cloud, 100% deterministic, bounded search radius & iterations.
 */
PatchMatchResult patchmatch_heal_rgb8(
    const uint8_t* src_rgb8,
    const uint8_t* mask_u8,
    int32_t width,
    int32_t height,
    const PatchMatchConfig& config = PatchMatchConfig{}
);

} // namespace emberfrost
