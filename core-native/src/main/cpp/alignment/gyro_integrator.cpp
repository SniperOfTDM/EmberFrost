#include "alignment/gyro_integrator.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

Quaternion Quaternion::normalized() const {
    const double n = std::sqrt(w * w + x * x + y * y + z * z);
    if (n < 1e-15) {
        return Quaternion::identity();
    }
    const double inv = 1.0 / n;
    return Quaternion{w * inv, x * inv, y * inv, z * inv};
}

Quaternion Quaternion::conjugate() const {
    return Quaternion{w, -x, -y, -z};
}

Mat3 Quaternion::to_rotation_matrix() const {
    const Quaternion q = normalized();
    const double xx = q.x * q.x;
    const double yy = q.y * q.y;
    const double zz = q.z * q.z;
    const double xy = q.x * q.y;
    const double xz = q.x * q.z;
    const double yz = q.y * q.z;
    const double wx = q.w * q.x;
    const double wy = q.w * q.y;
    const double wz = q.w * q.z;

    Mat3 r{};
    r(0, 0) = 1.0 - 2.0 * (yy + zz);
    r(0, 1) = 2.0 * (xy - wz);
    r(0, 2) = 2.0 * (xz + wy);

    r(1, 0) = 2.0 * (xy + wz);
    r(1, 1) = 1.0 - 2.0 * (xx + zz);
    r(1, 2) = 2.0 * (yz - wx);

    r(2, 0) = 2.0 * (xz - wy);
    r(2, 1) = 2.0 * (yz + wx);
    r(2, 2) = 1.0 - 2.0 * (xx + yy);
    return r;
}

Quaternion quat_mul(const Quaternion& a, const Quaternion& b) {
    return Quaternion{
        a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w
    };
}

namespace {

// Linearly interpolate gyro angular velocity at arbitrary timestamp t
Vec3 sample_omega_at(const std::vector<GyroSample>& samples, double t) {
    if (samples.empty()) {
        return Vec3{0.0, 0.0, 0.0};
    }
    if (t <= samples.front().timestamp_sec) {
        return Vec3{samples.front().wx, samples.front().wy, samples.front().wz};
    }
    if (t >= samples.back().timestamp_sec) {
        return Vec3{samples.back().wx, samples.back().wy, samples.back().wz};
    }
    auto it = std::lower_bound(
        samples.begin(), samples.end(), t,
        [](const GyroSample& s, double val) { return s.timestamp_sec < val; }
    );
    if (it == samples.begin()) {
        return Vec3{it->wx, it->wy, it->wz};
    }
    const auto& s1 = *it;
    const auto& s0 = *(it - 1);
    const double span = s1.timestamp_sec - s0.timestamp_sec;
    if (span <= 1e-12) {
        return Vec3{s1.wx, s1.wy, s1.wz};
    }
    const double alpha = (t - s0.timestamp_sec) / span;
    return Vec3{
        s0.wx + alpha * (s1.wx - s0.wx),
        s0.wy + alpha * (s1.wy - s0.wy),
        s0.wz + alpha * (s1.wz - s0.wz)
    };
}

} // namespace

Quaternion GyroIntegrator::integrate(
    const std::vector<GyroSample>& samples,
    double t_a_sec,
    double t_b_sec
) {
    if (samples.empty() || std::abs(t_b_sec - t_a_sec) < 1e-12) {
        return Quaternion::identity();
    }

    const bool reversed = (t_b_sec < t_a_sec);
    const double t0 = reversed ? t_b_sec : t_a_sec;
    const double t1 = reversed ? t_a_sec : t_b_sec;

    Quaternion q = Quaternion::identity();

    double t_curr = t0;
    Vec3 w_curr = sample_omega_at(samples, t_curr);

    auto it = std::upper_bound(
        samples.begin(), samples.end(), t0,
        [](double val, const GyroSample& s) { return val < s.timestamp_sec; }
    );

    auto step_integrate = [&](double t_next, const Vec3& w_next) {
        const double dt = t_next - t_curr;
        if (dt <= 0.0) {
            return;
        }
        // Midpoint angular velocity across sub-step for accuracy while preserving spec dq form
        const double wx = 0.5 * (w_curr.x + w_next.x);
        const double wy = 0.5 * (w_curr.y + w_next.y);
        const double wz = 0.5 * (w_curr.z + w_next.z);
        // Subdivide large dt (> 2ms) so small-angle dq remains exact
        const int substeps = std::max(1, static_cast<int>(std::ceil(dt / 0.002)));
        const double sub_dt = dt / static_cast<double>(substeps);
        for (int s = 0; s < substeps; ++s) {
            const Quaternion dq{
                1.0,
                0.5 * wx * sub_dt,
                0.5 * wy * sub_dt,
                0.5 * wz * sub_dt
            };
            q = quat_mul(q, dq).normalized();
        }
        t_curr = t_next;
        w_curr = w_next;
    };

    while (it != samples.end() && it->timestamp_sec < t1) {
        step_integrate(it->timestamp_sec, Vec3{it->wx, it->wy, it->wz});
        ++it;
    }
    step_integrate(t1, sample_omega_at(samples, t1));

    return reversed ? q.conjugate().normalized() : q;
}

double GyroIntegrator::integrate_shake_angle(
    const std::vector<GyroSample>& samples,
    double t_start_sec,
    double t_end_sec
) {
    if (samples.empty() || t_end_sec <= t_start_sec) {
        return 0.0;
    }
    double total = 0.0;
    double t_curr = t_start_sec;
    Vec3 w_curr = sample_omega_at(samples, t_curr);
    auto mag = [](const Vec3& v) { return std::sqrt(v.x * v.x + v.y * v.y + v.z * v.z); };

    auto it = std::upper_bound(
        samples.begin(), samples.end(), t_start_sec,
        [](double val, const GyroSample& s) { return val < s.timestamp_sec; }
    );

    auto accum = [&](double t_next, const Vec3& w_next) {
        const double dt = t_next - t_curr;
        if (dt > 0.0) {
            total += 0.5 * (mag(w_curr) + mag(w_next)) * dt;
        }
        t_curr = t_next;
        w_curr = w_next;
    };

    while (it != samples.end() && it->timestamp_sec < t_end_sec) {
        accum(it->timestamp_sec, Vec3{it->wx, it->wy, it->wz});
        ++it;
    }
    accum(t_end_sec, sample_omega_at(samples, t_end_sec));
    return total;
}

double GyroIntegrator::compute_omega_rms(
    const std::vector<GyroSample>& samples,
    double t_start_sec,
    double t_end_sec
) {
    if (samples.empty()) {
        return 0.0;
    }
    double sum_sq = 0.0;
    int count = 0;
    for (const auto& s : samples) {
        if (s.timestamp_sec >= t_start_sec && s.timestamp_sec <= t_end_sec) {
            sum_sq += s.wx * s.wx + s.wy * s.wy + s.wz * s.wz;
            ++count;
        }
    }
    if (count == 0) {
        const Vec3 w = sample_omega_at(samples, 0.5 * (t_start_sec + t_end_sec));
        return std::sqrt(w.x * w.x + w.y * w.y + w.z * w.z);
    }
    return std::sqrt(sum_sq / static_cast<double>(count));
}

} // namespace emberfrost
