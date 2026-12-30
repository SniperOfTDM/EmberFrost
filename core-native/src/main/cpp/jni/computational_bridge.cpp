#include "jni/computational_bridge.hpp"

#include "alignment/gyro_integrator.hpp"
#include "alignment/intrinsics.hpp"
#include "alignment/rolling_shutter.hpp"
#include "alignment/tile_aligner.hpp"
#include "bayer/bayer_kernel_merge.hpp"
#include "hdr/radiance_merge.hpp"
#include "hdr/raw_linearize.hpp"
#include "math/guided_filter.hpp"
#include "nature/focus_stack.hpp"
#include "nature/virtual_nd.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>

namespace emberfrost {

namespace {

BayerPattern decode_pattern(int id) {
    switch (id) {
        case 1: return BayerPattern::GRBG;
        case 2: return BayerPattern::GBRG;
        case 3: return BayerPattern::BGGR;
        default: return BayerPattern::RGGB;
    }
}

float lanczos3(float x) {
    const float ax = std::abs(x);
    if (ax < 1e-6f) return 1.0f;
    if (ax >= 3.0f) return 0.0f;
    constexpr float kPi = 3.14159265358979323846f;
    const float pix = kPi * ax;
    const float pix3 = pix / 3.0f;
    return (std::sin(pix) / pix) * (std::sin(pix3) / pix3);
}

std::vector<float> lanczos3_upscale_2x_rgb(const float* rgb, int w, int h) {
    const int out_w = w * 2;
    const int out_h = h * 2;
    std::vector<float> horiz(static_cast<size_t>(out_w) * h * 3, 0.0f);
    for (int y = 0; y < h; ++y) {
        for (int ox = 0; ox < out_w; ++ox) {
            const float sx = (static_cast<float>(ox) + 0.5f) * 0.5f - 0.5f;
            const int ix = static_cast<int>(std::floor(sx));
            float wsum = 0.0f;
            float acc[3] = {0.0f, 0.0f, 0.0f};
            for (int k = -2; k <= 3; ++k) {
                const int px = std::clamp(ix + k, 0, w - 1);
                const float wt = lanczos3(sx - static_cast<float>(ix + k));
                wsum += wt;
                const size_t idx = (static_cast<size_t>(y) * w + px) * 3;
                acc[0] += wt * rgb[idx + 0];
                acc[1] += wt * rgb[idx + 1];
                acc[2] += wt * rgb[idx + 2];
            }
            const float inv = (std::abs(wsum) > 1e-6f) ? (1.0f / wsum) : 1.0f;
            const size_t oidx = (static_cast<size_t>(y) * out_w + ox) * 3;
            horiz[oidx + 0] = std::max(0.0f, acc[0] * inv);
            horiz[oidx + 1] = std::max(0.0f, acc[1] * inv);
            horiz[oidx + 2] = std::max(0.0f, acc[2] * inv);
        }
    }

    std::vector<float> out(static_cast<size_t>(out_w) * out_h * 3, 0.0f);
    for (int oy = 0; oy < out_h; ++oy) {
        const float sy = (static_cast<float>(oy) + 0.5f) * 0.5f - 0.5f;
        const int iy = static_cast<int>(std::floor(sy));
        for (int ox = 0; ox < out_w; ++ox) {
            float wsum = 0.0f;
            float acc[3] = {0.0f, 0.0f, 0.0f};
            for (int k = -2; k <= 3; ++k) {
                const int py = std::clamp(iy + k, 0, h - 1);
                const float wt = lanczos3(sy - static_cast<float>(iy + k));
                wsum += wt;
                const size_t idx = (static_cast<size_t>(py) * out_w + ox) * 3;
                acc[0] += wt * horiz[idx + 0];
                acc[1] += wt * horiz[idx + 1];
                acc[2] += wt * horiz[idx + 2];
            }
            const float inv = (std::abs(wsum) > 1e-6f) ? (1.0f / wsum) : 1.0f;
            const size_t oidx = (static_cast<size_t>(oy) * out_w + ox) * 3;
            out[oidx + 0] = std::max(0.0f, acc[0] * inv);
            out[oidx + 1] = std::max(0.0f, acc[1] * inv);
            out[oidx + 2] = std::max(0.0f, acc[2] * inv);
        }
    }
    return out;
}

} // namespace

std::vector<float> bridge_radiance_merge(
    const float* stacked_frames,
    int frame_count,
    int width,
    int height,
    int channels,
    int bayer_pattern,
    const double* exposure_sec,
    const double* iso,
    float noise_scale,
    float noise_offset,
    int reference_index,
    float k_mot,
    bool enable_ghost_rejection
) {
    if (!stacked_frames || frame_count <= 0 || width <= 0 || height <= 0 ||
        (channels != 1 && channels != 3) || !exposure_sec || !iso) {
        return {};
    }

    const size_t frame_elems = static_cast<size_t>(width) * height * channels;
    std::vector<RadianceFrameInput> inputs(static_cast<size_t>(frame_count));
    const float s = std::max(noise_scale, 1e-7f);
    const float o = std::max(noise_offset, 1e-8f);

    for (int i = 0; i < frame_count; ++i) {
        inputs[i].linear_data = stacked_frames + static_cast<size_t>(i) * frame_elems;
        inputs[i].exposure_time_sec = std::max(exposure_sec[i], 1e-9);
        inputs[i].iso = std::max(iso[i], 1.0);
        // Scale Poissonian-Gaussian noise with ISO relative to base ISO 100
        const float iso_gain = static_cast<float>(inputs[i].iso / 100.0);
        const float sc = s * iso_gain;
        const float oc = o * iso_gain * iso_gain;
        inputs[i].noise.scale = {sc, sc, sc, sc};
        inputs[i].noise.offset = {oc, oc, oc, oc};
    }

    RadianceMergeConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.channels = channels;
    cfg.pattern = decode_pattern(bayer_pattern);
    cfg.reference_index = std::clamp(reference_index, 0, frame_count - 1);
    cfg.k_mot = std::max(k_mot, 0.5f);

    std::vector<float> merged = merge_linear_radiance_hdr(inputs, cfg);

    // Optional majority ghost rejection: if a pixel differs from reference by > k_mot * sigma
    // across > half the non-reference frames (and ref is unclipped), prefer reference radiance.
    if (enable_ghost_rejection && frame_count >= 3) {
        const int ref_idx = cfg.reference_index;
        const double e_ref = std::max(inputs[ref_idx].exposure_time_sec * (inputs[ref_idx].iso / 100.0), 1e-12);
        const int non_ref_count = frame_count - 1;
        for (size_t idx = 0; idx < frame_elems; ++idx) {
            const float r_ref = inputs[ref_idx].linear_data[idx];
            if (saturation_weight(r_ref) <= 0.0f) continue;
            const double l_ref = static_cast<double>(r_ref) / e_ref;
            const double sig2_ref = std::max(static_cast<double>(inputs[ref_idx].noise.scale[0]) * r_ref +
                                             static_cast<double>(inputs[ref_idx].noise.offset[0]), 1e-8);
            const double var_ref = sig2_ref / (e_ref * e_ref);

            int ghost_votes = 0;
            for (int i = 0; i < frame_count; ++i) {
                if (i == ref_idx) continue;
                const float r_i = inputs[i].linear_data[idx];
                if (saturation_weight(r_i) <= 0.0f) continue;
                const double e_i = std::max(inputs[i].exposure_time_sec * (inputs[i].iso / 100.0), 1e-12);
                const double l_i = static_cast<double>(r_i) / e_i;
                const double sig2_i = std::max(static_cast<double>(inputs[i].noise.scale[0]) * r_i +
                                               static_cast<double>(inputs[i].noise.offset[0]), 1e-8);
                const double var_i = sig2_i / (e_i * e_i);
                const double sigma = std::sqrt(var_i + var_ref + 1e-8);
                if (std::abs(l_i - l_ref) > static_cast<double>(cfg.k_mot) * sigma) {
                    ghost_votes++;
                }
            }
            if (ghost_votes * 2 > non_ref_count) {
                merged[idx] = static_cast<float>(l_ref);
            }
        }
    }

    return merged;
}

std::vector<float> bridge_tile_align(
    const uint8_t* ref_luma,
    const uint8_t* target_luma,
    int width,
    int height,
    int num_levels,
    int tile_size,
    int search_radius,
    float max_motion_px
) {
    if (!ref_luma || !target_luma || width <= 0 || height <= 0) {
        return {};
    }
    const size_t n = static_cast<size_t>(width) * height;
    GrayImageU8 ref{width, height, std::vector<uint8_t>(ref_luma, ref_luma + n)};
    GrayImageU8 tgt{width, height, std::vector<uint8_t>(target_luma, target_luma + n)};

    AlignmentConfig cfg;
    cfg.num_levels = std::clamp(num_levels, 1, 5);
    cfg.tile_size = std::clamp(tile_size, 8, 64);
    cfg.search_radius = std::clamp(search_radius, 1, 16);

    const TileFlowGrid grid = align_tile_pyramid(ref, tgt, cfg, nullptr);
    const size_t cells = static_cast<size_t>(grid.grid_w) * grid.grid_h;
    std::vector<float> packed;
    packed.reserve(2 + cells * 2);
    packed.push_back(static_cast<float>(grid.grid_w));
    packed.push_back(static_cast<float>(grid.grid_h));

    const float max_sq = (max_motion_px > 0.0f) ? (max_motion_px * max_motion_px) : -1.0f;
    std::vector<float> u_out = grid.u;
    std::vector<float> v_out = grid.v;
    if (max_sq > 0.0f) {
        for (size_t i = 0; i < cells; ++i) {
            const float mag_sq = u_out[i] * u_out[i] + v_out[i] * v_out[i];
            if (mag_sq > max_sq) {
                u_out[i] = 0.0f;
                v_out[i] = 0.0f;
            }
        }
    }
    packed.insert(packed.end(), u_out.begin(), u_out.end());
    packed.insert(packed.end(), v_out.begin(), v_out.end());
    return packed;
}

std::vector<double> bridge_rolling_shutter_strips(
    double fx,
    double fy,
    double cx,
    double cy,
    const double* gyro_flat,
    int gyro_sample_count,
    double t_ref_start_sec,
    double t_target_start_sec,
    double t_readout_sec,
    int frame_height_px,
    int num_strips
) {
    if (frame_height_px <= 0 || num_strips <= 0) return {};
    std::vector<GyroSample> samples;
    if (gyro_flat != nullptr && gyro_sample_count > 0) {
        samples.reserve(static_cast<size_t>(gyro_sample_count));
        for (int i = 0; i < gyro_sample_count; ++i) {
            const size_t base = static_cast<size_t>(i) * 4;
            samples.push_back(GyroSample{gyro_flat[base], gyro_flat[base + 1], gyro_flat[base + 2], gyro_flat[base + 3]});
        }
    }

    const auto k = CameraIntrinsics::from_calibration(fx, fy, cx, cy);
    const auto field = compute_rolling_shutter_strips(
        k, samples, t_ref_start_sec, t_target_start_sec, t_readout_sec, frame_height_px, num_strips
    );
    std::vector<double> out;
    out.reserve(field.homographies.size() * 9);
    for (const auto& h : field.homographies) {
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 3; ++c) {
                out.push_back(h(r, c));
            }
        }
    }
    return out;
}

std::vector<float> bridge_focus_stack(
    const float* stacked_rgb_frames,
    int frame_count,
    int width,
    int height,
    int pyramid_levels,
    float beta_f,
    bool compensate_breathing
) {
    if (!stacked_rgb_frames || frame_count <= 0 || width <= 0 || height <= 0) return {};
    const size_t frame_elems = static_cast<size_t>(width) * height * 3;
    std::vector<const float*> ptrs(static_cast<size_t>(frame_count));
    for (int i = 0; i < frame_count; ++i) {
        ptrs[i] = stacked_rgb_frames + static_cast<size_t>(i) * frame_elems;
    }
    FocusStackConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.pyramid_levels = std::clamp(pyramid_levels, 1, 7);
    cfg.beta_f = std::max(beta_f, 0.5f);
    cfg.compensate_breathing = compensate_breathing;
    return fuse_focus_stack_laplacian(ptrs, cfg);
}

std::vector<float> bridge_virtual_nd(
    const float* stacked_rgb_frames,
    int frame_count,
    int width,
    int height,
    const float* m_water,
    const float* m_sky,
    int sub_steps,
    bool peak_splash_freeze,
    int* out_peak_splash_index
) {
    if (!stacked_rgb_frames || frame_count <= 0 || width <= 0 || height <= 0) return {};
    const size_t frame_elems = static_cast<size_t>(width) * height * 3;
    std::vector<const float*> ptrs(static_cast<size_t>(frame_count));
    for (int i = 0; i < frame_count; ++i) {
        ptrs[i] = stacked_rgb_frames + static_cast<size_t>(i) * frame_elems;
    }
    const size_t px_count = static_cast<size_t>(width) * height;
    std::vector<float> default_water;
    std::vector<float> default_sky;
    const float* water_ptr = m_water;
    const float* sky_ptr = m_sky;
    if (!water_ptr) {
        default_water.assign(px_count, 1.0f);
        water_ptr = default_water.data();
    }
    if (!sky_ptr) {
        default_sky.assign(px_count, 0.0f);
        sky_ptr = default_sky.data();
    }

    VirtualNdConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.sub_steps = std::clamp(sub_steps, 1, 8);
    cfg.peak_splash_freeze = peak_splash_freeze;

    const auto res = merge_motion_selective_virtual_nd(ptrs, water_ptr, sky_ptr, cfg);
    if (out_peak_splash_index) {
        *out_peak_splash_index = res.peak_splash_frame_index;
    }
    return res.linear_rgb;
}

std::vector<float> bridge_bayer_kernel_merge(
    const float* stacked_cfa_frames,
    int frame_count,
    int width,
    int height,
    int bayer_pattern,
    int reference_index,
    const float* frame_shifts_xy,
    float k_base,
    float c_a,
    float robust_sigma
) {
    if (!stacked_cfa_frames || frame_count <= 0 || width <= 0 || height <= 0) return {};
    const size_t frame_elems = static_cast<size_t>(width) * height;
    std::vector<TileFlowGrid> constant_flows(static_cast<size_t>(frame_count));
    std::vector<BayerFrameInput> inputs(static_cast<size_t>(frame_count));
    const int ref_idx = std::clamp(reference_index, 0, frame_count - 1);

    for (int i = 0; i < frame_count; ++i) {
        inputs[i].linear_cfa = stacked_cfa_frames + static_cast<size_t>(i) * frame_elems;
        if (i == ref_idx || frame_shifts_xy == nullptr) {
            inputs[i].flow_from_ref = nullptr;
        } else {
            auto& g = constant_flows[i];
            g.image_width = width;
            g.image_height = height;
            g.tile_size = std::max(16, std::min(width, height));
            g.step = std::max(8, g.tile_size / 2);
            g.grid_w = 1;
            g.grid_h = 1;
            g.u = {frame_shifts_xy[i * 2 + 0]};
            g.v = {frame_shifts_xy[i * 2 + 1]};
            inputs[i].flow_from_ref = &g;
            inputs[i].flow_coord_scale = 1.0f;
        }
    }

    BayerKernelMergeConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.pattern = decode_pattern(bayer_pattern);
    cfg.reference_index = ref_idx;
    cfg.k_base = std::max(k_base, 0.25f);
    cfg.c_a = std::max(c_a, 1.0f);
    cfg.robust_sigma = std::max(robust_sigma, 1e-4f);

    return merge_bayer_anisotropic_kernel(inputs, cfg, nullptr);
}

std::vector<float> bridge_guided_filter(
    const float* guide_luma,
    int width,
    int height,
    const float* mask_raw,
    int mask_w,
    int mask_h,
    int radius,
    float eps
) {
    if (!guide_luma || !mask_raw || width <= 0 || height <= 0 || mask_w <= 0 || mask_h <= 0) {
        return {};
    }
    return guided_filter_refine_mask(guide_luma, width, height, mask_raw, mask_w, mask_h,
                                     std::clamp(radius, 1, 32), std::max(eps, 1e-6f));
}

SuperRes2xOutput bridge_super_res_2x(
    const float* stacked_rgb_frames,
    int frame_count,
    int width,
    int height,
    const float* frame_shifts_xy,
    int reference_index
) {
    SuperRes2xOutput out;
    if (!stacked_rgb_frames || frame_count <= 0 || width <= 0 || height <= 0) return out;

    const size_t frame_elems = static_cast<size_t>(width) * height * 3;
    const int ref_idx = std::clamp(reference_index, 0, frame_count - 1);

    // Check alignment quality & 2x2 sub-pixel phase coverage across frames (3..8 frames)
    std::array<bool, 4> quadrant_covered = {false, false, false, false};
    double shift_mag_sum = 0.0;
    int valid_frames = 0;

    for (int i = 0; i < frame_count; ++i) {
        const float dx = frame_shifts_xy ? frame_shifts_xy[i * 2 + 0] : 0.0f;
        const float dy = frame_shifts_xy ? frame_shifts_xy[i * 2 + 1] : 0.0f;
        const float mag = std::sqrt(dx * dx + dy * dy);
        // Sub-pixel jitter threshold: fractional phase within 2x2 grid, global shift well-aligned
        if (mag <= 1.25f) {
            valid_frames++;
            shift_mag_sum += mag;
            const float fx = dx - std::floor(dx);
            const float fy = dy - std::floor(dy);
            const int qx = (fx >= 0.25f && fx < 0.75f) ? 1 : 0;
            const int qy = (fy >= 0.25f && fy < 0.75f) ? 1 : 0;
            quadrant_covered[static_cast<size_t>(qy * 2 + qx)] = true;
        }
    }

    int covered_quads = 0;
    for (bool b : quadrant_covered) if (b) covered_quads++;
    out.subpixel_coverage_ratio = static_cast<float>(covered_quads) / 4.0f;
    out.mean_subpixel_shift_px = (valid_frames > 0) ? static_cast<float>(shift_mag_sum / valid_frames) : 0.0f;

    // Require at least 3 valid aligned frames and at least 3/4 sub-pixel quadrants (75% coverage)
    // and mean shift magnitude under 0.65 px (characteristic micro-hand-shake for super-res).
    const bool can_super_res = (valid_frames >= 3 && covered_quads >= 3 && out.mean_subpixel_shift_px <= 0.65f);

    if (!can_super_res) {
        // Honest fallback: merge available frames (average), then Lanczos-3 2x enlarge
        std::vector<float> merged(frame_elems, 0.0f);
        for (int i = 0; i < frame_count; ++i) {
            const float* f = stacked_rgb_frames + static_cast<size_t>(i) * frame_elems;
            for (size_t k = 0; k < frame_elems; ++k) {
                merged[k] += f[k];
            }
        }
        const float inv = 1.0f / static_cast<float>(frame_count);
        for (float& v : merged) v *= inv;

        out.rgb_2x = lanczos3_upscale_2x_rgb(merged.data(), width, height);
        out.achieved_super_res = false;
        return out;
    }

    // Real 2x denser grid accumulation with sub-pixel Gaussian kernel splatting
    const int out_w = width * 2;
    const int out_h = height * 2;
    const size_t out_px = static_cast<size_t>(out_w) * out_h;
    std::vector<float> accum_rgb(out_px * 3, 0.0f);
    std::vector<float> accum_w(out_px, 0.0f);
    constexpr float inv_2sigma2 = 1.0f / (2.0f * 0.55f * 0.55f);

    for (int i = 0; i < frame_count; ++i) {
        const float dx = frame_shifts_xy ? frame_shifts_xy[i * 2 + 0] : 0.0f;
        const float dy = frame_shifts_xy ? frame_shifts_xy[i * 2 + 1] : 0.0f;
        if (std::sqrt(dx * dx + dy * dy) > 1.25f) continue;

        const float* frame = stacked_rgb_frames + static_cast<size_t>(i) * frame_elems;
        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < width; ++x) {
                const float gx = (static_cast<float>(x) + dx) * 2.0f;
                const float gy = (static_cast<float>(y) + dy) * 2.0f;
                const int cx = static_cast<int>(std::lround(gx));
                const int cy = static_cast<int>(std::lround(gy));
                const size_t src_idx = (static_cast<size_t>(y) * width + x) * 3;
                const float r = frame[src_idx + 0];
                const float g = frame[src_idx + 1];
                const float b = frame[src_idx + 2];

                for (int oy = cy - 1; oy <= cy + 1; ++oy) {
                    if (oy < 0 || oy >= out_h) continue;
                    const float dy2 = (static_cast<float>(oy) - gy) * (static_cast<float>(oy) - gy);
                    for (int ox = cx - 1; ox <= cx + 1; ++ox) {
                        if (ox < 0 || ox >= out_w) continue;
                        const float dx2 = (static_cast<float>(ox) - gx) * (static_cast<float>(ox) - gx);
                        const float wt = std::exp(-(dx2 + dy2) * inv_2sigma2);
                        const size_t dst_px = static_cast<size_t>(oy) * out_w + ox;
                        accum_w[dst_px] += wt;
                        accum_rgb[dst_px * 3 + 0] += wt * r;
                        accum_rgb[dst_px * 3 + 1] += wt * g;
                        accum_rgb[dst_px * 3 + 2] += wt * b;
                    }
                }
            }
        }
    }

    // Fallback Lanczos fill only for any sparse border pixels with tiny weight
    const float* ref_frame = stacked_rgb_frames + static_cast<size_t>(ref_idx) * frame_elems;
    std::vector<float> ref_2x;
    out.rgb_2x.resize(out_px * 3, 0.0f);
    for (size_t p = 0; p < out_px; ++p) {
        if (accum_w[p] > 1e-4f) {
            const float inv = 1.0f / accum_w[p];
            out.rgb_2x[p * 3 + 0] = accum_rgb[p * 3 + 0] * inv;
            out.rgb_2x[p * 3 + 1] = accum_rgb[p * 3 + 1] * inv;
            out.rgb_2x[p * 3 + 2] = accum_rgb[p * 3 + 2] * inv;
        } else {
            if (ref_2x.empty()) ref_2x = lanczos3_upscale_2x_rgb(ref_frame, width, height);
            out.rgb_2x[p * 3 + 0] = ref_2x[p * 3 + 0];
            out.rgb_2x[p * 3 + 1] = ref_2x[p * 3 + 1];
            out.rgb_2x[p * 3 + 2] = ref_2x[p * 3 + 2];
        }
    }

    out.achieved_super_res = true;
    return out;
}

} // namespace emberfrost
