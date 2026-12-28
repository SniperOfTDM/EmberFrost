#include "bayer/bayer_kernel_merge.hpp"
#include "bayer/malvar_demosaic.hpp"

#include <algorithm>
#include <array>
#include <cmath>

namespace emberfrost {

namespace {

inline int map_bayer_to_rgb3(int bayer_ch) {
    // 0=R -> 0, 1=Gr -> 1, 2=Gb -> 1, 3=B -> 2
    if (bayer_ch == 0) return 0;
    if (bayer_ch == 3) return 2;
    return 1;
}

struct SteeringInvCov {
    float i00 = 1.0f;
    float i01 = 0.0f;
    float i11 = 1.0f;
};

// Compute local 2x2 structure tensor J on base frame luma and derive inv(Sigma)
std::vector<SteeringInvCov> compute_steering_field(
    const std::vector<float>& base_rgb,
    int width,
    int height,
    float k_base,
    float c_a
) {
    const size_t n = static_cast<size_t>(width) * height;
    std::vector<float> luma(n, 0.0f);
    for (size_t i = 0; i < n; ++i) {
        luma[i] = 0.2126f * base_rgb[i * 3 + 0] +
                  0.7152f * base_rgb[i * 3 + 1] +
                  0.0722f * base_rgb[i * 3 + 2];
    }

    auto lum_at = [&](int x, int y) -> float {
        const int cx = std::clamp(x, 0, width - 1);
        const int cy = std::clamp(y, 0, height - 1);
        return luma[static_cast<size_t>(cy) * width + cx];
    };

    // Per-pixel Sobel gradients Ix, Iy
    std::vector<float> ix(n, 0.0f), iy(n, 0.0f);
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const float gx =
                -lum_at(x - 1, y - 1) + lum_at(x + 1, y - 1)
                - 2.0f * lum_at(x - 1, y) + 2.0f * lum_at(x + 1, y)
                - lum_at(x - 1, y + 1) + lum_at(x + 1, y + 1);
            const float gy =
                -lum_at(x - 1, y - 1) - 2.0f * lum_at(x, y - 1) - lum_at(x + 1, y - 1)
                + lum_at(x - 1, y + 1) + 2.0f * lum_at(x, y + 1) + lum_at(x + 1, y + 1);
            const size_t idx = static_cast<size_t>(y) * width + x;
            ix[idx] = gx * 0.125f;
            iy[idx] = gy * 0.125f;
        }
    }

    std::vector<SteeringInvCov> field(n);
    constexpr float kEps = 1e-8f;
    const float safe_k_base = std::max(k_base, 0.25f);

    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            // 3x3 structure tensor J = sum [Ix^2, Ix*Iy; Ix*Iy, Iy^2]
            float j11 = 0.0f, j12 = 0.0f, j22 = 0.0f;
            for (int dy = -1; dy <= 1; ++dy) {
                const int cy = std::clamp(y + dy, 0, height - 1);
                for (int dx = -1; dx <= 1; ++dx) {
                    const int cx = std::clamp(x + dx, 0, width - 1);
                    const size_t idx = static_cast<size_t>(cy) * width + cx;
                    const float gx = ix[idx];
                    const float gy = iy[idx];
                    j11 += gx * gx;
                    j12 += gx * gy;
                    j22 += gy * gy;
                }
            }

            // Eigenvalues lambda_1 >= lambda_2 of symmetric 2x2 matrix J
            const float trace = j11 + j22;
            const float diff = j11 - j22;
            const float disc = std::sqrt(std::max(0.0f, diff * diff + 4.0f * j12 * j12));
            const float lambda_1 = 0.5f * (trace + disc);
            const float lambda_2 = 0.5f * std::max(0.0f, trace - disc);

            // Anisotropy factor A = (lambda_1 - lambda_2) / (lambda_1 + lambda_2 + eps)
            const float aniso = (lambda_1 - lambda_2) / (lambda_1 + lambda_2 + kEps);

            // Principal eigenvector e_1 (across edge, corresponding to lambda_1)
            float e1x = 1.0f, e1y = 0.0f;
            if (std::abs(j12) > 1e-10f) {
                e1x = lambda_1 - j22;
                e1y = j12;
            } else if (j22 > j11) {
                e1x = 0.0f;
                e1y = 1.0f;
            }
            const float e1_norm = std::sqrt(e1x * e1x + e1y * e1y);
            if (e1_norm > 1e-10f) {
                e1x /= e1_norm;
                e1y /= e1_norm;
            }
            // Orthogonal eigenvector e_2 (along edge)
            const float e2x = -e1y;
            const float e2y = e1x;

            // Steering kernel radii
            const float stretch = 1.0f + c_a * aniso;
            const float k_along = safe_k_base * stretch;
            const float k_across = safe_k_base / stretch;

            // inv(Sigma) = (1/k_along^2) * e2*e2^T + (1/k_across^2) * e1*e1^T
            const float inv_along2 = 1.0f / (k_along * k_along);
            const float inv_across2 = 1.0f / (k_across * k_across);

            SteeringInvCov ic;
            ic.i00 = inv_along2 * e2x * e2x + inv_across2 * e1x * e1x;
            ic.i01 = inv_along2 * e2x * e2y + inv_across2 * e1x * e1y;
            ic.i11 = inv_along2 * e2y * e2y + inv_across2 * e1y * e1y;
            field[static_cast<size_t>(y) * width + x] = ic;
        }
    }
    return field;
}

} // namespace

std::vector<float> merge_bayer_anisotropic_kernel(
    const std::vector<BayerFrameInput>& frames,
    const BayerKernelMergeConfig& config,
    std::vector<float>* out_coverage_min
) {
    const int width = config.width;
    const int height = config.height;
    const size_t n = static_cast<size_t>(width) * height;
    std::vector<float> out(n * 3, 0.0f);

    if (frames.empty() || width <= 0 || height <= 0) {
        return out;
    }

    const int num_frames = static_cast<int>(frames.size());
    const int ref_idx = std::clamp(config.reference_index, 0, num_frames - 1);

    // 1. Compute Malvar-He-Cutler single-frame demosaic on base frame:
    //    (a) provides luma for structure tensor J,
    //    (b) provides reference channel estimate for R_robust outlier rejection,
    //    (c) provides exact coverage fallback where C_cov < C_min.
    const std::vector<float> ref_malvar = demosaic_malvar_he_cutler(
        frames[ref_idx].linear_cfa, width, height, config.pattern
    );

    // 2. Build local 2x2 structure tensor -> steering inv(Sigma) field
    const std::vector<SteeringInvCov> steering = compute_steering_field(
        ref_malvar, width, height, config.k_base, config.c_a
    );

    if (out_coverage_min != nullptr) {
        out_coverage_min->assign(n, 0.0f);
    }

    const int radius = std::clamp(config.support_radius, 1, 3);
    const float inv_rob2 = 1.0f / std::max(config.robust_sigma * config.robust_sigma, 1e-6f);
    const float c_min = std::max(config.c_min, 1e-6f);

    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const size_t px_idx = static_cast<size_t>(y) * width + x;
            const SteeringInvCov& ic = steering[px_idx];

            std::array<double, 3> num{0.0, 0.0, 0.0};
            std::array<double, 3> den{0.0, 0.0, 0.0};

            for (int f = 0; f < num_frames; ++f) {
                const auto& frame = frames[f];
                if (frame.linear_cfa == nullptr) continue;

                double ux = 0.0, uy = 0.0;
                if (frame.flow_from_ref != nullptr) {
                    const double scale = static_cast<double>(frame.flow_coord_scale);
                    const double inv_scale = (scale > 1e-6) ? (1.0 / scale) : 1.0;
                    const Vec2 flow = frame.flow_from_ref->sample_flow(x * inv_scale, y * inv_scale);
                    ux = flow.x * scale;
                    uy = flow.y * scale;
                }

                // Target lattice coordinate corresponding to output pixel (x, y)
                const double tx_f = static_cast<double>(x) + ux;
                const double ty_f = static_cast<double>(y) + uy;
                const int cx = static_cast<int>(std::lround(tx_f));
                const int cy = static_cast<int>(std::lround(ty_f));

                for (int dy = -radius; dy <= radius; ++dy) {
                    const int sy = cy + dy;
                    if (sy < 0 || sy >= height) continue;
                    for (int dx = -radius; dx <= radius; ++dx) {
                        const int sx = cx + dx;
                        if (sx < 0 || sx >= width) continue;

                        const int bayer_c = bayer_channel_at(sx, sy, config.pattern);
                        const int rgb_c = map_bayer_to_rgb3(bayer_c);

                        // Offset in reference frame coordinates: d = [x_s - x_out, y_s - y_out]^T
                        // where aligned sample position x_s = sx - ux, y_s = sy - uy
                        const float off_x = static_cast<float>((static_cast<double>(sx) - ux) - static_cast<double>(x));
                        const float off_y = static_cast<float>((static_cast<double>(sy) - uy) - static_cast<double>(y));

                        const float quad = off_x * (ic.i00 * off_x + ic.i01 * off_y)
                                         + off_y * (ic.i01 * off_x + ic.i11 * off_y);
                        const float w_spatial = std::exp(-0.5f * quad);

                        const float sample_val = frame.linear_cfa[static_cast<size_t>(sy) * width + sx];
                        float r_robust = 1.0f;
                        if (f != ref_idx) {
                            const float ref_est = ref_malvar[px_idx * 3 + rgb_c];
                            const float dev = sample_val - ref_est;
                            r_robust = std::exp(-0.5f * dev * dev * inv_rob2);
                        }

                        const double w_k = static_cast<double>(w_spatial * r_robust);
                        num[rgb_c] += w_k * static_cast<double>(sample_val);
                        den[rgb_c] += w_k;
                    }
                }
            }

            float min_cov = static_cast<float>(std::min({den[0], den[1], den[2]}));
            if (out_coverage_min != nullptr) {
                (*out_coverage_min)[px_idx] = min_cov;
            }

            for (int c = 0; c < 3; ++c) {
                const float fallback_val = ref_malvar[px_idx * 3 + c];
                const double c_cov = den[c];
                if (c_cov <= 1e-12) {
                    out[px_idx * 3 + c] = fallback_val;
                } else {
                    const float recon = static_cast<float>(num[c] / c_cov);
                    if (c_cov >= static_cast<double>(c_min)) {
                        out[px_idx * 3 + c] = recon;
                    } else {
                        // Smooth coverage fallback blend back to Malvar-He-Cutler
                        const float alpha = static_cast<float>(c_cov / static_cast<double>(c_min));
                        out[px_idx * 3 + c] = alpha * recon + (1.0f - alpha) * fallback_val;
                    }
                }
            }
        }
    }

    return out;
}

} // namespace emberfrost
