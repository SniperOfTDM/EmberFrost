#include "alignment/gyro_integrator.hpp"
#include "alignment/intrinsics.hpp"
#include "alignment/rolling_shutter.hpp"
#include "alignment/tile_aligner.hpp"
#include "bayer/bayer_kernel_merge.hpp"
#include "bayer/dark_frame_sub.hpp"
#include "bayer/hot_pixel_filter.hpp"
#include "bayer/malvar_demosaic.hpp"
#include "color/color_calibration.hpp"
#include "color/lateral_ca.hpp"
#include "color/oklab_lut.hpp"
#include "darkroom/darkroom_color_ops.hpp"
#include "darkroom/patchmatch_heal.hpp"
#include "video/isobmff_muxer_patcher.hpp"
#include "nature/panorama_stitcher.h"
#include "color/camera_dng_profile.h"
#include "search/neon_vector_search.h"
#include <chrono>
#include "video/audio_dsp.hpp"
#include "video/smpte_timecode.hpp"
#include "hdr/radiance_merge.hpp"
#include "hdr/raw_linearize.hpp"
#include "math/guided_filter.hpp"
#include "nature/focus_stack.hpp"
#include "nature/virtual_gnd.hpp"
#include "nature/virtual_nd.hpp"
#include "jni/computational_bridge.hpp"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <random>
#include <sstream>
#include <string>
#include <vector>

namespace {

using namespace emberfrost;

constexpr double kPi = 3.14159265358979323846;
int g_failures = 0;

void check_near(const char* name, double actual, double expected, double tol) {
    if (std::abs(actual - expected) > tol || std::isnan(actual)) {
        std::cerr << "[FAIL] " << name << ": actual=" << actual
                  << " expected=" << expected << " tol=" << tol << "\n";
        ++g_failures;
    }
}

void check_true(const char* name, bool cond) {
    if (!cond) {
        std::cerr << "[FAIL] " << name << "\n";
        ++g_failures;
    }
}

// ---------------------------------------------------------------------------
// Test 1: Section 1.1 Camera Intrinsics Matrix K & Inverse
// ---------------------------------------------------------------------------
void test_intrinsics() {
    auto k = CameraIntrinsics::from_fallback(5.0, 6.4, 4000, 3000);
    check_near("K.fx", k.fx, (5.0 / 6.4) * 4000.0, 1e-9);
    check_near("K.fy", k.fy, (5.0 / 6.4) * 4000.0, 1e-9);
    check_near("K.cx", k.cx, 2000.0, 1e-9);
    check_near("K.cy", k.cy, 1500.0, 1e-9);

    Mat3 prod = mat3_mul(k.to_matrix(), k.to_inverse_matrix());
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            check_near("K*inv(K)", prod(r, c), (r == c ? 1.0 : 0.0), 1e-12);
        }
    }
    std::cout << "[PASS] test_intrinsics\n";
}

// ---------------------------------------------------------------------------
// Test 2: Section 1.2 Gyro Quaternion Integration & Shake Integral
// ---------------------------------------------------------------------------
void test_gyro_integration() {
    // Pure Z-axis rotation at pi/2 rad/s for 1.0 second => 90 degree rotation around Z
    std::vector<GyroSample> samples;
    const double wz = kPi * 0.5;
    for (int i = 0; i <= 500; ++i) {
        samples.push_back(GyroSample{i * 0.002, 0.0, 0.0, wz});
    }

    Quaternion q = GyroIntegrator::integrate(samples, 0.0, 1.0);
    Mat3 r = q.to_rotation_matrix();

    // Rotating [1, 0, 0] by +90 deg around Z yields [0, 1, 0]
    Vec3 v = mat3_mul_vec(r, Vec3{1.0, 0.0, 0.0});
    check_near("R_z90.x", v.x, 0.0, 1e-4);
    check_near("R_z90.y", v.y, 1.0, 1e-4);
    check_near("R_z90.z", v.z, 0.0, 1e-4);

    // Reverse interval should invert rotation
    Quaternion q_rev = GyroIntegrator::integrate(samples, 1.0, 0.0);
    Quaternion id = quat_mul(q, q_rev);
    check_near("q * q_rev .w", std::abs(id.w), 1.0, 1e-6);

    // N6 Shake angle integral over [0.2, 0.7] = 0.5 * (pi/2)
    double theta = GyroIntegrator::integrate_shake_angle(samples, 0.2, 0.7);
    check_near("shake_angle", theta, 0.5 * wz, 1e-5);

    double rms = GyroIntegrator::compute_omega_rms(samples, 0.0, 1.0);
    check_near("omega_rms", rms, wz, 1e-5);
    std::cout << "[PASS] test_gyro_integration\n";
}

// ---------------------------------------------------------------------------
// Test 3: Section 1.3 Rolling-Shutter Strip Homography
// ---------------------------------------------------------------------------
void test_rolling_shutter_strips() {
    auto k = CameraIntrinsics::from_calibration(3000.0, 3000.0, 2000.0, 1500.0);
    // Accelerating yaw rate around Y: wy(t) = 0.5 * t rad/s so different readout rows see different rotations
    std::vector<GyroSample> samples;
    for (int i = 0; i <= 200; ++i) {
        double t = i * 0.001;
        samples.push_back(GyroSample{t, 0.0, 0.5 * t, 0.0});
    }

    // Ref frame starts at t=0.0, target frame starts at t=0.033s, readout=0.020s
    auto field = compute_rolling_shutter_strips(k, samples, 0.0, 0.033, 0.020, 3000, 16);
    check_true("16 strips created", field.homographies.size() == 16);

    // Analytic check: integral of 0.5*t dt = 0.25*(t_i^2 - t_ref^2)
    const double t_ref_top = (93.75 / 3000.0) * 0.020;
    const double t_i_top   = 0.033 + t_ref_top;
    const double exp_top_u = 3000.0 * std::tan(0.25 * (t_i_top * t_i_top - t_ref_top * t_ref_top));

    const double t_ref_bot = (2906.25 / 3000.0) * 0.020;
    const double t_i_bot   = 0.033 + t_ref_bot;
    const double exp_bot_u = 3000.0 * std::tan(0.25 * (t_i_bot * t_i_bot - t_ref_bot * t_ref_bot));

    Vec2 off_top = field.initial_offset(2000.0, 93.75);
    Vec2 off_bot = field.initial_offset(2000.0, 2906.25);
    check_near("rolling_shutter_top_u", off_top.x, exp_top_u, 0.01);
    check_near("rolling_shutter_bot_u", off_bot.x, exp_bot_u, 0.01);
    check_true("rolling shutter varies top-to-bottom", off_bot.x > off_top.x + 0.9);
    check_near("pure yaw produces ~0 vertical shift at principal row", off_top.y, 0.0, 0.5);
    std::cout << "[PASS] test_rolling_shutter_strips (top_u=" << off_top.x << ", bot_u=" << off_bot.x << ")\n";
}

// ---------------------------------------------------------------------------
// Test 4: Section 1.4 Coarse-to-Fine Tile-Pyramid Block Matching + Sub-Pixel
// ---------------------------------------------------------------------------
void test_tile_pyramid_alignment() {
    const int w = 160;
    const int h = 160;

    // Non-periodic smooth multi-scale Gaussian-blob natural texture (exact analytic evaluation at any sub-pixel)
    struct Blob { double cx, cy, sigma, amp; };
    std::mt19937 blob_rng(1337);
    std::uniform_real_distribution<double> pos_d(0.0, static_cast<double>(w));
    std::uniform_real_distribution<double> sig_d(3.0, 14.0);
    std::uniform_real_distribution<double> amp_d(-90.0, 90.0);
    std::vector<Blob> blobs(140);
    for (auto& b : blobs) {
        b = Blob{pos_d(blob_rng), pos_d(blob_rng), sig_d(blob_rng), amp_d(blob_rng)};
    }
    auto eval_pattern = [&](double x, double y) -> uint8_t {
        double v = 128.0;
        for (const auto& b : blobs) {
            const double dx = x - b.cx;
            const double dy = y - b.cy;
            v += b.amp * std::exp(-(dx * dx + dy * dy) / (2.0 * b.sigma * b.sigma));
        }
        return static_cast<uint8_t>(std::clamp(std::lround(v), 0L, 255L));
    };

    const double true_u = 6.35;
    const double true_v = -5.25;

    GrayImageU8 ref{w, h, std::vector<uint8_t>(static_cast<size_t>(w) * h)};
    GrayImageU8 tgt{w, h, std::vector<uint8_t>(static_cast<size_t>(w) * h)};

    // Target satisfies T_i(x + true_u, y + true_v) == T_ref(x, y) => T_i(x, y) = pattern(x - true_u, y - true_v)
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            ref.data[static_cast<size_t>(y) * w + x] = eval_pattern(x, y);
            tgt.data[static_cast<size_t>(y) * w + x] = eval_pattern(x - true_u, y - true_v);
        }
    }

    AlignmentConfig cfg;
    cfg.num_levels = 3;
    cfg.tile_size = 16;
    cfg.search_radius = 4;

    TileFlowGrid flow = align_tile_pyramid(ref, tgt, cfg, nullptr);
    Vec2 center_est = flow.sample_flow(w * 0.5, h * 0.5);

    check_near("tile_align.u", center_est.x, true_u, 0.12);
    check_near("tile_align.v", center_est.y, true_v, 0.12);
    std::cout << "[PASS] test_tile_pyramid_alignment (est=" << center_est.x << ", " << center_est.y
              << " vs true=" << true_u << ", " << true_v << ")\n";
}

// ---------------------------------------------------------------------------
// Test 5: M1 RAW Linearization, LSC & Noise-Weighted Linear Radiance Merge
// ---------------------------------------------------------------------------
void test_m1_hdr_radiance_merge() {
    // 5a: RAW linearization with black level & LSC
    const int w = 64, h = 64;
    std::vector<uint16_t> raw(static_cast<size_t>(w) * h, 544); // (544-64)/(1024-64) = 0.5
    LensShadingMap lsc;
    lsc.width = 2;
    lsc.height = 2;
    lsc.gains = {
        1.0f, 1.0f, 1.0f, 1.0f,  1.2f, 1.2f, 1.2f, 1.2f,
        1.0f, 1.0f, 1.0f, 1.0f,  1.2f, 1.2f, 1.2f, 1.2f
    };
    RawLinearizeParams lp;
    lp.black_level = {64.0f, 64.0f, 64.0f, 64.0f};
    lp.white_level = 1024.0f;
    lp.lsc = &lsc;

    auto lin = linearize_raw16(raw.data(), w, h, lp);
    check_near("lin_left_lsc1.0", lin[0], 0.5, 1e-5);
    check_near("lin_right_lsc1.2", lin[w - 1], 0.6, 1e-5);

    // 5b: Noise-Weighted Linear Radiance Merge across 3 brackets:
    //   - Shadow region (true radiance L=2.0): long exposure has much higher SNR -> dominates weight
    //   - Highlight region (true radiance L=120.0): mid & long clip (>=0.95), short survives -> exact recovery
    //   - Moving outlier pixel in long exposure -> rejected by M_mot!
    //   - All-clipped extreme sun (L=5000.0): falls back to shortest exposure
    const int mw = 4, mh = 1;
    std::mt19937 rng(42);

    const double exp_short = 0.005; // E = 0.005
    const double exp_mid   = 0.020; // E = 0.020 (ref)
    const double exp_long  = 0.080; // E = 0.080

    const double true_L[4] = {2.0, 120.0, 5.0, 5000.0};
    NoiseProfile np;
    np.scale = {2e-4f, 2e-4f, 2e-4f, 2e-4f};
    np.offset = {1e-5f, 1e-5f, 1e-5f, 1e-5f};

    std::vector<float> f_short(4), f_mid(4), f_long(4);
    for (int i = 0; i < 4; ++i) {
        f_short[i] = static_cast<float>(std::min(1.0, true_L[i] * exp_short));
        f_mid[i]   = static_cast<float>(std::min(1.0, true_L[i] * exp_mid));
        f_long[i]  = static_cast<float>(std::min(1.0, true_L[i] * exp_long));
    }
    // Inject strong moving ghost in pixel 2 of long frame (should be rejected by M_mot)
    f_long[2] = 0.80f; // corresponds to L=10.0 instead of true 5.0

    std::vector<RadianceFrameInput> inputs = {
        {f_short.data(), exp_short, 100.0, np},
        {f_mid.data(),   exp_mid,   100.0, np},
        {f_long.data(),  exp_long,  100.0, np}
    };
    RadianceMergeConfig mcfg;
    mcfg.width = mw;
    mcfg.height = mh;
    mcfg.channels = 1;
    mcfg.reference_index = 1;
    mcfg.k_mot = 3.0f;

    auto hdr = merge_linear_radiance_hdr(inputs, mcfg);

    check_near("hdr_shadow_radiance", hdr[0], 2.0, 1e-4);
    check_near("hdr_highlight_from_short", hdr[1], 120.0, 1e-3);
    check_near("hdr_motion_rejected", hdr[2], 5.0, 0.05);
    // Pixel 3 clipped in all frames: shortest exposure clamped to 1.0 => 1.0 / 0.005 = 200.0
    check_near("hdr_all_clipped_fallback", hdr[3], 1.0 / exp_short, 1e-2);

    // 5c: Monte-Carlo SNR optimality check on noisy frames
    const int n_mc = 4096;
    const double L_mc = 3.0;
    std::vector<float> mc_s(n_mc), mc_m(n_mc), mc_l(n_mc);
    for (int i = 0; i < n_mc; ++i) {
        auto noisy = [&](double e) -> float {
            double clean = L_mc * e;
            double sigma = std::sqrt(np.scale[0] * clean + np.offset[0]);
            std::normal_distribution<double> dist(clean, sigma);
            return static_cast<float>(std::clamp(dist(rng), 0.0, 1.0));
        };
        mc_s[i] = noisy(exp_short);
        mc_m[i] = noisy(exp_mid);
        mc_l[i] = noisy(exp_long);
    }
    RadianceMergeConfig mc_cfg{n_mc, 1, 1, BayerPattern::RGGB, 1, 3.0f, 1e-12f};
    auto mc_hdr = merge_linear_radiance_hdr(
        {{mc_s.data(), exp_short, 100.0, np},
         {mc_m.data(), exp_mid,   100.0, np},
         {mc_l.data(), exp_long,  100.0, np}},
        mc_cfg
    );
    double mse_mid = 0.0, mse_hdr = 0.0;
    for (int i = 0; i < n_mc; ++i) {
        double em = (mc_m[i] / exp_mid) - L_mc;
        double eh = mc_hdr[i] - L_mc;
        mse_mid += em * em;
        mse_hdr += eh * eh;
    }
    mse_mid /= n_mc;
    mse_hdr /= n_mc;
    check_true("hdr_snr_beats_single_mid", mse_hdr < mse_mid * 0.35);
    std::cout << "[PASS] test_m1_hdr_radiance_merge (MSE mid=" << mse_mid << " -> hdr=" << mse_hdr << ")\n";
}

// ---------------------------------------------------------------------------
// Test 6: M2 Exact Bjorn Ottosson OKLab Roundtrip & 33^3 LUT Baker / Float16
// ---------------------------------------------------------------------------
void test_m2_oklab_and_lut() {
    // Roundtrip across dense sRGB cube
    double max_err = 0.0;
    for (int ri = 0; ri <= 10; ++ri) {
        for (int gi = 0; gi <= 10; ++gi) {
            for (int bi = 0; bi <= 10; ++bi) {
                const double r = srgb_to_linear(ri / 10.0);
                const double g = srgb_to_linear(gi / 10.0);
                const double b = srgb_to_linear(bi / 10.0);
                OkLab3d lab = linear_srgb_to_oklab(r, g, b);
                double rr = 0.0, gg = 0.0, bb = 0.0;
                oklab_to_linear_srgb(lab, rr, gg, bb);
                max_err = std::max(max_err, std::abs(r - rr));
                max_err = std::max(max_err, std::abs(g - gg));
                max_err = std::max(max_err, std::abs(b - bb));
            }
        }
    }
    check_true("oklab_roundtrip_error < 1e-6", max_err < 1e-6);

    // Identity 33^3 LUT + RGBA16F packing roundtrip
    Lut3D id = Lut3D::identity(33);
    Rgb3f sample = id.sample_trilinear(0.37f, 0.62f, 0.81f);
    check_near("id_lut.r", sample.r, 0.37, 1e-5);
    check_near("id_lut.g", sample.g, 0.62, 1e-5);
    check_near("id_lut.b", sample.b, 0.81, 1e-5);

    auto half_buf = id.to_rgba16f();
    check_true("rgba16f_size", half_buf.size() == 33u * 33u * 33u * 4u);
    check_near("f16_roundtrip_0.5", float16_to_float32(float32_to_float16(0.5f)), 0.5, 1e-4);
    check_near("f16_roundtrip_0.1234", float16_to_float32(float32_to_float16(0.1234f)), 0.1234, 5e-4);

    // Reinhard Look DNA with identical source & reference must equal identity LUT
    OkLabMoments stats{0.55, 0.02, -0.03, 0.18, 0.05, 0.06};
    Lut3D reinhard_id = Lut3D::bake_reinhard_look_dna(stats, stats, 17, 1.0f);
    Rgb3f s2 = reinhard_id.sample_trilinear(0.45f, 0.55f, 0.25f);
    check_near("reinhard_self.r", s2.r, 0.45, 1e-3);
    check_near("reinhard_self.g", s2.g, 0.55, 1e-3);
    check_near("reinhard_self.b", s2.b, 0.25, 1e-3);

    // .cube parser test (2x2x2 identity)
    std::string cube =
        "TITLE \"Test\"\n"
        "LUT_3D_SIZE 2\n"
        "0 0 0\n1 0 0\n0 1 0\n1 1 0\n"
        "0 0 1\n1 0 1\n0 1 1\n1 1 1\n";
    Lut3D parsed;
    check_true("parse_cube", Lut3D::parse_cube(cube, parsed));
    Rgb3f s3 = parsed.sample_trilinear(0.25f, 0.5f, 0.75f);
    check_near("parsed_cube.r", s3.r, 0.25, 1e-5);
    check_near("parsed_cube.g", s3.g, 0.50, 1e-5);
    check_near("parsed_cube.b", s3.b, 0.75, 1e-5);
    std::cout << "[PASS] test_m2_oklab_and_lut (max_roundtrip_err=" << max_err << ")\n";
}

// ---------------------------------------------------------------------------
// Test 7: P4 Multi-Frame Pre-Demosaic Bayer Anisotropic Kernel Regression
// ---------------------------------------------------------------------------
void test_p4_bayer_kernel_merge() {
    const int w = 48, h = 48;
    // Constant linear color scene (R=0.7, G=0.4, B=0.2) plus sharp vertical edge on right half
    auto scene_rgb = [&](double x, double /*y*/, int c) -> float {
        const bool right = (x >= 24.0);
        if (c == 0) return right ? 0.80f : 0.30f;
        if (c == 1) return right ? 0.60f : 0.20f;
        return right ? 0.40f : 0.15f;
    };

    // Synthesize 4 sub-pixel shifted RGGB raw frames
    const double shifts[4][2] = {{0.0, 0.0}, {0.5, 0.0}, {0.0, 0.5}, {0.5, 0.5}};
    std::vector<std::vector<float>> raw_frames(4, std::vector<float>(static_cast<size_t>(w) * h));
    std::vector<TileFlowGrid> flows(4);
    std::vector<BayerFrameInput> inputs(4);

    for (int f = 0; f < 4; ++f) {
        const double ux = shifts[f][0];
        const double uy = shifts[f][1];
        for (int y = 0; y < h; ++y) {
            for (int x = 0; x < w; ++x) {
                const int bc = bayer_channel_at(x, y, BayerPattern::RGGB);
                const int rgb_c = (bc == 0 ? 0 : (bc == 3 ? 2 : 1));
                // Sample at (x - ux, y - uy) so target(x + ux, y + uy) == ref(x, y)
                raw_frames[f][static_cast<size_t>(y) * w + x] = scene_rgb(x - ux, y - uy, rgb_c);
            }
        }
        flows[f].image_width = w;
        flows[f].image_height = h;
        flows[f].tile_size = 16;
        flows[f].step = 8;
        flows[f].grid_w = 1;
        flows[f].grid_h = 1;
        flows[f].u = {static_cast<float>(ux)};
        flows[f].v = {static_cast<float>(uy)};

        inputs[f].linear_cfa = raw_frames[f].data();
        inputs[f].flow_from_ref = (f == 0 ? nullptr : &flows[f]);
        inputs[f].flow_coord_scale = 1.0f;
    }

    BayerKernelMergeConfig cfg;
    cfg.width = w;
    cfg.height = h;
    cfg.pattern = BayerPattern::RGGB;
    cfg.reference_index = 0;
    cfg.c_min = 0.35f;

    std::vector<float> min_cov;
    auto merged = merge_bayer_anisotropic_kernel(inputs, cfg, &min_cov);

    // Check uniform interior left (10, 24) and right (36, 24)
    const size_t i_left = (24u * w + 10u) * 3u;
    check_near("p4_left.r", merged[i_left + 0], 0.30, 1e-3);
    check_near("p4_left.g", merged[i_left + 1], 0.20, 1e-3);
    check_near("p4_left.b", merged[i_left + 2], 0.15, 1e-3);

    const size_t i_right = (24u * w + 36u) * 3u;
    check_near("p4_right.r", merged[i_right + 0], 0.80, 1e-3);
    check_near("p4_right.g", merged[i_right + 1], 0.60, 1e-3);
    check_near("p4_right.b", merged[i_right + 2], 0.40, 1e-3);
    check_true("p4_coverage_sufficient", min_cov[24u * w + 10u] > cfg.c_min);

    // Coverage fallback test: set c_min absurdly high => must match Malvar-He-Cutler smoothly
    BayerKernelMergeConfig fb_cfg = cfg;
    fb_cfg.c_min = 1e6f;
    auto fb_merged = merge_bayer_anisotropic_kernel({inputs[0]}, fb_cfg, nullptr);
    auto malvar = demosaic_malvar_he_cutler(raw_frames[0].data(), w, h, BayerPattern::RGGB);
    check_near("p4_fallback_matches_malvar", fb_merged[i_left + 0], malvar[i_left + 0], 1e-3);

    std::cout << "[PASS] test_p4_bayer_kernel_merge\n";
}

// ---------------------------------------------------------------------------
// Test 8: M4 Guided Filter & N1 Semantic Horizon-Locked Virtual GND
// ---------------------------------------------------------------------------
void test_guided_filter_and_virtual_gnd() {
    const int w = 64, h = 64;
    // Top half (y < 32): bright sky (L_short=2.0, L_long=10.0 clipped), bottom half: dark mountain (0.2)
    std::vector<float> l_short(static_cast<size_t>(w) * h * 3);
    std::vector<float> l_long(static_cast<size_t>(w) * h * 3);
    std::vector<float> raw_sky(static_cast<size_t>(16) * 16, 0.0f);

    for (int y = 0; y < h; ++y) {
        const bool is_sky = (y < 32);
        for (int x = 0; x < w; ++x) {
            const size_t i = (static_cast<size_t>(y) * w + x) * 3;
            for (int c = 0; c < 3; ++c) {
                l_short[i + c] = is_sky ? 2.0f : 0.05f;
                l_long[i + c]  = is_sky ? 8.0f : 0.25f;
            }
        }
    }
    for (int y = 0; y < 8; ++y) {
        for (int x = 0; x < 16; ++x) {
            raw_sky[static_cast<size_t>(y) * 16 + x] = 1.0f;
        }
    }

    VirtualGndConfig cfg;
    cfg.width = w;
    cfg.height = h;
    cfg.mask_width = 16;
    cfg.mask_height = 16;
    cfg.ev_sky_trim = -1.0f; // 0.5x sky radiance => 2.0 * 0.5 = 1.0
    cfg.guided_radius = 4;
    cfg.feather_radius = 1;

    std::vector<float> refined_mask;
    auto gnd = blend_semantic_virtual_gnd(l_short.data(), l_long.data(), raw_sky.data(), cfg, &refined_mask);

    // Deep sky (y=8) should take trimmed L_short = 1.0
    check_near("n1_gnd_sky", gnd[(8u * w + 32u) * 3u], 1.0, 0.05);
    // Deep mountain (y=54) should take L_long = 0.25
    check_near("n1_gnd_terrain", gnd[(54u * w + 32u) * 3u], 0.25, 0.05);
    // Sharp horizon snap: mask just above horizon > 0.75, just below < 0.25
    check_true("m4_guided_sky_above_ridge", refined_mask[28u * w + 32u] > 0.75f);
    check_true("m4_guided_terrain_below_ridge", refined_mask[35u * w + 32u] < 0.25f);
    std::cout << "[PASS] test_guided_filter_and_virtual_gnd\n";
}

// ---------------------------------------------------------------------------
// Test 9: N2 Handheld Computational Focus Stacking
// ---------------------------------------------------------------------------
void test_n2_focus_stacking() {
    const int w = 64, h = 64;
    // Frame 0: sharp checkerboard on left half, blurred on right half
    // Frame 1: blurred on left half, sharp checkerboard on right half
    std::vector<float> f0(static_cast<size_t>(w) * h * 3, 0.5f);
    std::vector<float> f1(static_cast<size_t>(w) * h * 3, 0.5f);

    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const float sharp_val = (((x / 2) + (y / 2)) % 2 == 0) ? 0.9f : 0.1f;
            const size_t i = (static_cast<size_t>(y) * w + x) * 3;
            for (int c = 0; c < 3; ++c) {
                f0[i + c] = (x < w / 2) ? sharp_val : 0.5f;
                f1[i + c] = (x >= w / 2) ? sharp_val : 0.5f;
            }
        }
    }

    FocusStackConfig cfg;
    cfg.width = w;
    cfg.height = h;
    cfg.pyramid_levels = 5;
    cfg.beta_f = 15.0f;
    cfg.compensate_breathing = false;

    auto fused = fuse_focus_stack_laplacian({f0.data(), f1.data()}, cfg);
    std::vector<float> fused_y(static_cast<size_t>(w) * h);
    for (size_t i = 0; i < fused_y.size(); ++i) {
        fused_y[i] = fused[i * 3 + 1];
    }
    auto sml_fused = compute_sml_sharpness_map(fused_y.data(), w, h);

    // Both left (16, 32) and right (48, 32) halves must be sharp in the fused output!
    check_true("n2_left_half_sharp", sml_fused[32u * w + 16u] > 5.0f);
    check_true("n2_right_half_sharp", sml_fused[32u * w + 48u] > 5.0f);
    std::cout << "[PASS] test_n2_focus_stacking\n";
}

// ---------------------------------------------------------------------------
// Test 10: N3 Motion-Selective Virtual ND & Peak Splash Freeze
// ---------------------------------------------------------------------------
void test_n3_virtual_nd_and_peak_splash() {
    const int w = 48, h = 48;
    const size_t n = static_cast<size_t>(w) * h;

    // Top half static rock (M_static=1), bottom half moving water (M_water=1)
    std::vector<float> m_water(n, 0.0f);
    std::vector<float> m_sky(n, 0.0f);
    for (int y = h / 2; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            m_water[static_cast<size_t>(y) * w + x] = 1.0f;
        }
    }

    // 4 frames: frame 2 has a crisp high-energy wave splash in the water region!
    std::vector<std::vector<float>> frames(4, std::vector<float>(n * 3, 0.3f));
    for (int f = 0; f < 4; ++f) {
        for (int y = 0; y < h; ++y) {
            for (int x = 0; x < w; ++x) {
                const size_t i = (static_cast<size_t>(y) * w + x) * 3;
                if (y < h / 2) {
                    // Static rock texture
                    const float rock = 0.4f + 0.2f * std::sin(x * 0.4f) * std::cos(y * 0.4f);
                    frames[f][i + 0] = rock;
                    frames[f][i + 1] = rock;
                    frames[f][i + 2] = rock;
                } else {
                    // Water: frame 2 has high-frequency splash foam, others are calm
                    const float foam = (f == 2)
                        ? ((((x + y) % 2) == 0) ? 0.95f : 0.15f)
                        : (0.25f + 0.05f * f);
                    frames[f][i + 0] = foam;
                    frames[f][i + 1] = foam;
                    frames[f][i + 2] = foam;
                }
            }
        }
    }

    VirtualNdConfig cfg;
    cfg.width = w;
    cfg.height = h;
    cfg.sub_steps = 2;
    cfg.peak_splash_freeze = true;

    auto res = merge_motion_selective_virtual_nd(
        {frames[0].data(), frames[1].data(), frames[2].data(), frames[3].data()},
        m_water.data(),
        m_sky.data(),
        cfg
    );

    check_true("n3_peak_splash_selects_frame_2", res.peak_splash_frame_index == 2);
    // Static rock pixel preserved accurately
    const size_t rock_i = (10u * w + 20u) * 3u;
    check_near("n3_static_rock_preserved", res.linear_rgb[rock_i], frames[0][rock_i], 1e-4);
    std::cout << "[PASS] test_n3_virtual_nd_and_peak_splash (k_peak=" << res.peak_splash_frame_index << ")\n";
}

// ---------------------------------------------------------------------------
// Test 11: Pre-Demosaic Bayer Hot-Pixel & Dead-Pixel Impulse Filter
// ---------------------------------------------------------------------------
void test_bayer_hot_pixel_filter() {
    const int w = 32, h = 32;
    std::vector<float> cfa(static_cast<size_t>(w) * h, 0.20f);
    // Inject isolated hot pixel at (10, 10) and dead pixel at (20, 20)
    cfa[10u * w + 10u] = 0.98f;
    cfa[20u * w + 20u] = 0.0f;

    HotPixelFilterConfig cfg;
    cfg.width = w;
    cfg.height = h;
    cfg.impulse_threshold = 0.12f;
    cfg.ratio_threshold = 2.5f;

    HotPixelFilterStats stats{};
    auto cleaned = suppress_bayer_hot_pixels(cfa.data(), cfg, &stats);
    check_true("hot_pixel_count == 1", stats.hot_pixels_corrected == 1);
    check_true("dead_pixel_count == 1", stats.dead_pixels_corrected == 1);
    check_near("hot_pixel_restored_to_median", cleaned[10u * w + 10u], 0.20, 1e-5);
    check_near("dead_pixel_restored_to_median", cleaned[20u * w + 20u], 0.20, 1e-5);
    std::cout << "[PASS] test_bayer_hot_pixel_filter\n";
}

// ---------------------------------------------------------------------------
// Test 12: Planckian Kelvin WB, Bradford D65 Adaptation & Camera CCM
// ---------------------------------------------------------------------------
void test_color_calibration_and_lateral_ca() {
    // At D65 (~6504K) with zero tint, RGB WB gains must be nearly neutral (1, 1, 1, 1)
    auto wb_d65 = kelvin_tint_to_wb_gains(6504.0f, 0.0f);
    check_near("wb_d65.r", wb_d65[0], 1.0, 0.05);
    check_near("wb_d65.g", wb_d65[1], 1.0, 1e-5);
    check_near("wb_d65.b", wb_d65[3], 1.0, 0.05);

    // Warm tungsten 2800K scene needs strong blue gain > red gain to neutralize
    auto wb_tungsten = kelvin_tint_to_wb_gains(2800.0f, 0.0f);
    check_true("wb_2800K_blue_exceeds_red", wb_tungsten[3] > wb_tungsten[0] * 1.8f);

    // Bradford adaptation from D65 to D65 must equal identity matrix
    Mat3 id_brad = compute_bradford_adaptation_to_d65(Vec3{0.95047, 1.0, 1.08883});
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            check_near("bradford_d65_identity", id_brad(r, c), (r == c ? 1.0 : 0.0), 1e-6);
        }
    }

    // Lateral CA zero-distortion identity + nonzero radial red shift verification
    const int w = 32, h = 32;
    std::vector<float> rgb(static_cast<size_t>(w) * h * 3, 0.0f);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const size_t i = (static_cast<size_t>(y) * w + x) * 3;
            rgb[i + 0] = static_cast<float>(x) / 31.0f;
            rgb[i + 1] = 0.5f;
            rgb[i + 2] = static_cast<float>(y) / 31.0f;
        }
    }
    LateralCaConfig ca_cfg;
    ca_cfg.width = w;
    ca_cfg.height = h;
    ca_cfg.red_k1 = 0.02f;
    auto ca_out = correct_lateral_chromatic_aberration(rgb.data(), ca_cfg);
    // Green channel untouched; optical center pixel unaffected; edge red shifted slightly inward/outward
    check_near("ca_green_untouched", ca_out[(16u * w + 28u) * 3u + 1u], 0.5, 1e-6);
    check_near("ca_center_red_untouched", ca_out[(16u * w + 16u) * 3u + 0u], rgb[(16u * w + 16u) * 3u + 0u], 1e-3);
    check_true("ca_edge_red_shifted", ca_out[(16u * w + 30u) * 3u + 0u] > rgb[(16u * w + 30u) * 3u + 0u]);
    std::cout << "[PASS] test_color_calibration_and_lateral_ca\n";
}

// ---------------------------------------------------------------------------
// Test 13: Long-Exposure Dark-Frame Matching Gate & 3x3 Bayer Hot-Pixel Median
// ---------------------------------------------------------------------------
void test_dark_frame_subtraction_and_matching() {
    const int w = 16, h = 16;
    std::vector<float> light(static_cast<size_t>(w) * h, 0.25f);
    std::vector<float> dark(static_cast<size_t>(w) * h, 0.05f);

    // Fixed thermal amp-glow pixel present in both light & dark
    light[4u * w + 4u] = 0.65f;
    dark[4u * w + 4u] = 0.45f;
    // Residual cosmic/hot spike only in light frame at (8, 8)
    light[8u * w + 8u] = 0.95f;

    DarkFrameMetadata lm{w, h, 800, 15'000'000'000LL, 32.0f};
    DarkFrameMetadata dm_ok{w, h, 800, 15'010'000'000LL, 34.2f};

    auto res = subtract_dark_frame_bayer(light.data(), dark.data(), lm, dm_ok);
    check_true("dark_match_ok", res.status == DarkFrameMatchStatus::MATCHED);
    check_near("dark_amp_glow_removed", res.calibrated_cfa[4u * w + 4u], 0.20, 1e-5);
    check_near("dark_residual_hot_suppressed", res.calibrated_cfa[8u * w + 8u], 0.20, 1e-5);
    check_true("dark_hot_count_positive", res.suppressed_hot_pixels >= 1);

    // Reject ISO mismatch
    DarkFrameMetadata dm_iso = dm_ok;
    dm_iso.iso = 1600;
    auto res_iso = subtract_dark_frame_bayer(light.data(), dark.data(), lm, dm_iso);
    check_true("dark_reject_iso", res_iso.status == DarkFrameMatchStatus::ISO_MISMATCH);
    check_true("dark_reject_iso_empty", res_iso.calibrated_cfa.empty());

    // Reject exposure mismatch (> 1 frame tolerance)
    DarkFrameMetadata dm_exp = dm_ok;
    dm_exp.exposure_time_ns = 14'000'000'000LL;
    auto res_exp = subtract_dark_frame_bayer(light.data(), dark.data(), lm, dm_exp);
    check_true("dark_reject_exp", res_exp.status == DarkFrameMatchStatus::EXPOSURE_MISMATCH);

    // Reject temperature delta >= 3.0 C
    DarkFrameMetadata dm_temp = dm_ok;
    dm_temp.temperature_c = 35.5f;
    auto res_temp = subtract_dark_frame_bayer(light.data(), dark.data(), lm, dm_temp);
    check_true("dark_reject_temp", res_temp.status == DarkFrameMatchStatus::TEMPERATURE_MISMATCH);

    std::cout << "[PASS] test_dark_frame_subtraction_and_matching\n";
}

// ---------------------------------------------------------------------------
// Test 14: Tiled PatchMatch Healing Brush (Non-Generative Exemplar Reconstruction)
// ---------------------------------------------------------------------------
void test_patchmatch_tiled_healing() {
    const int w = 64, h = 64;
    std::vector<uint8_t> rgb(static_cast<size_t>(w) * h * 3u);
    std::vector<uint8_t> mask(static_cast<size_t>(w) * h, 0);

    // Uniform warm sky texture RGB(180, 140, 110) with a black dust spot in the center (8x8)
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const size_t i = static_cast<size_t>(y) * w + static_cast<size_t>(x);
            rgb[i * 3 + 0] = 180;
            rgb[i * 3 + 1] = 140;
            rgb[i * 3 + 2] = 110;
            if (x >= 28 && x < 36 && y >= 28 && y < 36) {
                rgb[i * 3 + 0] = 5;
                rgb[i * 3 + 1] = 5;
                rgb[i * 3 + 2] = 5;
                mask[i] = 255;
            }
        }
    }

    PatchMatchConfig cfg;
    cfg.tile_size = 256;
    cfg.max_search_radius = 48;
    cfg.iterations = 4;
    auto healed = patchmatch_heal_rgb8(rgb.data(), mask.data(), w, h, cfg);
    check_true("pm_tiles_processed", healed.tiles_processed == 1);
    check_true("pm_healed_count", healed.healed_pixels == 64);

    // Center pixel must now closely match surrounding warm sky (180, 140, 110)
    const size_t c = (32u * w + 32u) * 3u;
    check_true("pm_center_r_reconstructed", healed.rgb8_out[c + 0] >= 170);
    check_true("pm_center_g_reconstructed", healed.rgb8_out[c + 1] >= 130);
    check_true("pm_center_b_reconstructed", healed.rgb8_out[c + 2] >= 100);
    std::cout << "[PASS] test_patchmatch_tiled_healing\n";
}

// ---------------------------------------------------------------------------
// Test 15: Monotone Curves, OKLab 3-Way Wheels, 8-Bin HSL, U-Point & Double Exposure
// ---------------------------------------------------------------------------
void test_darkroom_color_ops() {
    // 1. Monotone cubic Hermite curve never overshoots [0, 1] and preserves monotonicity
    auto lut = build_monotone_curve_lut_256({{0.0f, 0.0f}, {0.25f, 0.15f}, {0.75f, 0.88f}, {1.0f, 1.0f}});
    for (int i = 1; i < 256; ++i) {
        check_true("curve_monotone", lut[static_cast<size_t>(i)] + 1e-5f >= lut[static_cast<size_t>(i - 1)]);
    }
    check_near("curve_mid_lifted", lut[192], 0.88, 0.02);

    // 2. 3-way OKLab wheels + 8-bin HSL shift shadows toward cool frost (-b) cleanly
    std::vector<float> img(4 * 3, 0.04f); // Dark shadow patch
    ThreeWayColorGradeParams wheels;
    wheels.lift.b_shift = -0.06f; // Cool blue shadows
    std::array<HslBinAdjustment, 8> hsl{};
    apply_oklab_wheels_and_hsl(img.data(), 2, 2, wheels, hsl);
    check_true("wheel_cool_shadows_blue_exceeds_red", img[2] > img[0] * 1.15f);

    // 3. Edge-aware U-Point brightens matching side without bleeding strongly into opposite color
    const int uw = 8, uh = 8;
    std::vector<float> split_img(static_cast<size_t>(uw) * uh * 3u);
    for (int y = 0; y < uh; ++y) {
        for (int x = 0; x < uw; ++x) {
            const size_t i = (static_cast<size_t>(y) * uw + static_cast<size_t>(x)) * 3u;
            if (x < 4) { split_img[i] = 0.4f; split_img[i + 1] = 0.4f; split_img[i + 2] = 0.4f; }
            else       { split_img[i] = 0.02f; split_img[i + 1] = 0.02f; split_img[i + 2] = 0.02f; }
        }
    }
    UPointControlAdjustment up{0.25f, 0.5f, 0.55f, 0.25f, 0.18f, 0.0f, 0.0f};
    apply_upoint_control_points(split_img.data(), uw, uh, {up});
    const float left_val = split_img[(4u * uw + 2u) * 3u];
    const float right_val = split_img[(4u * uw + 5u) * 3u];
    check_true("upoint_brightened_target", left_val > 0.55f);
    check_true("upoint_edge_protected_dark_side", right_val < 0.08f);

    // 4. Double exposure Screen mode
    std::vector<float> base(4 * 3, 0.5f);
    std::vector<float> ov(4 * 3, 0.5f);
    auto comp = composite_double_exposure_linear(base.data(), ov.data(), 2, 2, DoubleExposureMode::SCREEN, 1.0f);
    check_near("double_exp_screen", comp[0], 0.75, 1e-4);
    std::cout << "[PASS] test_darkroom_color_ops\n";
}

// ---------------------------------------------------------------------------
// Test 16: SMPTE ST 12-1 Drop-Frame & Non-Drop-Frame Timecode Exactness
// ---------------------------------------------------------------------------
void test_smpte_timecode() {
    // Non-drop 24fps roundtrip: 01:02:03:12
    SmpteTimecode ndf{1, 2, 3, 12, 24, false};
    const int64_t fn24 = smpte_to_frame_number(ndf);
    check_true("smpte_24_exact", fn24 == (3723LL * 24 + 12));
    check_true("smpte_24_format", frame_number_to_smpte(fn24, 24, false).format() == "01:02:03:12");

    // Drop-frame 29.97 (nominal 30): frame 1799 -> 00:00:59;29, frame 1800 -> skips ;00,;01 -> 00:01:00;02!
    check_true("smpte_df_1799", frame_number_to_smpte(1799, 30, true).format() == "00:00:59;29");
    check_true("smpte_df_1800_drops_2", frame_number_to_smpte(1800, 30, true).format() == "00:01:00;02");
    // 10th minute does NOT drop frames: 00:10:00;00 == frame 17982
    SmpteTimecode ten_min{0, 10, 0, 0, 30, true};
    const int64_t fn10 = smpte_to_frame_number(ten_min);
    check_true("smpte_df_10min_exact", fn10 == 17982);
    check_true("smpte_df_10min_roundtrip", frame_number_to_smpte(fn10, 30, true).format() == "00:10:00;00");
    std::cout << "[PASS] test_smpte_timecode\n";
}

// ---------------------------------------------------------------------------
// Test 17: ISOBMFF Post-Process Patcher (moov/trak[tmcd] + stco fixup + markers)
// ---------------------------------------------------------------------------
void test_isobmff_tmcd_patcher() {
    auto push_u32 = [](std::vector<uint8_t>& v, uint32_t x) {
        v.push_back(static_cast<uint8_t>((x >> 24) & 0xFF));
        v.push_back(static_cast<uint8_t>((x >> 16) & 0xFF));
        v.push_back(static_cast<uint8_t>((x >> 8) & 0xFF));
        v.push_back(static_cast<uint8_t>(x & 0xFF));
    };
    auto push_cc = [](std::vector<uint8_t>& v, const char cc[4]) {
        v.insert(v.end(), cc, cc + 4);
    };

    // Synthetic minimal MP4: [ftyp(16)] + [moov(with stco pointing to mdat)] + [mdat(16)]
    std::vector<uint8_t> mp4;
    // ftyp (16 bytes)
    push_u32(mp4, 16); push_cc(mp4, "ftyp"); push_cc(mp4, "mp42"); push_u32(mp4, 0);
    // moov (28 bytes: 8 hdr + 20 stco pointing at offset 16+28+8 = 52)
    push_u32(mp4, 28); push_cc(mp4, "moov");
    push_u32(mp4, 20); push_cc(mp4, "stco"); push_u32(mp4, 0); push_u32(mp4, 1); push_u32(mp4, 52);
    // mdat (16 bytes)
    push_u32(mp4, 16); push_cc(mp4, "mdat"); push_u32(mp4, 0xDEADBEEFu); push_u32(mp4, 0xCAFEBABEu);

    IsobmffPatchConfig cfg;
    cfg.start_timecode = SmpteTimecode{10, 0, 0, 0, 24, false};
    cfg.duration_frames = 240;
    cfg.reel_name = "A001";
    cfg.markers = {{1200, "Good Take"}};

    auto res = patch_isobmff_with_tmcd_and_markers(mp4.data(), mp4.size(), cfg);
    check_true("isobmff_patch_ok", res.success);
    check_true("isobmff_moov_before_mdat", res.moov_preceded_mdat);
    check_true("isobmff_stco_shifted", res.patched_chunk_offset_boxes == 1);

    // Verify `tmcd` handler and `EFMD` marker metadata exist inside patched MP4
    const std::string bytes_str(reinterpret_cast<const char*>(res.patched_mp4.data()), res.patched_mp4.size());
    check_true("isobmff_contains_tmcd_handler", bytes_str.find("tmcd") != std::string::npos);
    check_true("isobmff_contains_efmd_markers", bytes_str.find("Good Take") != std::string::npos);
    check_true("isobmff_contains_tc_string", bytes_str.find("10:00:00:00") != std::string::npos);
    std::cout << "[PASS] test_isobmff_tmcd_patcher\n";
}

// ---------------------------------------------------------------------------
// Test 18: IEC 60268-10 Stereo VU / PPM Ballistic Audio Metering
// ---------------------------------------------------------------------------
void test_audio_vu_ppm_metering() {
    // 1 kHz stereo sine: Left at -6 dBFS (~0.5 peak, -9.01 dBFS RMS), Right at full scale (clipping)
    const int sr = 48000;
    const size_t n = 1024;
    std::vector<int16_t> pcm(n * 2);
    for (size_t i = 0; i < n; ++i) {
        const double ph = 2.0 * 3.14159265358979323846 * 1000.0 * static_cast<double>(i) / static_cast<double>(sr);
        const double s = std::sin(ph);
        pcm[i * 2 + 0] = static_cast<int16_t>(std::lrint(s * 16384.0)); // -6.02 dBFS peak
        pcm[i * 2 + 1] = static_cast<int16_t>(std::lrint(s * 32767.0)); // 0 dBFS peak (clip)
    }

    auto m = measure_pcm16_vu_ppm(pcm.data(), n, 2, -96.0f, -96.0f, -96.0f, -96.0f, sr);
    check_near("audio_ppm_l_neg6db", m.ppm_left_dbfs, -6.02, 0.25);
    check_near("audio_vu_l_rms_neg9db", m.vu_left_dbfs, -9.03, 0.25);
    check_true("audio_l_not_clipped", !m.clipped_left);
    check_true("audio_r_clipped_detected", m.clipped_right);

    // Silence block after hot block must show smooth PPM decay rather than instant drop to -96
    std::vector<int16_t> silence(n * 2, 0);
    auto m2 = measure_pcm16_vu_ppm(silence.data(), n, 2, m.ppm_left_dbfs, m.ppm_right_dbfs,
                                   m.peak_hold_left_dbfs, m.peak_hold_right_dbfs, sr);
    check_true("audio_ppm_ballistic_decay", m2.ppm_left_dbfs < m.ppm_left_dbfs && m2.ppm_left_dbfs > -10.0f);
    std::cout << "[PASS] test_audio_vu_ppm_metering\n";
}

// ---------------------------------------------------------------------------
// Test 19: Soft-Knee Audio Clip Guard Limiter (-1.0 dBFS Ceiling)
// ---------------------------------------------------------------------------
void test_audio_clip_guard_limiter() {
    const int sr = 48000;
    const size_t n = 2048;
    std::vector<int16_t> pcm(n * 2);
    for (size_t i = 0; i < n; ++i) {
        const double ph = 2.0 * 3.14159265358979323846 * 440.0 * static_cast<double>(i) / static_cast<double>(sr);
        // Hot 0 dBFS signal that would clip without limiter
        const int16_t v = static_cast<int16_t>(std::lrint(std::sin(ph) * 32767.0));
        pcm[i * 2 + 0] = v;
        pcm[i * 2 + 1] = v;
    }

    AudioClipGuardConfig cfg;
    cfg.ceiling_dbfs = -1.0f;
    cfg.knee_db = 4.0f;
    cfg.sample_rate_hz = sr;
    auto res = apply_pcm16_clip_guard(pcm.data(), n, 2, cfg);

    check_true("clip_guard_applied_gr", res.max_gain_reduction_db > 0.5f);
    check_true("clip_guard_samples_limited", res.samples_limited > 100);
    check_true("clip_guard_respects_ceiling", res.output_peak_dbfs <= -0.95f);

    // Confirm zero raw digital clip samples remain
    auto post = measure_pcm16_vu_ppm(pcm.data(), n, 2, -96.0f, -96.0f, -96.0f, -96.0f, sr);
    check_true("clip_guard_eliminates_clip_led", !post.clipped_left && !post.clipped_right);
    std::cout << "[PASS] test_audio_clip_guard_limiter (GR=" << res.max_gain_reduction_db << " dB, peak=" << res.output_peak_dbfs << " dBFS)\n";
}

// ---------------------------------------------------------------------------
// Tests 20-27: Sprint E Stage 1 JNI-shape computational bridge verification
// ---------------------------------------------------------------------------
void test_jni_radiance_merge() {
    const int w = 16, h = 16, ch = 1;
    const size_t n = static_cast<size_t>(w) * h * ch;
    std::vector<float> stacked(n * 3);
    const double exps[3] = {0.005, 0.020, 0.080};
    const double isos[3] = {100.0, 100.0, 100.0};
    // True scene radiance = 25.0 -> short=0.125, mid=0.50, long=2.0(clipped)
    for (size_t i = 0; i < n; ++i) {
        stacked[0 * n + i] = 0.125f;
        stacked[1 * n + i] = 0.500f;
        stacked[2 * n + i] = 1.000f; // clipped
    }
    // Inject ghost outlier into pixel 42 on frames 0 and 2 (majority disagree with ref=1)
    stacked[0 * n + 42] = 0.90f;
    stacked[2 * n + 42] = 0.01f;

    auto out = bridge_radiance_merge(stacked.data(), 3, w, h, ch, 0, exps, isos, 1e-4f, 1e-6f, 1, 3.0f, true);
    check_true("jni_radiance_size", out.size() == n);
    check_near("jni_radiance_val", out[10], 25.0, 0.5);
    check_near("jni_radiance_ghost_prefers_ref", out[42], 25.0, 0.5);
    std::cout << "[PASS] test_jni_radiance_merge\n";
}

void test_jni_tile_align() {
    const int w = 96, h = 96;
    std::vector<uint8_t> ref(w * h), tgt(w * h);
    auto pattern = [](int x, int y) -> uint8_t {
        const double v = 128.0 + 60.0 * std::sin(x * 0.13) * std::cos(y * 0.11)
            + 40.0 * std::sin((x + y) * 0.07);
        return static_cast<uint8_t>(std::clamp(std::lround(v), 0L, 255L));
    };
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            ref[y * w + x] = pattern(x, y);
            tgt[y * w + x] = pattern(x - 3, y + 2);
        }
    }
    auto packed = bridge_tile_align(ref.data(), tgt.data(), w, h, 3, 16, 4, 24.0f);
    check_true("jni_tile_align_nonempty", packed.size() > 2);
    const int gw = static_cast<int>(packed[0]);
    const int gh = static_cast<int>(packed[1]);
    check_true("jni_tile_align_dims", packed.size() == static_cast<size_t>(2 + 2 * gw * gh));
    const int center = (gh / 2) * gw + (gw / 2);
    const float u = packed[2 + center];
    const float v = packed[2 + gw * gh + center];
    check_near("jni_tile_align_u", u, 3.0, 0.6);
    check_near("jni_tile_align_v", v, -2.0, 0.6);
    std::cout << "[PASS] test_jni_tile_align (u=" << u << ", v=" << v << ")\n";
}

void test_jni_rolling_shutter_strips() {
    std::vector<double> gyro;
    for (int i = 0; i <= 100; ++i) {
        double t = i * 0.001;
        gyro.push_back(t); gyro.push_back(0.0); gyro.push_back(0.5 * t); gyro.push_back(0.0);
    }
    auto homos = bridge_rolling_shutter_strips(
        3000.0, 3000.0, 2000.0, 1500.0, gyro.data(), 101, 0.0, 0.033, 0.020, 3000, 16
    );
    check_true("jni_rs_count", homos.size() == 16 * 9);
    // H(2,2) should be ~1.0 for every strip
    check_near("jni_rs_h22", homos[8], 1.0, 1e-3);
    std::cout << "[PASS] test_jni_rolling_shutter_strips\n";
}

void test_jni_focus_stack() {
    const int w = 32, h = 32;
    const size_t n = static_cast<size_t>(w) * h * 3;
    std::vector<float> stacked(n * 2, 0.2f);
    // Frame 0 sharp on left half (checkerboard), Frame 1 sharp on right half
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const float chk = ((x + y) % 2 == 0) ? 0.8f : 0.1f;
            const size_t idx = (static_cast<size_t>(y) * w + x) * 3;
            const float v0 = (x < w / 2) ? chk : 0.45f;
            const float v1 = (x >= w / 2) ? chk : 0.45f;
            for (int c = 0; c < 3; ++c) {
                stacked[0 * n + idx + c] = v0;
                stacked[1 * n + idx + c] = v1;
            }
        }
    }
    auto fused = bridge_focus_stack(stacked.data(), 2, w, h, 3, 12.0f, false);
    check_true("jni_focus_stack_size", fused.size() == n);
    // Both left and right halves should retain sharp contrast
    float left_diff = std::abs(fused[(16 * w + 6) * 3] - fused[(16 * w + 7) * 3]);
    float right_diff = std::abs(fused[(16 * w + 24) * 3] - fused[(16 * w + 25) * 3]);
    check_true("jni_focus_stack_left_sharp", left_diff > 0.25f);
    check_true("jni_focus_stack_right_sharp", right_diff > 0.25f);
    std::cout << "[PASS] test_jni_focus_stack\n";
}

void test_jni_virtual_nd() {
    const int w = 24, h = 24;
    const size_t n = static_cast<size_t>(w) * h * 3;
    std::vector<float> stacked(n * 3, 0.3f);
    // Frame 1 has high edge energy (splash)
    for (int y = 4; y < 20; ++y) {
        for (int x = 4; x < 20; ++x) {
            const float v = ((x + y) % 2 == 0) ? 0.95f : 0.05f;
            const size_t idx = (static_cast<size_t>(y) * w + x) * 3;
            stacked[1 * n + idx + 0] = v;
            stacked[1 * n + idx + 1] = v;
            stacked[1 * n + idx + 2] = v;
        }
    }
    int peak_idx = -1;
    auto merged = bridge_virtual_nd(stacked.data(), 3, w, h, nullptr, nullptr, 2, true, &peak_idx);
    check_true("jni_virtual_nd_size", merged.size() == n);
    check_true("jni_virtual_nd_peak_idx", peak_idx == 1);
    std::cout << "[PASS] test_jni_virtual_nd (peak=" << peak_idx << ")\n";
}

void test_jni_bayer_kernel_merge() {
    const int w = 16, h = 16;
    const size_t n = static_cast<size_t>(w) * h;
    std::vector<float> stacked(n * 3);
    for (int f = 0; f < 3; ++f) {
        for (int y = 0; y < h; ++y) {
            for (int x = 0; x < w; ++x) {
                const int c = bayer_channel_at(x, y, BayerPattern::RGGB);
                stacked[static_cast<size_t>(f) * n + y * w + x] = (c == 0) ? 0.6f : ((c == 3) ? 0.2f : 0.4f);
            }
        }
    }
    const float shifts[6] = {0.0f, 0.0f, 0.25f, 0.0f, 0.0f, 0.25f};
    auto rgb = bridge_bayer_kernel_merge(stacked.data(), 3, w, h, 0, 0, shifts, 0.75f, 1.5f, 0.08f);
    check_true("jni_bayer_merge_size", rgb.size() == n * 3);
    const size_t mid = (8 * w + 8) * 3;
    check_near("jni_bayer_merge_r", rgb[mid + 0], 0.6, 0.08);
    check_near("jni_bayer_merge_g", rgb[mid + 1], 0.4, 0.08);
    check_near("jni_bayer_merge_b", rgb[mid + 2], 0.2, 0.08);
    std::cout << "[PASS] test_jni_bayer_kernel_merge\n";
}

void test_jni_guided_filter() {
    const int w = 16, h = 16;
    std::vector<float> guide(w * h, 0.2f);
    std::vector<float> mask(4 * 4, 0.0f);
    for (int y = 0; y < h; ++y) {
        for (int x = w / 2; x < w; ++x) guide[y * w + x] = 0.9f;
    }
    for (int y = 0; y < 4; ++y) {
        for (int x = 2; x < 4; ++x) mask[y * 4 + x] = 1.0f;
    }
    auto refined = bridge_guided_filter(guide.data(), w, h, mask.data(), 4, 4, 2, 1e-3f);
    check_true("jni_guided_filter_size", refined.size() == static_cast<size_t>(w * h));
    check_true("jni_guided_filter_left_low", refined[8 * w + 2] < 0.25f);
    check_true("jni_guided_filter_right_high", refined[8 * w + 13] > 0.75f);
    std::cout << "[PASS] test_jni_guided_filter\n";
}

void test_jni_super_res_and_fallback() {
    const int w = 16, h = 16;
    const size_t n = static_cast<size_t>(w) * h * 3;
    std::vector<float> stacked(n * 4, 0.5f);
    // 4 frames covering all 4 sub-pixel quadrants with micro-shifts <= 0.5px -> achieves real super-res
    const float good_shifts[8] = {0.0f, 0.0f, 0.5f, 0.0f, 0.0f, 0.5f, 0.45f, 0.45f};
    auto sr = bridge_super_res_2x(stacked.data(), 4, w, h, good_shifts, 0);
    check_true("jni_super_res_achieved", sr.achieved_super_res);
    check_true("jni_super_res_2x_size", sr.rgb_2x.size() == static_cast<size_t>(w * 2 * h * 2 * 3));
    check_near("jni_super_res_value", sr.rgb_2x[(16 * w * 2 + 16) * 3], 0.5, 0.05);

    // Zero shifts (identical frames, only 1 quadrant covered) -> honest fallback to Lanczos-3 2x
    const float zero_shifts[8] = {0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f};
    auto fb = bridge_super_res_2x(stacked.data(), 4, w, h, zero_shifts, 0);
    check_true("jni_super_res_honest_fallback", !fb.achieved_super_res);
    check_true("jni_super_res_fallback_2x_size", fb.rgb_2x.size() == static_cast<size_t>(w * 2 * h * 2 * 3));
    std::cout << "[PASS] test_jni_super_res_and_fallback\n";
}

// ---------------------------------------------------------------------------
// Test 28: Stage 3.3 Streaming ISOBMFF tmcd patcher on a synthetic 300 MB file
// ---------------------------------------------------------------------------
void test_isobmff_streaming_300mb_file() {
    const std::string in_path = "emberfrost_test_300mb_in.mp4";
    const std::string out_path = "emberfrost_test_300mb_out.mp4";

    auto push_u32 = [](std::vector<uint8_t>& v, uint32_t x) {
        v.push_back(static_cast<uint8_t>((x >> 24) & 0xFF));
        v.push_back(static_cast<uint8_t>((x >> 16) & 0xFF));
        v.push_back(static_cast<uint8_t>((x >> 8) & 0xFF));
        v.push_back(static_cast<uint8_t>(x & 0xFF));
    };
    auto push_tag = [](std::vector<uint8_t>& v, const char t[4]) {
        v.insert(v.end(), t, t + 4);
    };

    // Build ftyp + 300 MB mdat (stream-written in 1 MB chunks, never allocating 300 MB!) + trailing moov
    const uint64_t mdat_payload_bytes = 300ull * 1024ull * 1024ull;
    const uint64_t mdat_box_size = 8ull + mdat_payload_bytes;

    std::vector<uint8_t> ftyp;
    push_u32(ftyp, 20); push_tag(ftyp, "ftyp"); push_tag(ftyp, "isom"); push_u32(ftyp, 0x200); push_tag(ftyp, "mp42");

    std::vector<uint8_t> mdat_hdr;
    push_u32(mdat_hdr, static_cast<uint32_t>(mdat_box_size)); push_tag(mdat_hdr, "mdat");

    std::vector<uint8_t> mvhd;
    push_u32(mvhd, 24); push_tag(mvhd, "mvhd");
    for (int i = 0; i < 16; ++i) mvhd.push_back(0);
    std::vector<uint8_t> moov;
    push_u32(moov, static_cast<uint32_t>(8 + mvhd.size())); push_tag(moov, "moov");
    moov.insert(moov.end(), mvhd.begin(), mvhd.end());

    {
        std::ofstream f(in_path, std::ios::binary | std::ios::trunc);
        check_true("stream_300mb_open_in", f.is_open());
        f.write(reinterpret_cast<const char*>(ftyp.data()), static_cast<std::streamsize>(ftyp.size()));
        f.write(reinterpret_cast<const char*>(mdat_hdr.data()), static_cast<std::streamsize>(mdat_hdr.size()));
        std::vector<uint8_t> chunk(1024 * 1024, 0x2A);
        for (int mb = 0; mb < 300; ++mb) {
            f.write(reinterpret_cast<const char*>(chunk.data()), static_cast<std::streamsize>(chunk.size()));
        }
        f.write(reinterpret_cast<const char*>(moov.data()), static_cast<std::streamsize>(moov.size()));
        f.flush();
    }

    IsobmffPatchConfig cfg;
    cfg.start_timecode = SmpteTimecode{1, 2, 3, 4, 30, false};
    cfg.duration_frames = 900;
    cfg.reel_name = "EF300";
    cfg.camera_metadata_json = "{\"mode\":\"4K30\"}";

    auto res = patch_isobmff_file_streaming(in_path, out_path, cfg);
    check_true("stream_300mb_success", res.success);
    check_true("stream_300mb_grew", res.output_bytes_written > mdat_box_size + moov.size());

    // Read ONLY the last 4 KB of the patched 300 MB output to verify tmcd + EFMD tags!
    {
        std::ifstream out_f(out_path, std::ios::binary | std::ios::ate);
        check_true("stream_300mb_open_out", out_f.is_open());
        const std::streamoff sz = out_f.tellg();
        const std::streamoff tail_len = std::min<std::streamoff>(sz, 4096);
        out_f.seekg(sz - tail_len, std::ios::beg);
        std::string tail(static_cast<size_t>(tail_len), '\0');
        out_f.read(tail.data(), tail_len);
        check_true("stream_300mb_has_tmcd", tail.find("tmcd") != std::string::npos);
        check_true("stream_300mb_has_efmd", tail.find("EFMD") != std::string::npos);
        check_true("stream_300mb_has_reel", tail.find("EF300") != std::string::npos);
    }

    std::remove(in_path.c_str());
    std::remove(out_path.c_str());
    std::cout << "[PASS] test_isobmff_streaming_300mb_file (" << (res.output_bytes_written / (1024 * 1024)) << " MiB streamed)\n";
}

void test_panorama_horizontal_stitcher() {
    const int fullW = 96;
    const int h = 48;
    std::vector<float> scene(static_cast<size_t>(fullW) * h * 3u);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < fullW; ++x) {
            const size_t i = (static_cast<size_t>(y) * fullW + x) * 3u;
            scene[i + 0] = 0.5f + 0.4f * std::sin(x * 0.25f) * std::cos(y * 0.2f);
            scene[i + 1] = 0.4f + 0.35f * std::cos(x * 0.18f + y * 0.12f);
            scene[i + 2] = 0.3f + 0.3f * std::sin((x + y) * 0.15f);
        }
    }
    const int cropW = 64;
    const int shiftX = 24;
    std::vector<float> f1(static_cast<size_t>(cropW) * h * 3u);
    std::vector<float> f2(static_cast<size_t>(cropW) * h * 3u);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < cropW; ++x) {
            for (int c = 0; c < 3; ++c) {
                f1[(y * cropW + x) * 3 + c] = scene[(y * fullW + x) * 3 + c];
                f2[(y * cropW + x) * 3 + c] = scene[(y * fullW + (x + shiftX)) * 3 + c];
            }
        }
    }
    std::vector<emberfrost::nature::PanoramaFrameView> frames = {
        {f1.data(), cropW, h},
        {f2.data(), cropW, h}
    };
    auto stitched = emberfrost::nature::stitchPanoramaHorizontal(frames, 4);
    check_true("pano_ok", stitched.ok);
    check_true("pano_shift_close", std::abs(stitched.offsetX[1] - shiftX) <= 2);
    check_true("pano_canvas_wider", stitched.width >= cropW + shiftX - 2);
    std::cout << "[PASS] test_panorama_horizontal_stitcher (canvas=" << stitched.width << "x" << stitched.height << ")\n";
}

void test_raw_security_guards_and_dng_profile() {
    const uint8_t dngHdr[16] = {'I','I', 0x2A, 0x00, 0x08, 0,0,0,0,0,0,0,0,0,0,0};
    auto okDng = emberfrost::color::validateRawHeaderSecurity(dngHdr, 16, 48ULL * 1024 * 1024, 8000, 6000);
    check_true("raw_guard_accepts_dng", okDng.allowed);

    const uint8_t cr3Hdr[16] = {0,0,0,24,'f','t','y','p','c','r','x',' ',0,0,0,0};
    auto okCr3 = emberfrost::color::validateRawHeaderSecurity(cr3Hdr, 16, 32ULL * 1024 * 1024, 6000, 4000);
    check_true("raw_guard_accepts_cr3", okCr3.allowed);

    auto tooBig = emberfrost::color::validateRawHeaderSecurity(dngHdr, 16, 300ULL * 1024 * 1024, 8000, 6000);
    check_true("raw_guard_blocks_over_250mb", !tooBig.allowed);

    auto tooManyPx = emberfrost::color::validateRawHeaderSecurity(dngHdr, 16, 50ULL * 1024 * 1024, 15000, 10000);
    check_true("raw_guard_blocks_over_100mp", !tooManyPx.allowed);

    emberfrost::color::DualIlluminantDngProfile prof{};
    prof.colorMatrixStdA = {0.72f, -0.20f, -0.06f, -0.42f, 1.24f, 0.21f, -0.05f, 0.19f, 0.71f};
    prof.colorMatrixD65 = {0.67f, -0.17f, -0.05f, -0.37f, 1.18f, 0.18f, -0.04f, 0.16f, 0.66f};
    auto m5500 = emberfrost::color::computeIlluminantAdaptiveCameraToSrgbMatrix(prof, 5500.0f);
    check_near("dng_row0_white_balance", m5500[0] + m5500[1] + m5500[2], 1.0, 1e-4);
    check_near("dng_row1_white_balance", m5500[3] + m5500[4] + m5500[5], 1.0, 1e-4);
    check_near("dng_row2_white_balance", m5500[6] + m5500[7] + m5500[8], 1.0, 1e-4);
    std::cout << "[PASS] test_raw_security_guards_and_dng_profile\n";
}

void test_neon_vector_search_10k_benchmark() {
    const int numItems = 10000;
    const int dim = 128;
    std::vector<float> db(static_cast<size_t>(numItems) * dim, 0.0f);
    for (int i = 0; i < numItems; ++i) {
        db[static_cast<size_t>(i) * dim + (i % dim)] = 1.0f;
    }
    std::vector<float> query(dim, 0.0f);
    query[7] = 1.0f;
    std::fill(db.begin() + 4242 * dim, db.begin() + 4243 * dim, 0.0f);
    db[4242 * dim + 7] = 1.0f;
    db[4242 * dim + 8] = 0.05f;
    query[8] = 0.05f;

    const auto t0 = std::chrono::steady_clock::now();
    auto top = emberfrost::search::topKCosineSearch(query.data(), db.data(), numItems, dim, 5);
    const auto t1 = std::chrono::steady_clock::now();
    const double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();

    check_true("vector_search_returns_5", top.size() == 5u);
    check_true("vector_search_finds_4242_first", top[0].index == 4242);
    check_true("vector_search_fast_under_50ms", ms < 50.0);
    std::cout << "[PASS] test_neon_vector_search_10k_benchmark (" << ms << " ms for 10k items)\n";
}

} // namespace

int main() {
    test_intrinsics();
    test_gyro_integration();
    test_rolling_shutter_strips();
    test_tile_pyramid_alignment();
    test_m1_hdr_radiance_merge();
    test_m2_oklab_and_lut();
    test_p4_bayer_kernel_merge();
    test_guided_filter_and_virtual_gnd();
    test_n2_focus_stacking();
    test_n3_virtual_nd_and_peak_splash();
    test_bayer_hot_pixel_filter();
    test_color_calibration_and_lateral_ca();
    test_dark_frame_subtraction_and_matching();
    test_patchmatch_tiled_healing();
    test_darkroom_color_ops();
    test_smpte_timecode();
    test_isobmff_tmcd_patcher();
    test_audio_vu_ppm_metering();
    test_audio_clip_guard_limiter();
    test_jni_radiance_merge();
    test_jni_tile_align();
    test_jni_rolling_shutter_strips();
    test_jni_focus_stack();
    test_jni_virtual_nd();
    test_jni_bayer_kernel_merge();
    test_jni_guided_filter();
    test_jni_super_res_and_fallback();
    test_isobmff_streaming_300mb_file();
    test_panorama_horizontal_stitcher();
    test_raw_security_guards_and_dng_profile();
    test_neon_vector_search_10k_benchmark();

    if (g_failures > 0) {
        std::cerr << "\nTOTAL FAILURES: " << g_failures << "\n";
        return 1;
    }
    std::cout << "\nALL CORE-NATIVE C++20 TESTS PASSED.\n";
    return 0;
}
