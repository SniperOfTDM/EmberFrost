#include "darkroom/darkroom_color_ops.hpp"
#include "color/oklab_lut.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 2.0f * kPi;

inline float clamp01(float v) {
    return std::max(0.0f, std::min(1.0f, v));
}

inline float smoothstep(float edge0, float edge1, float x) {
    const float t = clamp01((x - edge0) / std::max(edge1 - edge0, 1e-6f));
    return t * t * (3.0f - 2.0f * t);
}

inline float wrap_angle_diff_rad(float a, float b) {
    float d = a - b;
    while (d > kPi) d -= kTwoPi;
    while (d < -kPi) d += kTwoPi;
    return d;
}

} // namespace

std::array<float, 256> build_monotone_curve_lut_256(const std::vector<CurveControlPoint>& raw_points) {
    std::array<float, 256> lut{};
    std::vector<CurveControlPoint> pts;
    pts.reserve(raw_points.size() + 2);
    for (const auto& p : raw_points) {
        pts.push_back(CurveControlPoint{clamp01(p.x), clamp01(p.y)});
    }
    if (pts.size() < 2) {
        for (int i = 0; i < 256; ++i) lut[static_cast<size_t>(i)] = static_cast<float>(i) / 255.0f;
        return lut;
    }
    std::sort(pts.begin(), pts.end(), [](const auto& a, const auto& b) { return a.x < b.x; });

    // Deduplicate near-identical x coordinates
    std::vector<CurveControlPoint> clean;
    clean.push_back(pts.front());
    for (size_t i = 1; i < pts.size(); ++i) {
        if (pts[i].x - clean.back().x > 1e-4f) {
            clean.push_back(pts[i]);
        } else {
            clean.back().y = pts[i].y;
        }
    }
    if (clean.size() < 2) {
        for (int i = 0; i < 256; ++i) lut[static_cast<size_t>(i)] = clean.front().y;
        return lut;
    }

    const size_t n = clean.size();
    std::vector<float> h(n - 1), delta(n - 1), m(n, 0.0f);
    for (size_t i = 0; i < n - 1; ++i) {
        h[i] = clean[i + 1].x - clean[i].x;
        delta[i] = (clean[i + 1].y - clean[i].y) / h[i];
    }

    m[0] = delta[0];
    m[n - 1] = delta[n - 2];
    for (size_t i = 1; i < n - 1; ++i) {
        if (delta[i - 1] * delta[i] <= 0.0f) {
            m[i] = 0.0f;
        } else {
            m[i] = 0.5f * (delta[i - 1] + delta[i]);
        }
    }

    // Fritsch-Carlson monotonicity constraint (prevents any spline overshoot)
    for (size_t i = 0; i < n - 1; ++i) {
        if (std::fabs(delta[i]) < 1e-7f) {
            m[i] = 0.0f;
            m[i + 1] = 0.0f;
        } else {
            const float a = m[i] / delta[i];
            const float b = m[i + 1] / delta[i];
            const float sq = a * a + b * b;
            if (sq > 9.0f) {
                const float tau = 3.0f / std::sqrt(sq);
                m[i] = tau * a * delta[i];
                m[i + 1] = tau * b * delta[i];
            }
        }
    }

    for (int i = 0; i < 256; ++i) {
        const float x = static_cast<float>(i) / 255.0f;
        if (x <= clean.front().x) {
            lut[static_cast<size_t>(i)] = clean.front().y;
            continue;
        }
        if (x >= clean.back().x) {
            lut[static_cast<size_t>(i)] = clean.back().y;
            continue;
        }
        size_t seg = 0;
        while (seg + 1 < n - 1 && x > clean[seg + 1].x) ++seg;
        const float t = (x - clean[seg].x) / h[seg];
        const float t2 = t * t;
        const float t3 = t2 * t;
        const float h00 = 2.0f * t3 - 3.0f * t2 + 1.0f;
        const float h10 = t3 - 2.0f * t2 + t;
        const float h01 = -2.0f * t3 + 3.0f * t2;
        const float h11 = t3 - t2;
        const float y = h00 * clean[seg].y + h10 * h[seg] * m[seg] +
                        h01 * clean[seg + 1].y + h11 * h[seg] * m[seg + 1];
        lut[static_cast<size_t>(i)] = clamp01(y);
    }

    return lut;
}

void apply_oklab_wheels_and_hsl(
    float* linear_rgb,
    int32_t width,
    int32_t height,
    const ThreeWayColorGradeParams& wheels,
    const std::array<HslBinAdjustment, 8>& hsl_bins
) {
    if (linear_rgb == nullptr || width <= 0 || height <= 0) return;

    bool any_hsl = false;
    for (const auto& b : hsl_bins) {
        if (std::fabs(b.hue_deg) > 1e-4f || std::fabs(b.saturation) > 1e-4f || std::fabs(b.lightness) > 1e-4f) {
            any_hsl = true;
            break;
        }
    }
    const bool any_wheel =
        std::fabs(wheels.lift.a_shift) > 1e-5f || std::fabs(wheels.lift.b_shift) > 1e-5f || std::fabs(wheels.lift.l_shift) > 1e-5f ||
        std::fabs(wheels.gamma.a_shift) > 1e-5f || std::fabs(wheels.gamma.b_shift) > 1e-5f || std::fabs(wheels.gamma.l_shift) > 1e-5f ||
        std::fabs(wheels.gain.a_shift) > 1e-5f || std::fabs(wheels.gain.b_shift) > 1e-5f || std::fabs(wheels.gain.l_shift) > 1e-5f;
    if (!any_hsl && !any_wheel) return;

    const size_t total = static_cast<size_t>(width) * static_cast<size_t>(height);
    constexpr float kBinWidthRad = kPi / 4.0f; // 45 degrees per equal bin

    for (size_t i = 0; i < total; ++i) {
        const float r = std::max(0.0f, linear_rgb[i * 3 + 0]);
        const float g = std::max(0.0f, linear_rgb[i * 3 + 1]);
        const float b = std::max(0.0f, linear_rgb[i * 3 + 2]);

        OkLab3d lab = linear_srgb_to_oklab(r, g, b);

        if (any_wheel) {
            const float L = clamp01(static_cast<float>(lab.L));
            const float w_shadow = 1.0f - smoothstep(0.08f, 0.52f, L);
            const float w_high = smoothstep(0.48f, 0.92f, L);
            const float w_mid = std::max(0.0f, 1.0f - w_shadow - w_high);

            lab.L = std::max(0.0, lab.L + w_shadow * wheels.lift.l_shift + w_mid * wheels.gamma.l_shift + w_high * wheels.gain.l_shift);
            lab.a += w_shadow * wheels.lift.a_shift + w_mid * wheels.gamma.a_shift + w_high * wheels.gain.a_shift;
            lab.b += w_shadow * wheels.lift.b_shift + w_mid * wheels.gamma.b_shift + w_high * wheels.gain.b_shift;
        }

        if (any_hsl) {
            const float chroma = static_cast<float>(std::sqrt(lab.a * lab.a + lab.b * lab.b));
            if (chroma > 1e-4f) {
                const float hue = static_cast<float>(std::atan2(lab.b, lab.a));
                float d_hue = 0.0f;
                float d_sat = 0.0f;
                float d_lum = 0.0f;

                for (int bin = 0; bin < 8; ++bin) {
                    const float center = static_cast<float>(bin) * kBinWidthRad;
                    const float diff = std::fabs(wrap_angle_diff_rad(hue, center));
                    if (diff < kBinWidthRad) {
                        const float w = 0.5f * (1.0f + std::cos(kPi * (diff / kBinWidthRad)));
                        d_hue += w * hsl_bins[static_cast<size_t>(bin)].hue_deg;
                        d_sat += w * hsl_bins[static_cast<size_t>(bin)].saturation;
                        d_lum += w * hsl_bins[static_cast<size_t>(bin)].lightness;
                    }
                }

                const float new_hue = hue + d_hue * (kPi / 180.0f);
                const float new_chroma = std::max(0.0f, chroma * (1.0f + d_sat));
                lab.a = static_cast<double>(new_chroma * std::cos(new_hue));
                lab.b = static_cast<double>(new_chroma * std::sin(new_hue));
                lab.L = std::max(0.0, lab.L + static_cast<double>(d_lum * std::min(1.0f, chroma * 6.0f)));
            }
        }

        double out_r = 0.0, out_g = 0.0, out_b = 0.0;
        oklab_to_linear_srgb(lab, out_r, out_g, out_b);
        linear_rgb[i * 3 + 0] = std::max(0.0f, static_cast<float>(out_r));
        linear_rgb[i * 3 + 1] = std::max(0.0f, static_cast<float>(out_g));
        linear_rgb[i * 3 + 2] = std::max(0.0f, static_cast<float>(out_b));
    }
}

void apply_upoint_control_points(
    float* linear_rgb,
    int32_t width,
    int32_t height,
    const std::vector<UPointControlAdjustment>& points
) {
    if (linear_rgb == nullptr || width <= 0 || height <= 0 || points.empty()) return;

    struct SampledAnchor {
        UPointControlAdjustment adj;
        OkLab3d anchor_lab;
        float cx;
        float cy;
        float inv_rad_sq;
    };

    const float fw = static_cast<float>(width);
    const float fh = static_cast<float>(height);
    const float diag = std::sqrt(fw * fw + fh * fh);

    std::vector<SampledAnchor> anchors;
    anchors.reserve(points.size());
    for (const auto& pt : points) {
        const int32_t sx = std::max(0, std::min(width - 1, static_cast<int32_t>(pt.norm_x * fw)));
        const int32_t sy = std::max(0, std::min(height - 1, static_cast<int32_t>(pt.norm_y * fh)));
        const size_t idx = static_cast<size_t>(sy) * static_cast<size_t>(width) + static_cast<size_t>(sx);
        const OkLab3d lab = linear_srgb_to_oklab(
            std::max(0.0f, linear_rgb[idx * 3 + 0]),
            std::max(0.0f, linear_rgb[idx * 3 + 1]),
            std::max(0.0f, linear_rgb[idx * 3 + 2])
        );
        const float rad_px = std::max(8.0f, pt.radius * diag * 0.5f);
        anchors.push_back(SampledAnchor{pt, lab, static_cast<float>(sx), static_cast<float>(sy), 1.0f / (rad_px * rad_px)});
    }

    for (int32_t y = 0; y < height; ++y) {
        for (int32_t x = 0; x < width; ++x) {
            const size_t idx = static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x);
            OkLab3d lab = linear_srgb_to_oklab(
                std::max(0.0f, linear_rgb[idx * 3 + 0]),
                std::max(0.0f, linear_rgb[idx * 3 + 1]),
                std::max(0.0f, linear_rgb[idx * 3 + 2])
            );

            bool touched = false;
            for (const auto& an : anchors) {
                const float dx = static_cast<float>(x) - an.cx;
                const float dy = static_cast<float>(y) - an.cy;
                const float d2 = (dx * dx + dy * dy) * an.inv_rad_sq;
                if (d2 > 4.0f) continue;

                // Edge-aware OKLab color similarity x radial Gaussian falloff
                const float dL = static_cast<float>(lab.L - an.anchor_lab.L);
                const float da = static_cast<float>(lab.a - an.anchor_lab.a);
                const float db = static_cast<float>(lab.b - an.anchor_lab.b);
                const float color_d2 = dL * dL + 4.0f * (da * da + db * db);
                const float sigma_c2 = 0.015f + 0.08f * clamp01(an.adj.feather);
                const float w = std::exp(-0.5f * d2) * std::exp(-color_d2 / sigma_c2);
                if (w < 1e-3f) continue;

                lab.L = std::max(0.0, lab.L + static_cast<double>(w * an.adj.brightness));
                lab.L = std::max(0.0, (lab.L - 0.5) * static_cast<double>(1.0f + w * an.adj.contrast) + 0.5);
                const double sat_mul = static_cast<double>(std::max(0.0f, 1.0f + w * an.adj.saturation));
                lab.a *= sat_mul;
                lab.b *= sat_mul;
                touched = true;
            }

            if (touched) {
                double out_r = 0.0, out_g = 0.0, out_b = 0.0;
                oklab_to_linear_srgb(lab, out_r, out_g, out_b);
                linear_rgb[idx * 3 + 0] = std::max(0.0f, static_cast<float>(out_r));
                linear_rgb[idx * 3 + 1] = std::max(0.0f, static_cast<float>(out_g));
                linear_rgb[idx * 3 + 2] = std::max(0.0f, static_cast<float>(out_b));
            }
        }
    }
}

std::vector<float> composite_double_exposure_linear(
    const float* base_rgb,
    const float* overlay_rgb,
    int32_t width,
    int32_t height,
    DoubleExposureMode mode,
    float opacity,
    float offset_norm_x,
    float offset_norm_y,
    float scale
) {
    if (base_rgb == nullptr || overlay_rgb == nullptr || width <= 0 || height <= 0) {
        return {};
    }
    const size_t total = static_cast<size_t>(width) * static_cast<size_t>(height);
    std::vector<float> out(total * 3u, 0.0f);
    const float alpha = clamp01(opacity);
    const float inv_scale = 1.0f / std::max(0.25f, std::min(4.0f, scale));
    const float cx = width * 0.5f;
    const float cy = height * 0.5f;

    for (int32_t y = 0; y < height; ++y) {
        for (int32_t x = 0; x < width; ++x) {
            const float sx = (static_cast<float>(x) - cx - offset_norm_x * width) * inv_scale + cx;
            const float sy = (static_cast<float>(y) - cy - offset_norm_y * height) * inv_scale + cy;
            const int32_t ix = std::max(0, std::min(width - 1, static_cast<int32_t>(std::lround(sx))));
            const int32_t iy = std::max(0, std::min(height - 1, static_cast<int32_t>(std::lround(sy))));

            const size_t dst_i = (static_cast<size_t>(y) * width + static_cast<size_t>(x)) * 3u;
            const size_t ov_i = (static_cast<size_t>(iy) * width + static_cast<size_t>(ix)) * 3u;

            for (int c = 0; c < 3; ++c) {
                const float a = std::max(0.0f, base_rgb[dst_i + c]);
                const float b = std::max(0.0f, overlay_rgb[ov_i + c]);
                float blended = a;
                switch (mode) {
                    case DoubleExposureMode::SCREEN:
                        blended = 1.0f - (1.0f - clamp01(a)) * (1.0f - clamp01(b));
                        break;
                    case DoubleExposureMode::LIGHTEN:
                        blended = std::max(a, b);
                        break;
                    case DoubleExposureMode::MULTIPLY:
                        blended = a * b;
                        break;
                    case DoubleExposureMode::OVERLAY:
                        blended = (a < 0.5f) ? (2.0f * a * b) : (1.0f - 2.0f * (1.0f - clamp01(a)) * (1.0f - clamp01(b)));
                        break;
                    case DoubleExposureMode::LINEAR_ADD:
                        blended = a + b;
                        break;
                }
                out[dst_i + c] = a + alpha * (blended - a);
            }
        }
    }
    return out;
}

} // namespace emberfrost
