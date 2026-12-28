#pragma once

#include <array>
#include <cmath>
#include <cstdint>

namespace emberfrost {

struct Vec2 {
    double x = 0.0;
    double y = 0.0;
};

struct Vec3 {
    double x = 0.0;
    double y = 0.0;
    double z = 0.0;
};

// Row-major 3x3 matrix
struct Mat3 {
    std::array<double, 9> m{
        1.0, 0.0, 0.0,
        0.0, 1.0, 0.0,
        0.0, 0.0, 1.0
    };

    double& operator()(int r, int c) { return m[r * 3 + c]; }
    double operator()(int r, int c) const { return m[r * 3 + c]; }

    static Mat3 identity() { return Mat3{}; }
};

Mat3 mat3_mul(const Mat3& a, const Mat3& b);
Vec3 mat3_mul_vec(const Mat3& a, const Vec3& v);
Mat3 mat3_transpose(const Mat3& a);
bool mat3_invert(const Mat3& a, Mat3& out);

// Section 1.1: Camera Intrinsics Matrix K
struct CameraIntrinsics {
    double fx = 0.0;
    double fy = 0.0;
    double cx = 0.0;
    double cy = 0.0;
    double skew = 0.0;

    static CameraIntrinsics from_calibration(double fx, double fy, double cx, double cy, double skew = 0.0);
    static CameraIntrinsics from_fallback(
        double focal_length_mm,
        double sensor_physical_width_mm,
        int frame_width_px,
        int frame_height_px
    );

    Mat3 to_matrix() const;
    Mat3 to_inverse_matrix() const;
};

} // namespace emberfrost
