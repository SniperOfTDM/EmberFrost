package com.sniperoftdm.emberfrost.storage.editor

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class StudioLayerType(val displayName: String) {
    DEVELOP_LIGHT("Light"),
    DEVELOP_COLOR("Color"),
    DEVELOP_CURVES("Tone Curve"),
    DEVELOP_EFFECTS("Effects & Creative"),
    DEVELOP_DETAIL("Detail & Optics"),
    DEVELOP_GEOMETRY("Crop & Geometry"),
    FILM_LOOK("Film Look"),
    SUPER_MASK("Mask Group"),
    AI_ENHANCE("AI Enhance"),
    AI_DENOISE("AI Denoise"),
    AI_LENS_BLUR("Optical Lens Blur"),
    AI_REMOVE("AI Remove / Heal"),
    PORTRAIT_LIGHT("Portrait Light")
}

@Serializable
data class StudioLayerItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val type: StudioLayerType,
    val label: String = type.displayName,
    val enabled: Boolean = true,
    val opacity: Float = 1.0f,
    val parameterSummary: String = "",
    val instanceIndex: Int = 1,
    val payloadJson: String = "{}"
)

/**
 * Draggable, multi-instance non-destructive edit layer stack anchored above an immutable Original base.
 */
@Serializable
data class StudioLayerStack(
    val schemaVersion: Int = 1,
    val layers: List<StudioLayerItem> = emptyList()
) {
    fun addLayer(item: StudioLayerItem): StudioLayerStack {
        val nextInstance = layers.count { it.type == item.type } + 1
        val indexed = item.copy(
            instanceIndex = nextInstance,
            label = if (nextInstance > 1 && item.label == item.type.displayName) {
                "${item.type.displayName} #$nextInstance"
            } else {
                item.label
            }
        )
        return copy(layers = layers + indexed)
    }

    fun duplicateLayer(layerId: String): StudioLayerStack {
        val idx = layers.indexOfFirst { it.id == layerId }
        if (idx < 0) return this
        val src = layers[idx]
        val nextInstance = layers.count { it.type == src.type } + 1
        val dup = src.copy(
            id = UUID.randomUUID().toString().take(8),
            instanceIndex = nextInstance,
            label = "${src.type.displayName} #$nextInstance"
        )
        val mutable = layers.toMutableList()
        mutable.add(idx + 1, dup)
        return copy(layers = mutable)
    }

    fun toggleBypass(layerId: String): StudioLayerStack =
        copy(layers = layers.map { if (it.id == layerId) it.copy(enabled = !it.enabled) else it })

    fun removeLayer(layerId: String): StudioLayerStack =
        copy(layers = layers.filterNot { it.id == layerId })

    fun moveLayer(fromIndex: Int, toIndex: Int): StudioLayerStack {
        if (fromIndex !in layers.indices || toIndex !in layers.indices || fromIndex == toIndex) return this
        val mutable = layers.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return copy(layers = mutable)
    }

    fun updateLayer(updated: StudioLayerItem): StudioLayerStack =
        copy(layers = layers.map { if (it.id == updated.id) updated else it })
}

@Serializable
data class HistoryEntryRecord(
    val stepIndex: Int,
    val actionLabel: String,
    val timestampMs: Long,
    val isKeyframe: Boolean,
    val snapshotJson: String = "",
    val fieldDeltas: Map<String, String> = emptyMap()
)

/**
 * Delta-encoded history stack with periodic keyframes (every 10 steps) and a 100-step depth cap,
 * serializable across sessions inside ScenePacket/history.json.
 */
@Serializable
data class CompressedHistoryStack(
    val maxSteps: Int = 100,
    val keyframeInterval: Int = 10,
    val currentIndex: Int = -1,
    val entries: List<HistoryEntryRecord> = emptyList()
) {
    fun canUndo(): Boolean = currentIndex > 0
    fun canRedo(): Boolean = currentIndex in 0 until (entries.size - 1)

    fun pushState(actionLabel: String, fullStateJson: String, changedFields: Map<String, String> = emptyMap()): CompressedHistoryStack {
        val truncated = if (currentIndex >= 0 && currentIndex < entries.size - 1) {
            entries.subList(0, currentIndex + 1)
        } else {
            entries
        }
        val nextStep = truncated.size
        val keyframe = (nextStep % keyframeInterval == 0) || changedFields.isEmpty()
        val rec = HistoryEntryRecord(
            stepIndex = nextStep,
            actionLabel = actionLabel,
            timestampMs = System.currentTimeMillis(),
            isKeyframe = keyframe,
            snapshotJson = if (keyframe) fullStateJson else "",
            fieldDeltas = if (keyframe) emptyMap() else changedFields
        )
        var combined = truncated + rec
        if (combined.size > maxSteps) {
            combined = combined.takeLast(maxSteps)
            // Ensure the oldest retained entry is a keyframe so replay is always self-contained
            if (!combined.first().isKeyframe) {
                combined = listOf(combined.first().copy(isKeyframe = true, snapshotJson = fullStateJson)) + combined.drop(1)
            }
        }
        return copy(currentIndex = combined.lastIndex, entries = combined)
    }

    fun undo(): CompressedHistoryStack = if (canUndo()) copy(currentIndex = currentIndex - 1) else this
    fun redo(): CompressedHistoryStack = if (canRedo()) copy(currentIndex = currentIndex + 1) else this

    /** Compresses history down to the initial Original keyframe + current state keyframe. */
    fun compressToCurrent(currentFullJson: String): CompressedHistoryStack {
        if (entries.size <= 2) return this
        val first = entries.first()
        val now = HistoryEntryRecord(
            stepIndex = 1,
            actionLabel = "Compressed State",
            timestampMs = System.currentTimeMillis(),
            isKeyframe = true,
            snapshotJson = currentFullJson
        )
        return copy(currentIndex = 1, entries = listOf(first, now))
    }
}

@Serializable
data class NamedEditSnapshot(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val recipeJson: String
)

class SnapshotStore(private val snapshotsFile: File) {
    private val json = Json { prettyPrint = false; encodeDefaults = true; ignoreUnknownKeys = true }

    fun loadAll(): List<NamedEditSnapshot> {
        if (!snapshotsFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<NamedEditSnapshot>>(snapshotsFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    fun saveSnapshot(name: String, recipeJson: String): NamedEditSnapshot {
        val current = loadAll()
        val snap = NamedEditSnapshot(name = name.ifBlank { "Snapshot ${current.size + 1}" }, recipeJson = recipeJson)
        writeAll(current + snap)
        return snap
    }

    fun deleteSnapshot(id: String) {
        writeAll(loadAll().filterNot { it.id == id })
    }

    private fun writeAll(list: List<NamedEditSnapshot>) {
        snapshotsFile.parentFile?.mkdirs()
        snapshotsFile.writeText(json.encodeToString(list), Charsets.UTF_8)
    }
}
