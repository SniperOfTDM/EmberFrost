#pragma once

#include "alignment/intrinsics.hpp"

#include <array>
#include <vector>

namespace emberfrost {

struct CameraColorCalibration {
    // Camera2 COLOR_CORRECTION_GAINS = [R, Gr, Gb, B] (applied in linear camera RGB)
    std::array<float, 4> wb_gains{1.0f, 1.0f, 1.0f, 1.0f};
    // Camera2 COLOR_CORRECTION_TRANSFORM (row-major 3x3: camera linear RGB -> linear sRGB/working space)
    Mat3 ccm = Mat3::identity();
    // Optional post-CCM exposure scale (e.g., highlight headroom normalization)
    float exposure_gain = 1.0f;
    // Clamp negatives resulting from out-of-gamut camera primaries
    bool clamp_negatives = true;
};

// Planckian locus Kelvin (2000K..10000K) + green-magenta tint -> normalized linear RGB white-balance multipliers
std::array<float, 4> kelvin_tint_to_wb_gains(float kelvin, float tint = 0.0f);

// Bradford chromatic adaptation matrix from source XYZ whitepoint to D65 standard illuminant
Mat3 compute_bradford_adaptation_to_d65(const Vec3& src_white_xyz);

// Applies Camera2 white balance gains and 3x3 Color Correction Matrix to interleaved linear RGB (width*height*3)
// strictly in linear radiance space prior to N4/M4/M3/N5 AgX.
std::vector<float> apply_camera_color_calibration(
    const float* linear_camera_rgb,
    int width,
    int height,
    const CameraColorCalibration& cal
);

} // namespace emberfrost
