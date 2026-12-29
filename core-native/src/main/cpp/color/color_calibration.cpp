#include "color/color_calibration.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

namespace {

// CIE D65 standard illuminant XYZ (Y = 1.0)
constexpr Vec3 kD65Xyz{0.95047, 1.00000, 1.08883};

// Bradford cone response matrix M_B and its exact inverse
Mat3 bradford_matrix() {
    Mat3 m{};
    m(0, 0) =  0.8951000; m(0, 1) =  0.2664000; m(0, 2) = -0.1614000;
    m(1, 0) = -0.7502000; m(1, 1) =  1.7135000; m(1, 2) =  0.0367000;
    m(2, 0) =  0.0389000; m(2, 1) = -0.0685000; m(2, 2) =  1.0296000;
    return m;
}

// CIE D-series Daylight Locus (T >= 4000K -> exact D65 at 6504K) blended smoothly
// with Kang et al. Planckian Blackbody Locus for warm tungsten/candlelight (< 4000K).
Vec3 illuminant_kelvin_to_xyz(double kelvin) {
    const double t = std::clamp(kelvin, 1667.0, 25000.0);
    const double t2 = t * t;
    const double t3 = t2 * t;

    double xc = 0.0;
    double yc = 0.0;
    if (t >= 4000.0) {
        // Exact CIE 1964 Daylight illuminant chromaticity (matches D65 = 0.31271, 0.32902 at 6504K)
        if (t <= 7000.0) {
            xc = -4.6070e9 / t3 + 2.9678e6 / t2 + 0.09911e3 / t + 0.244063;
        } else {
            xc = -2.0064e9 / t3 + 1.9018e6 / t2 + 0.24748e3 / t + 0.237040;
        }
        yc = -3.000 * xc * xc + 2.870 * xc - 0.275;
    } else {
        xc = -0.2661239e9 / t3 - 0.2343589e6 / t2 + 0.8776956e3 / t + 0.179910;
        const double xc2 = xc * xc;
        const double xc3 = xc2 * xc;
        if (t <= 2222.0) {
            yc = -1.1063814 * xc3 - 1.34811020 * xc2 + 2.18555832 * xc - 0.20219683;
        } else {
            yc = -0.9549476 * xc3 - 1.37418593 * xc2 + 2.09137015 * xc - 0.16748867;
        }
    }

    yc = std::max(yc, 1e-4);
    const double X = xc / yc;
    const double Y = 1.0;
    const double Z = (1.0 - xc - yc) / yc;
    return Vec3{X, Y, Z};
}

} // namespace

std::array<float, 4> kelvin_tint_to_wb_gains(float kelvin, float tint) {
    const Vec3 wp_xyz = illuminant_kelvin_to_xyz(static_cast<double>(kelvin));

    // Convert illuminant XYZ to linear sRGB (Rec.709 D65 primaries)
    const double r_ill =  3.2404542 * wp_xyz.x - 1.5371385 * wp_xyz.y - 0.4985314 * wp_xyz.z;
    const double g_ill = -0.9692660 * wp_xyz.x + 1.8760108 * wp_xyz.y + 0.0415560 * wp_xyz.z;
    const double b_ill =  0.0556434 * wp_xyz.x - 0.2040259 * wp_xyz.y + 1.0572252 * wp_xyz.z;

    // White balance neutralizes the illuminant: gain_c = 1 / illuminant_c, normalized to G = 1.0
    const double tint_scale = std::pow(2.0, std::clamp(static_cast<double>(tint), -1.0, 1.0) * 0.25);
    const double safe_r = std::max(r_ill, 0.05);
    const double safe_g = std::max(g_ill, 0.05);
    const double safe_b = std::max(b_ill, 0.05);

    const double g_ref = (1.0 / safe_g) * tint_scale;
    const float gr = static_cast<float>((1.0 / safe_r) / g_ref);
    const float gg = 1.0f;
    const float gb = static_cast<float>((1.0 / safe_b) / g_ref);
    return {gr, gg, gg, gb};
}

Mat3 compute_bradford_adaptation_to_d65(const Vec3& src_white_xyz) {
    const Mat3 mb = bradford_matrix();
    Mat3 mb_inv{};
    if (!mat3_invert(mb, mb_inv)) {
        return Mat3::identity();
    }

    const Vec3 src_cone = mat3_mul_vec(mb, src_white_xyz);
    const Vec3 dst_cone = mat3_mul_vec(mb, kD65Xyz);

    Mat3 scale{};
    scale(0, 0) = dst_cone.x / std::max(src_cone.x, 1e-6);
    scale(1, 1) = dst_cone.y / std::max(src_cone.y, 1e-6);
    scale(2, 2) = dst_cone.z / std::max(src_cone.z, 1e-6);

    return mat3_mul(mat3_mul(mb_inv, scale), mb);
}

std::vector<float> apply_camera_color_calibration(
    const float* linear_camera_rgb,
    int width,
    int height,
    const CameraColorCalibration& cal
) {
    const size_t n = static_cast<size_t>(std::max(0, width)) * std::max(0, height);
    std::vector<float> out(n * 3, 0.0f);
    if (linear_camera_rgb == nullptr || n == 0) {
        return out;
    }

    // Average Gr and Gb gains for post-demosaic RGB green channel
    const float g_r = std::max(cal.wb_gains[0], 1e-4f);
    const float g_g = std::max(0.5f * (cal.wb_gains[1] + cal.wb_gains[2]), 1e-4f);
    const float g_b = std::max(cal.wb_gains[3], 1e-4f);
    const float exp_g = std::max(cal.exposure_gain, 0.0f);

    const float m00 = static_cast<float>(cal.ccm(0, 0)) * exp_g;
    const float m01 = static_cast<float>(cal.ccm(0, 1)) * exp_g;
    const float m02 = static_cast<float>(cal.ccm(0, 2)) * exp_g;
    const float m10 = static_cast<float>(cal.ccm(1, 0)) * exp_g;
    const float m11 = static_cast<float>(cal.ccm(1, 1)) * exp_g;
    const float m12 = static_cast<float>(cal.ccm(1, 2)) * exp_g;
    const float m20 = static_cast<float>(cal.ccm(2, 0)) * exp_g;
    const float m21 = static_cast<float>(cal.ccm(2, 1)) * exp_g;
    const float m22 = static_cast<float>(cal.ccm(2, 2)) * exp_g;

    for (size_t i = 0; i < n; ++i) {
        const float r = linear_camera_rgb[i * 3 + 0] * g_r;
        const float g = linear_camera_rgb[i * 3 + 1] * g_g;
        const float b = linear_camera_rgb[i * 3 + 2] * g_b;

        float or_v = m00 * r + m01 * g + m02 * b;
        float og_v = m10 * r + m11 * g + m12 * b;
        float ob_v = m20 * r + m21 * g + m22 * b;

        if (cal.clamp_negatives) {
            or_v = std::max(0.0f, or_v);
            og_v = std::max(0.0f, og_v);
            ob_v = std::max(0.0f, ob_v);
        }
        out[i * 3 + 0] = or_v;
        out[i * 3 + 1] = og_v;
        out[i * 3 + 2] = ob_v;
    }

    return out;
}

} // namespace emberfrost
