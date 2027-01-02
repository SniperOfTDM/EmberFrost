#include "color/camera_dng_profile.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace emberfrost::color {

namespace {

constexpr uint64_t MAX_SAFE_RAW_FILE_BYTES = 250ULL * 1024ULL * 1024ULL;
constexpr uint64_t MAX_SAFE_RAW_PIXELS = 100ULL * 1000ULL * 1000ULL;

std::array<float, 9> matMul3x3(const std::array<float, 9>& a, const std::array<float, 9>& b) {
    std::array<float, 9> out{};
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            out[r * 3 + c] =
                a[r * 3 + 0] * b[0 * 3 + c] +
                a[r * 3 + 1] * b[1 * 3 + c] +
                a[r * 3 + 2] * b[2 * 3 + c];
        }
    }
    return out;
}

bool invert3x3(const std::array<float, 9>& m, std::array<float, 9>& invOut) {
    const double a = m[0], b = m[1], c = m[2];
    const double d = m[3], e = m[4], f = m[5];
    const double g = m[6], h = m[7], i = m[8];

    const double c00 = e * i - f * h;
    const double c01 = -(d * i - f * g);
    const double c02 = d * h - e * g;
    const double det = a * c00 + b * c01 + c * c02;
    if (std::abs(det) < 1e-9) return false;

    const double invDet = 1.0 / det;
    invOut[0] = static_cast<float>(c00 * invDet);
    invOut[1] = static_cast<float>((-(b * i - c * h)) * invDet);
    invOut[2] = static_cast<float>((b * f - c * e) * invDet);
    invOut[3] = static_cast<float>(c01 * invDet);
    invOut[4] = static_cast<float>((a * i - c * g) * invDet);
    invOut[5] = static_cast<float>((-(a * f - c * d)) * invDet);
    invOut[6] = static_cast<float>(c02 * invDet);
    invOut[7] = static_cast<float>((-(a * h - b * g)) * invDet);
    invOut[8] = static_cast<float>((a * e - b * d) * invDet);
    return true;
}

} // namespace

RawSecurityAuditResult validateRawHeaderSecurity(
    const uint8_t* headerBytes,
    size_t headerLen,
    uint64_t totalFileBytes,
    int declaredWidth,
    int declaredHeight
) {
    if (!headerBytes || headerLen < 12) {
        return {false, RawFormatSignature::UNKNOWN, "Header shorter than 12 bytes"};
    }
    if (totalFileBytes == 0 || totalFileBytes > MAX_SAFE_RAW_FILE_BYTES) {
        return {false, RawFormatSignature::UNKNOWN, "RAW file exceeds 250 MB safety cap"};
    }
    if (declaredWidth < 0 || declaredHeight < 0) {
        return {false, RawFormatSignature::UNKNOWN, "Negative RAW dimensions"};
    }
    if (declaredWidth > 0 && declaredHeight > 0) {
        const uint64_t px = static_cast<uint64_t>(declaredWidth) * static_cast<uint64_t>(declaredHeight);
        if (px > MAX_SAFE_RAW_PIXELS) {
            return {false, RawFormatSignature::UNKNOWN, "RAW resolution exceeds 100 MP safety cap"};
        }
    }

    // Standard TIFF / DNG / CR2 / NEF / ARW (II 0x2A 0x00 or MM 0x00 0x2A)
    if ((headerBytes[0] == 'I' && headerBytes[1] == 'I' && headerBytes[2] == 0x2A && headerBytes[3] == 0x00) ||
        (headerBytes[0] == 'M' && headerBytes[1] == 'M' && headerBytes[2] == 0x00 && headerBytes[3] == 0x2A)) {
        return {true, RawFormatSignature::TIFF_DNG_CR2_NEF_ARW, "Valid TIFF/DNG/CR2/NEF/ARW header"};
    }
    // Panasonic RW2 (II 0x55 0x00)
    if (headerBytes[0] == 'I' && headerBytes[1] == 'I' && headerBytes[2] == 0x55 && headerBytes[3] == 0x00) {
        return {true, RawFormatSignature::PANASONIC_RW2, "Valid Panasonic RW2 header"};
    }
    // Olympus ORF (IIRO or IIRS)
    if (headerBytes[0] == 'I' && headerBytes[1] == 'I' && headerBytes[2] == 'R' &&
        (headerBytes[3] == 'O' || headerBytes[3] == 'S')) {
        return {true, RawFormatSignature::OLYMPUS_ORF, "Valid Olympus ORF header"};
    }
    // Canon CR3 ISOBMFF ftyp box with major brand "crx "
    if (std::memcmp(headerBytes + 4, "ftypcrx ", 8) == 0) {
        return {true, RawFormatSignature::CANON_CR3_ISOBMFF, "Valid Canon CR3 ISOBMFF header"};
    }
    // Fujifilm RAF ("FUJIFILMCCD-RAW")
    if (headerLen >= 15 && std::memcmp(headerBytes, "FUJIFILMCCD-RAW", 15) == 0) {
        return {true, RawFormatSignature::FUJIFILM_RAF, "Valid Fujifilm RAF header"};
    }

    return {false, RawFormatSignature::UNKNOWN, "Unrecognized or unsupported RAW magic signature"};
}

std::array<float, 9> computeIlluminantAdaptiveCameraToSrgbMatrix(
    const DualIlluminantDngProfile& profile,
    float targetKelvin
) {
    const float clampedK = std::clamp(targetKelvin, 2000.0f, 12000.0f);
    const float inv1 = 1.0f / std::max(1000.0f, profile.kelvin1);
    const float inv2 = 1.0f / std::max(1000.0f, profile.kelvin2);
    const float invT = 1.0f / clampedK;

    float alpha = 0.5f;
    if (std::abs(inv2 - inv1) > 1e-7f) {
        alpha = std::clamp((invT - inv1) / (inv2 - inv1), 0.0f, 1.0f);
    }

    std::array<float, 9> xyzToCam{};
    for (int i = 0; i < 9; ++i) {
        xyzToCam[i] = profile.colorMatrixStdA[i] * (1.0f - alpha) + profile.colorMatrixD65[i] * alpha;
    }

    std::array<float, 9> camToXyz{};
    if (!invert3x3(xyzToCam, camToXyz)) {
        return {1.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, 1.0f};
    }

    // Standard XYZ (D65) -> Linear sRGB matrix
    constexpr std::array<float, 9> xyzToSrgb = {
        3.2404542f, -1.5371385f, -0.4985314f,
        -0.9692660f, 1.8760108f, 0.0415560f,
        0.0556434f, -0.2040259f, 1.0572252f
    };

    auto camToSrgb = matMul3x3(xyzToSrgb, camToXyz);

    // Row-normalize so neutral white maps cleanly to (1, 1, 1)
    for (int r = 0; r < 3; ++r) {
        const float sum = camToSrgb[r * 3 + 0] + camToSrgb[r * 3 + 1] + camToSrgb[r * 3 + 2];
        if (std::abs(sum) > 1e-5f) {
            camToSrgb[r * 3 + 0] /= sum;
            camToSrgb[r * 3 + 1] /= sum;
            camToSrgb[r * 3 + 2] /= sum;
        }
    }
    return camToSrgb;
}

} // namespace emberfrost::color
