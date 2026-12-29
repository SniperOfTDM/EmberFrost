package com.sniperoftdm.emberfrost.storage.packet

import com.sniperoftdm.emberfrost.storage.efhdr.EfhdrConstants
import com.sniperoftdm.emberfrost.storage.efhdr.EfhdrEncoder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A4 Non-Destructive ScenePacket Store: creates, updates, verifies, and lists crash-safe
 * atomic ScenePacket directory bundles.
 */
class ScenePacketStore(
    val rootDir: File
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun initialize(): Int {
        if (!rootDir.exists()) rootDir.mkdirs()
        return StaleTempCleaner.cleanDirectory(rootDir)
    }

    fun packetDir(sceneId: String): File {
        require(sceneId.isNotBlank() && !sceneId.contains('/') && !sceneId.contains('\\') && !sceneId.contains("..")) {
            "Unsafe sceneId: $sceneId"
        }
        return File(rootDir, "scene_$sceneId")
    }

    fun createPacketAtomic(
        sceneId: String,
        telemetry: SceneTelemetryRecord,
        nowEpochMs: Long = System.currentTimeMillis()
    ): File {
        if (!rootDir.exists()) rootDir.mkdirs()
        val finalDir = packetDir(sceneId)
        val tmpDir = File(rootDir, "scene_${sceneId}.${System.nanoTime()}${AtomicFileWriter.TEMP_SUFFIX}")
        if (!tmpDir.mkdirs()) {
            throw IllegalStateException("Unable to create staging packet directory: ${tmpDir.path}")
        }

        try {
            val telemetryJson = json.encodeToString(telemetry)
            val telemetryBytes = telemetryJson.toByteArray(Charsets.UTF_8)
            AtomicFileWriter.writeBytesAtomic(ScenePacketPaths.telemetryFile(tmpDir), telemetryBytes)

            val manifest = ScenePacketManifest(
                sceneId = sceneId,
                createdEpochMs = nowEpochMs,
                updatedEpochMs = nowEpochMs,
                currentStage = "CAPTURE",
                completedStages = emptyList(),
                artifactSha256 = mapOf(
                    ScenePacketPaths.TELEMETRY_JSON to Sha256Hasher.sha256Hex(telemetryBytes)
                )
            )
            AtomicFileWriter.writeUtf8Atomic(ScenePacketPaths.manifestFile(tmpDir), json.encodeToString(manifest))
            AtomicFileWriter.commitDirectoryAtomic(tmpDir, finalDir)
            return finalDir
        } catch (t: Throwable) {
            runCatching { tmpDir.deleteRecursively() }
            throw t
        }
    }

    fun readManifest(packetDir: File): ScenePacketManifest {
        val text = ScenePacketPaths.manifestFile(packetDir).readText(Charsets.UTF_8)
        return json.decodeFromString(text)
    }

    fun writeManifestAtomic(packetDir: File, manifest: ScenePacketManifest) {
        AtomicFileWriter.writeUtf8Atomic(ScenePacketPaths.manifestFile(packetDir), json.encodeToString(manifest))
    }

    fun writeLinearHdrAtomic(
        packetDir: File,
        rgb16f: ShortArray,
        width: Int,
        height: Int,
        codecId: Int = EfhdrConstants.CODEC_ZSTD_L1
    ): ScenePacketManifest {
        val encoded = EfhdrEncoder.encode(rgb16f, width, height, codecId = codecId, byteShuffle = true)
        AtomicFileWriter.writeBytesAtomic(ScenePacketPaths.linearHdrFile(packetDir), encoded)
        return recordArtifactHash(packetDir, ScenePacketPaths.LINEAR_HDR_EFHDR, Sha256Hasher.sha256Hex(encoded))
    }

    fun writeDepth16Atomic(
        packetDir: File,
        relativeDepth: FloatArray,
        width: Int,
        height: Int
    ): ScenePacketManifest {
        val encoded = Depth16BinaryCodec.encode(relativeDepth, width, height)
        AtomicFileWriter.writeBytesAtomic(ScenePacketPaths.depth16File(packetDir), encoded)
        return recordArtifactHash(packetDir, ScenePacketPaths.DEPTH16_BIN, Sha256Hasher.sha256Hex(encoded))
    }

    fun writeMasksAtomic(packetDir: File, masks: DecodedSemanticMasks): ScenePacketManifest {
        val encoded = Masks8BinaryCodec.encode(masks)
        AtomicFileWriter.writeBytesAtomic(ScenePacketPaths.masksFile(packetDir), encoded)
        return recordArtifactHash(packetDir, ScenePacketPaths.MASKS_BIN, Sha256Hasher.sha256Hex(encoded))
    }

    fun purgeRawStagingAndRecord(packetDir: File): ScenePacketManifest {
        RawStagingManager.purgeStaging(packetDir)
        val cur = readManifest(packetDir)
        val updated = cur.copy(
            rawStagingPurged = true,
            updatedEpochMs = System.currentTimeMillis()
        )
        writeManifestAtomic(packetDir, updated)
        return updated
    }

    fun verifyAllArtifactHashes(packetDir: File): Boolean {
        val manifest = readManifest(packetDir)
        for ((name, expectedHash) in manifest.artifactSha256) {
            val file = File(packetDir, name)
            if (!file.exists()) return false
            if (Sha256Hasher.sha256Hex(file) != expectedHash) return false
        }
        return true
    }

    fun listPackets(): List<File> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        return rootDir.listFiles { f ->
            f.isDirectory && f.name.startsWith("scene_") && !f.name.endsWith(AtomicFileWriter.TEMP_SUFFIX) &&
                ScenePacketPaths.manifestFile(f).exists()
        }?.sortedBy { it.name }.orEmpty()
    }

    private fun recordArtifactHash(packetDir: File, artifactName: String, sha256: String): ScenePacketManifest {
        val cur = readManifest(packetDir)
        val hashes = cur.artifactSha256.toMutableMap()
        hashes[artifactName] = sha256
        val updated = cur.copy(
            artifactSha256 = hashes,
            updatedEpochMs = System.currentTimeMillis()
        )
        writeManifestAtomic(packetDir, updated)
        return updated
    }
}
