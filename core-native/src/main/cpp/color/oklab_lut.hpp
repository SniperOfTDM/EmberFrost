#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <vector>

namespace emberfrost {

struct Rgb3f {
    float r = 0.0f;
    float g = 0.0f;
    float b = 0.0f;
};

struct OkLab3d {
    double L = 0.0;
    double a = 0.0;
    double b = 0.0;
};

struct OkLabMoments {
    double mean_L = 0.0, mean_a = 0.0, mean_b = 0.0;
    double std_L = 1.0,  std_a = 1.0,  std_b = 1.0;
};

// Exact sRGB piecewise OETF & EOTF
double srgb_to_linear(double c);
double linear_to_srgb(double u);

// M2: Exact Bjorn Ottosson OKLab Color Space Transforms
OkLab3d linear_srgb_to_oklab(double r, double g, double b);
void oklab_to_linear_srgb(const OkLab3d& lab, double& r, double& g, double& b);

// Compute mean and standard deviation in OKLab from an sRGB8 interleaved image
OkLabMoments compute_oklab_moments_srgb8(const uint8_t* rgb8, int width, int height);

// M2: Single-Photo Look DNA Extraction (Reinhard-style OKLab Moment Transfer)
OkLab3d apply_reinhard_oklab_transfer(
    const OkLab3d& in_lab,
    const OkLabMoments& src_stats,
    const OkLabMoments& ref_stats
);

// IEEE-754 float32 -> binary16 (float16) conversion for zero-parse GL_TEXTURE_3D upload
uint16_t float32_to_float16(float value);
float float16_to_float32(uint16_t bits);

// 33x33x33 3D LUT container (order: R fastest, then G, then B — standard .cube & GL_TEXTURE_3D)
struct Lut3D {
    int size = 33;
    std::vector<float> rgb_f32; // size^3 * 3 floats in [0, 1] sRGB

    static Lut3D identity(int size = 33);

    // Bake Reinhard OKLab Look DNA moment transfer into a 33x33x33 3D LUT
    static Lut3D bake_reinhard_look_dna(
        const OkLabMoments& src_stats,
        const OkLabMoments& ref_stats,
        int size = 33,
        float strength = 1.0f
    );

    // Pack to RGBA16F (half-float, A = 1.0) for direct GL_TEXTURE_3D upload
    std::vector<uint16_t> to_rgba16f() const;

    // Trilinear evaluation at sRGB coordinate in [0, 1]^3
    Rgb3f sample_trilinear(float r, float g, float b) const;

    // Parse standard .cube text format
    static bool parse_cube(const std::string& cube_text, Lut3D& out);
};

} // namespace emberfrost
