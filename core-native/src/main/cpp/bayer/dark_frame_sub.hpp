#pragma once

#include "hdr/raw_linearize.hpp"

#include <cstdint>
#include <vector>

namespace emberfrost {

enum class DarkFrameMatchStatus : int32_t {
    MATCHED = 0,
    ISO_MISMATCH = 1,
    EXPOSURE_MISMATCH = 2,
    TEMPERATURE_MISMATCH = 3,
    DIMENSION_MISMATCH = 4
};

struct DarkFrameMetadata {
    int32_t width = 0;
    int32_t height = 0;
    int32_t iso = 0;
    int64_t exposure_time_ns = 0;
    float temperature_c = 25.0f;
};

struct DarkFrameCalibrationConfig {
    BayerPattern pattern = BayerPattern::RGGB;
    int64_t exposure_tolerance_ns = 33'333'333LL; // +/- 1 frame at 30fps
    float max_temperature_delta_c = 3.0f;
    bool apply_hot_pixel_median = true;
    float hot_pixel_impulse_threshold = 0.08f;
    float hot_pixel_ratio_threshold = 2.2f;
};

struct DarkFrameCalibrationResult {
    DarkFrameMatchStatus status = DarkFrameMatchStatus::MATCHED;
    int32_t suppressed_hot_pixels = 0;
    std::vector<float> calibrated_cfa;
};

/**
 * Validates strict physical matching criteria between a light frame and a dark frame:
 *   1. Identical dimensions
 *   2. Exact ISO match
 *   3. Exposure time within +/- 1 frame tolerance
 *   4. Sensor/battery temperature delta strictly below max_temperature_delta_c (3.0 C default)
 */
DarkFrameMatchStatus evaluate_dark_frame_match(
    const DarkFrameMetadata& light,
    const DarkFrameMetadata& dark,
    const DarkFrameCalibrationConfig& config = DarkFrameCalibrationConfig{}
);

/**
 * NEON-accelerated dark-frame subtraction (R_clean = max(0, R_light - R_dark))
 * followed by a 3x3 same-Bayer-channel median hot-pixel pass to eliminate residual
 * long-exposure thermal hot pixels without smearing fine detail or pinpoint stars.
 *
 * If evaluate_dark_frame_match() fails, returns empty calibrated_cfa with the exact
 * mismatch status so the caller warns the user instead of corrupting the RAW frame.
 */
DarkFrameCalibrationResult subtract_dark_frame_bayer(
    const float* light_cfa,
    const float* dark_cfa,
    const DarkFrameMetadata& light_meta,
    const DarkFrameMetadata& dark_meta,
    const DarkFrameCalibrationConfig& config = DarkFrameCalibrationConfig{}
);

} // namespace emberfrost
