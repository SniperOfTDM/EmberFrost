package com.sniperoftdm.emberfrost.storage.vault

import com.sniperoftdm.emberfrost.storage.packet.AtomicFileWriter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

// ---------------------------------------------------------------------------
// 1. User Albums & Collections
// ---------------------------------------------------------------------------

@Serializable
data class UserVaultAlbum(
    val id: String,
    val name: String,
    val coverMediaId: String? = null,
    val mediaIds: List<String> = emptyList(),
    val sortOrder: Int = 0,
    val createdEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class UserAlbumsDatabase(
    val schemaVersion: Int = 1,
    val albums: List<UserVaultAlbum> = emptyList()
)

class VaultAlbumStore(private val albumsFile: File) {
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    fun load(): UserAlbumsDatabase {
        if (!albumsFile.exists()) return UserAlbumsDatabase()
        return runCatching { json.decodeFromString<UserAlbumsDatabase>(albumsFile.readText(Charsets.UTF_8)) }
            .getOrDefault(UserAlbumsDatabase())
    }

    private fun save(db: UserAlbumsDatabase): UserAlbumsDatabase {
        albumsFile.parentFile?.mkdirs()
        AtomicFileWriter.writeUtf8Atomic(albumsFile, json.encodeToString(db))
        return db
    }

    fun createAlbum(name: String, initialMediaIds: List<String> = emptyList()): UserVaultAlbum {
        val db = load()
        val album = UserVaultAlbum(
            id = "alb_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifEmpty { "Untitled Album" },
            coverMediaId = initialMediaIds.firstOrNull(),
            mediaIds = initialMediaIds.distinct(),
            sortOrder = db.albums.size
        )
        save(db.copy(albums = db.albums + album))
        return album
    }

    fun renameAlbum(albumId: String, newName: String): UserAlbumsDatabase {
        val db = load()
        val clean = newName.trim().ifEmpty { return db }
        return save(db.copy(albums = db.albums.map { if (it.id == albumId) it.copy(name = clean) else it }))
    }

    fun addMediaToAlbum(albumId: String, mediaId: String): UserAlbumsDatabase {
        val db = load()
        return save(
            db.copy(
                albums = db.albums.map { alb ->
                    if (alb.id == albumId) {
                        val updated = (alb.mediaIds + mediaId).distinct()
                        alb.copy(mediaIds = updated, coverMediaId = alb.coverMediaId ?: mediaId)
                    } else alb
                }
            )
        )
    }

    fun reorderAlbums(orderedIds: List<String>): UserAlbumsDatabase {
        val db = load()
        val byId = db.albums.associateBy { it.id }
        val reordered = orderedIds.mapNotNull { byId[it] } + db.albums.filter { it.id !in orderedIds }
        return save(db.copy(albums = reordered.mapIndexed { idx, a -> a.copy(sortOrder = idx) }))
    }

    fun deleteAlbum(albumId: String): UserAlbumsDatabase {
        val db = load()
        return save(db.copy(albums = db.albums.filterNot { it.id == albumId }))
    }
}

// ---------------------------------------------------------------------------
// 2. 30-Day + 10 GB FIFO Capped Recycle-Bin Trash Tray
// ---------------------------------------------------------------------------

@Serializable
data class TrashedMediaItem(
    val mediaId: String,
    val displayName: String,
    val originalPathOrUri: String,
    val sizeBytes: Long,
    val trashedEpochMs: Long,
    val expiresEpochMs: Long,
    val proxyPath: String? = null
)

@Serializable
data class VaultTrashDatabase(
    val schemaVersion: Int = 1,
    val retentionDays: Int = 30,
    val maxStorageBytes: Long = DEFAULT_MAX_TRASH_BYTES,
    val items: List<TrashedMediaItem> = emptyList()
) {
    val totalSizeBytes: Long get() = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    companion object {
        const val DEFAULT_MAX_TRASH_BYTES: Long = 10L * 1024L * 1024L * 1024L // 10 GB cap
    }
}

data class TrashEvictionReport(
    val expiredPurged: List<TrashedMediaItem>,
    val fifoCapPurged: List<TrashedMediaItem>,
    val remainingBytes: Long
)

/**
 * Recycle-Bin Trash Manager enforcing BOTH:
 *   1. 30-day automatic expiry
 *   2. Hard 10 GB (configurable) storage cap with FIFO oldest-first eviction so large 4K60 video
 *      clips never silently fill device storage!
 */
class VaultTrashStore(
    private val trashFile: File,
    private val retentionDays: Int = 30,
    private val maxStorageBytes: Long = VaultTrashDatabase.DEFAULT_MAX_TRASH_BYTES
) {
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    fun load(): VaultTrashDatabase {
        if (!trashFile.exists()) {
            return VaultTrashDatabase(retentionDays = retentionDays, maxStorageBytes = maxStorageBytes)
        }
        return runCatching { json.decodeFromString<VaultTrashDatabase>(trashFile.readText(Charsets.UTF_8)) }
            .getOrDefault(VaultTrashDatabase(retentionDays = retentionDays, maxStorageBytes = maxStorageBytes))
    }

    private fun save(db: VaultTrashDatabase): VaultTrashDatabase {
        trashFile.parentFile?.mkdirs()
        AtomicFileWriter.writeUtf8Atomic(trashFile, json.encodeToString(db))
        return db
    }

    fun moveToTrash(
        mediaId: String,
        displayName: String,
        originalPathOrUri: String,
        sizeBytes: Long,
        proxyPath: String? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): TrashEvictionReport {
        val db = load()
        val ttlMs = retentionDays.coerceAtLeast(1) * 86_400_000L
        val item = TrashedMediaItem(
            mediaId = mediaId,
            displayName = displayName,
            originalPathOrUri = originalPathOrUri,
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            trashedEpochMs = nowEpochMs,
            expiresEpochMs = nowEpochMs + ttlMs,
            proxyPath = proxyPath
        )
        val combined = db.items.filterNot { it.mediaId == mediaId } + item
        return enforceRetentionAndStorageCap(db.copy(items = combined), nowEpochMs)
    }

    fun restore(mediaId: String): TrashedMediaItem? {
        val db = load()
        val found = db.items.firstOrNull { it.mediaId == mediaId } ?: return null
        save(db.copy(items = db.items.filterNot { it.mediaId == mediaId }))
        return found
    }

    fun sweepExpiredAndOverQuota(nowEpochMs: Long = System.currentTimeMillis()): TrashEvictionReport {
        return enforceRetentionAndStorageCap(load(), nowEpochMs)
    }

    fun emptyTrash(): List<TrashedMediaItem> {
        val db = load()
        val removed = db.items
        removed.forEach { deleteBackedFilesIfLocal(it) }
        save(db.copy(items = emptyList()))
        return removed
    }

    private fun deleteBackedFilesIfLocal(item: TrashedMediaItem) {
        if (item.originalPathOrUri.isNotBlank() && !item.originalPathOrUri.startsWith("content://")) {
            val f = File(item.originalPathOrUri)
            if (f.exists() && f.isFile) {
                runCatching { f.delete() }
            }
        }
        val proxy = item.proxyPath
        if (!proxy.isNullOrBlank() && !proxy.startsWith("content://")) {
            val pf = File(proxy)
            if (pf.exists() && pf.isFile) {
                runCatching { pf.delete() }
            }
        }
    }

    private fun enforceRetentionAndStorageCap(
        db: VaultTrashDatabase,
        nowEpochMs: Long
    ): TrashEvictionReport {
        val (expired, live) = db.items.partition { it.expiresEpochMs <= nowEpochMs }
        // FIFO oldest-first eviction whenever total bytes exceed maxStorageBytes
        val sortedOldestFirst = live.sortedBy { it.trashedEpochMs }.toMutableList()
        val fifoEvicted = ArrayList<TrashedMediaItem>()
        var total = sortedOldestFirst.sumOf { it.sizeBytes }
        while (total > maxStorageBytes && sortedOldestFirst.isNotEmpty()) {
            val oldest = sortedOldestFirst.removeAt(0)
            total -= oldest.sizeBytes
            fifoEvicted.add(oldest)
        }
        expired.forEach { deleteBackedFilesIfLocal(it) }
        fifoEvicted.forEach { deleteBackedFilesIfLocal(it) }
        save(db.copy(items = sortedOldestFirst, retentionDays = retentionDays, maxStorageBytes = maxStorageBytes))
        return TrashEvictionReport(
            expiredPurged = expired,
            fifoCapPurged = fifoEvicted,
            remainingBytes = total.coerceAtLeast(0L)
        )
    }
}

// ---------------------------------------------------------------------------
// 3. Inline EXIF / XMP Tag Metadata Editor Store
// ---------------------------------------------------------------------------

@Serializable
data class MediaTagMetadata(
    val mediaId: String,
    val title: String = "",
    val description: String = "",
    val locationName: String = "",
    val keywords: List<String> = emptyList(),
    val updatedEpochMs: Long = System.currentTimeMillis()
) {
    fun validated(): MediaTagMetadata = copy(
        title = title.trim().take(120),
        description = description.trim().take(500),
        locationName = locationName.trim().take(120),
        keywords = keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(24)
    )
}

@Serializable
data class ExifXmpTagDatabase(
    val schemaVersion: Int = 1,
    val records: Map<String, MediaTagMetadata> = emptyMap()
)

class ExifXmpTagStore(private val tagFile: File) {
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    fun load(): ExifXmpTagDatabase {
        if (!tagFile.exists()) return ExifXmpTagDatabase()
        return runCatching { json.decodeFromString<ExifXmpTagDatabase>(tagFile.readText(Charsets.UTF_8)) }
            .getOrDefault(ExifXmpTagDatabase())
    }

    fun getTags(mediaId: String): MediaTagMetadata = load().records[mediaId] ?: MediaTagMetadata(mediaId)

    fun saveTags(record: MediaTagMetadata): MediaTagMetadata {
        val clean = record.validated()
        val db = load()
        val next = db.records.toMutableMap()
        next[clean.mediaId] = clean
        tagFile.parentFile?.mkdirs()
        AtomicFileWriter.writeUtf8Atomic(tagFile, json.encodeToString(db.copy(records = next)))
        return clean
    }
}
