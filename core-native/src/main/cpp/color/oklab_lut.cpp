#include "color/oklab_lut.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <sstream>

namespace emberfrost {

double srgb_to_linear(double c) {
    c = std::clamp(c, 0.0, 1.0);
    if (c <= 0.04045) {
        return c / 12.92;
    }
    return std::pow((c + 0.055) / 1.055, 2.4);
}

double linear_to_srgb(double u) {
    u = std::clamp(u, 0.0, 1.0);
    if (u <= 0.0031308) {
        return 12.92 * u;
    }
    return 1.055 * std::pow(u, 1.0 / 2.4) - 0.055;
}

OkLab3d linear_srgb_to_oklab(double r, double g, double b) {
    const double l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b;
    const double m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b;
    const double s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b;

    const double l_ = std::cbrt(l);
    const double m_ = std::cbrt(m);
    const double s_ = std::cbrt(s);

    return OkLab3d{
        0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_,
        1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_,
        0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_
    };
}

void oklab_to_linear_srgb(const OkLab3d& lab, double& r, double& g, double& b) {
    const double l_ = lab.L + 0.3963377774 * lab.a + 0.2158037573 * lab.b;
    const double m_ = lab.L - 0.1055613458 * lab.a - 0.0638541728 * lab.b;
    const double s_ = lab.L - 0.0894841775 * lab.a - 1.2914855480 * lab.b;

    const double l = l_ * l_ * l_;
    const double m = m_ * m_ * m_;
    const double s = s_ * s_ * s_;

    r =  4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s;
    g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s;
    b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s;
}

OkLabMoments compute_oklab_moments_srgb8(const uint8_t* rgb8, int width, int height) {
    OkLabMoments m;
    const size_t n = static_cast<size_t>(std::max(0, width)) * std::max(0, height);
    if (rgb8 == nullptr || n == 0) {
        return m;
    }

    // Welford online algorithm for numerically stable mean & variance
    double mean_L = 0.0, mean_a = 0.0, mean_b = 0.0;
    double m2_L = 0.0,   m2_a = 0.0,   m2_b = 0.0;

    for (size_t i = 0; i < n; ++i) {
        const double r = srgb_to_linear(rgb8[i * 3 + 0] / 255.0);
        const double g = srgb_to_linear(rgb8[i * 3 + 1] / 255.0);
        const double b = srgb_to_linear(rgb8[i * 3 + 2] / 255.0);
        const OkLab3d lab = linear_srgb_to_oklab(r, g, b);

        const double k = static_cast<double>(i + 1);
        const double dL = lab.L - mean_L;
        mean_L += dL / k;
        m2_L += dL * (lab.L - mean_L);

        const double da = lab.a - mean_a;
        mean_a += da / k;
        m2_a += da * (lab.a - mean_a);

        const double db = lab.b - mean_b;
        mean_b += db / k;
        m2_b += db * (lab.b - mean_b);
    }

    const double inv_n = 1.0 / static_cast<double>(n);
    m.mean_L = mean_L;
    m.mean_a = mean_a;
    m.mean_b = mean_b;
    m.std_L = std::sqrt(std::max(m2_L * inv_n, 0.0));
    m.std_a = std::sqrt(std::max(m2_a * inv_n, 0.0));
    m.std_b = std::sqrt(std::max(m2_b * inv_n, 0.0));
    return m;
}

OkLab3d apply_reinhard_oklab_transfer(
    const OkLab3d& in_lab,
    const OkLabMoments& src_stats,
    const OkLabMoments& ref_stats
) {
    return OkLab3d{
        (in_lab.L - src_stats.mean_L) * (ref_stats.std_L / std::max(src_stats.std_L, 1e-4)) + ref_stats.mean_L,
        (in_lab.a - src_stats.mean_a) * (ref_stats.std_a / std::max(src_stats.std_a, 1e-4)) + ref_stats.mean_a,
        (in_lab.b - src_stats.mean_b) * (ref_stats.std_b / std::max(src_stats.std_b, 1e-4)) + ref_stats.mean_b
    };
}

uint16_t float32_to_float16(float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));

    const uint32_t sign = (bits >> 16) & 0x8000u;
    int32_t exp = static_cast<int32_t>((bits >> 23) & 0xFFu) - 127 + 15;
    uint32_t mant = bits & 0x007FFFFFu;

    if (exp <= 0) {
        if (exp < -10) {
            return static_cast<uint16_t>(sign);
        }
        mant = (mant | 0x00800000u) >> static_cast<uint32_t>(1 - exp);
        return static_cast<uint16_t>(sign | ((mant + 0x00001000u) >> 13));
    } else if (exp == 0xFF - 127 + 15) {
        if (mant == 0) {
            return static_cast<uint16_t>(sign | 0x7C00u); // Inf
        }
        return static_cast<uint16_t>(sign | 0x7E00u | (mant >> 13)); // NaN
    } else if (exp > 30) {
        return static_cast<uint16_t>(sign | 0x7C00u); // Overflow to Inf
    }
    return static_cast<uint16_t>(sign | (static_cast<uint32_t>(exp) << 10) | ((mant + 0x00001000u) >> 13));
}

float float16_to_float32(uint16_t h) {
    const uint32_t sign = (static_cast<uint32_t>(h & 0x8000u)) << 16;
    const uint32_t exp = (h >> 10) & 0x1Fu;
    const uint32_t mant = h & 0x03FFu;

    uint32_t out = 0;
    if (exp == 0) {
        if (mant == 0) {
            out = sign;
        } else {
            // Subnormal
            uint32_t m = mant;
            int32_t e = -14;
            while ((m & 0x0400u) == 0) {
                m <<= 1;
                --e;
            }
            m &= 0x03FFu;
            out = sign | (static_cast<uint32_t>(e + 127) << 23) | (m << 13);
        }
    } else if (exp == 31) {
        out = sign | 0x7F800000u | (mant << 13);
    } else {
        out = sign | ((exp - 15 + 127) << 23) | (mant << 13);
    }

    float f = 0.0f;
    std::memcpy(&f, &out, sizeof(f));
    return f;
}

Lut3D Lut3D::identity(int size) {
    Lut3D lut;
    lut.size = std::max(2, size);
    const size_t n = static_cast<size_t>(lut.size);
    lut.rgb_f32.resize(n * n * n * 3);
    const double inv = 1.0 / static_cast<double>(lut.size - 1);

    size_t idx = 0;
    for (int bi = 0; bi < lut.size; ++bi) {
        const float b = static_cast<float>(bi * inv);
        for (int gi = 0; gi < lut.size; ++gi) {
            const float g = static_cast<float>(gi * inv);
            for (int ri = 0; ri < lut.size; ++ri) {
                lut.rgb_f32[idx++] = static_cast<float>(ri * inv);
                lut.rgb_f32[idx++] = g;
                lut.rgb_f32[idx++] = b;
            }
        }
    }
    return lut;
}

Lut3D Lut3D::bake_reinhard_look_dna(
    const OkLabMoments& src_stats,
    const OkLabMoments& ref_stats,
    int size,
    float strength
) {
    Lut3D lut;
    lut.size = std::max(2, size);
    const size_t n = static_cast<size_t>(lut.size);
    lut.rgb_f32.resize(n * n * n * 3);
    const double inv = 1.0 / static_cast<double>(lut.size - 1);
    const double alpha = std::clamp(static_cast<double>(strength), 0.0, 1.0);

    size_t idx = 0;
    for (int bi = 0; bi < lut.size; ++bi) {
        const double bs = bi * inv;
        const double bl = srgb_to_linear(bs);
        for (int gi = 0; gi < lut.size; ++gi) {
            const double gs = gi * inv;
            const double gl = srgb_to_linear(gs);
            for (int ri = 0; ri < lut.size; ++ri) {
                const double rs = ri * inv;
                const double rl = srgb_to_linear(rs);

                const OkLab3d in_lab = linear_srgb_to_oklab(rl, gl, bl);
                const OkLab3d out_lab = apply_reinhard_oklab_transfer(in_lab, src_stats, ref_stats);

                double or_lin = 0.0, og_lin = 0.0, ob_lin = 0.0;
                oklab_to_linear_srgb(out_lab, or_lin, og_lin, ob_lin);

                const double or_s = linear_to_srgb(or_lin);
                const double og_s = linear_to_srgb(og_lin);
                const double ob_s = linear_to_srgb(ob_lin);

                lut.rgb_f32[idx++] = static_cast<float>(rs + alpha * (or_s - rs));
                lut.rgb_f32[idx++] = static_cast<float>(gs + alpha * (og_s - gs));
                lut.rgb_f32[idx++] = static_cast<float>(bs + alpha * (ob_s - bs));
            }
        }
    }
    return lut;
}

std::vector<uint16_t> Lut3D::to_rgba16f() const {
    const size_t count = static_cast<size_t>(size) * size * size;
    std::vector<uint16_t> out(count * 4);
    const uint16_t one_h = float32_to_float16(1.0f);
    for (size_t i = 0; i < count; ++i) {
        out[i * 4 + 0] = float32_to_float16(rgb_f32[i * 3 + 0]);
        out[i * 4 + 1] = float32_to_float16(rgb_f32[i * 3 + 1]);
        out[i * 4 + 2] = float32_to_float16(rgb_f32[i * 3 + 2]);
        out[i * 4 + 3] = one_h;
    }
    return out;
}

Rgb3f Lut3D::sample_trilinear(float r, float g, float b) const {
    if (size < 2 || rgb_f32.size() < static_cast<size_t>(size) * size * size * 3) {
        return Rgb3f{r, g, b};
    }
    const float max_i = static_cast<float>(size - 1);
    const float fr = std::clamp(r, 0.0f, 1.0f) * max_i;
    const float fg = std::clamp(g, 0.0f, 1.0f) * max_i;
    const float fb = std::clamp(b, 0.0f, 1.0f) * max_i;

    const int r0 = static_cast<int>(std::floor(fr));
    const int g0 = static_cast<int>(std::floor(fg));
    const int b0 = static_cast<int>(std::floor(fb));
    const int r1 = std::min(r0 + 1, size - 1);
    const int g1 = std::min(g0 + 1, size - 1);
    const int b1 = std::min(b0 + 1, size - 1);

    const float tr = fr - r0;
    const float tg = fg - g0;
    const float tb = fb - b0;

    auto at = [&](int ri, int gi, int bi, int ch) -> float {
        const size_t idx = (static_cast<size_t>(bi) * size * size + static_cast<size_t>(gi) * size + ri) * 3 + ch;
        return rgb_f32[idx];
    };

    float res[3];
    for (int ch = 0; ch < 3; ++ch) {
        const float c000 = at(r0, g0, b0, ch);
        const float c100 = at(r1, g0, b0, ch);
        const float c010 = at(r0, g1, b0, ch);
        const float c110 = at(r1, g1, b0, ch);
        const float c001 = at(r0, g0, b1, ch);
        const float c101 = at(r1, g0, b1, ch);
        const float c011 = at(r0, g1, b1, ch);
        const float c111 = at(r1, g1, b1, ch);

        const float c00 = c000 + tr * (c100 - c000);
        const float c10 = c010 + tr * (c110 - c010);
        const float c01 = c001 + tr * (c101 - c001);
        const float c11 = c011 + tr * (c111 - c011);

        const float c0 = c00 + tg * (c10 - c00);
        const float c1 = c01 + tg * (c11 - c01);
        res[ch] = c0 + tb * (c1 - c0);
    }
    return Rgb3f{res[0], res[1], res[2]};
}

bool Lut3D::parse_cube(const std::string& cube_text, Lut3D& out) {
    std::istringstream iss(cube_text);
    std::string line;
    int lut_size = 0;
    std::vector<float> values;

    while (std::getline(iss, line)) {
        // Strip leading whitespace
        const size_t first = line.find_first_not_of(" \t\r\n");
        if (first == std::string::npos || line[first] == '#') {
            continue;
        }
        std::istringstream ls(line.substr(first));
        std::string tok;
        ls >> tok;
        if (tok == "TITLE" || tok == "DOMAIN_MIN" || tok == "DOMAIN_MAX") {
            continue;
        }
        if (tok == "LUT_3D_SIZE") {
            ls >> lut_size;
            if (lut_size < 2 || lut_size > 129) {
                return false;
            }
            values.reserve(static_cast<size_t>(lut_size) * lut_size * lut_size * 3);
            continue;
        }
        // Data triplet
        std::istringstream ds(line.substr(first));
        float r = 0.0f, g = 0.0f, b = 0.0f;
        if (ds >> r >> g >> b) {
            values.push_back(r);
            values.push_back(g);
            values.push_back(b);
        }
    }

    if (lut_size < 2) {
        return false;
    }
    const size_t expected = static_cast<size_t>(lut_size) * lut_size * lut_size * 3;
    if (values.size() != expected) {
        return false;
    }

    out.size = lut_size;
    out.rgb_f32 = std::move(values);
    return true;
}

} // namespace emberfrost
