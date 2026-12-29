#include "darkroom/patchmatch_heal.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace emberfrost {

namespace {

inline uint32_t xorshift32(uint32_t& state) {
    uint32_t x = state ? state : 0xA3C59AC3u;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    state = x;
    return x;
}

inline int32_t clamp_i32(int32_t v, int32_t lo, int32_t hi) {
    return std::max(lo, std::min(hi, v));
}

// Evaluates 7x7 (or 2r+1) patch L1/SSD cost comparing working target neighborhood to source candidate.
// Strongly penalizes sampling any masked pixel as a source center.
float patch_distance(
    const uint8_t* work_rgb,
    const uint8_t* orig_mask,
    int32_t w,
    int32_t h,
    int32_t tx,
    int32_t ty,
    int32_t sx,
    int32_t sy,
    int32_t r
) {
    if (sx < r || sy < r || sx >= w - r || sy >= h - r) {
        return 1e30f;
    }
    if (orig_mask[static_cast<size_t>(sy) * w + static_cast<size_t>(sx)] != 0) {
        return 1e30f;
    }

    float cost = 0.0f;
    int32_t valid_count = 0;
    for (int32_t dy = -r; dy <= r; ++dy) {
        const int32_t y_t = clamp_i32(ty + dy, 0, h - 1);
        const int32_t y_s = sy + dy;
        const size_t row_t = static_cast<size_t>(y_t) * static_cast<size_t>(w);
        const size_t row_s = static_cast<size_t>(y_s) * static_cast<size_t>(w);

        for (int32_t dx = -r; dx <= r; ++dx) {
            const int32_t x_t = clamp_i32(tx + dx, 0, w - 1);
            const int32_t x_s = sx + dx;
            const size_t idx_s = row_s + static_cast<size_t>(x_s);
            // Source patch must not overlap hole pixels
            if (orig_mask[idx_s] != 0) {
                return 1e29f;
            }
            const size_t idx_t = row_t + static_cast<size_t>(x_t);
            const float weight = (orig_mask[idx_t] == 0) ? 2.0f : 0.45f;
            const int32_t dr = static_cast<int32_t>(work_rgb[idx_t * 3 + 0]) - static_cast<int32_t>(work_rgb[idx_s * 3 + 0]);
            const int32_t dg = static_cast<int32_t>(work_rgb[idx_t * 3 + 1]) - static_cast<int32_t>(work_rgb[idx_s * 3 + 1]);
            const int32_t db = static_cast<int32_t>(work_rgb[idx_t * 3 + 2]) - static_cast<int32_t>(work_rgb[idx_s * 3 + 2]);
            cost += weight * static_cast<float>(dr * dr + dg * dg + db * db);
            ++valid_count;
        }
    }
    return valid_count > 0 ? (cost / static_cast<float>(valid_count)) : 1e30f;
}

// Fast initial diffusion fill from nearest unmasked boundary pixels so iteration 0 has smooth gradients
void diffuse_initial_hole(
    std::vector<uint8_t>& work_rgb,
    const uint8_t* mask_u8,
    int32_t w,
    int32_t h,
    int32_t x0,
    int32_t y0,
    int32_t x1,
    int32_t y1
) {
    // 8 passes of simple 4-neighbor diffusion inside tile bounding box
    std::vector<uint8_t> tmp = work_rgb;
    for (int pass = 0; pass < 8; ++pass) {
        for (int32_t y = y0; y < y1; ++y) {
            for (int32_t x = x0; x < x1; ++x) {
                const size_t idx = static_cast<size_t>(y) * w + static_cast<size_t>(x);
                if (mask_u8[idx] == 0) continue;
                int32_t sum_r = 0, sum_g = 0, sum_b = 0, cnt = 0;
                const int32_t nx[4] = {x - 1, x + 1, x, x};
                const int32_t ny[4] = {y, y, y - 1, y + 1};
                for (int k = 0; k < 4; ++k) {
                    if (nx[k] >= 0 && nx[k] < w && ny[k] >= 0 && ny[k] < h) {
                        const size_t nidx = static_cast<size_t>(ny[k]) * w + static_cast<size_t>(nx[k]);
                        if (mask_u8[nidx] == 0 || pass > 0) {
                            sum_r += work_rgb[nidx * 3 + 0];
                            sum_g += work_rgb[nidx * 3 + 1];
                            sum_b += work_rgb[nidx * 3 + 2];
                            ++cnt;
                        }
                    }
                }
                if (cnt > 0) {
                    tmp[idx * 3 + 0] = static_cast<uint8_t>(sum_r / cnt);
                    tmp[idx * 3 + 1] = static_cast<uint8_t>(sum_g / cnt);
                    tmp[idx * 3 + 2] = static_cast<uint8_t>(sum_b / cnt);
                }
            }
        }
        work_rgb.swap(tmp);
    }
}

} // namespace

PatchMatchResult patchmatch_heal_rgb8(
    const uint8_t* src_rgb8,
    const uint8_t* mask_u8,
    int32_t width,
    int32_t height,
    const PatchMatchConfig& config
) {
    PatchMatchResult res;
    if (src_rgb8 == nullptr || mask_u8 == nullptr || width <= 0 || height <= 0) {
        return res;
    }

    const size_t total_px = static_cast<size_t>(width) * static_cast<size_t>(height);
    res.rgb8_out.assign(src_rgb8, src_rgb8 + total_px * 3u);

    const int32_t tile_size = clamp_i32(config.tile_size, 64, 512);
    const int32_t overlap = clamp_i32(config.tile_overlap, 8, tile_size / 4);
    const int32_t step = std::max(32, tile_size - overlap);
    const int32_t r = clamp_i32(config.patch_radius, 1, 5);
    const int32_t max_rad = clamp_i32(config.max_search_radius, 8, 128);
    const int32_t iters = clamp_i32(config.iterations, 1, 6);

    uint32_t rng = config.seed;

    for (int32_t ty0 = 0; ty0 < height; ty0 += step) {
        const int32_t ty1 = std::min(height, ty0 + tile_size);
        for (int32_t tx0 = 0; tx0 < width; tx0 += step) {
            const int32_t tx1 = std::min(width, tx0 + tile_size);

            // Skip tiles that have zero masked stroke pixels
            int32_t masked_in_tile = 0;
            for (int32_t y = ty0; y < ty1; ++y) {
                const size_t row = static_cast<size_t>(y) * static_cast<size_t>(width);
                for (int32_t x = tx0; x < tx1; ++x) {
                    if (mask_u8[row + static_cast<size_t>(x)] != 0) ++masked_in_tile;
                }
            }
            if (masked_in_tile == 0) continue;

            res.tiles_processed++;
            diffuse_initial_hole(res.rgb8_out, mask_u8, width, height, tx0, ty0, tx1, ty1);

            const int32_t tw = tx1 - tx0;
            const int32_t th = ty1 - ty0;
            std::vector<int32_t> nnf_x(static_cast<size_t>(tw) * th, -1);
            std::vector<int32_t> nnf_y(static_cast<size_t>(tw) * th, -1);
            std::vector<float> nnf_cost(static_cast<size_t>(tw) * th, 1e30f);

            // Deterministic bounded initialization inside [x - max_rad, x + max_rad]
            for (int32_t y = ty0; y < ty1; ++y) {
                for (int32_t x = tx0; x < tx1; ++x) {
                    const size_t gidx = static_cast<size_t>(y) * width + static_cast<size_t>(x);
                    if (mask_u8[gidx] == 0) continue;
                    const size_t lidx = static_cast<size_t>(y - ty0) * tw + static_cast<size_t>(x - tx0);

                    for (int attempt = 0; attempt < 16; ++attempt) {
                        const int32_t ox = static_cast<int32_t>(xorshift32(rng) % static_cast<uint32_t>(2 * max_rad + 1)) - max_rad;
                        const int32_t oy = static_cast<int32_t>(xorshift32(rng) % static_cast<uint32_t>(2 * max_rad + 1)) - max_rad;
                        const int32_t sx = clamp_i32(x + ox, r, width - 1 - r);
                        const int32_t sy = clamp_i32(y + oy, r, height - 1 - r);
                        const float c = patch_distance(res.rgb8_out.data(), mask_u8, width, height, x, y, sx, sy, r);
                        if (c < nnf_cost[lidx]) {
                            nnf_cost[lidx] = c;
                            nnf_x[lidx] = sx;
                            nnf_y[lidx] = sy;
                        }
                    }
                }
            }

            // Alternating-scanline propagation + exponentially decaying bounded random search
            for (int32_t it = 0; it < iters; ++it) {
                const bool rev = (it & 1) != 0;
                const int32_t y_start = rev ? (ty1 - 1) : ty0;
                const int32_t y_end = rev ? (ty0 - 1) : ty1;
                const int32_t y_step = rev ? -1 : 1;
                const int32_t x_start = rev ? (tx1 - 1) : tx0;
                const int32_t x_end = rev ? (tx0 - 1) : tx1;
                const int32_t x_step = rev ? -1 : 1;

                for (int32_t y = y_start; y != y_end; y += y_step) {
                    for (int32_t x = x_start; x != x_end; x += x_step) {
                        const size_t gidx = static_cast<size_t>(y) * width + static_cast<size_t>(x);
                        if (mask_u8[gidx] == 0) continue;
                        const size_t lidx = static_cast<size_t>(y - ty0) * tw + static_cast<size_t>(x - tx0);

                        // Neighbor propagation (horizontal & vertical)
                        const int32_t nbx = x - x_step;
                        if (nbx >= tx0 && nbx < tx1) {
                            const size_t n_lidx = static_cast<size_t>(y - ty0) * tw + static_cast<size_t>(nbx - tx0);
                            if (nnf_x[n_lidx] >= 0) {
                                const int32_t cx = nnf_x[n_lidx] + x_step;
                                const int32_t cy = nnf_y[n_lidx];
                                const float c = patch_distance(res.rgb8_out.data(), mask_u8, width, height, x, y, cx, cy, r);
                                if (c < nnf_cost[lidx]) {
                                    nnf_cost[lidx] = c;
                                    nnf_x[lidx] = cx;
                                    nnf_y[lidx] = cy;
                                }
                            }
                        }
                        const int32_t nby = y - y_step;
                        if (nby >= ty0 && nby < ty1) {
                            const size_t n_lidx = static_cast<size_t>(nby - ty0) * tw + static_cast<size_t>(x - tx0);
                            if (nnf_x[n_lidx] >= 0) {
                                const int32_t cx = nnf_x[n_lidx];
                                const int32_t cy = nnf_y[n_lidx] + y_step;
                                const float c = patch_distance(res.rgb8_out.data(), mask_u8, width, height, x, y, cx, cy, r);
                                if (c < nnf_cost[lidx]) {
                                    nnf_cost[lidx] = c;
                                    nnf_x[lidx] = cx;
                                    nnf_y[lidx] = cy;
                                }
                            }
                        }

                        // Bounded random refinement around current best match
                        if (nnf_x[lidx] >= 0) {
                            for (int32_t rad = max_rad; rad >= 2; rad /= 2) {
                                const int32_t ox = static_cast<int32_t>(xorshift32(rng) % static_cast<uint32_t>(2 * rad + 1)) - rad;
                                const int32_t oy = static_cast<int32_t>(xorshift32(rng) % static_cast<uint32_t>(2 * rad + 1)) - rad;
                                const int32_t cx = clamp_i32(nnf_x[lidx] + ox, r, width - 1 - r);
                                const int32_t cy = clamp_i32(nnf_y[lidx] + oy, r, height - 1 - r);
                                const float c = patch_distance(res.rgb8_out.data(), mask_u8, width, height, x, y, cx, cy, r);
                                if (c < nnf_cost[lidx]) {
                                    nnf_cost[lidx] = c;
                                    nnf_x[lidx] = cx;
                                    nnf_y[lidx] = cy;
                                }
                            }
                        }
                    }
                }

                // Reconstruct masked pixels from coherent matched exemplars
                for (int32_t y = ty0; y < ty1; ++y) {
                    for (int32_t x = tx0; x < tx1; ++x) {
                        const size_t gidx = static_cast<size_t>(y) * width + static_cast<size_t>(x);
                        if (mask_u8[gidx] == 0) continue;
                        const size_t lidx = static_cast<size_t>(y - ty0) * tw + static_cast<size_t>(x - tx0);
                        if (nnf_x[lidx] >= 0 && nnf_y[lidx] >= 0) {
                            const size_t sidx = static_cast<size_t>(nnf_y[lidx]) * width + static_cast<size_t>(nnf_x[lidx]);
                            res.rgb8_out[gidx * 3 + 0] = src_rgb8[sidx * 3 + 0];
                            res.rgb8_out[gidx * 3 + 1] = src_rgb8[sidx * 3 + 1];
                            res.rgb8_out[gidx * 3 + 2] = src_rgb8[sidx * 3 + 2];
                        }
                    }
                }
            }

            // Soft boundary feathering at hole perimeter for seamless transition
            const int32_t fr = clamp_i32(config.feather_radius, 0, 8);
            if (fr > 0) {
                std::vector<uint8_t> smoothed = res.rgb8_out;
                for (int32_t y = ty0; y < ty1; ++y) {
                    for (int32_t x = tx0; x < tx1; ++x) {
                        const size_t gidx = static_cast<size_t>(y) * width + static_cast<size_t>(x);
                        if (mask_u8[gidx] == 0) continue;
                        // Check if near unmasked boundary
                        bool near_edge = false;
                        for (int32_t dy = -1; dy <= 1 && !near_edge; ++dy) {
                            for (int32_t dx = -1; dx <= 1; ++dx) {
                                const int32_t ny = clamp_i32(y + dy, 0, height - 1);
                                const int32_t nx = clamp_i32(x + dx, 0, width - 1);
                                if (mask_u8[static_cast<size_t>(ny) * width + static_cast<size_t>(nx)] == 0) {
                                    near_edge = true;
                                    break;
                                }
                            }
                        }
                        if (near_edge) {
                            int32_t sr = 0, sg = 0, sb = 0, cnt = 0;
                            for (int32_t dy = -1; dy <= 1; ++dy) {
                                for (int32_t dx = -1; dx <= 1; ++dx) {
                                    const int32_t ny = clamp_i32(y + dy, 0, height - 1);
                                    const int32_t nx = clamp_i32(x + dx, 0, width - 1);
                                    const size_t nidx = static_cast<size_t>(ny) * width + static_cast<size_t>(nx);
                                    sr += res.rgb8_out[nidx * 3 + 0];
                                    sg += res.rgb8_out[nidx * 3 + 1];
                                    sb += res.rgb8_out[nidx * 3 + 2];
                                    ++cnt;
                                }
                            }
                            smoothed[gidx * 3 + 0] = static_cast<uint8_t>(sr / cnt);
                            smoothed[gidx * 3 + 1] = static_cast<uint8_t>(sg / cnt);
                            smoothed[gidx * 3 + 2] = static_cast<uint8_t>(sb / cnt);
                        }
                    }
                }
                res.rgb8_out.swap(smoothed);
            }
            res.healed_pixels += masked_in_tile;
        }
    }

    return res;
}

} // namespace emberfrost
