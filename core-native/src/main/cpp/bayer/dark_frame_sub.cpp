#include "bayer/dark_frame_sub.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdlib>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace emberfrost {

namespace {

inline float median8_same_channel(std::array<float, 8>& n) {
    // Partial sort is exact and branch-light for 8 neighbors: average of indices 3 and 4
    std::nth_element(n.begin(), n.begin() + 3, n.end());
    const float lo = n[3];
    const float hi = *std::min_element(n.begin() + 4, n.end());
    return 0.5f * (lo + hi);
}

} // namespace

DarkFrameMatchStatus evaluate_dark_frame_match(
    const DarkFrameMetadata& light,
    const DarkFrameMetadata& dark,
    const DarkFrameCalibrationConfig& config
) {
    if (light.width <= 0 || light.height <= 0 ||
        light.width != dark.width || light.height != dark.height) {
        return DarkFrameMatchStatus::DIMENSION_MISMATCH;
    }
    if (light.iso <= 0 || light.iso != dark.iso) {
        return DarkFrameMatchStatus::ISO_MISMATCH;
    }
    const int64_t exp_diff = std::llabs(light.exposure_time_ns - dark.exposure_time_ns);
    if (exp_diff > std::max<int64_t>(0LL, config.exposure_tolerance_ns)) {
        return DarkFrameMatchStatus::EXPOSURE_MISMATCH;
    }
    const float temp_diff = std::fabs(light.temperature_c - dark.temperature_c);
    if (std::isnan(temp_diff) || temp_diff >= config.max_temperature_delta_c) {
        return DarkFrameMatchStatus::TEMPERATURE_MISMATCH;
    }
    return DarkFrameMatchStatus::MATCHED;
}

DarkFrameCalibrationResult subtract_dark_frame_bayer(
    const float* light_cfa,
    const float* dark_cfa,
    const DarkFrameMetadata& light_meta,
    const DarkFrameMetadata& dark_meta,
    const DarkFrameCalibrationConfig& config
) {
    DarkFrameCalibrationResult result;
    if (light_cfa == nullptr || dark_cfa == nullptr) {
        result.status = DarkFrameMatchStatus::DIMENSION_MISMATCH;
        return result;
    }

    result.status = evaluate_dark_frame_match(light_meta, dark_meta, config);
    if (result.status != DarkFrameMatchStatus::MATCHED) {
        return result;
    }

    const int32_t w = light_meta.width;
    const int32_t h = light_meta.height;
    const size_t total = static_cast<size_t>(w) * static_cast<size_t>(h);
    std::vector<float> sub(total, 0.0f);

    size_t i = 0;
#if defined(__ARM_NEON) || defined(__aarch64__)
    const float32x4_t vzero = vdupq_n_f32(0.0f);
    for (; i + 4 <= total; i += 4) {
        const float32x4_t vl = vld1q_f32(light_cfa + i);
        const float32x4_t vd = vld1q_f32(dark_cfa + i);
        const float32x4_t vclean = vmaxq_f32(vsubq_f32(vl, vd), vzero);
        vst1q_f32(sub.data() + i, vclean);
    }
#endif
    for (; i < total; ++i) {
        const float d = light_cfa[i] - dark_cfa[i];
        sub[i] = d > 0.0f ? d : 0.0f;
    }

    if (!config.apply_hot_pixel_median || w < 5 || h < 5) {
        result.calibrated_cfa = std::move(sub);
        return result;
    }

    // 3x3 same-Bayer-channel median pass (step = 2 pixels in both X and Y preserves CFA color plane)
    result.calibrated_cfa = sub;
    int32_t suppressed = 0;
    const float imp_thresh = std::max(0.0f, config.hot_pixel_impulse_threshold);
    const float ratio_thresh = std::max(1.0f, config.hot_pixel_ratio_threshold);

    for (int32_t y = 2; y < h - 2; ++y) {
        const size_t row = static_cast<size_t>(y) * static_cast<size_t>(w);
        const size_t row_m2 = static_cast<size_t>(y - 2) * static_cast<size_t>(w);
        const size_t row_p2 = static_cast<size_t>(y + 2) * static_cast<size_t>(w);

        for (int32_t x = 2; x < w - 2; ++x) {
            const float center = sub[row + static_cast<size_t>(x)];
            std::array<float, 8> nb = {
                sub[row_m2 + static_cast<size_t>(x - 2)],
                sub[row_m2 + static_cast<size_t>(x)],
                sub[row_m2 + static_cast<size_t>(x + 2)],
                sub[row + static_cast<size_t>(x - 2)],
                sub[row + static_cast<size_t>(x + 2)],
                sub[row_p2 + static_cast<size_t>(x - 2)],
                sub[row_p2 + static_cast<size_t>(x)],
                sub[row_p2 + static_cast<size_t>(x + 2)]
            };

            const float max_nb = *std::max_element(nb.begin(), nb.end());
            const float med = median8_same_channel(nb);
            const bool is_hot_spike = (center > max_nb + imp_thresh) &&
                                      (center > med * ratio_thresh + imp_thresh * 0.5f);
            if (is_hot_spike) {
                result.calibrated_cfa[row + static_cast<size_t>(x)] = med;
                ++suppressed;
            }
        }
    }

    result.suppressed_hot_pixels = suppressed;
    return result;
}

} // namespace emberfrost
