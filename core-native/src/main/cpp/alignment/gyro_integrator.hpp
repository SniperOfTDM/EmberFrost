#pragma once

#include "alignment/intrinsics.hpp"

#include <cstdint>
#include <vector>

namespace emberfrost {

struct Quaternion {
    double w = 1.0;
    double x = 0.0;
    double y = 0.0;
    double z = 0.0;

    static Quaternion identity() { return Quaternion{1.0, 0.0, 0.0, 0.0}; }
    Quaternion normalized() const;
    Quaternion conjugate() const;
    Mat3 to_rotation_matrix() const;
};

Quaternion quat_mul(const Quaternion& a, const Quaternion& b);

struct GyroSample {
    double timestamp_sec = 0.0; // Monotonic seconds (e.g., CLOCK_BOOTTIME * 1e-9)
    double wx = 0.0;            // rad/s
    double wy = 0.0;            // rad/s
    double wz = 0.0;            // rad/s
};

// Section 1.2: Gyroscope Rotation Integration (Quaternion)
class GyroIntegrator {
public:
    // Integrates raw gyro samples (must be sorted by timestamp_sec) from t_a to t_b.
    // Returns unit quaternion q(t_a -> t_b). Handles both t_a <= t_b and t_a > t_b.
    static Quaternion integrate(
        const std::vector<GyroSample>& samples,
        double t_a_sec,
        double t_b_sec
    );

    // N6: Frame Shake Integral theta_frame = integral_{t_start}^{t_end} ||w(t)|| dt (radians)
    static double integrate_shake_angle(
        const std::vector<GyroSample>& samples,
        double t_start_sec,
        double t_end_sec
    );

    // M1: Handheld angular shake rate omega_rms = sqrt(mean(wx^2 + wy^2 + wz^2))
    static double compute_omega_rms(
        const std::vector<GyroSample>& samples,
        double t_start_sec,
        double t_end_sec
    );
};

} // namespace emberfrost
