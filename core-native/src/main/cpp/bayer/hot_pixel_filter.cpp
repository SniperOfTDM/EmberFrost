#include "bayer/hot_pixel_filter.hpp"

#include <algorithm>
#include <array>
#include <cmath>

namespace emberfrost {

namespace {

inline int clamp_coord(int v, int lo, int hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

// Computes median and max of 8 same-CFA-channel neighbors at +/-2 pixel stride
inline void same_channel_stats_8(
    const float* img,
    int w,
    int h,
    int x,
    int y,
    float& out_median,
    float& out_max,
    float& out_min
) {
    static constexpr int kOffsets[8][2] = {
        {-2, -2}, {0, -2}, {2, -2},
        {-2,  0},          {2,  0},
        {-2,  2}, {0,  2}, {2,  2}
    };
    std::array<float, 8> nb{};
    for (int i = 0; i < 8; ++i) {
        const int nx = clamp_coord(x + kOffsets[i][0], 0, w - 1);
        const int ny = clamp_coord(y + kOffsets[i][1], 0, h - 1);
        nb[i] = img[static_cast<size_t>(ny) * w + nx];
    }
    std::sort(nb.begin(), nb.end());
    out_min = nb[0];
    out_max = nb[7];
    out_median = 0.5f * (nb[3] + nb[4]);
}

} // namespace

std::vector<float> suppress_bayer_hot_pixels(
    const float* linear_cfa,
    const HotPixelFilterConfig& config,
    HotPixelFilterStats* out_stats
) {
    const int w = config.width;
    const int h = config.height;
    const size_t n = static_cast<size_t>(std::max(0, w)) * std::max(0, h);
    std::vector<float> out(n, 0.0f);
    if (linear_cfa == nullptr || n == 0) {
        return out;
    }

    HotPixelFilterStats stats{};
    std::copy(linear_cfa, linear_cfa + n, out.begin());

    if (w < 5 || h < 5) {
        if (out_stats != nullptr) *out_stats = stats;
        return out;
    }

    const float abs_thresh = std::max(config.impulse_threshold, 1e-4f);
    const float ratio_thresh = std::max(config.ratio_threshold, 1.1f);

    for (int y = 0; y < h; ++y) {
        const size_t row_off = static_cast<size_t>(y) * w;
        for (int x = 0; x < w; ++x) {
            const float center = linear_cfa[row_off + x];
            float nb_med = 0.0f;
            float nb_max = 0.0f;
            float nb_min = 0.0f;
            same_channel_stats_8(linear_cfa, w, h, x, y, nb_med, nb_max, nb_min);

            // Isolated bright impulse: exceeds both absolute excess over max neighbor and ratio over median
            const bool is_hot =
                (center > nb_max + abs_thresh) &&
                (center > std::max(nb_med * ratio_thresh, nb_med + abs_thresh));

            if (is_hot) {
                out[row_off + x] = nb_med;
                ++stats.hot_pixels_corrected;
            } else if (config.suppress_dead_pixels &&
                       center <= config.dead_pixel_floor &&
                       nb_min > abs_thresh) {
                // Isolated stuck/dead dark photosite surrounded by bright signal
                out[row_off + x] = nb_med;
                ++stats.dead_pixels_corrected;
            }
        }
    }

    if (out_stats != nullptr) {
        *out_stats = stats;
    }
    return out;
}

} // namespace emberfrost
