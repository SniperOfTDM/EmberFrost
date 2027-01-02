#include "color/camera_dng_profile.h"

#include <cstddef>
#include <cstdint>

/**
 * libFuzzer harness for untrusted RAW header guards and illuminant color matrix math.
 * Build with: clang++ -std=c++20 -fsanitize=fuzzer,address -I../src/main/cpp fuzz_parsers.cpp ../src/main/cpp/color/camera_dng_profile.cpp
 */
extern "C" int LLVMFuzzerTestOneInput(const uint8_t* data, size_t size) {
    if (!data || size == 0) return 0;

    const uint64_t syntheticFileSize = static_cast<uint64_t>(size) * 1024ULL;
    const int w = size >= 4 ? static_cast<int>(data[0]) * 64 : 0;
    const int h = size >= 4 ? static_cast<int>(data[1]) * 64 : 0;

    (void)emberfrost::color::validateRawHeaderSecurity(data, size, syntheticFileSize, w, h);

    if (size >= 4) {
        emberfrost::color::DualIlluminantDngProfile prof{};
        prof.colorMatrixStdA = {0.7f, -0.2f, -0.05f, -0.4f, 1.2f, 0.2f, -0.05f, 0.2f, 0.7f};
        prof.colorMatrixD65 = {0.65f, -0.15f, -0.05f, -0.35f, 1.15f, 0.18f, -0.04f, 0.15f, 0.65f};
        const float kelvin = 2000.0f + static_cast<float>(data[2]) * 40.0f;
        (void)emberfrost::color::computeIlluminantAdaptiveCameraToSrgbMatrix(prof, kelvin);
    }
    return 0;
}
