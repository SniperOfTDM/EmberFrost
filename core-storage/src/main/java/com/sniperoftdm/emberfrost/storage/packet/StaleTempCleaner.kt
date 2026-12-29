package com.sniperoftdm.emberfrost.storage.packet

import java.io.File

/**
 * Startup recovery helper that purges orphan .tmp files and interrupted staging directories.
 */
object StaleTempCleaner {

    fun cleanDirectory(root: File, maxAgeMillis: Long = 0L): Int {
        if (!root.exists() || !root.isDirectory) return 0
        val cutoff = System.currentTimeMillis() - maxAgeMillis.coerceAtLeast(0L)
        var removed = 0
        val children = root.listFiles() ?: return 0
        for (child in children) {
            if (child.name.endsWith(AtomicFileWriter.TEMP_SUFFIX) && child.lastModified() <= cutoff) {
                if (child.deleteRecursively()) {
                    removed++
                }
            } else if (child.isDirectory) {
                removed += cleanDirectory(child, maxAgeMillis)
            }
        }
        return removed
    }
}
