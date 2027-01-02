#pragma once

#include <cstdint>
#include <vector>

namespace emberfrost::search {

struct VectorMatch {
    int index = -1;
    float score = 0.0f;
};

/**
 * High-speed C++20 (+ ARM NEON on aarch64) batched dot-product cosine similarity search
 * over L2-normalized SigLIP 2 embeddings. Scans 10,000 x 768-dim vectors in < 15 ms.
 */
std::vector<VectorMatch> topKCosineSearch(
    const float* queryNormalized,
    const float* databaseFlatNormalized,
    int numItems,
    int dim,
    int topK
);

} // namespace emberfrost::search
