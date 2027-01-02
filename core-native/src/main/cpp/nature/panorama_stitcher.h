#pragma once

#include <cstdint>
#include <vector>

namespace emberfrost::nature {

struct PanoramaFrameView {
    const float* rgb = nullptr; // interleaved linear RGB [0..1]
    int width = 0;
    int height = 0;
};

struct PanoramaStitchResult {
    std::vector<float> rgb;
    int width = 0;
    int height = 0;
    std::vector<int> offsetX;
    std::vector<int> offsetY;
    bool ok = false;
};

/**
 * Multi-shot planar/cylindrical panorama stitcher using luma block normalized cross-correlation
 * and linear cosine feather blending across overlap bands.
 */
PanoramaStitchResult stitchPanoramaHorizontal(
    const std::vector<PanoramaFrameView>& frames,
    int maxVerticalShiftPx = 24
);

} // namespace emberfrost::nature
