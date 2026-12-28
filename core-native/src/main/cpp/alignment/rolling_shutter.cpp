#include "alignment/rolling_shutter.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

RollingShutterStripField compute_rolling_shutter_strips(
    const CameraIntrinsics& intrinsics,
    const std::vector<GyroSample>& gyro_samples,
    double t_ref_frame_start_sec,
    double t_target_frame_start_sec,
    double t_readout_sec,
    int frame_height_px,
    int num_strips
) {
    RollingShutterStripField field;
    field.frame_height = std::max(frame_height_px, 1);
    field.num_strips = std::max(num_strips, 1);
    field.strip_center_y.resize(field.num_strips);
    field.homographies.resize(field.num_strips);

    const Mat3 k_mat = intrinsics.to_matrix();
    const Mat3 k_inv = intrinsics.to_inverse_matrix();
    const double strip_h = static_cast<double>(field.frame_height) / static_cast<double>(field.num_strips);

    for (int s = 0; s < field.num_strips; ++s) {
        const double y_center = (static_cast<double>(s) + 0.5) * strip_h;
        const double row_frac = y_center / static_cast<double>(field.frame_height);
        const double t_ref_row = t_ref_frame_start_sec + row_frac * t_readout_sec;
        const double t_i_row = t_target_frame_start_sec + row_frac * t_readout_sec;

        const Quaternion q_strip = GyroIntegrator::integrate(gyro_samples, t_ref_row, t_i_row);
        const Mat3 r_strip = q_strip.to_rotation_matrix();

        field.strip_center_y[s] = y_center;
        field.homographies[s] = mat3_mul(mat3_mul(k_mat, r_strip), k_inv);
    }
    return field;
}

Vec2 RollingShutterStripField::initial_offset(double x, double y) const {
    if (homographies.empty()) {
        return Vec2{0.0, 0.0};
    }
    const double clamped_y = std::clamp(y, 0.0, static_cast<double>(std::max(frame_height - 1, 0)));
    const double strip_h = static_cast<double>(frame_height) / static_cast<double>(num_strips);
    int idx = static_cast<int>(clamped_y / std::max(strip_h, 1e-6));
    idx = std::clamp(idx, 0, num_strips - 1);

    const Vec3 p_init = mat3_mul_vec(homographies[idx], Vec3{x, y, 1.0});
    const double inv_z = (std::abs(p_init.z) > 1e-9) ? (1.0 / p_init.z) : 1.0;
    return Vec2{
        p_init.x * inv_z - x,
        p_init.y * inv_z - y
    };
}

} // namespace emberfrost
