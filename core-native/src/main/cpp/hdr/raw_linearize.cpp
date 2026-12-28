#include "hdr/raw_linearize.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

float LensShadingMap::sample_bilinear(float norm_x, float norm_y, int channel) const {
    if (width <= 0 || height <= 0 || gains.size() < static_cast<size_t>(width) * height * 4) {
        return 1.0f;
    }
    const int c = std::clamp(channel, 0, 3);
    const float fx = std::clamp(norm_x, 0.0f, 1.0f) * static_cast<float>(std::max(width - 1, 0));
    const float fy = std::clamp(norm_y, 0.0f, 1.0f) * static_cast<float>(std::max(height - 1, 0));

    const int x0 = static_cast<int>(std::floor(fx));
    const int y0 = static_cast<int>(std::floor(fy));
    const int x1 = std::min(x0 + 1, width - 1);
    const int y1 = std::min(y0 + 1, height - 1);
    const float tx = fx - static_cast<float>(x0);
    const float ty = fy - static_cast<float>(y0);

    auto at = [&](int gx, int gy) -> float {
        return gains[(static_cast<size_t>(gy) * width + gx) * 4 + c];
    };

    const float v00 = at(x0, y0);
    const float v10 = at(x1, y0);
    const float v01 = at(x0, y1);
    const float v11 = at(x1, y1);

    const float top = v00 + tx * (v10 - v00);
    const float bot = v01 + tx * (v11 - v01);
    return top + ty * (bot - top);
}

std::vector<float> linearize_raw16(
    const uint16_t* raw_cfa,
    int width,
    int height,
    const RawLinearizeParams& params
) {
    std::vector<float> out(static_cast<size_t>(width) * height, 0.0f);
    if (raw_cfa == nullptr || width <= 0 || height <= 0) {
        return out;
    }

    const float inv_w = (width > 1) ? (1.0f / static_cast<float>(width - 1)) : 0.0f;
    const float inv_h = (height > 1) ? (1.0f / static_cast<float>(height - 1)) : 0.0f;

    std::array<float, 4> inv_range{};
    for (int c = 0; c < 4; ++c) {
        inv_range[c] = 1.0f / std::max(params.white_level - params.black_level[c], 1.0f);
    }

    for (int y = 0; y < height; ++y) {
        const float ny = static_cast<float>(y) * inv_h;
        const size_t row_off = static_cast<size_t>(y) * width;
        for (int x = 0; x < width; ++x) {
            const int c = bayer_channel_at(x, y, params.pattern);
            const float raw_val = static_cast<float>(raw_cfa[row_off + x]);
            const float lin = std::max(0.0f, (raw_val - params.black_level[c]) * inv_range[c]);
            const float lsc_gain = (params.lsc != nullptr)
                ? params.lsc->sample_bilinear(static_cast<float>(x) * inv_w, ny, c)
                : 1.0f;
            out[row_off + x] = lin * lsc_gain;
        }
    }
    return out;
}

} // namespace emberfrost
