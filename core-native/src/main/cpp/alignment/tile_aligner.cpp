#include "alignment/tile_aligner.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#define EMBERFROST_USE_NEON 1
#else
#define EMBERFROST_USE_NEON 0
#endif

namespace emberfrost {

namespace {
constexpr double kPi = 3.14159265358979323846;

inline int clamp_int(int v, int lo, int hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

// 5-tap separable Gaussian [1, 4, 6, 4, 1] / 16 followed by 2x decimation
GrayImageU8 downsample_2x_gaussian(const GrayImageU8& src) {
    const int dst_w = std::max(1, src.width / 2);
    const int dst_h = std::max(1, src.height / 2);
    std::vector<uint16_t> horiz(static_cast<size_t>(dst_w) * src.height);

    // Horizontal pass with decimation
    for (int y = 0; y < src.height; ++y) {
        const uint8_t* row = src.data.data() + static_cast<size_t>(y) * src.width;
        uint16_t* dst_row = horiz.data() + static_cast<size_t>(y) * dst_w;
        for (int dx = 0; dx < dst_w; ++dx) {
            const int sx = dx * 2;
            const int x_m2 = clamp_int(sx - 2, 0, src.width - 1);
            const int x_m1 = clamp_int(sx - 1, 0, src.width - 1);
            const int x_0  = clamp_int(sx,     0, src.width - 1);
            const int x_p1 = clamp_int(sx + 1, 0, src.width - 1);
            const int x_p2 = clamp_int(sx + 2, 0, src.width - 1);
            dst_row[dx] = static_cast<uint16_t>(
                row[x_m2] + 4 * row[x_m1] + 6 * row[x_0] + 4 * row[x_p1] + row[x_p2]
            );
        }
    }

    GrayImageU8 dst;
    dst.width = dst_w;
    dst.height = dst_h;
    dst.data.resize(static_cast<size_t>(dst_w) * dst_h);

    // Vertical pass with decimation
    for (int dy = 0; dy < dst_h; ++dy) {
        const int sy = dy * 2;
        const int y_m2 = clamp_int(sy - 2, 0, src.height - 1);
        const int y_m1 = clamp_int(sy - 1, 0, src.height - 1);
        const int y_0  = clamp_int(sy,     0, src.height - 1);
        const int y_p1 = clamp_int(sy + 1, 0, src.height - 1);
        const int y_p2 = clamp_int(sy + 2, 0, src.height - 1);

        const uint16_t* r_m2 = horiz.data() + static_cast<size_t>(y_m2) * dst_w;
        const uint16_t* r_m1 = horiz.data() + static_cast<size_t>(y_m1) * dst_w;
        const uint16_t* r_0  = horiz.data() + static_cast<size_t>(y_0)  * dst_w;
        const uint16_t* r_p1 = horiz.data() + static_cast<size_t>(y_p1) * dst_w;
        const uint16_t* r_p2 = horiz.data() + static_cast<size_t>(y_p2) * dst_w;
        uint8_t* out_row = dst.data.data() + static_cast<size_t>(dy) * dst_w;

        for (int dx = 0; dx < dst_w; ++dx) {
            const uint32_t sum =
                static_cast<uint32_t>(r_m2[dx]) +
                4u * static_cast<uint32_t>(r_m1[dx]) +
                6u * static_cast<uint32_t>(r_0[dx]) +
                4u * static_cast<uint32_t>(r_p1[dx]) +
                static_cast<uint32_t>(r_p2[dx]);
            out_row[dx] = static_cast<uint8_t>((sum + 128u) >> 8);
        }
    }
    return dst;
}

} // namespace

uint8_t GrayImageU8::at_clamped(int x, int y) const {
    if (width <= 0 || height <= 0 || data.empty()) {
        return 0;
    }
    const int cx = clamp_int(x, 0, width - 1);
    const int cy = clamp_int(y, 0, height - 1);
    return data[static_cast<size_t>(cy) * width + cx];
}

GrayImageU8 bayer_to_luma_half(
    const uint16_t* raw_cfa,
    int raw_width,
    int raw_height,
    uint16_t black_level,
    uint16_t white_level
) {
    GrayImageU8 out;
    out.width = raw_width / 2;
    out.height = raw_height / 2;
    out.data.resize(static_cast<size_t>(out.width) * out.height);

    const double denom = std::max(1.0, static_cast<double>(white_level) - static_cast<double>(black_level));
    const double scale = 255.0 / (4.0 * denom);

    for (int y = 0; y < out.height; ++y) {
        const uint16_t* r0 = raw_cfa + static_cast<size_t>(2 * y) * raw_width;
        const uint16_t* r1 = raw_cfa + static_cast<size_t>(2 * y + 1) * raw_width;
        uint8_t* dst = out.data.data() + static_cast<size_t>(y) * out.width;
        for (int x = 0; x < out.width; ++x) {
            const int x2 = 2 * x;
            const double s0 = std::max(0.0, static_cast<double>(r0[x2]) - black_level);
            const double s1 = std::max(0.0, static_cast<double>(r0[x2 + 1]) - black_level);
            const double s2 = std::max(0.0, static_cast<double>(r1[x2]) - black_level);
            const double s3 = std::max(0.0, static_cast<double>(r1[x2 + 1]) - black_level);
            const double val = (s0 + s1 + s2 + s3) * scale;
            dst[x] = static_cast<uint8_t>(std::clamp(std::lround(val), 0L, 255L));
        }
    }
    return out;
}

std::vector<GrayImageU8> build_gaussian_pyramid(const GrayImageU8& base, int num_levels) {
    const int levels = std::clamp(num_levels, 1, 6);
    std::vector<GrayImageU8> pyr;
    pyr.reserve(levels);
    pyr.push_back(base);
    for (int l = 1; l < levels; ++l) {
        pyr.push_back(downsample_2x_gaussian(pyr.back()));
    }
    return pyr;
}

uint32_t compute_tile_sad_u8(
    const GrayImageU8& ref,
    const GrayImageU8& target,
    int tile_x,
    int tile_y,
    int tile_size,
    int u,
    int v
) {
    const bool interior_ref =
        (tile_x >= 0) && (tile_y >= 0) &&
        (tile_x + tile_size <= ref.width) && (tile_y + tile_size <= ref.height);
    const int tx = tile_x + u;
    const int ty = tile_y + v;
    const bool interior_tgt =
        (tx >= 0) && (ty >= 0) &&
        (tx + tile_size <= target.width) && (ty + tile_size <= target.height);

    if (interior_ref && interior_tgt) {
#if EMBERFROST_USE_NEON
        if (tile_size == 16 || tile_size == 32) {
            uint32x4_t acc32 = vdupq_n_u32(0);
            for (int row = 0; row < tile_size; ++row) {
                const uint8_t* p_ref = ref.data.data() + static_cast<size_t>(tile_y + row) * ref.width + tile_x;
                const uint8_t* p_tgt = target.data.data() + static_cast<size_t>(ty + row) * target.width + tx;
                for (int col = 0; col < tile_size; col += 16) {
                    const uint8x16_t a = vld1q_u8(p_ref + col);
                    const uint8x16_t b = vld1q_u8(p_tgt + col);
                    const uint8x16_t diff = vabdq_u8(a, b);
                    const uint16x8_t sum16 = vpaddlq_u8(diff);
                    acc32 = vpadalq_u16(acc32, sum16);
                }
            }
            return vaddvq_u32(acc32);
        }
#endif
        uint32_t sad = 0;
        for (int row = 0; row < tile_size; ++row) {
            const uint8_t* p_ref = ref.data.data() + static_cast<size_t>(tile_y + row) * ref.width + tile_x;
            const uint8_t* p_tgt = target.data.data() + static_cast<size_t>(ty + row) * target.width + tx;
            for (int col = 0; col < tile_size; ++col) {
                const int d = static_cast<int>(p_ref[col]) - static_cast<int>(p_tgt[col]);
                sad += static_cast<uint32_t>(d < 0 ? -d : d);
            }
        }
        return sad;
    }

    // Border-clamped fallback
    uint32_t sad = 0;
    for (int row = 0; row < tile_size; ++row) {
        for (int col = 0; col < tile_size; ++col) {
            const int a = ref.at_clamped(tile_x + col, tile_y + row);
            const int b = target.at_clamped(tx + col, ty + row);
            const int d = a - b;
            sad += static_cast<uint32_t>(d < 0 ? -d : d);
        }
    }
    return sad;
}

TileFlowGrid align_tile_pyramid(
    const GrayImageU8& ref_luma,
    const GrayImageU8& target_luma,
    const AlignmentConfig& config,
    const RollingShutterStripField* gyro_seed
) {
    const int tile_size = (config.tile_size == 32) ? 32 : 16;
    const int step = tile_size / 2;
    const int radius = std::clamp(config.search_radius, 1, 8);
    const int levels = std::clamp(config.num_levels, 1, 4);

    const auto pyr_ref = build_gaussian_pyramid(ref_luma, levels);
    const auto pyr_tgt = build_gaussian_pyramid(target_luma, levels);

    TileFlowGrid prev_grid;
    bool has_prev = false;

    for (int l = levels - 1; l >= 0; --l) {
        const auto& r_img = pyr_ref[l];
        const auto& t_img = pyr_tgt[l];
        const double level_scale = static_cast<double>(1 << l);

        TileFlowGrid cur_grid;
        cur_grid.image_width = r_img.width;
        cur_grid.image_height = r_img.height;
        cur_grid.tile_size = tile_size;
        cur_grid.step = step;
        cur_grid.grid_w = std::max(1, (r_img.width - tile_size + step - 1) / step + 1);
        cur_grid.grid_h = std::max(1, (r_img.height - tile_size + step - 1) / step + 1);
        cur_grid.u.resize(static_cast<size_t>(cur_grid.grid_w) * cur_grid.grid_h, 0.0f);
        cur_grid.v.resize(static_cast<size_t>(cur_grid.grid_w) * cur_grid.grid_h, 0.0f);

        for (int gy = 0; gy < cur_grid.grid_h; ++gy) {
            const int tile_y = std::min(gy * step, std::max(0, r_img.height - tile_size));
            const double center_y = static_cast<double>(tile_y) + 0.5 * tile_size;

            for (int gx = 0; gx < cur_grid.grid_w; ++gx) {
                const int tile_x = std::min(gx * step, std::max(0, r_img.width - tile_size));
                const double center_x = static_cast<double>(tile_x) + 0.5 * tile_size;

                double u_seed = 0.0;
                double v_seed = 0.0;
                if (has_prev) {
                    const Vec2 coarse = prev_grid.sample_flow(center_x * 0.5, center_y * 0.5);
                    u_seed = coarse.x * 2.0;
                    v_seed = coarse.y * 2.0;
                } else if (gyro_seed != nullptr) {
                    const Vec2 init = gyro_seed->initial_offset(center_x * level_scale, center_y * level_scale);
                    u_seed = init.x / level_scale;
                    v_seed = init.y / level_scale;
                }

                const int u_center = static_cast<int>(std::lround(u_seed));
                const int v_center = static_cast<int>(std::lround(v_seed));

                const int span = 2 * radius + 1;
                std::vector<uint32_t> costs(static_cast<size_t>(span) * span, std::numeric_limits<uint32_t>::max());

                uint32_t best_cost = std::numeric_limits<uint32_t>::max();
                int best_du = 0;
                int best_dv = 0;

                for (int dv = -radius; dv <= radius; ++dv) {
                    for (int du = -radius; du <= radius; ++du) {
                        const uint32_t c = compute_tile_sad_u8(
                            r_img, t_img, tile_x, tile_y, tile_size, u_center + du, v_center + dv
                        );
                        costs[static_cast<size_t>(dv + radius) * span + (du + radius)] = c;
                        if (c < best_cost) {
                            best_cost = c;
                            best_du = du;
                            best_dv = dv;
                        }
                    }
                }

                double u_final = static_cast<double>(u_center + best_du);
                double v_final = static_cast<double>(v_center + best_dv);

                // Finest level: 2D parabolic sub-pixel refinement around integer min (u0, v0)
                if (l == 0) {
                    const int u0 = u_center + best_du;
                    const int v0 = v_center + best_dv;

                    auto cost_at = [&](int du, int dv) -> double {
                        if (du >= -radius && du <= radius && dv >= -radius && dv <= radius) {
                            return static_cast<double>(
                                costs[static_cast<size_t>(dv + radius) * span + (du + radius)]
                            );
                        }
                        return static_cast<double>(
                            compute_tile_sad_u8(r_img, t_img, tile_x, tile_y, tile_size, u_center + du, v_center + dv)
                        );
                    };

                    const double d_c  = cost_at(best_du, best_dv);
                    const double d_um = cost_at(best_du - 1, best_dv);
                    const double d_up = cost_at(best_du + 1, best_dv);
                    const double d_vm = cost_at(best_du, best_dv - 1);
                    const double d_vp = cost_at(best_du, best_dv + 1);

                    const double denom_u = d_um - 2.0 * d_c + d_up;
                    const double du_sub = 0.5 * (d_um - d_up) / std::max(denom_u, 1e-6);

                    const double denom_v = d_vm - 2.0 * d_c + d_vp;
                    const double dv_sub = 0.5 * (d_vm - d_vp) / std::max(denom_v, 1e-6);

                    u_final = static_cast<double>(u0) + std::clamp(du_sub, -0.5, 0.5);
                    v_final = static_cast<double>(v0) + std::clamp(dv_sub, -0.5, 0.5);
                }

                const size_t idx = static_cast<size_t>(gy) * cur_grid.grid_w + gx;
                cur_grid.u[idx] = static_cast<float>(u_final);
                cur_grid.v[idx] = static_cast<float>(v_final);
            }
        }

        prev_grid = std::move(cur_grid);
        has_prev = true;
    }

    return prev_grid;
}

Vec2 TileFlowGrid::sample_flow(double x, double y) const {
    if (grid_w <= 0 || grid_h <= 0 || u.empty()) {
        return Vec2{0.0, 0.0};
    }

    // Tile centers lie at (gx * step + tile_size/2, gy * step + tile_size/2).
    // With 50% overlap (step = tile_size / 2), each pixel is covered by up to 4 overlapping tiles,
    // weighted by a separable raised-cosine window.
    const double half_t = 0.5 * static_cast<double>(tile_size);
    const double fx = (x - half_t) / static_cast<double>(step);
    const double fy = (y - half_t) / static_cast<double>(step);

    const int gx0 = clamp_int(static_cast<int>(std::floor(fx)), 0, grid_w - 1);
    const int gy0 = clamp_int(static_cast<int>(std::floor(fy)), 0, grid_h - 1);
    const int gx1 = clamp_int(gx0 + 1, 0, grid_w - 1);
    const int gy1 = clamp_int(gy0 + 1, 0, grid_h - 1);

    const double tx = std::clamp(fx - static_cast<double>(gx0), 0.0, 1.0);
    const double ty = std::clamp(fy - static_cast<double>(gy0), 0.0, 1.0);

    // Raised-cosine interpolation weights: 0.5 * (1 + cos(pi * t)) sums to 1 across overlapping tiles
    const double wx1 = 0.5 * (1.0 - std::cos(kPi * tx));
    const double wx0 = 1.0 - wx1;
    const double wy1 = 0.5 * (1.0 - std::cos(kPi * ty));
    const double wy0 = 1.0 - wy1;

    const size_t i00 = static_cast<size_t>(gy0) * grid_w + gx0;
    const size_t i10 = static_cast<size_t>(gy0) * grid_w + gx1;
    const size_t i01 = static_cast<size_t>(gy1) * grid_w + gx0;
    const size_t i11 = static_cast<size_t>(gy1) * grid_w + gx1;

    const double w00 = wx0 * wy0;
    const double w10 = wx1 * wy0;
    const double w01 = wx0 * wy1;
    const double w11 = wx1 * wy1;

    return Vec2{
        w00 * u[i00] + w10 * u[i10] + w01 * u[i01] + w11 * u[i11],
        w00 * v[i00] + w10 * v[i10] + w01 * v[i01] + w11 * v[i11]
    };
}

} // namespace emberfrost
