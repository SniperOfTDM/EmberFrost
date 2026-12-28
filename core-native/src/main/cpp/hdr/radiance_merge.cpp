#include "hdr/radiance_merge.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace emberfrost {

std::vector<float> merge_linear_radiance_hdr(
    const std::vector<RadianceFrameInput>& frames,
    const RadianceMergeConfig& config
) {
    const int width = config.width;
    const int height = config.height;
    const int channels = std::max(1, config.channels);
    const size_t total = static_cast<size_t>(width) * height * channels;
    std::vector<float> l_hdr(total, 0.0f);

    if (frames.empty() || width <= 0 || height <= 0) {
        return l_hdr;
    }

    const int num_frames = static_cast<int>(frames.size());
    const int ref_idx = std::clamp(config.reference_index, 0, num_frames - 1);

    // Precompute effective exposure E_i = exposure_time_sec_i * (ISO_i / 100.0)
    // and identify shortest effective exposure frame for all-clipped fallback.
    std::vector<double> eff_exp(num_frames, 1.0);
    std::vector<double> eff_exp_sq(num_frames, 1.0);
    int shortest_idx = 0;
    double min_exp = std::numeric_limits<double>::max();

    for (int i = 0; i < num_frames; ++i) {
        const double e_i = std::max(frames[i].exposure_time_sec * (frames[i].iso / 100.0), 1e-12);
        eff_exp[i] = e_i;
        eff_exp_sq[i] = e_i * e_i;
        if (e_i < min_exp) {
            min_exp = e_i;
            shortest_idx = i;
        }
    }

    const double inv_k_mot = 1.0 / std::max(static_cast<double>(config.k_mot), 1e-4);

    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const size_t px_idx = static_cast<size_t>(y) * width + x;

            for (int c = 0; c < channels; ++c) {
                const size_t elem_idx = px_idx * channels + c;
                // Map channel index to Bayer noise profile index:
                // For CFA (channels==1), use exact Bayer channel {R,Gr,Gb,B}.
                // For RGB (channels==3), map R->0, G->1, B->3.
                const int noise_c = (channels == 1)
                    ? bayer_channel_at(x, y, config.pattern)
                    : (c == 0 ? 0 : (c == 1 ? 1 : 3));

                // Reference radiance & variance for motion rejection
                const double r_ref = static_cast<double>(frames[ref_idx].linear_data[elem_idx]);
                const double e_ref = eff_exp[ref_idx];
                const double l_ref = r_ref / e_ref;
                const double sig2_ref = std::max(
                    static_cast<double>(frames[ref_idx].noise.scale[noise_c]) * r_ref +
                    static_cast<double>(frames[ref_idx].noise.offset[noise_c]),
                    1e-8
                );
                const double var_ref = sig2_ref / eff_exp_sq[ref_idx];

                double w_sum = 0.0;
                double l_sum = 0.0;

                for (int i = 0; i < num_frames; ++i) {
                    const double r_i = static_cast<double>(frames[i].linear_data[elem_idx]);
                    const float m_sat = saturation_weight(static_cast<float>(r_i));
                    if (m_sat <= 0.0f) {
                        continue;
                    }

                    const double e_i = eff_exp[i];
                    const double l_i = r_i / e_i;
                    const double sig2_i = std::max(
                        static_cast<double>(frames[i].noise.scale[noise_c]) * r_i +
                        static_cast<double>(frames[i].noise.offset[noise_c]),
                        1e-8
                    );
                    const double var_i = sig2_i / eff_exp_sq[i];

                    double m_mot = 1.0;
                    if (i != ref_idx) {
                        // Only apply motion rejection against reference when reference itself is not clipped
                        if (saturation_weight(static_cast<float>(r_ref)) > 0.0f) {
                            const double z_diff = std::abs(l_i - l_ref) / std::sqrt(var_i + var_ref + 1e-8);
                            const double ratio = z_diff * inv_k_mot;
                            m_mot = std::exp(-(ratio * ratio));
                        }
                    }

                    // Optimal inverse-variance weight: (E_i^2 / sigma_i^2) * M_sat * M_mot
                    const double w_i = (eff_exp_sq[i] / sig2_i) * static_cast<double>(m_sat) * m_mot;
                    w_sum += w_i;
                    l_sum += w_i * l_i;
                }

                if (w_sum > static_cast<double>(config.eps_weight)) {
                    l_hdr[elem_idx] = static_cast<float>(l_sum / w_sum);
                } else {
                    // All exposures clipped -> shortest effective exposure radiance estimate
                    const double r_short = static_cast<double>(frames[shortest_idx].linear_data[elem_idx]);
                    l_hdr[elem_idx] = static_cast<float>(r_short / eff_exp[shortest_idx]);
                }
            }
        }
    }

    return l_hdr;
}

} // namespace emberfrost
