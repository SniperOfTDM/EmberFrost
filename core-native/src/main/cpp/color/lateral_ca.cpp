#include "color/lateral_ca.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

namespace {

inline float sample_channel_bilinear(
    const float* rgb,
    int w,
    int h,
    int ch,
    float x,
    float y
) {
    const float cx = std::clamp(x, 0.0f, static_cast<float>(w - 1));
    const float cy = std::clamp(y, 0.0f, static_cast<float>(h - 1));
    const int x0 = static_cast<int>(std::floor(cx));
    const int y0 = static_cast<int>(std::floor(cy));
    const int x1 = std::min(x0 + 1, w - 1);
    const int y1 = std::min(y0 + 1, h - 1);
    const float tx = cx - static_cast<float>(x0);
    const float ty = cy - static_cast<float>(y0);

    const float v00 = rgb[(static_cast<size_t>(y0) * w + x0) * 3 + ch];
    const float v10 = rgb[(static_cast<size_t>(y0) * w + x1) * 3 + ch];
    const float v01 = rgb[(static_cast<size_t>(y1) * w + x0) * 3 + ch];
    const float v11 = rgb[(static_cast<size_t>(y1) * w + x1) * 3 + ch];

    const float top = v00 + tx * (v10 - v00);
    const float bot = v01 + tx * (v11 - v01);
    return top + ty * (bot - top);
}

} // namespace

std::vector<float> correct_lateral_chromatic_aberration(
    const float* linear_rgb,
    const LateralCaConfig& config
) {
    const int w = config.width;
    const int h = config.height;
    const size_t n = static_cast<size_t>(std::max(0, w)) * std::max(0, h);
    std::vector<float> out(n * 3, 0.0f);
    if (linear_rgb == nullptr || n == 0) {
        return out;
    }

    const bool trivial =
        std::abs(config.red_k1) < 1e-7f && std::abs(config.red_k2) < 1e-7f &&
        std::abs(config.blue_k1) < 1e-7f && std::abs(config.blue_k2) < 1e-7f;
    if (trivial) {
        std::copy(linear_rgb, linear_rgb + n * 3, out.begin());
        return out;
    }

    const float cx = config.center_x_norm * static_cast<float>(w - 1);
    const float cy = config.center_y_norm * static_cast<float>(h - 1);
    const float max_r = std::max(1.0f, std::hypot(std::max(cx, (w - 1) - cx), std::max(cy, (h - 1) - cy)));
    const float inv_max_r2 = 1.0f / (max_r * max_r);

    for (int y = 0; y < h; ++y) {
        const float dy = static_cast<float>(y) - cy;
        for (int x = 0; x < w; ++x) {
            const float dx = static_cast<float>(x) - cx;
            const float r2 = (dx * dx + dy * dy) * inv_max_r2;
            const float r4 = r2 * r2;

            const float scale_r = 1.0f + config.red_k1 * r2 + config.red_k2 * r4;
            const float scale_b = 1.0f + config.blue_k1 * r2 + config.blue_k2 * r4;

            const size_t idx = (static_cast<size_t>(y) * w + x) * 3;
            out[idx + 0] = sample_channel_bilinear(linear_rgb, w, h, 0, cx + dx * scale_r, cy + dy * scale_r);
            out[idx + 1] = linear_rgb[idx + 1]; // Green reference channel untouched
            out[idx + 2] = sample_channel_bilinear(linear_rgb, w, h, 2, cx + dx * scale_b, cy + dy * scale_b);
        }
    }
    return out;
}

} // namespace emberfrost
