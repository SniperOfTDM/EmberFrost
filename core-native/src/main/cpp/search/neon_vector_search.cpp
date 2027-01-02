#include "search/neon_vector_search.h"

#include <algorithm>
#include <queue>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace emberfrost::search {

namespace {

inline float dotProductFast(const float* a, const float* b, int dim) {
    int i = 0;
    float sum = 0.0f;
#if defined(__ARM_NEON) || defined(__aarch64__)
    float32x4_t acc0 = vdupq_n_f32(0.0f);
    float32x4_t acc1 = vdupq_n_f32(0.0f);
    for (; i + 8 <= dim; i += 8) {
        acc0 = vmlaq_f32(acc0, vld1q_f32(a + i), vld1q_f32(b + i));
        acc1 = vmlaq_f32(acc1, vld1q_f32(a + i + 4), vld1q_f32(b + i + 4));
    }
    float32x4_t total = vaddq_f32(acc0, acc1);
    sum = vaddvq_f32(total);
#endif
    for (; i < dim; ++i) {
        sum += a[i] * b[i];
    }
    return sum;
}

} // namespace

std::vector<VectorMatch> topKCosineSearch(
    const float* queryNormalized,
    const float* databaseFlatNormalized,
    int numItems,
    int dim,
    int topK
) {
    std::vector<VectorMatch> results;
    if (!queryNormalized || !databaseFlatNormalized || numItems <= 0 || dim <= 0 || topK <= 0) {
        return results;
    }
    const int k = std::min(topK, numItems);

    auto cmp = [](const VectorMatch& lhs, const VectorMatch& rhs) {
        return lhs.score > rhs.score; // min-heap by score
    };
    std::priority_queue<VectorMatch, std::vector<VectorMatch>, decltype(cmp)> minHeap(cmp);

    for (int idx = 0; idx < numItems; ++idx) {
        const float* row = databaseFlatNormalized + static_cast<size_t>(idx) * dim;
        const float s = dotProductFast(queryNormalized, row, dim);
        if (static_cast<int>(minHeap.size()) < k) {
            minHeap.push(VectorMatch{idx, s});
        } else if (s > minHeap.top().score) {
            minHeap.pop();
            minHeap.push(VectorMatch{idx, s});
        }
    }

    results.reserve(minHeap.size());
    while (!minHeap.empty()) {
        results.push_back(minHeap.top());
        minHeap.pop();
    }
    std::reverse(results.begin(), results.end());
    return results;
}

} // namespace emberfrost::search
