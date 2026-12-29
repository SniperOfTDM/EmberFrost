package com.sniperoftdm.emberfrost.storage.packet

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * A4 Atomic Write Protocol: writes payload to <target>.tmp -> fsync -> atomic rename.
 * Ensures an interrupted write or power loss never leaves half-written files behind.
 */
object AtomicFileWriter {

    const val TEMP_SUFFIX = ".tmp"

    fun writeBytesAtomic(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: throw IOException("Target has no parent directory: ${target.path}")
        if (!parent.exists() && !parent.mkdirs() && !parent.exists()) {
            throw IOException("Failed to create directory: ${parent.path}")
        }

        val tmpFile = File(parent, "${target.name}.${System.nanoTime()}$TEMP_SUFFIX")
        try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            moveAtomically(tmpFile, target)
            syncDirectoryBestEffort(parent)
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        }
    }

    fun writeUtf8Atomic(target: File, text: String) {
        writeBytesAtomic(target, text.toByteArray(Charsets.UTF_8))
    }

    fun commitDirectoryAtomic(stagingDir: File, finalDir: File) {
        val parent = finalDir.parentFile ?: throw IOException("Final directory has no parent")
        if (!parent.exists() && !parent.mkdirs() && !parent.exists()) {
            throw IOException("Failed to create parent directory: ${parent.path}")
        }
        syncDirectoryBestEffort(stagingDir)
        moveAtomically(stagingDir, finalDir)
        syncDirectoryBestEffort(parent)
    }

    private fun moveAtomically(src: File, dst: File) {
        try {
            Files.move(
                src.toPath(),
                dst.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: UnsupportedOperationException) {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun syncDirectoryBestEffort(dir: File) {
        // Directory fsync is supported on POSIX/Android ext4/f2fs; ignored cleanly on Windows NTFS
        runCatching {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { ch ->
                ch.force(true)
            }
        }
    }
}
