#pragma once

#include <array>
#include <cstdint>
#include <vector>

namespace emberfrost {

struct CurveControlPoint {
    float x = 0.0f;
    float y = 0.0f;
};

struct ColorWheelGrade {
    float a_shift = 0.0f; // OKLab a axis (-0.25 .. +0.25)
    float b_shift = 0.0f; // OKLab b axis (-0.25 .. +0.25)
    float l_shift = 0.0f; // OKLab L shift (-0.25 .. +0.25)
};

struct ThreeWayColorGradeParams {
    ColorWheelGrade lift;  // Shadows
    ColorWheelGrade gamma; // Midtones
    ColorWheelGrade gain;  // Highlights
};

/**
 * 8 equal hue bins around the OKLab hue wheel: 0, 45, 90, 135, 180, 225, 270, 315 degrees.
 */
struct HslBinAdjustment {
    float hue_deg = 0.0f;        // -30 .. +30 deg
    float saturation = 0.0f;     // -1.0 .. +1.0
    float lightness = 0.0f;      // -0.35 .. +0.35
};

struct UPointControlAdjustment {
    float norm_x = 0.5f;
    float norm_y = 0.5f;
    float radius = 0.20f;
    float feather = 0.65f;
    float brightness = 0.0f;     // -0.4 .. +0.4
    float contrast = 0.0f;       // -0.5 .. +0.5
    float saturation = 0.0f;     // -1.0 .. +1.0
};

enum class DoubleExposureMode : int32_t {
    SCREEN = 0,
    LIGHTEN = 1,
    MULTIPLY = 2,
    OVERLAY = 3,
    LINEAR_ADD = 4
};

/**
 * Fritsch-Carlson Monotone Cubic Hermite Spline -> 256-entry [0..1] LUT (zero overshoot).
 */
std::array<float, 256> build_monotone_curve_lut_256(const std::vector<CurveControlPoint>& points);

/**
 * Applies 3-way OKLab Lift/Gamma/Gain color wheels + 8-equal-bin OKLab HSL adjustments
 * to linear sRGB pixels in-place.
 */
void apply_oklab_wheels_and_hsl(
    float* linear_rgb,
    int32_t width,
    int32_t height,
    const ThreeWayColorGradeParams& wheels,
    const std::array<HslBinAdjustment, 8>& hsl_bins
);

/**
 * Applies Edge-Aware U-Point Control Points (radial Gaussian x OKLab color-similarity mask)
 * to linear sRGB pixels in-place.
 */
void apply_upoint_control_points(
    float* linear_rgb,
    int32_t width,
    int32_t height,
    const std::vector<UPointControlAdjustment>& points
);

/**
 * Linear-light Double-Exposure compositor with normalized offset/scale and blend mode.
 */
std::vector<float> composite_double_exposure_linear(
    const float* base_rgb,
    const float* overlay_rgb,
    int32_t width,
    int32_t height,
    DoubleExposureMode mode,
    float opacity,
    float offset_norm_x = 0.0f,
    float offset_norm_y = 0.0f,
    float scale = 1.0f
);

} // namespace emberfrost
