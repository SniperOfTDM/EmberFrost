package com.sniperoftdm.emberfrost.storage.editor

import com.sniperoftdm.emberfrost.storage.packet.AtomicFileWriter
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import kotlinx.serialization.encodeToString
import java.io.File

data class EditHistoryEntry(
    val recipe: EditRecipe,
    val label: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Bounded immutable undo/redo stack + selective category copy/paste clipboard + atomic ScenePacket
 * persistence for non-destructive Darkroom editing.
 */
class EditRecipeHistory(
    initialRecipe: EditRecipe = EditRecipe.DEFAULT,
    private val maxEntries: Int = 64
) {
    private val stack = mutableListOf(EditHistoryEntry(initialRecipe.sanitized(), "Original"))
    private var cursor: Int = 0

    val current: EditRecipe get() = stack[cursor].recipe
    val currentLabel: String get() = stack[cursor].label
    val canUndo: Boolean get() = cursor > 0
    val canRedo: Boolean get() = cursor < stack.lastIndex
    val historyCount: Int get() = stack.size
    val currentIndex: Int get() = cursor

    fun entries(): List<EditHistoryEntry> = stack.toList()

    fun commit(nextRecipe: EditRecipe, label: String): EditRecipe {
        val sanitized = nextRecipe.sanitized()
        if (sanitized == current) return current

        // Trim any redo branch ahead of cursor
        while (stack.lastIndex > cursor) {
            stack.removeAt(stack.lastIndex)
        }
        stack.add(EditHistoryEntry(sanitized, label))
        if (stack.size > maxEntries) {
            stack.removeAt(0)
        }
        cursor = stack.lastIndex
        return current
    }

    fun undo(): EditRecipe {
        if (canUndo) cursor--
        return current
    }

    fun redo(): EditRecipe {
        if (canRedo) cursor++
        return current
    }

    fun jumpTo(index: Int): EditRecipe {
        if (index in stack.indices) cursor = index
        return current
    }

    fun resetToDefault(): EditRecipe = commit(EditRecipe.DEFAULT, "Reset All")

    /**
     * Merges selected categories from a copied clipboard recipe onto the current recipe.
     */
    fun applySelectivePaste(
        source: EditRecipe,
        categories: Set<RecipeCategory>
    ): EditRecipe {
        if (categories.isEmpty()) return current
        var merged = current
        val src = source.sanitized()

        if (RecipeCategory.TONE_AND_GND in categories) {
            merged = merged.copy(
                exposureEv = src.exposureEv,
                agxContrast = src.agxContrast,
                highlightsTrim = src.highlightsTrim,
                shadowsLift = src.shadowsLift,
                gndEnabled = src.gndEnabled,
                gndSkyTrimEv = src.gndSkyTrimEv,
                gndFeatherRadiusPx = src.gndFeatherRadiusPx
            )
        }
        if (RecipeCategory.LOOK_DNA in categories) {
            merged = merged.copy(
                whiteBalanceKelvin = src.whiteBalanceKelvin,
                whiteBalanceTint = src.whiteBalanceTint,
                lutAssetId = src.lutAssetId,
                lutStrength = src.lutStrength
            )
        }
        if (RecipeCategory.VIRTUAL_GLASS in categories) {
            merged = merged.copy(
                lensDna = src.lensDna,
                focusDepth = src.focusDepth,
                maxBokehRadiusPx = src.maxBokehRadiusPx,
                catsEyeStrength = src.catsEyeStrength,
                swirlStrength = src.swirlStrength,
                halationEnabled = src.halationEnabled,
                halationThreshold = src.halationThreshold,
                halationStrength = src.halationStrength,
                relightEnabled = src.relightEnabled,
                keyLightX = src.keyLightX,
                keyLightY = src.keyLightY,
                keyLightZ = src.keyLightZ,
                keyLightIntensity = src.keyLightIntensity,
                keyLightColorHex = src.keyLightColorHex,
                rimLightX = src.rimLightX,
                rimLightY = src.rimLightY,
                rimLightZ = src.rimLightZ,
                rimLightIntensity = src.rimLightIntensity,
                rimLightColorHex = src.rimLightColorHex
            )
        }
        if (RecipeCategory.MATERIAL_DSP in categories) {
            merged = merged.copy(
                skyDenoiseSpatial = src.skyDenoiseSpatial,
                skyDenoiseRange = src.skyDenoiseRange,
                skinTexturePreserve = src.skinTexturePreserve,
                structureMicroContrast = src.structureMicroContrast,
                structureHaloClamp = src.structureHaloClamp,
                filmGrainEnabled = src.filmGrainEnabled,
                filmGrainSigma = src.filmGrainSigma
            )
        }
        if (RecipeCategory.ATMOSPHERE in categories) {
            merged = merged.copy(
                dehazeBeta = src.dehazeBeta,
                softwareGlareSuppression = src.softwareGlareSuppression
            )
        }
        if (RecipeCategory.GEOMETRY in categories) {
            merged = merged.copy(
                straightenDeg = src.straightenDeg,
                cropAspectRatio = src.cropAspectRatio
            )
        }
        val label = if (categories.size == RecipeCategory.entries.size) {
            "Paste Full Recipe"
        } else {
            "Paste ${categories.joinToString(", ") { it.label }}"
        }
        return commit(merged, label)
    }
}

/**
 * In-memory Darkroom clipboard for copying & pasting full or selective recipes across photos.
 */
object EditRecipeClipboard {
    @Volatile
    private var copiedRecipe: EditRecipe? = null

    fun copy(recipe: EditRecipe) {
        copiedRecipe = recipe.sanitized()
    }

    fun peek(): EditRecipe? = copiedRecipe

    fun clear() {
        copiedRecipe = null
    }
}

/**
 * Crash-safe atomic persistence of edit_recipe.json inside an A4 ScenePacket directory.
 */
object ScenePacketRecipeStore {

    fun saveAtomic(packetDir: File, recipe: EditRecipe) {
        val text = EditRecipe.PRETTY_JSON.encodeToString(recipe.sanitized())
        AtomicFileWriter.writeUtf8Atomic(ScenePacketPaths.editRecipeFile(packetDir), text)
    }

    fun loadOrDefault(packetDir: File): EditRecipe {
        val file = ScenePacketPaths.editRecipeFile(packetDir)
        if (!file.exists()) return EditRecipe.DEFAULT
        return runCatching {
            EditRecipe.PRETTY_JSON.decodeFromString<EditRecipe>(file.readText(Charsets.UTF_8)).sanitized()
        }.getOrDefault(EditRecipe.DEFAULT)
    }
}
