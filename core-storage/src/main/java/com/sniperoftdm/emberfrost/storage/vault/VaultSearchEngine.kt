package com.sniperoftdm.emberfrost.storage.vault

import java.util.Locale

data class VaultSearchHit(
    val entry: VaultMediaEntry,
    val relevanceScore: Float,
    val matchedReasons: List<String>
)

data class VaultSuggestionChip(
    val label: String,
    val query: String,
    val matchCount: Int,
    val colorSwatchHex: Long? = null
)

/**
 * Natural Offline Vault Search & Ranking Engine.
 *
 * Supports:
 *   - Perceptual OKLab color searches ("Blue", "Ember", "Green", "Monochrome") ranked by exact
 *     continuous color dominance score so the bluest images appear at the top.
 *   - Smart bookmark category queries ("Golden Hour", "Blue Hour", "Selfie", "Screenshot", "Meme", "Night").
 *   - Multi-term combined queries ("blue night", "golden hour landscape", "verified ember").
 *   - Semantic Gemma/embedding tags and filename/mode matching.
 */
object VaultSearchEngine {

    private const val COLOR_MATCH_FLOOR = 0.12f

    fun search(
        entries: Collection<VaultMediaEntry>,
        rawQuery: String,
        activeCategoryFilter: SmartBookmarkCategory? = null,
        activeColorFilter: OklabColorTag? = null
    ): List<VaultSearchHit> {
        val filtered = entries.filter { entry ->
            val catOk = activeCategoryFilter == null || activeCategoryFilter in entry.bookmarks
            val colOk = activeColorFilter == null || entry.colorProfile.scoreFor(activeColorFilter) >= COLOR_MATCH_FLOOR
            catOk && colOk
        }

        val query = rawQuery.trim().lowercase(Locale.US)
        if (query.isEmpty()) {
            return filtered
                .sortedByDescending { entry ->
                    if (activeColorFilter != null) {
                        entry.colorProfile.scoreFor(activeColorFilter)
                    } else {
                        entry.capturedEpochMs.toFloat()
                    }
                }
                .map { entry ->
                    val score = activeColorFilter?.let { entry.colorProfile.scoreFor(it) } ?: 1.0f
                    val reasons = buildList {
                        activeColorFilter?.let { add("${it.displayName} ${(score * 100).toInt()}%") }
                        activeCategoryFilter?.let { add(it.displayName) }
                    }
                    VaultSearchHit(entry, score, reasons)
                }
        }

        // Parse multi-word phrases first ("golden hour", "blue hour", "black and white")
        var remaining = query
        val matchedCategories = mutableSetOf<SmartBookmarkCategory>()
        val matchedColors = mutableSetOf<OklabColorTag>()

        for (cat in SmartBookmarkCategory.entries) {
            for (alias in cat.searchAliases.sortedByDescending { it.length }) {
                if (alias.contains(' ') && remaining.contains(alias)) {
                    matchedCategories.add(cat)
                    remaining = remaining.replace(alias, " ").trim()
                }
            }
        }
        for (color in OklabColorTag.entries) {
            for (alias in color.searchAliases.sortedByDescending { it.length }) {
                if (alias.contains(' ') && remaining.contains(alias)) {
                    matchedColors.add(color)
                    remaining = remaining.replace(alias, " ").trim()
                }
            }
        }

        val tokens = remaining.split(Regex("\\s+")).filter { it.isNotBlank() }
        val freeTextTokens = mutableListOf<String>()

        for (token in tokens) {
            var consumed = false
            for (color in OklabColorTag.entries) {
                if (token == color.name.lowercase(Locale.US) || color.searchAliases.any { it == token }) {
                    matchedColors.add(color)
                    consumed = true
                }
            }
            for (cat in SmartBookmarkCategory.entries) {
                if (token == cat.name.lowercase(Locale.US) || cat.searchAliases.any { it == token }) {
                    matchedCategories.add(cat)
                    consumed = true
                }
            }
            if (!consumed) {
                freeTextTokens.add(token)
            }
        }

        val hits = ArrayList<VaultSearchHit>()
        for (entry in filtered) {
            var score = 0.0f
            var allConstraintsSatisfied = true
            val reasons = mutableListOf<String>()

            // Color constraints (continuous OKLab dominance ranking)
            for (color in matchedColors) {
                val cScore = entry.colorProfile.scoreFor(color)
                if (cScore < COLOR_MATCH_FLOOR) {
                    allConstraintsSatisfied = false
                    break
                }
                score += cScore * 2.5f
                reasons.add("${color.displayName} ${(cScore * 100).toInt()}%")
            }
            if (!allConstraintsSatisfied) continue

            // Smart bookmark category constraints
            for (cat in matchedCategories) {
                if (cat !in entry.bookmarks) {
                    allConstraintsSatisfied = false
                    break
                }
                score += 1.5f
                reasons.add(cat.displayName)
            }
            if (!allConstraintsSatisfied) continue

            // Free text / semantic Gemma tags / filename / capture mode
            for (token in freeTextTokens) {
                val inTags = entry.semanticTags.any { it.contains(token) }
                val inName = entry.displayName.lowercase(Locale.US).contains(token)
                val inMode = entry.captureModeTag?.lowercase(Locale.US)?.contains(token) == true
                if (!inTags && !inName && !inMode) {
                    allConstraintsSatisfied = false
                    break
                }
                if (inTags) {
                    score += 1.2f
                    reasons.add("#$token")
                }
                if (inName || inMode) score += 0.6f
            }
            if (!allConstraintsSatisfied) continue

            if (score > 0.0f) {
                // When searching by color/free-text without explicitly asking for screenshots or memes,
                // gently prefer genuine camera photographs over UI screenshots/memes in ranking.
                val askingForNonPhoto =
                    SmartBookmarkCategory.SCREENSHOT in matchedCategories ||
                        SmartBookmarkCategory.MEME_OR_DOCUMENT in matchedCategories
                val isNonPhoto =
                    SmartBookmarkCategory.SCREENSHOT in entry.bookmarks ||
                        SmartBookmarkCategory.MEME_OR_DOCUMENT in entry.bookmarks
                if (!askingForNonPhoto && isNonPhoto) {
                    score *= 0.82f
                }
                hits.add(VaultSearchHit(entry, score, reasons))
            }
        }

        return hits.sortedWith(
            compareByDescending<VaultSearchHit> { it.relevanceScore }
                .thenByDescending { it.entry.capturedEpochMs }
        )
    }

    /**
     * Generates instant search suggestion chips ("Blue (18)", "Golden Hour (6)", "Screenshot (12)")
     * for the Gallery Companion search bar.
     */
    fun buildSuggestions(entries: Collection<VaultMediaEntry>): List<VaultSuggestionChip> {
        val chips = mutableListOf<VaultSuggestionChip>()

        for (color in OklabColorTag.entries) {
            val count = entries.count { it.colorProfile.scoreFor(color) >= 0.20f }
            if (count > 0) {
                chips.add(
                    VaultSuggestionChip(
                        label = "${color.displayName} ($count)",
                        query = color.displayName,
                        matchCount = count,
                        colorSwatchHex = color.swatchHex
                    )
                )
            }
        }

        for (cat in SmartBookmarkCategory.entries) {
            val count = entries.count { cat in it.bookmarks }
            if (count > 0) {
                chips.add(
                    VaultSuggestionChip(
                        label = "${cat.displayName} ($count)",
                        query = cat.displayName,
                        matchCount = count
                    )
                )
            }
        }

        return chips.sortedByDescending { it.matchCount }
    }
}
