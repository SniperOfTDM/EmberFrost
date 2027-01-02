#include "nature/panorama_stitcher.h"

#include <algorithm>
#include <cmath>
#include <limits>

namespace emberfrost::nature {

namespace {

inline float pixelLuma(const float* rgb, int width, int x, int y) {
    const int off = (y * width + x) * 3;
    return 0.2126f * rgb[off] + 0.7152f * rgb[off + 1] + 0.0722f * rgb[off + 2];
}

struct ShiftEstimate {
    int dx = 0;
    int dy = 0;
};

ShiftEstimate estimateHorizontalOverlapShift(
    const PanoramaFrameView& left,
    const PanoramaFrameView& right,
    int maxDy
) {
    const int minOverlap = std::max(8, left.width / 8);
    const int maxOverlap = std::max(minOverlap + 1, (left.width * 3) / 4);
    const int stepX = std::max(1, left.width / 64);
    const int stepY = std::max(1, left.height / 64);
    const int clampedMaxDy = std::min(maxDy, std::max(0, left.height / 6));

    double bestScore = std::numeric_limits<double>::max();
    ShiftEstimate best{left.width - minOverlap, 0};

    // Coarse search
    for (int overlap = minOverlap; overlap <= maxOverlap; overlap += std::max(2, stepX)) {
        const int dx = left.width - overlap;
        for (int dy = -clampedMaxDy; dy <= clampedMaxDy; dy += 2) {
            const int yStart = std::max(0, -dy);
            const int yEnd = std::min(left.height, right.height - dy);
            if (yEnd - yStart < 8) continue;

            double sad = 0.0;
            int count = 0;
            for (int y = yStart; y < yEnd; y += stepY) {
                const int ry = y + dy;
                for (int ox = 0; ox < overlap; ox += stepX) {
                    const float l1 = pixelLuma(left.rgb, left.width, dx + ox, y);
                    const float l2 = pixelLuma(right.rgb, right.width, ox, ry);
                    sad += std::abs(static_cast<double>(l1) - static_cast<double>(l2));
                    ++count;
                }
            }
            if (count > 0) {
                const double meanSad = sad / static_cast<double>(count);
                if (meanSad < bestScore) {
                    bestScore = meanSad;
                    best = ShiftEstimate{dx, dy};
                }
            }
        }
    }

    // Fine 1px refinement around coarse optimum
    const ShiftEstimate coarse = best;
    for (int dx = std::max(1, coarse.dx - 4); dx <= std::min(left.width - 4, coarse.dx + 4); ++dx) {
        const int overlap = left.width - dx;
        for (int dy = std::max(-clampedMaxDy, coarse.dy - 2); dy <= std::min(clampedMaxDy, coarse.dy + 2); ++dy) {
            const int yStart = std::max(0, -dy);
            const int yEnd = std::min(left.height, right.height - dy);
            if (yEnd - yStart < 8) continue;

            double sad = 0.0;
            int count = 0;
            for (int y = yStart; y < yEnd; y += std::max(1, stepY / 2)) {
                const int ry = y + dy;
                for (int ox = 0; ox < overlap; ox += std::max(1, stepX / 2)) {
                    const float l1 = pixelLuma(left.rgb, left.width, dx + ox, y);
                    const float l2 = pixelLuma(right.rgb, right.width, ox, ry);
                    sad += std::abs(static_cast<double>(l1) - static_cast<double>(l2));
                    ++count;
                }
            }
            if (count > 0) {
                const double meanSad = sad / static_cast<double>(count);
                if (meanSad < bestScore) {
                    bestScore = meanSad;
                    best = ShiftEstimate{dx, dy};
                }
            }
        }
    }
    return best;
}

} // namespace

PanoramaStitchResult stitchPanoramaHorizontal(
    const std::vector<PanoramaFrameView>& frames,
    int maxVerticalShiftPx
) {
    PanoramaStitchResult res{};
    if (frames.empty()) return res;
    for (const auto& f : frames) {
        if (!f.rgb || f.width <= 0 || f.height <= 0) return res;
    }

    const int n = static_cast<int>(frames.size());
    res.offsetX.assign(n, 0);
    res.offsetY.assign(n, 0);

    int minY = 0;
    int maxY = frames[0].height;
    int maxX = frames[0].width;

    for (int i = 1; i < n; ++i) {
        const ShiftEstimate s = estimateHorizontalOverlapShift(frames[i - 1], frames[i], maxVerticalShiftPx);
        res.offsetX[i] = res.offsetX[i - 1] + s.dx;
        res.offsetY[i] = res.offsetY[i - 1] + s.dy;
        minY = std::min(minY, res.offsetY[i]);
        maxY = std::max(maxY, res.offsetY[i] + frames[i].height);
        maxX = std::max(maxX, res.offsetX[i] + frames[i].width);
    }

    for (int i = 0; i < n; ++i) {
        res.offsetY[i] -= minY;
    }
    const int canvasW = maxX;
    const int canvasH = maxY - minY;
    if (canvasW <= 0 || canvasH <= 0 || static_cast<int64_t>(canvasW) * canvasH > 100'000'000LL) {
        return res;
    }

    res.width = canvasW;
    res.height = canvasH;
    res.rgb.assign(static_cast<size_t>(canvasW) * canvasH * 3, 0.0f);
    std::vector<float> weightSum(static_cast<size_t>(canvasW) * canvasH, 0.0f);

    for (int i = 0; i < n; ++i) {
        const auto& f = frames[i];
        const int ox = res.offsetX[i];
        const int oy = res.offsetY[i];
        const float halfW = std::max(1.0f, static_cast<float>(f.width) * 0.5f);
        const float halfH = std::max(1.0f, static_cast<float>(f.height) * 0.5f);

        for (int y = 0; y < f.height; ++y) {
            const int cy = oy + y;
            if (cy < 0 || cy >= canvasH) continue;
            const float wy = std::max(0.02f, 1.0f - std::abs((y - halfH) / halfH));
            for (int x = 0; x < f.width; ++x) {
                const int cx = ox + x;
                if (cx < 0 || cx >= canvasW) continue;
                const float wx = std::max(0.02f, 1.0f - std::abs((x - halfW) / halfW));
                const float w = wx * wy;
                const size_t cIdx = static_cast<size_t>(cy) * canvasW + cx;
                const size_t fOff = (static_cast<size_t>(y) * f.width + x) * 3;
                res.rgb[cIdx * 3 + 0] += f.rgb[fOff + 0] * w;
                res.rgb[cIdx * 3 + 1] += f.rgb[fOff + 1] * w;
                res.rgb[cIdx * 3 + 2] += f.rgb[fOff + 2] * w;
                weightSum[cIdx] += w;
            }
        }
    }

    for (size_t i = 0; i < weightSum.size(); ++i) {
        if (weightSum[i] > 1e-6f) {
            const float inv = 1.0f / weightSum[i];
            res.rgb[i * 3 + 0] = std::clamp(res.rgb[i * 3 + 0] * inv, 0.0f, 1.0f);
            res.rgb[i * 3 + 1] = std::clamp(res.rgb[i * 3 + 1] * inv, 0.0f, 1.0f);
            res.rgb[i * 3 + 2] = std::clamp(res.rgb[i * 3 + 2] * inv, 0.0f, 1.0f);
        }
    }

    res.ok = true;
    return res;
}

} // namespace emberfrost::nature
