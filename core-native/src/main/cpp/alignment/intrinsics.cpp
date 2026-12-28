#include "alignment/intrinsics.hpp"

#include <algorithm>

namespace emberfrost {

Mat3 mat3_mul(const Mat3& a, const Mat3& b) {
    Mat3 out{};
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            double sum = 0.0;
            for (int k = 0; k < 3; ++k) {
                sum += a(r, k) * b(k, c);
            }
            out(r, c) = sum;
        }
    }
    return out;
}

Vec3 mat3_mul_vec(const Mat3& a, const Vec3& v) {
    return Vec3{
        a(0, 0) * v.x + a(0, 1) * v.y + a(0, 2) * v.z,
        a(1, 0) * v.x + a(1, 1) * v.y + a(1, 2) * v.z,
        a(2, 0) * v.x + a(2, 1) * v.y + a(2, 2) * v.z
    };
}

Mat3 mat3_transpose(const Mat3& a) {
    Mat3 out{};
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            out(r, c) = a(c, r);
        }
    }
    return out;
}

bool mat3_invert(const Mat3& a, Mat3& out) {
    const double c00 = a(1, 1) * a(2, 2) - a(1, 2) * a(2, 1);
    const double c01 = -(a(1, 0) * a(2, 2) - a(1, 2) * a(2, 0));
    const double c02 = a(1, 0) * a(2, 1) - a(1, 1) * a(2, 0);

    const double det = a(0, 0) * c00 + a(0, 1) * c01 + a(0, 2) * c02;
    if (std::abs(det) < 1e-15) {
        return false;
    }

    const double inv_det = 1.0 / det;
    out(0, 0) = c00 * inv_det;
    out(1, 0) = c01 * inv_det;
    out(2, 0) = c02 * inv_det;

    out(0, 1) = -(a(0, 1) * a(2, 2) - a(0, 2) * a(2, 1)) * inv_det;
    out(1, 1) = (a(0, 0) * a(2, 2) - a(0, 2) * a(2, 0)) * inv_det;
    out(2, 1) = -(a(0, 0) * a(2, 1) - a(0, 1) * a(2, 0)) * inv_det;

    out(0, 2) = (a(0, 1) * a(1, 2) - a(0, 2) * a(1, 1)) * inv_det;
    out(1, 2) = -(a(0, 0) * a(1, 2) - a(0, 2) * a(1, 0)) * inv_det;
    out(2, 2) = (a(0, 0) * a(1, 1) - a(0, 1) * a(1, 0)) * inv_det;
    return true;
}

CameraIntrinsics CameraIntrinsics::from_calibration(
    double fx_in, double fy_in, double cx_in, double cy_in, double skew_in
) {
    CameraIntrinsics k;
    k.fx = std::max(fx_in, 1e-6);
    k.fy = std::max(fy_in, 1e-6);
    k.cx = cx_in;
    k.cy = cy_in;
    k.skew = skew_in;
    return k;
}

CameraIntrinsics CameraIntrinsics::from_fallback(
    double focal_length_mm,
    double sensor_physical_width_mm,
    int frame_width_px,
    int frame_height_px
) {
    const double safe_sensor_w = std::max(sensor_physical_width_mm, 1e-6);
    const double f = (focal_length_mm / safe_sensor_w) * static_cast<double>(frame_width_px);
    CameraIntrinsics k;
    k.fx = std::max(f, 1e-6);
    k.fy = std::max(f, 1e-6);
    k.cx = static_cast<double>(frame_width_px) * 0.5;
    k.cy = static_cast<double>(frame_height_px) * 0.5;
    k.skew = 0.0;
    return k;
}

Mat3 CameraIntrinsics::to_matrix() const {
    Mat3 k{};
    k(0, 0) = fx;
    k(0, 1) = skew;
    k(0, 2) = cx;
    k(1, 0) = 0.0;
    k(1, 1) = fy;
    k(1, 2) = cy;
    k(2, 0) = 0.0;
    k(2, 1) = 0.0;
    k(2, 2) = 1.0;
    return k;
}

Mat3 CameraIntrinsics::to_inverse_matrix() const {
    const double inv_fx = 1.0 / fx;
    const double inv_fy = 1.0 / fy;
    Mat3 inv{};
    inv(0, 0) = inv_fx;
    inv(0, 1) = -skew * inv_fx * inv_fy;
    inv(0, 2) = (skew * cy * inv_fy - cx) * inv_fx;
    inv(1, 0) = 0.0;
    inv(1, 1) = inv_fy;
    inv(1, 2) = -cy * inv_fy;
    inv(2, 0) = 0.0;
    inv(2, 1) = 0.0;
    inv(2, 2) = 1.0;
    return inv;
}

} // namespace emberfrost
