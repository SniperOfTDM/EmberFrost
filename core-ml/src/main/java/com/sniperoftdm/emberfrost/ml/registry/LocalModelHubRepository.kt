package com.sniperoftdm.emberfrost.ml.registry

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@Serializable
data class InstalledModelRecord(
    val id: String,
    val fileName: String,
    val pillar: ModelPillar,
    val runtime: ModelRuntimeBackend,
    val sizeBytes: Long,
    val sha256: String,
    val codeLicenseSpdx: String,
    val weightLicenseSpdx: String,
    val installedAtEpochMs: Long,
    val importedViaSaf: Boolean = false
)

@Serializable
data class InstalledModelsIndex(
    val schemaVersion: Int = 1,
    val records: Map<String, InstalledModelRecord> = emptyMap()
)

sealed class ModelDownloadPhase {
    data object Idle : ModelDownloadPhase()
    data object Queued : ModelDownloadPhase()
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : ModelDownloadPhase() {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data object Verifying : ModelDownloadPhase()
    data class Installed(val record: InstalledModelRecord) : ModelDownloadPhase()
    data class Paused(val bytesRead: Long, val totalBytes: Long) : ModelDownloadPhase()
    data class Failed(val reason: String) : ModelDownloadPhase()
}

/**
 * Manages installed local models in files/models/, atomic SHA-256 verification,
 * SAF offline imports, and HTTP Range resumable downloads (when network is enabled by flavor).
 */
class LocalModelHubRepository(
    val modelsDir: File
) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val indexFile = File(modelsDir, "installed_models.json")
    private val cachedManifestFile = File(modelsDir, "hub_manifest.json")
    private val cachedSigFile = File(modelsDir, "hub_manifest.json.sig")

    private val _downloadStates = MutableStateFlow<Map<String, ModelDownloadPhase>>(emptyMap())
    val downloadStates: StateFlow<Map<String, ModelDownloadPhase>> = _downloadStates.asStateFlow()

    init {
        modelsDir.mkdirs()
        refreshInstalledStates()
    }

    fun loadInstalledIndex(): InstalledModelsIndex {
        if (!indexFile.exists()) return InstalledModelsIndex()
        return runCatching {
            json.decodeFromString<InstalledModelsIndex>(indexFile.readText(Charsets.UTF_8))
        }.getOrElse { InstalledModelsIndex() }
    }

    fun saveInstalledIndex(index: InstalledModelsIndex) {
        modelsDir.mkdirs()
        val tmp = File(modelsDir, "${indexFile.name}.tmp")
        tmp.writeText(json.encodeToString(index), Charsets.UTF_8)
        if (indexFile.exists()) indexFile.delete()
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(json.encodeToString(index), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun refreshInstalledStates(): Map<String, InstalledModelRecord> {
        val index = loadInstalledIndex()
        val validRecords = index.records.filterValues { rec ->
            val file = File(modelsDir, rec.fileName)
            file.exists() && file.isFile && (rec.sizeBytes <= 0L || file.length() == rec.sizeBytes)
        }
        val nextMap = _downloadStates.value.toMutableMap()
        for ((id, rec) in validRecords) {
            nextMap[id] = ModelDownloadPhase.Installed(rec)
        }
        _downloadStates.value = nextMap
        return validRecords
    }

    fun loadCachedOrBundledManifest(lastAcceptedVersion: Int = 1): SignedModelHubManifest {
        if (cachedManifestFile.exists() && cachedSigFile.exists()) {
            val raw = cachedManifestFile.readBytes()
            val sig = cachedSigFile.readText(Charsets.UTF_8).trim()
            val verified = ModelHubManifestVerifier.verifySignedManifest(
                rawManifestBytes = raw,
                signatureHex = sig,
                lastAcceptedManifestVersion = lastAcceptedVersion
            )
            if (verified is ManifestVerificationResult.Valid) {
                return verified.manifest
            }
        }
        return BundledCatalogSnapshot.DEFAULT_MANIFEST
    }

    /**
     * Fetches and Ed25519-verifies the remote manifest. Caller MUST gate behind onlineHub flavor.
     */
    suspend fun syncSignedManifestFromHub(
        lastAcceptedVersion: Int,
        manifestUrl: String = DEFAULT_MANIFEST_URL,
        signatureUrl: String = DEFAULT_SIGNATURE_URL,
        publicKeyHex: String = ModelHubManifestVerifier.PINNED_ED25519_PUBLIC_KEY_HEX
    ): ManifestVerificationResult = withContext(Dispatchers.IO) {
        val rawManifest = runCatching { fetchBytes(manifestUrl) }.getOrElse {
            return@withContext ManifestVerificationResult.Invalid("Network error fetching manifest: ${it.message}")
        }
        val rawSig = runCatching { fetchBytes(signatureUrl).toString(Charsets.UTF_8).trim() }.getOrElse {
            return@withContext ManifestVerificationResult.Invalid("Network error fetching signature: ${it.message}")
        }
        val verdict = ModelHubManifestVerifier.verifySignedManifest(
            rawManifestBytes = rawManifest,
            signatureHex = rawSig,
            lastAcceptedManifestVersion = lastAcceptedVersion,
            publicKeyHex = publicKeyHex
        )
        if (verdict is ManifestVerificationResult.Valid) {
            modelsDir.mkdirs()
            cachedManifestFile.writeBytes(rawManifest)
            cachedSigFile.writeText(rawSig, Charsets.UTF_8)
        }
        verdict
    }

    /**
     * Resumable HTTP Range downloader with free-storage guard, SHA-256 verification, and atomic rename.
     * Refuses unverified entries or unapproved licenses.
     */
    suspend fun downloadVerifiedModel(
        entry: ModelCatalogEntry,
        openStreamForRange: (url: String, startOffset: Long) -> Pair<Int, InputStream> = ::defaultHttpRangeOpen
    ): Result<InstalledModelRecord> = withContext(Dispatchers.IO) {
        val licenseVerdict = ModelLicenseGuard.verifyCatalogEntry(entry)
        if (!licenseVerdict.isApproved) {
            setState(entry.id, ModelDownloadPhase.Failed(licenseVerdict.reason))
            return@withContext Result.failure(IllegalStateException(licenseVerdict.reason))
        }
        if (!entry.verified || entry.sha256.length != 64 || entry.sizeBytes <= 0L) {
            val msg = "Checkpoint '${entry.id}' is not yet verified with a published binary hash."
            setState(entry.id, ModelDownloadPhase.Failed(msg))
            return@withContext Result.failure(IllegalStateException(msg))
        }
        if (entry.fileName.contains('/') || entry.fileName.contains('\\') || entry.fileName.contains("..")) {
            val msg = "Unsafe fileName: ${entry.fileName}"
            setState(entry.id, ModelDownloadPhase.Failed(msg))
            return@withContext Result.failure(IllegalArgumentException(msg))
        }

        modelsDir.mkdirs()
        val usable = modelsDir.usableSpace
        val requiredMargin = entry.sizeBytes + MIN_FREE_SPACE_MARGIN_BYTES
        if (usable in 1 until requiredMargin) {
            val msg = "Insufficient storage space (${usable / (1024 * 1024)} MB free)."
            setState(entry.id, ModelDownloadPhase.Failed(msg))
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val partFile = File(modelsDir, "${entry.fileName}.part")
        val finalFile = File(modelsDir, entry.fileName)
        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes > entry.sizeBytes) {
            partFile.delete()
            existingBytes = 0L
        }

        setState(entry.id, ModelDownloadPhase.Downloading(existingBytes, entry.sizeBytes))

        try {
            if (existingBytes < entry.sizeBytes) {
                val (statusCode, stream) = openStreamForRange(entry.downloadUrl, existingBytes)
                val append = (statusCode == 206 && existingBytes > 0L)
                if (!append && existingBytes > 0L) {
                    partFile.delete()
                    existingBytes = 0L
                }
                stream.use { input ->
                    FileOutputStream(partFile, append).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var written = existingBytes
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            setState(entry.id, ModelDownloadPhase.Downloading(written, entry.sizeBytes))
                        }
                        output.fd.sync()
                    }
                }
            }

            setState(entry.id, ModelDownloadPhase.Verifying)
            if (partFile.length() != entry.sizeBytes) {
                val actualLen = partFile.length()
                partFile.delete()
                val msg = "Downloaded size $actualLen != expected ${entry.sizeBytes}"
                setState(entry.id, ModelDownloadPhase.Failed(msg))
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val actualSha = computeSha256Hex(partFile)
            if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                partFile.delete()
                val msg = "SHA-256 verification failed for ${entry.fileName}"
                setState(entry.id, ModelDownloadPhase.Failed(msg))
                return@withContext Result.failure(SecurityException(msg))
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val record = InstalledModelRecord(
                id = entry.id,
                fileName = entry.fileName,
                pillar = entry.pillar,
                runtime = entry.runtime,
                sizeBytes = finalFile.length(),
                sha256 = actualSha,
                codeLicenseSpdx = entry.codeLicenseSpdx,
                weightLicenseSpdx = entry.weightLicenseSpdx,
                installedAtEpochMs = System.currentTimeMillis(),
                importedViaSaf = false
            )
            persistRecord(record)
            setState(entry.id, ModelDownloadPhase.Installed(record))
            Result.success(record)
        } catch (ce: CancellationException) {
            val bytesNow = if (partFile.exists()) partFile.length() else 0L
            setState(entry.id, ModelDownloadPhase.Paused(bytesNow, entry.sizeBytes))
            throw ce
        } catch (t: Throwable) {
            setState(entry.id, ModelDownloadPhase.Failed(t.message ?: "Download error"))
            Result.failure(t)
        }
    }

    /**
     * Imports a local model file via Android SAF (works in both offlinePure and onlineHub).
     * Automatically matches known catalog SHA-256 hashes or registers under the requested target slot.
     */
    suspend fun importLocalModelStream(
        inputStream: InputStream,
        suggestedFileName: String,
        targetEntry: ModelCatalogEntry
    ): Result<InstalledModelRecord> = withContext(Dispatchers.IO) {
        val licenseVerdict = ModelLicenseGuard.verifyCatalogEntry(targetEntry)
        if (!licenseVerdict.isApproved) {
            return@withContext Result.failure(IllegalStateException(licenseVerdict.reason))
        }
        val safeName = targetEntry.fileName.ifBlank {
            suggestedFileName.substringAfterLast('/').substringAfterLast('\\')
        }
        if (safeName.isBlank() || safeName.contains("..")) {
            return@withContext Result.failure(IllegalArgumentException("Unsafe filename"))
        }

        modelsDir.mkdirs()
        val tmp = File(modelsDir, "$safeName.import.tmp")
        val finalFile = File(modelsDir, safeName)
        try {
            inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        output.write(buf, 0, r)
                    }
                    output.fd.sync()
                }
            }
            val actualSha = computeSha256Hex(tmp)
            if (targetEntry.verified && targetEntry.sha256.length == 64 &&
                !actualSha.equals(targetEntry.sha256, ignoreCase = true)
            ) {
                tmp.delete()
                return@withContext Result.failure(
                    SecurityException("Imported file SHA-256 does not match verified catalog checkpoint ${targetEntry.id}")
                )
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tmp.renameTo(finalFile)) {
                tmp.copyTo(finalFile, overwrite = true)
                tmp.delete()
            }
            val record = InstalledModelRecord(
                id = targetEntry.id,
                fileName = safeName,
                pillar = targetEntry.pillar,
                runtime = targetEntry.runtime,
                sizeBytes = finalFile.length(),
                sha256 = actualSha,
                codeLicenseSpdx = targetEntry.codeLicenseSpdx,
                weightLicenseSpdx = targetEntry.weightLicenseSpdx,
                installedAtEpochMs = System.currentTimeMillis(),
                importedViaSaf = true
            )
            persistRecord(record)
            setState(targetEntry.id, ModelDownloadPhase.Installed(record))
            Result.success(record)
        } catch (t: Throwable) {
            tmp.delete()
            Result.failure(t)
        }
    }

    fun deleteInstalledModel(modelId: String): Boolean {
        val index = loadInstalledIndex()
        val rec = index.records[modelId]
        if (rec != null) {
            File(modelsDir, rec.fileName).delete()
            File(modelsDir, "${rec.fileName}.part").delete()
            saveInstalledIndex(index.copy(records = index.records - modelId))
        }
        setState(modelId, ModelDownloadPhase.Idle)
        return rec != null
    }

    fun totalInstalledBytes(): Long =
        loadInstalledIndex().records.values.sumOf { rec ->
            val f = File(modelsDir, rec.fileName)
            if (f.exists()) f.length() else 0L
        }

    fun resolveInstalledFile(modelId: String): File? {
        val rec = loadInstalledIndex().records[modelId] ?: return null
        val file = File(modelsDir, rec.fileName)
        return file.takeIf { it.exists() && it.isFile }
    }

    private fun persistRecord(record: InstalledModelRecord) {
        val current = loadInstalledIndex()
        saveInstalledIndex(current.copy(records = current.records + (record.id to record)))
    }

    private fun setState(id: String, phase: ModelDownloadPhase) {
        _downloadStates.value = _downloadStates.value + (id to phase)
    }

    private fun fetchBytes(urlStr: String): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun defaultHttpRangeOpen(urlStr: String, startOffset: Long): Pair<Int, InputStream> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            if (startOffset > 0L) {
                setRequestProperty("Range", "bytes=$startOffset-")
            }
        }
        val code = conn.responseCode
        if (code !in listOf(200, 206)) {
            conn.disconnect()
            error("HTTP $code downloading $urlStr")
        }
        return code to conn.inputStream
    }

    companion object {
        const val DEFAULT_MANIFEST_URL: String =
            "https://raw.githubusercontent.com/SniperOfTDM/emberfrost-models/main/manifest.json"
        const val DEFAULT_SIGNATURE_URL: String =
            "https://raw.githubusercontent.com/SniperOfTDM/emberfrost-models/main/manifest.json.sig"
        const val MIN_FREE_SPACE_MARGIN_BYTES: Long = 128L * 1024L * 1024L

        fun computeSha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            FileInputStream(file).use { fis ->
                while (true) {
                    val r = fis.read(buf)
                    if (r <= 0) break
                    md.update(buf, 0, r)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
    }
}
