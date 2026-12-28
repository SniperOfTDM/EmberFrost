#include "bayer/malvar_demosaic.hpp"

#include <algorithm>

namespace emberfrost {

namespace {

inline int mirror_idx(int i, int n) {
    if (n <= 1) return 0;
    if (i < 0) i = -i;
    if (i >= n) i = 2 * (n - 1) - i;
    return std::clamp(i, 0, n - 1);
}

} // namespace

std::vector<float> demosaic_malvar_he_cutler(
    const float* linear_cfa,
    int width,
    int height,
    BayerPattern pattern
) {
    std::vector<float> rgb(static_cast<size_t>(width) * height * 3, 0.0f);
    if (linear_cfa == nullptr || width <= 0 || height <= 0) {
        return rgb;
    }

    auto at = [&](int x, int y) -> float {
        const int mx = mirror_idx(x, width);
        const int my = mirror_idx(y, height);
        return linear_cfa[static_cast<size_t>(my) * width + mx];
    };

    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const int ch = bayer_channel_at(x, y, pattern); // 0=R, 1=Gr, 2=Gb, 3=B
            const float c = at(x, y);

            // 5x5 neighborhood taps
            const float n1 = at(x, y - 1), s1 = at(x, y + 1);
            const float w1 = at(x - 1, y), e1 = at(x + 1, y);
            const float n2 = at(x, y - 2), s2 = at(x, y + 2);
            const float w2 = at(x - 2, y), e2 = at(x + 2, y);
            const float nw = at(x - 1, y - 1), ne = at(x + 1, y - 1);
            const float sw = at(x - 1, y + 1), se = at(x + 1, y + 1);

            float r = 0.0f, g = 0.0f, b = 0.0f;

            if (ch == 0) {
                // At R pixel
                r = c;
                g = (4.0f * c + 2.0f * (n1 + s1 + w1 + e1) - (n2 + s2 + w2 + e2)) * 0.125f;
                b = (6.0f * c + 2.0f * (nw + ne + sw + se) - 1.5f * (n2 + s2 + w2 + e2)) * 0.125f;
            } else if (ch == 3) {
                // At B pixel
                b = c;
                g = (4.0f * c + 2.0f * (n1 + s1 + w1 + e1) - (n2 + s2 + w2 + e2)) * 0.125f;
                r = (6.0f * c + 2.0f * (nw + ne + sw + se) - 1.5f * (n2 + s2 + w2 + e2)) * 0.125f;
            } else if (ch == 1) {
                // At Gr pixel: R is horizontal (w1, e1), B is vertical (n1, s1)
                g = c;
                r = (5.0f * c + 4.0f * (w1 + e1) - (nw + ne + sw + se) - (w2 + e2) + 0.5f * (n2 + s2)) * 0.125f;
                b = (5.0f * c + 4.0f * (n1 + s1) - (nw + ne + sw + se) - (n2 + s2) + 0.5f * (w2 + e2)) * 0.125f;
            } else {
                // At Gb pixel: B is horizontal (w1, e1), R is vertical (n1, s1)
                g = c;
                b = (5.0f * c + 4.0f * (w1 + e1) - (nw + ne + sw + se) - (w2 + e2) + 0.5f * (n2 + s2)) * 0.125f;
                r = (5.0f * c + 4.0f * (n1 + s1) - (nw + ne + sw + se) - (n2 + s2) + 0.5f * (w2 + e2)) * 0.125f;
            }

            const size_t idx = (static_cast<size_t>(y) * width + x) * 3;
            rgb[idx + 0] = std::max(0.0f, r);
            rgb[idx + 1] = std::max(0.0f, g);
            rgb[idx + 2] = std::max(0.0f, b);
        }
    }

    return rgb;
}

} // namespace emberfrost
