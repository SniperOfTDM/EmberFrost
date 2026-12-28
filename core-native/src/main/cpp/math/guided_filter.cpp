#include "math/guided_filter.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

std::vector<float> box_filter_mean(
    const float* src,
    int width,
    int height,
    int radius
) {
    const size_t n = static_cast<size_t>(width) * height;
    std::vector<float> out(n, 0.0f);
    if (src == nullptr || width <= 0 || height <= 0) {
        return out;
    }
    const int r = std::max(0, radius);
    if (r == 0) {
        std::copy(src, src + n, out.begin());
        return out;
    }

    std::vector<float> horiz(n, 0.0f);
    const float inv_win = 1.0f / static_cast<float>(2 * r + 1);

    // Horizontal pass using running sum
    for (int y = 0; y < height; ++y) {
        const float* row = src + static_cast<size_t>(y) * width;
        float* dst = horiz.data() + static_cast<size_t>(y) * width;

        double acc = 0.0;
        for (int dx = -r; dx <= r; ++dx) {
            acc += row[std::clamp(dx, 0, width - 1)];
        }
        dst[0] = static_cast<float>(acc * inv_win);

        for (int x = 1; x < width; ++x) {
            const int x_add = std::clamp(x + r, 0, width - 1);
            const int x_rem = std::clamp(x - r - 1, 0, width - 1);
            acc += static_cast<double>(row[x_add]) - static_cast<double>(row[x_rem]);
            dst[x] = static_cast<float>(acc * inv_win);
        }
    }

    // Vertical pass using running sum
    for (int x = 0; x < width; ++x) {
        double acc = 0.0;
        for (int dy = -r; dy <= r; ++dy) {
            acc += horiz[static_cast<size_t>(std::clamp(dy, 0, height - 1)) * width + x];
        }
        out[x] = static_cast<float>(acc * inv_win);

        for (int y = 1; y < height; ++y) {
            const int y_add = std::clamp(y + r, 0, height - 1);
            const int y_rem = std::clamp(y - r - 1, 0, height - 1);
            acc += static_cast<double>(horiz[static_cast<size_t>(y_add) * width + x])
                 - static_cast<double>(horiz[static_cast<size_t>(y_rem) * width + x]);
            out[static_cast<size_t>(y) * width + x] = static_cast<float>(acc * inv_win);
        }
    }

    return out;
}

namespace {

std::vector<float> bilinear_upsample(
    const float* src, int sw, int sh, int dw, int dh
) {
    std::vector<float> dst(static_cast<size_t>(dw) * dh, 0.0f);
    if (sw == dw && sh == dh) {
        std::copy(src, src + static_cast<size_t>(sw) * sh, dst.begin());
        return dst;
    }
    const float scale_x = (dw > 1) ? (static_cast<float>(sw - 1) / static_cast<float>(dw - 1)) : 0.0f;
    const float scale_y = (dh > 1) ? (static_cast<float>(sh - 1) / static_cast<float>(dh - 1)) : 0.0f;

    for (int y = 0; y < dh; ++y) {
        const float fy = y * scale_y;
        const int y0 = static_cast<int>(std::floor(fy));
        const int y1 = std::min(y0 + 1, sh - 1);
        const float ty = fy - y0;

        for (int x = 0; x < dw; ++x) {
            const float fx = x * scale_x;
            const int x0 = static_cast<int>(std::floor(fx));
            const int x1 = std::min(x0 + 1, sw - 1);
            const float tx = fx - x0;

            const float v00 = src[static_cast<size_t>(y0) * sw + x0];
            const float v10 = src[static_cast<size_t>(y0) * sw + x1];
            const float v01 = src[static_cast<size_t>(y1) * sw + x0];
            const float v11 = src[static_cast<size_t>(y1) * sw + x1];

            const float top = v00 + tx * (v10 - v00);
            const float bot = v01 + tx * (v11 - v01);
            dst[static_cast<size_t>(y) * dw + x] = top + ty * (bot - top);
        }
    }
    return dst;
}

} // namespace

std::vector<float> guided_filter_refine_mask(
    const float* guide_luma,
    int width,
    int height,
    const float* mask_raw,
    int mask_w,
    int mask_h,
    int radius,
    float eps
) {
    const size_t n = static_cast<size_t>(width) * height;
    if (guide_luma == nullptr || mask_raw == nullptr || width <= 0 || height <= 0 || mask_w <= 0 || mask_h <= 0) {
        return std::vector<float>(n, 0.0f);
    }

    const std::vector<float> m_up = bilinear_upsample(mask_raw, mask_w, mask_h, width, height);

    std::vector<float> y_sq(n);
    std::vector<float> ym(n);
    for (size_t i = 0; i < n; ++i) {
        const float y = guide_luma[i];
        y_sq[i] = y * y;
        ym[i] = y * m_up[i];
    }

    const std::vector<float> mean_y  = box_filter_mean(guide_luma, width, height, radius);
    const std::vector<float> mean_m  = box_filter_mean(m_up.data(), width, height, radius);
    const std::vector<float> mean_yy = box_filter_mean(y_sq.data(), width, height, radius);
    const std::vector<float> mean_ym = box_filter_mean(ym.data(), width, height, radius);

    std::vector<float> a_k(n);
    std::vector<float> b_k(n);
    const float safe_eps = std::max(eps, 1e-7f);

    for (size_t i = 0; i < n; ++i) {
        const float var_y = std::max(0.0f, mean_yy[i] - mean_y[i] * mean_y[i]);
        const float cov_ym = mean_ym[i] - mean_y[i] * mean_m[i];
        const float a = cov_ym / (var_y + safe_eps);
        a_k[i] = a;
        b_k[i] = mean_m[i] - a * mean_y[i];
    }

    const std::vector<float> mean_a = box_filter_mean(a_k.data(), width, height, radius);
    const std::vector<float> mean_b = box_filter_mean(b_k.data(), width, height, radius);

    std::vector<float> refined(n);
    for (size_t i = 0; i < n; ++i) {
        refined[i] = std::clamp(mean_a[i] * guide_luma[i] + mean_b[i], 0.0f, 1.0f);
    }
    return refined;
}

} // namespace emberfrost
