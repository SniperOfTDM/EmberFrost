package com.sniperoftdm.emberfrost.storage.vault

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

@Serializable
data class VideoClipMarkerSidecar(
    val timestampMs: Long,
    val smpteTimecode: String,
    val label: String
)

/**
 * Offline Video Clip Sidecar Metadata persisted alongside every EmberFrost cinema video clip.
 */
@Serializable
data class VideoClipSidecarRecord(
    val clipId: String,
    val displayName: String,
    val filePath: String,
    val proxyFilePath: String? = null,
    val codecLabel: String,
    val widthPx: Int,
    val heightPx: Int,
    val fps: Int,
    val bitrateBps: Int,
    val hdrModeLabel: String = "SDR 8-bit",
    val isHdr10Bit: Boolean = false,
    val startTimecode: String = "00:00:00:00",
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val vfrDetected: Boolean = false,
    val reelName: String = "EF001",
    val markers: List<VideoClipMarkerSidecar> = emptyList(),
    val createdEpochMs: Long = System.currentTimeMillis()
) {
    val bitrateMbps: Float get() = bitrateBps / 1_000_000f
    val proxyPath: String? get() = proxyFilePath
    val resolutionBadge: String get() = when {
        widthPx >= 7680 -> "8K"
        widthPx >= 3840 -> "4K"
        widthPx >= 1920 -> "1080p"
        else -> "720p"
    }
    /** Honest playback note for 10-bit HLG/HDR10 footage viewed on SDR displays. */
    val playbackToneMapNotice: String?
        get() = if (isHdr10Bit) "HDR 10-bit · SDR Tone-Mapped Preview" else null
}

data class VideoClipFilter(
    val codecLabel: String? = null,
    val minFps: Int? = null,
    val minBitrateMbps: Float? = null,
    val hdrOnly: Boolean = false
)

data class VideoBatchDeleteReport(
    val deletedClipCount: Int,
    val deletedProxyCount: Int,
    val freedBytes: Long
)

@Serializable
private data class VideoClipVaultIndex(
    val schemaVersion: Int = 1,
    val clips: List<VideoClipSidecarRecord> = emptyList()
)

/**
 * Offline Video Clip Vault & Sidecar Registry.
 *
 * Persists cinema clip metadata atomically, supports instant offline filtering by codec/fps/bitrate/HDR,
 * and ensures batch deletion cleans up both master video clips AND paired 1080p proxy files cleanly.
 */
class VideoClipVaultStore(
    private val storeDir: File
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
    private val indexFile = File(storeDir, "video_clips_index.json")

    @Synchronized
    fun registerClip(record: VideoClipSidecarRecord) {
        val current = loadIndex().clips.filterNot { it.clipId == record.clipId }.toMutableList()
        current.add(0, record)
        saveIndex(VideoClipVaultIndex(clips = current))
    }

    @Synchronized
    fun updateProxyPath(clipId: String, proxyPath: String): Boolean {
        val all = loadIndex().clips
        var found = false
        val updated = all.map { clip ->
            if (clip.clipId == clipId) {
                found = true
                clip.copy(proxyFilePath = proxyPath)
            } else clip
        }
        if (found) saveIndex(VideoClipVaultIndex(clips = updated))
        return found
    }

    @Synchronized
    fun listClips(filter: VideoClipFilter = VideoClipFilter()): List<VideoClipSidecarRecord> {
        return loadIndex().clips.filter { clip ->
            val codecOk = filter.codecLabel == null || clip.codecLabel.equals(filter.codecLabel, ignoreCase = true)
            val fpsOk = filter.minFps == null || clip.fps >= filter.minFps
            val bitrateOk = filter.minBitrateMbps == null || clip.bitrateMbps >= filter.minBitrateMbps
            val hdrOk = !filter.hdrOnly || clip.isHdr10Bit
            codecOk && fpsOk && bitrateOk && hdrOk
        }
    }

    @Synchronized
    fun getClip(clipId: String): VideoClipSidecarRecord? =
        loadIndex().clips.firstOrNull { it.clipId == clipId }

    /**
     * Batch-deletes selected clips from disk and index, automatically removing paired 1080p proxy files
     * so orphaned proxies never leak storage.
     */
    @Synchronized
    fun batchDeleteClips(clipIds: Set<String>): VideoBatchDeleteReport {
        if (clipIds.isEmpty()) return VideoBatchDeleteReport(0, 0, 0L)
        val all = loadIndex().clips
        var deletedClips = 0
        var deletedProxies = 0
        var freedBytes = 0L

        val remaining = mutableListOf<VideoClipSidecarRecord>()
        for (clip in all) {
            if (clip.clipId in clipIds) {
                val master = File(clip.filePath)
                if (master.exists()) {
                    freedBytes += master.length()
                    master.delete()
                }
                clip.proxyFilePath?.let { pPath ->
                    val proxy = File(pPath)
                    if (proxy.exists()) {
                        freedBytes += proxy.length()
                        if (proxy.delete()) deletedProxies++
                    }
                }
                deletedClips++
            } else {
                remaining.add(clip)
            }
        }
        saveIndex(VideoClipVaultIndex(clips = remaining))
        return VideoBatchDeleteReport(deletedClips, deletedProxies, freedBytes)
    }

    private fun loadIndex(): VideoClipVaultIndex {
        if (!indexFile.exists()) return VideoClipVaultIndex()
        return runCatching { json.decodeFromString<VideoClipVaultIndex>(indexFile.readText()) }
            .getOrDefault(VideoClipVaultIndex())
    }

    private fun saveIndex(index: VideoClipVaultIndex) {
        storeDir.mkdirs()
        val tmp = File(storeDir, "video_clips_index.json.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(json.encodeToString(index).toByteArray(Charsets.UTF_8))
            fos.fd.sync()
        }
        if (indexFile.exists()) indexFile.delete()
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }
}
