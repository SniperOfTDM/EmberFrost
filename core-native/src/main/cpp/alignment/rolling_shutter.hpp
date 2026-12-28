#pragma once

#include "alignment/gyro_integrator.hpp"
#include "alignment/intrinsics.hpp"

#include <vector>

namespace emberfrost {

// Section 1.3: Rolling-Shutter Strip Homography
struct RollingShutterStripField {
    int frame_height = 0;
    int num_strips = 16;
    std::vector<double> strip_center_y;
    std::vector<Mat3> homographies; // H_strip(y) = K * R_strip(y) * inv(K)

    // Computes initial warp offset (u_init, v_init) for pixel p = [x, y, 1]^T
    Vec2 initial_offset(double x, double y) const;
};

RollingShutterStripField compute_rolling_shutter_strips(
    const CameraIntrinsics& intrinsics,
    const std::vector<GyroSample>& gyro_samples,
    double t_ref_frame_start_sec,
    double t_target_frame_start_sec,
    double t_readout_sec,
    int frame_height_px,
    int num_strips = 16
);

} // namespace emberfrost
