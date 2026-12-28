#include "nature/focus_stack.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace emberfrost {

namespace {

inline int clamp_i(int v, int lo, int hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

std::vector<float> rgb_to_luma(const float* rgb, int w, int h) {
    const size_t n = static_cast<size_t>(w) * h;
    std::vector<float> y(n);
    for (size_t i = 0; i < n; ++i) {
        y[i] = 0.2126f * rgb[i * 3 + 0] + 0.7152f * rgb[i * 3 + 1] + 0.0722f * rgb[i * 3 + 2];
    }
    return y;
}

float sample_bilinear_1ch(const float* img, int w, int h, double x, double y) {
    const double cx = std::clamp(x, 0.0, static_cast<double>(w - 1));
    const double cy = std::clamp(y, 0.0, static_cast<double>(h - 1));
    const int x0 = static_cast<int>(std::floor(cx));
    const int y0 = static_cast<int>(std::floor(cy));
    const int x1 = std::min(x0 + 1, w - 1);
    const int y1 = std::min(y0 + 1, h - 1);
    const double tx = cx - x0;
    const double ty = cy - y0;

    const double v00 = img[static_cast<size_t>(y0) * w + x0];
    const double v10 = img[static_cast<size_t>(y0) * w + x1];
    const double v01 = img[static_cast<size_t>(y1) * w + x0];
    const double v11 = img[static_cast<size_t>(y1) * w + x1];
    return static_cast<float>((v00 + tx * (v10 - v00)) * (1.0 - ty) + (v01 + tx * (v11 - v01)) * ty);
}

std::vector<float> warp_rgb_similarity(
    const float* src_rgb,
    int w,
    int h,
    const Similarity4Dof& sim
) {
    std::vector<float> out(static_cast<size_t>(w) * h * 3, 0.0f);
    const double cx = 0.5 * static_cast<double>(w - 1);
    const double cy = 0.5 * static_cast<double>(h - 1);
    const double cos_t = std::cos(sim.theta_rad);
    const double sin_t = std::sin(sim.theta_rad);
    const double s = sim.scale;

    for (int y = 0; y < h; ++y) {
        const double dy = static_cast<double>(y) - cy;
        for (int x = 0; x < w; ++x) {
            const double dx = static_cast<double>(x) - cx;
            const double sx = cx + s * (cos_t * dx - sin_t * dy) + sim.tx;
            const double sy = cy + s * (sin_t * dx + cos_t * dy) + sim.ty;

            const double clx = std::clamp(sx, 0.0, static_cast<double>(w - 1));
            const double cly = std::clamp(sy, 0.0, static_cast<double>(h - 1));
            const int x0 = static_cast<int>(std::floor(clx));
            const int y0 = static_cast<int>(std::floor(cly));
            const int x1 = std::min(x0 + 1, w - 1);
            const int y1 = std::min(y0 + 1, h - 1);
            const float tx = static_cast<float>(clx - x0);
            const float ty = static_cast<float>(cly - y0);

            const size_t dst_i = (static_cast<size_t>(y) * w + x) * 3;
            const size_t i00 = (static_cast<size_t>(y0) * w + x0) * 3;
            const size_t i10 = (static_cast<size_t>(y0) * w + x1) * 3;
            const size_t i01 = (static_cast<size_t>(y1) * w + x0) * 3;
            const size_t i11 = (static_cast<size_t>(y1) * w + x1) * 3;

            for (int c = 0; c < 3; ++c) {
                const float top = src_rgb[i00 + c] + tx * (src_rgb[i10 + c] - src_rgb[i00 + c]);
                const float bot = src_rgb[i01 + c] + tx * (src_rgb[i11 + c] - src_rgb[i01 + c]);
                out[dst_i + c] = top + ty * (bot - top);
            }
        }
    }
    return out;
}

struct ImageF32 {
    int w = 0;
    int h = 0;
    int ch = 1;
    std::vector<float> data;
};

// 5-tap separable Gaussian [1, 4, 6, 4, 1]/16 + 2x decimation
ImageF32 pyr_down(const ImageF32& src) {
    const int dw = std::max(1, (src.w + 1) / 2);
    const int dh = std::max(1, (src.h + 1) / 2);
    const int ch = src.ch;
    constexpr float k[5] = {0.0625f, 0.25f, 0.375f, 0.25f, 0.0625f};

    std::vector<float> horiz(static_cast<size_t>(dw) * src.h * ch, 0.0f);
    for (int y = 0; y < src.h; ++y) {
        for (int dx = 0; dx < dw; ++dx) {
            const int sx = dx * 2;
            const size_t dst_i = (static_cast<size_t>(y) * dw + dx) * ch;
            for (int t = -2; t <= 2; ++t) {
                const int cx = clamp_i(sx + t, 0, src.w - 1);
                const size_t src_i = (static_cast<size_t>(y) * src.w + cx) * ch;
                const float wt = k[t + 2];
                for (int c = 0; c < ch; ++c) {
                    horiz[dst_i + c] += wt * src.data[src_i + c];
                }
            }
        }
    }

    ImageF32 dst{dw, dh, ch, std::vector<float>(static_cast<size_t>(dw) * dh * ch, 0.0f)};
    for (int dy = 0; dy < dh; ++dy) {
        const int sy = dy * 2;
        for (int dx = 0; dx < dw; ++dx) {
            const size_t dst_i = (static_cast<size_t>(dy) * dw + dx) * ch;
            for (int t = -2; t <= 2; ++t) {
                const int cy = clamp_i(sy + t, 0, src.h - 1);
                const size_t src_i = (static_cast<size_t>(cy) * dw + dx) * ch;
                const float wt = k[t + 2];
                for (int c = 0; c < ch; ++c) {
                    dst.data[dst_i + c] += wt * horiz[src_i + c];
                }
            }
        }
    }
    return dst;
}

ImageF32 pyr_up(const ImageF32& src, int target_w, int target_h) {
    ImageF32 dst{target_w, target_h, src.ch, std::vector<float>(static_cast<size_t>(target_w) * target_h * src.ch, 0.0f)};
    const float sx = (target_w > 1) ? (static_cast<float>(src.w - 1) / static_cast<float>(target_w - 1)) : 0.0f;
    const float sy = (target_h > 1) ? (static_cast<float>(src.h - 1) / static_cast<float>(target_h - 1)) : 0.0f;

    for (int y = 0; y < target_h; ++y) {
        const float fy = y * sy;
        const int y0 = static_cast<int>(std::floor(fy));
        const int y1 = std::min(y0 + 1, src.h - 1);
        const float ty = fy - y0;

        for (int x = 0; x < target_w; ++x) {
            const float fx = x * sx;
            const int x0 = static_cast<int>(std::floor(fx));
            const int x1 = std::min(x0 + 1, src.w - 1);
            const float tx = fx - x0;

            const size_t di = (static_cast<size_t>(y) * target_w + x) * src.ch;
            const size_t i00 = (static_cast<size_t>(y0) * src.w + x0) * src.ch;
            const size_t i10 = (static_cast<size_t>(y0) * src.w + x1) * src.ch;
            const size_t i01 = (static_cast<size_t>(y1) * src.w + x0) * src.ch;
            const size_t i11 = (static_cast<size_t>(y1) * src.w + x1) * src.ch;

            for (int c = 0; c < src.ch; ++c) {
                const float top = src.data[i00 + c] + tx * (src.data[i10 + c] - src.data[i00 + c]);
                const float bot = src.data[i01 + c] + tx * (src.data[i11 + c] - src.data[i01 + c]);
                dst.data[di + c] = top + ty * (bot - top);
            }
        }
    }
    return dst;
}

} // namespace

Similarity4Dof estimate_focus_breathing_4dof(
    const float* ref_luma,
    const float* mov_luma,
    int width,
    int height
) {
    Similarity4Dof best;
    if (ref_luma == nullptr || mov_luma == nullptr || width < 8 || height < 8) {
        return best;
    }

    const double cx = 0.5 * static_cast<double>(width - 1);
    const double cy = 0.5 * static_cast<double>(height - 1);
    const int stride = std::max(1, std::min(width, height) / 32);

    auto eval_cost = [&](const Similarity4Dof& cand) -> double {
        const double cos_t = std::cos(cand.theta_rad);
        const double sin_t = std::sin(cand.theta_rad);
        double err = 0.0;
        int count = 0;
        for (int y = 4; y < height - 4; y += stride) {
            const double dy = static_cast<double>(y) - cy;
            for (int x = 4; x < width - 4; x += stride) {
                const double dx = static_cast<double>(x) - cx;
                const double sx = cx + cand.scale * (cos_t * dx - sin_t * dy) + cand.tx;
                const double sy = cy + cand.scale * (sin_t * dx + cos_t * dy) + cand.ty;
                const float r_val = ref_luma[static_cast<size_t>(y) * width + x];
                const float m_val = sample_bilinear_1ch(mov_luma, width, height, sx, sy);
                err += std::abs(static_cast<double>(r_val) - static_cast<double>(m_val));
                ++count;
            }
        }
        return (count > 0) ? (err / count) : 1e9;
    };

    // Coarse-to-fine coordinate pattern search for (tx, ty, theta, scale)
    double best_cost = eval_cost(best);
    double step_t = 4.0;
    double step_theta = 0.02; // ~1.15 deg
    double step_scale = 0.02; // 2% focus breathing

    for (int iter = 0; iter < 5; ++iter) {
        bool improved = true;
        while (improved) {
            improved = false;
            auto try_delta = [&](double dtx, double dty, double dth, double ds) {
                Similarity4Dof cand{
                    best.tx + dtx,
                    best.ty + dty,
                    best.theta_rad + dth,
                    std::clamp(best.scale + ds, 0.85, 1.15)
                };
                const double c = eval_cost(cand);
                if (c + 1e-7 < best_cost) {
                    best_cost = c;
                    best = cand;
                    improved = true;
                }
            };
            try_delta(+step_t, 0, 0, 0);
            try_delta(-step_t, 0, 0, 0);
            try_delta(0, +step_t, 0, 0);
            try_delta(0, -step_t, 0, 0);
            try_delta(0, 0, +step_theta, 0);
            try_delta(0, 0, -step_theta, 0);
            try_delta(0, 0, 0, +step_scale);
            try_delta(0, 0, 0, -step_scale);
        }
        step_t *= 0.5;
        step_theta *= 0.5;
        step_scale *= 0.5;
    }

    return best;
}

std::vector<float> compute_sml_sharpness_map(
    const float* luma,
    int width,
    int height
) {
    const size_t n = static_cast<size_t>(width) * height;
    std::vector<float> ml(n, 0.0f);
    if (luma == nullptr || width <= 0 || height <= 0) {
        return ml;
    }

    auto at = [&](int x, int y) -> float {
        return luma[static_cast<size_t>(clamp_i(y, 0, height - 1)) * width + clamp_i(x, 0, width - 1)];
    };

    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const float c = at(x, y);
            const float ml_x = std::abs(2.0f * c - at(x - 1, y) - at(x + 1, y));
            const float ml_y = std::abs(2.0f * c - at(x, y - 1) - at(x, y + 1));
            ml[static_cast<size_t>(y) * width + x] = ml_x + ml_y;
        }
    }

    // Sum over 5x5 window: SML_k(x, y) = sum_{(u,v) in 5x5} ML_k(x+u, y+v)
    std::vector<float> sml(n, 0.0f);
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            float sum = 0.0f;
            for (int dy = -2; dy <= 2; ++dy) {
                const int cy = clamp_i(y + dy, 0, height - 1);
                for (int dx = -2; dx <= 2; ++dx) {
                    const int cx = clamp_i(x + dx, 0, width - 1);
                    sum += ml[static_cast<size_t>(cy) * width + cx];
                }
            }
            sml[static_cast<size_t>(y) * width + x] = sum;
        }
    }
    return sml;
}

std::vector<float> fuse_focus_stack_laplacian(
    const std::vector<const float*>& rgb_frames,
    const FocusStackConfig& config
) {
    const int w = config.width;
    const int h = config.height;
    const size_t n = static_cast<size_t>(std::max(0, w)) * std::max(0, h);
    if (rgb_frames.empty() || n == 0) {
        return {};
    }

    // Graceful 1-frame fallback
    if (rgb_frames.size() == 1) {
        return std::vector<float>(rgb_frames[0], rgb_frames[0] + n * 3);
    }

    const int k_count = static_cast<int>(rgb_frames.size());
    const int ref_idx = k_count / 2;
    const std::vector<float> ref_luma = rgb_to_luma(rgb_frames[ref_idx], w, h);

    // 1. Align all frames to middle focus frame with 4-DOF focus-breathing correction
    std::vector<std::vector<float>> aligned(k_count);
    std::vector<std::vector<float>> smls(k_count);

    for (int k = 0; k < k_count; ++k) {
        if (k == ref_idx || !config.compensate_breathing) {
            aligned[k].assign(rgb_frames[k], rgb_frames[k] + n * 3);
        } else {
            const auto mov_luma = rgb_to_luma(rgb_frames[k], w, h);
            const Similarity4Dof sim = estimate_focus_breathing_4dof(ref_luma.data(), mov_luma.data(), w, h);
            aligned[k] = warp_rgb_similarity(rgb_frames[k], w, h, sim);
        }
        const auto aligned_luma = rgb_to_luma(aligned[k].data(), w, h);
        smls[k] = compute_sml_sharpness_map(aligned_luma.data(), w, h);
    }

    // 2. Softmax focus weights W_k(x, y) = softmax_k(beta_f * SML_k(x, y))
    std::vector<std::vector<float>> weights(k_count, std::vector<float>(n, 0.0f));
    const float beta = config.beta_f;
    for (size_t i = 0; i < n; ++i) {
        float max_v = -std::numeric_limits<float>::max();
        for (int k = 0; k < k_count; ++k) {
            max_v = std::max(max_v, beta * smls[k][i]);
        }
        double sum_exp = 0.0;
        for (int k = 0; k < k_count; ++k) {
            const double e = std::exp(static_cast<double>(beta * smls[k][i] - max_v));
            weights[k][i] = static_cast<float>(e);
            sum_exp += e;
        }
        const float inv_sum = (sum_exp > 1e-12) ? static_cast<float>(1.0 / sum_exp) : (1.0f / k_count);
        for (int k = 0; k < k_count; ++k) {
            weights[k][i] *= inv_sum;
        }
    }

    // 3. Determine valid pyramid depth for image size
    int levels = std::clamp(config.pyramid_levels, 1, 6);
    int min_dim = std::min(w, h);
    while (levels > 1 && (min_dim >> (levels - 1)) < 2) {
        --levels;
    }

    // Build fused Laplacian pyramid L_out[0..levels-1]
    std::vector<ImageF32> fused_lap(levels);
    for (int k = 0; k < k_count; ++k) {
        std::vector<ImageF32> g_img(levels);
        std::vector<ImageF32> g_w(levels);
        g_img[0] = ImageF32{w, h, 3, aligned[k]};
        g_w[0]   = ImageF32{w, h, 1, weights[k]};
        for (int l = 1; l < levels; ++l) {
            g_img[l] = pyr_down(g_img[l - 1]);
            g_w[l]   = pyr_down(g_w[l - 1]);
        }

        for (int l = 0; l < levels; ++l) {
            ImageF32 lap_l;
            if (l == levels - 1) {
                lap_l = g_img[l];
            } else {
                const ImageF32 up = pyr_up(g_img[l + 1], g_img[l].w, g_img[l].h);
                lap_l = g_img[l];
                for (size_t idx = 0; idx < lap_l.data.size(); ++idx) {
                    lap_l.data[idx] -= up.data[idx];
                }
            }

            if (k == 0) {
                fused_lap[l] = ImageF32{
                    lap_l.w, lap_l.h, 3,
                    std::vector<float>(lap_l.data.size(), 0.0f)
                };
            }
            const size_t px_n = static_cast<size_t>(lap_l.w) * lap_l.h;
            for (size_t p = 0; p < px_n; ++p) {
                const float wk = g_w[l].data[p];
                fused_lap[l].data[p * 3 + 0] += wk * lap_l.data[p * 3 + 0];
                fused_lap[l].data[p * 3 + 1] += wk * lap_l.data[p * 3 + 1];
                fused_lap[l].data[p * 3 + 2] += wk * lap_l.data[p * 3 + 2];
            }
        }
    }

    // 4. Collapse fused Laplacian pyramid from coarsest to finest level
    ImageF32 recon = fused_lap[levels - 1];
    for (int l = levels - 2; l >= 0; --l) {
        const ImageF32 up = pyr_up(recon, fused_lap[l].w, fused_lap[l].h);
        recon = fused_lap[l];
        for (size_t idx = 0; idx < recon.data.size(); ++idx) {
            recon.data[idx] += up.data[idx];
        }
    }

    for (float& v : recon.data) {
        v = std::max(0.0f, v);
    }
    return recon.data;
}

} // namespace emberfrost
