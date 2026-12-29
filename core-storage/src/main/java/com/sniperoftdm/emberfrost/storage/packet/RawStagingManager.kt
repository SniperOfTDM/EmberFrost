package com.sniperoftdm.emberfrost.storage.packet

import java.io.File

/**
 * Manages raw_staging/ directory for uncompressed RAW16 burst frames during capture
 * and purges staging files once linear_hdr.efhdr merge is committed.
 */
object RawStagingManager {

    fun stageRawFrameAtomic(packetDir: File, frameIndex: Int, raw16Bytes: ByteArray): File {
        require(frameIndex >= 0) { "Frame index must be non-negative" }
        val stagingDir = ScenePacketPaths.rawStagingDir(packetDir)
        if (!stagingDir.exists()) stagingDir.mkdirs()
        val fileName = "frame_%03d.raw16".format(frameIndex)
        val target = File(stagingDir, fileName)
        AtomicFileWriter.writeBytesAtomic(target, raw16Bytes)
        return target
    }

    fun listStagedFrames(packetDir: File): List<File> {
        val stagingDir = ScenePacketPaths.rawStagingDir(packetDir)
        if (!stagingDir.exists() || !stagingDir.isDirectory) return emptyList()
        return stagingDir.listFiles { f -> f.isFile && f.name.endsWith(".raw16") }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    fun stagedBytes(packetDir: File): Long {
        return listStagedFrames(packetDir).sumOf { it.length() }
    }

    fun purgeStaging(packetDir: File): Boolean {
        val stagingDir = ScenePacketPaths.rawStagingDir(packetDir)
        if (!stagingDir.exists()) return true
        return stagingDir.deleteRecursively()
    }
}
