#include "nature/virtual_nd.hpp"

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

void sample_rgb_bilinear(const float* rgb, int w, int h, float x, float y, float out[3]) {
    const float cx = std::clamp(x, 0.0f, static_cast<float>(w - 1));
    const float cy = std::clamp(y, 0.0f, static_cast<float>(h - 1));
    const int x0 = static_cast<int>(std::floor(cx));
    const int y0 = static_cast<int>(std::floor(cy));
    const int x1 = std::min(x0 + 1, w - 1);
    const int y1 = std::min(y0 + 1, h - 1);
    const float tx = cx - x0;
    const float ty = cy - y0;

    const size_t i00 = (static_cast<size_t>(y0) * w + x0) * 3;
    const size_t i10 = (static_cast<size_t>(y0) * w + x1) * 3;
    const size_t i01 = (static_cast<size_t>(y1) * w + x0) * 3;
    const size_t i11 = (static_cast<size_t>(y1) * w + x1) * 3;

    for (int c = 0; c < 3; ++c) {
        const float top = rgb[i00 + c] + tx * (rgb[i10 + c] - rgb[i00 + c]);
        const float bot = rgb[i01 + c] + tx * (rgb[i11 + c] - rgb[i01 + c]);
        out[c] = top + ty * (bot - top);
    }
}

// Estimate global shift (u, v) strictly using pixels where M_static > thresh
std::pair<int, int> estimate_static_shift(
    const std::vector<float>& ref_y,
    const std::vector<float>& tgt_y,
    const std::vector<float>& m_static,
    int w,
    int h,
    float thresh,
    int search_radius = 6
) {
    int best_u = 0, best_v = 0;
    double best_sad = std::numeric_limits<double>::max();

    for (int v = -search_radius; v <= search_radius; ++v) {
        for (int u = -search_radius; u <= search_radius; ++u) {
            double sad = 0.0;
            int cnt = 0;
            for (int y = search_radius; y < h - search_radius; y += 2) {
                for (int x = search_radius; x < w - search_radius; x += 2) {
                    const size_t idx = static_cast<size_t>(y) * w + x;
                    if (m_static[idx] > thresh) {
                        const size_t tidx = static_cast<size_t>(y + v) * w + (x + u);
                        sad += std::abs(ref_y[idx] - tgt_y[tidx]);
                        ++cnt;
                    }
                }
            }
            if (cnt > 0 && sad < best_sad) {
                best_sad = sad;
                best_u = u;
                best_v = v;
            }
        }
    }
    return {best_u, best_v};
}

// Local Lucas-Kanade dense optical flow F_{k -> k+1} inside moving region (M_water + M_sky)
void compute_lucas_kanade_flow(
    const std::vector<float>& y0,
    const std::vector<float>& y1,
    const std::vector<float>& m_static,
    int w,
    int h,
    std::vector<float>& flow_u,
    std::vector<float>& flow_v
) {
    const size_t n = static_cast<size_t>(w) * h;
    flow_u.assign(n, 0.0f);
    flow_v.assign(n, 0.0f);

    std::vector<float> ix(n, 0.0f), iy(n, 0.0f), it(n, 0.0f);
    for (int y = 1; y < h - 1; ++y) {
        for (int x = 1; x < w - 1; ++x) {
            const size_t i = static_cast<size_t>(y) * w + x;
            ix[i] = 0.5f * (y0[i + 1] - y0[i - 1]);
            iy[i] = 0.5f * (y0[i + w] - y0[i - w]);
            it[i] = y1[i] - y0[i];
        }
    }

    constexpr float kReg = 1e-4f;
    for (int y = 2; y < h - 2; ++y) {
        for (int x = 2; x < w - 2; ++x) {
            const size_t idx = static_cast<size_t>(y) * w + x;
            if (m_static[idx] >= 0.99f) continue; // Only compute inside water/sky

            float a11 = kReg, a12 = 0.0f, a22 = kReg;
            float b1 = 0.0f, b2 = 0.0f;
            for (int dy = -2; dy <= 2; ++dy) {
                for (int dx = -2; dx <= 2; ++dx) {
                    const size_t ni = static_cast<size_t>(y + dy) * w + (x + dx);
                    const float gx = ix[ni];
                    const float gy = iy[ni];
                    const float gt = it[ni];
                    a11 += gx * gx;
                    a12 += gx * gy;
                    a22 += gy * gy;
                    b1  -= gx * gt;
                    b2  -= gy * gt;
                }
            }
            const float det = a11 * a22 - a12 * a12;
            if (std::abs(det) > 1e-7f) {
                flow_u[idx] = std::clamp((a22 * b1 - a12 * b2) / det, -8.0f, 8.0f);
                flow_v[idx] = std::clamp((-a12 * b1 + a11 * b2) / det, -8.0f, 8.0f);
            }
        }
    }
}

// N3 Peak Splash Freeze wave texture energy: sum M_water * (Sobel_x^2 + Sobel_y^2)
double compute_water_sobel_energy(
    const std::vector<float>& y_img,
    const float* m_water,
    int w,
    int h
) {
    double energy = 0.0;
    for (int y = 1; y < h - 1; ++y) {
        for (int x = 1; x < w - 1; ++x) {
            const size_t idx = static_cast<size_t>(y) * w + x;
            const float mw = m_water[idx];
            if (mw <= 1e-4f) continue;

            const float gx =
                -y_img[idx - w - 1] + y_img[idx - w + 1]
                - 2.0f * y_img[idx - 1] + 2.0f * y_img[idx + 1]
                - y_img[idx + w - 1] + y_img[idx + w + 1];
            const float gy =
                -y_img[idx - w - 1] - 2.0f * y_img[idx - w] - y_img[idx - w + 1]
                + y_img[idx + w - 1] + 2.0f * y_img[idx + w] + y_img[idx + w + 1];

            energy += static_cast<double>(mw) * (static_cast<double>(gx) * gx + static_cast<double>(gy) * gy);
        }
    }
    return energy;
}

} // namespace

VirtualNdResult merge_motion_selective_virtual_nd(
    const std::vector<const float*>& rgb_frames,
    const float* m_water,
    const float* m_sky,
    const VirtualNdConfig& config
) {
    VirtualNdResult result;
    const int w = config.width;
    const int h = config.height;
    const size_t n = static_cast<size_t>(std::max(0, w)) * std::max(0, h);
    if (rgb_frames.empty() || m_water == nullptr || m_sky == nullptr || n == 0) {
        return result;
    }

    const int k_count = static_cast<int>(rgb_frames.size());
    std::vector<float> m_static(n);
    for (size_t i = 0; i < n; ++i) {
        m_static[i] = 1.0f - std::clamp(m_water[i] + m_sky[i], 0.0f, 1.0f);
    }

    // 1. Align all K frames strictly on M_static > static_mask_thresh
    const auto ref_y = rgb_to_luma(rgb_frames[0], w, h);
    std::vector<std::vector<float>> aligned(k_count, std::vector<float>(n * 3, 0.0f));
    std::vector<std::vector<float>> aligned_y(k_count);

    aligned[0].assign(rgb_frames[0], rgb_frames[0] + n * 3);
    aligned_y[0] = ref_y;

    for (int k = 1; k < k_count; ++k) {
        const auto cur_y = rgb_to_luma(rgb_frames[k], w, h);
        const auto [du, dv] = estimate_static_shift(ref_y, cur_y, m_static, w, h, config.static_mask_thresh);
        for (int y = 0; y < h; ++y) {
            const int sy = clamp_i(y + dv, 0, h - 1);
            for (int x = 0; x < w; ++x) {
                const int sx = clamp_i(x + du, 0, w - 1);
                const size_t di = (static_cast<size_t>(y) * w + x) * 3;
                const size_t si = (static_cast<size_t>(sy) * w + sx) * 3;
                aligned[k][di + 0] = rgb_frames[k][si + 0];
                aligned[k][di + 1] = rgb_frames[k][si + 1];
                aligned[k][di + 2] = rgb_frames[k][si + 2];
            }
        }
        aligned_y[k] = rgb_to_luma(aligned[k].data(), w, h);
    }

    // 2. Compute Peak Splash Freeze energies across all aligned frames
    result.splash_energies.resize(k_count, 0.0);
    int k_peak = 0;
    double best_energy = -1.0;
    for (int k = 0; k < k_count; ++k) {
        const double e = compute_water_sobel_energy(aligned_y[k], m_water, w, h);
        result.splash_energies[k] = e;
        if (e > best_energy) {
            best_energy = e;
            k_peak = k;
        }
    }
    result.peak_splash_frame_index = k_peak;

    // 3. Static-region linear average L_static_merged
    std::vector<float> l_static(n * 3, 0.0f);
    const float inv_k = 1.0f / static_cast<float>(k_count);
    for (int k = 0; k < k_count; ++k) {
        for (size_t i = 0; i < n * 3; ++i) {
            l_static[i] += aligned[k][i] * inv_k;
        }
    }

    // 4. Temporal Optical-Flow Sub-Frame Interpolation inside (M_water + M_sky)
    std::vector<float> l_smooth(n * 3, 0.0f);
    const int m_steps = std::clamp(config.sub_steps, 1, 8);
    if (k_count == 1) {
        l_smooth = aligned[0];
    } else {
        int total_samples = 0;
        std::vector<float> flow_u, flow_v;
        for (int k = 0; k < k_count - 1; ++k) {
            compute_lucas_kanade_flow(aligned_y[k], aligned_y[k + 1], m_static, w, h, flow_u, flow_v);
            for (int m = 0; m < m_steps; ++m) {
                const float tau = static_cast<float>(m) / static_cast<float>(m_steps);
                const float inv_tau = 1.0f - tau;
                for (int y = 0; y < h; ++y) {
                    for (int x = 0; x < w; ++x) {
                        const size_t p = static_cast<size_t>(y) * w + x;
                        const float fx = flow_u[p];
                        const float fy = flow_v[p];
                        float c0[3], c1[3];
                        sample_rgb_bilinear(aligned[k].data(), w, h, x - tau * fx, y - tau * fy, c0);
                        sample_rgb_bilinear(aligned[k + 1].data(), w, h, x + inv_tau * fx, y + inv_tau * fy, c1);
                        l_smooth[p * 3 + 0] += inv_tau * c0[0] + tau * c1[0];
                        l_smooth[p * 3 + 1] += inv_tau * c0[1] + tau * c1[1];
                        l_smooth[p * 3 + 2] += inv_tau * c0[2] + tau * c1[2];
                    }
                }
                ++total_samples;
            }
        }
        const float inv_total = 1.0f / static_cast<float>(std::max(1, total_samples));
        for (float& v : l_smooth) {
            v *= inv_total;
        }
    }

    // 5. Composite: L_nd = M_static * L_static_merged + (1 - M_static) * L_smooth
    //    If peak_splash_freeze is enabled, blend I_{k_peak} into M_water!
    result.linear_rgb.resize(n * 3, 0.0f);
    for (size_t i = 0; i < n; ++i) {
        const float ms = m_static[i];
        const float mw = std::clamp(m_water[i], 0.0f, 1.0f);
        for (int c = 0; c < 3; ++c) {
            float val = ms * l_static[i * 3 + c] + (1.0f - ms) * l_smooth[i * 3 + c];
            if (config.peak_splash_freeze && mw > 0.0f) {
                val = mw * aligned[k_peak][i * 3 + c] + (1.0f - mw) * val;
            }
            result.linear_rgb[i * 3 + c] = val;
        }
    }

    return result;
}

} // namespace emberfrost
