#pragma once

#include <array>
#include <cstddef>
#include <cstdint>

namespace emberfrost::color {

enum class RawFormatSignature : int {
    UNKNOWN = 0,
    TIFF_DNG_CR2_NEF_ARW = 1,
    CANON_CR3_ISOBMFF = 2,
    FUJIFILM_RAF = 3,
    OLYMPUS_ORF = 4,
    PANASONIC_RW2 = 5
};

struct RawSecurityAuditResult {
    bool allowed = false;
    RawFormatSignature format = RawFormatSignature::UNKNOWN;
    const char* reason = "";
};

/**
 * Pre-decode security guard executed before any RAW/LibRaw parser touches untrusted bytes.
 * Enforces <= 250 MB size cap, <= 100 MP dimension cap, and strict magic header signature checks.
 */
RawSecurityAuditResult validateRawHeaderSecurity(
    const uint8_t* headerBytes,
    size_t headerLen,
    uint64_t totalFileBytes,
    int declaredWidth = 0,
    int declaredHeight = 0
);

struct DualIlluminantDngProfile {
    std::array<float, 9> colorMatrixStdA{}; // Illuminant 1 (2856 K)
    std::array<float, 9> colorMatrixD65{};  // Illuminant 2 (6504 K)
    float kelvin1 = 2856.0f;
    float kelvin2 = 6504.0f;
};

/**
 * Interpolates dual-illuminant DNG ColorMatrix in reciprocal-Kelvin (mired) space
 * and applies Bradford chromatic adaptation from target CCT to D65 linear sRGB.
 */
std::array<float, 9> computeIlluminantAdaptiveCameraToSrgbMatrix(
    const DualIlluminantDngProfile& profile,
    float targetKelvin
);

} // namespace emberfrost::color
