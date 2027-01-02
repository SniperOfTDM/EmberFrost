package com.sniperoftdm.emberfrost.storage.export

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class CatalogBackupSummary(
    val filesArchived: Int,
    val totalBytes: Long
)

/**
 * Local-only catalog backup & device migration (.efbackup ZIP) exporting recipes,
 * snapshots, albums, smart albums, keywords, presets, and XMP sidecars to SD card / USB OTG via SAF.
 */
object CatalogBackupManager {

    private val BACKUP_EXTENSIONS = setOf("json", "xmp", "eflut", "cube")

    fun exportCatalogArchive(rootDataDir: File, destination: OutputStream): CatalogBackupSummary {
        var count = 0
        var bytes = 0L
        ZipOutputStream(destination.buffered()).use { zos ->
            if (rootDataDir.exists()) {
                val basePath = rootDataDir.canonicalFile.toPath()
                rootDataDir.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase() in BACKUP_EXTENSIONS }
                    .forEach { file ->
                        val rel = basePath.relativize(file.canonicalFile.toPath()).toString().replace('\\', '/')
                        zos.putNextEntry(ZipEntry(rel))
                        FileInputStream(file).use { fis ->
                            val copied = fis.copyTo(zos)
                            bytes += copied
                        }
                        zos.closeEntry()
                        count++
                    }
            }
        }
        return CatalogBackupSummary(filesArchived = count, totalBytes = bytes)
    }

    fun importCatalogArchive(source: InputStream, targetDataDir: File): CatalogBackupSummary {
        targetDataDir.mkdirs()
        val canonicalTarget = targetDataDir.canonicalPath
        var count = 0
        var bytes = 0L

        ZipInputStream(source.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val outFile = File(targetDataDir, entry.name).canonicalFile
                // Zip-Slip path traversal protection
                if (!outFile.path.startsWith(canonicalTarget + File.separator)) {
                    zis.closeEntry()
                    throw SecurityException("Blocked zip path traversal entry: ${entry.name}")
                }
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    bytes += zis.copyTo(fos)
                }
                zis.closeEntry()
                count++
            }
        }
        return CatalogBackupSummary(filesArchived = count, totalBytes = bytes)
    }
}
