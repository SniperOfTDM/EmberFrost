#include "nature/virtual_gnd.hpp"
#include "math/guided_filter.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

std::vector<float> blend_semantic_virtual_gnd(
    const float* l_short_rgb,
    const float* l_long_rgb,
    const float* sky_mask_raw,
    const VirtualGndConfig& config,
    std::vector<float>* out_refined_sky_mask
) {
    const int w = config.width;
    const int h = config.height;
    const size_t n = static_cast<size_t>(std::max(0, w)) * std::max(0, h);
    std::vector<float> out(n * 3, 0.0f);
    if (l_short_rgb == nullptr || l_long_rgb == nullptr || sky_mask_raw == nullptr || n == 0) {
        return out;
    }

    // Build normalized log-compressed guide luma from L_long for sharp ridge/branch edge alignment
    std::vector<float> guide_luma(n);
    for (size_t i = 0; i < n; ++i) {
        const float y_lin = 0.2126f * l_long_rgb[i * 3 + 0]
                          + 0.7152f * l_long_rgb[i * 3 + 1]
                          + 0.0722f * l_long_rgb[i * 3 + 2];
        // Tone-compress guide into [0, 1] so guided filter eps=1e-3 stays well-conditioned across HDR stops
        guide_luma[i] = y_lin / (1.0f + std::max(0.0f, y_lin));
    }

    std::vector<float> m_sky = guided_filter_refine_mask(
        guide_luma.data(), w, h,
        sky_mask_raw,
        config.mask_width > 0 ? config.mask_width : w,
        config.mask_height > 0 ? config.mask_height : h,
        config.guided_radius,
        config.guided_eps
    );

    if (config.feather_radius > 0) {
        m_sky = box_filter_mean(m_sky.data(), w, h, config.feather_radius);
    }

    const float sky_scale = std::pow(2.0f, config.ev_sky_trim);
    for (size_t i = 0; i < n; ++i) {
        const float m = std::clamp(m_sky[i], 0.0f, 1.0f);
        const float inv_m = 1.0f - m;
        for (int c = 0; c < 3; ++c) {
            const float ls = l_short_rgb[i * 3 + c] * sky_scale;
            const float ll = l_long_rgb[i * 3 + c];
            out[i * 3 + c] = m * ls + inv_m * ll;
        }
    }

    if (out_refined_sky_mask != nullptr) {
        *out_refined_sky_mask = std::move(m_sky);
    }
    return out;
}

} // namespace emberfrost
