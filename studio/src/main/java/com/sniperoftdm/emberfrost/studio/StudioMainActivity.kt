package com.sniperoftdm.emberfrost.studio

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.sniperoftdm.emberfrost.ml.HardwareTierDetector
import com.sniperoftdm.emberfrost.ml.registry.LocalModelHubRepository
import com.sniperoftdm.emberfrost.ml.registry.ManifestVerificationResult
import com.sniperoftdm.emberfrost.ml.registry.ModelCatalogEntry
import com.sniperoftdm.emberfrost.ml.registry.StudioEngineSettingsStore
import com.sniperoftdm.emberfrost.storage.export.CatalogBackupManager
import com.sniperoftdm.emberfrost.storage.export.StudioExportFormat
import com.sniperoftdm.emberfrost.storage.export.StudioProExportOptions
import com.sniperoftdm.emberfrost.storage.handoff.EmberfrostHandoffContract
import com.sniperoftdm.emberfrost.storage.handoff.StudioHandoffPayload
import com.sniperoftdm.emberfrost.storage.vault.ProLibraryCatalogStore
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaSource
import com.sniperoftdm.emberfrost.storage.xmp.XmpSidecarCodec
import com.sniperoftdm.emberfrost.storage.xmp.XmpSidecarMetadata
import com.sniperoftdm.emberfrost.studio.ui.editor.StudioDarkroomEditorScreen
import com.sniperoftdm.emberfrost.studio.ui.hub.ModelHubScreen
import com.sniperoftdm.emberfrost.studio.ui.library.StudioProLibraryScreen
import com.sniperoftdm.emberfrost.studio.ui.library.StudioVideoClipItem
import com.sniperoftdm.emberfrost.studio.ui.onboarding.StudioOnboardingDialog
import com.sniperoftdm.emberfrost.studio.ui.settings.StudioEngineSettingsScreen
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioTheme
import com.sniperoftdm.emberfrost.video.StudioVideoGradeRecipe
import com.sniperoftdm.emberfrost.video.StudioVideoTrimAndGradeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class StudioNavTab(val label: String) {
    LIBRARY("Library"),
    MODEL_HUB("Model Hub"),
    AI_SETTINGS("Engine")
}

private data class ActiveEditorSession(
    val title: String,
    val bitmap: Bitmap
)

class StudioMainActivity : ComponentActivity() {

    private var activeHandoffPayload by mutableStateOf<StudioHandoffPayload?>(null)
    private var activeHandoffUri by mutableStateOf<Uri?>(null)
    private var hasMediaPermission by mutableStateOf(false)

    private fun requiredMediaReadPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    override fun onResume() {
        super.onResume()
        hasMediaPermission = ContextCompat.checkSelfPermission(
            this, requiredMediaReadPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        consumeIntent(intent)

        hasMediaPermission = ContextCompat.checkSelfPermission(
            this, requiredMediaReadPermission()
        ) == PackageManager.PERMISSION_GRANTED

        val tierReport = HardwareTierDetector.detect(this)
        val settingsStore = StudioEngineSettingsStore(File(filesDir, "studio_engine_settings.json"))
        val catalogStore = ProLibraryCatalogStore(File(filesDir, "pro_library_catalog.json"))
        val modelRepo = LocalModelHubRepository(File(filesDir, "models"))

        setContent {
            StudioTheme {
                val scope = rememberCoroutineScope()
                var settings by remember { mutableStateOf(settingsStore.load(tierReport.marketedRamGb)) }
                var catalog by remember { mutableStateOf(catalogStore.load()) }
                var manifest by remember {
                    mutableStateOf(modelRepo.loadCachedOrBundledManifest(settings.lastAcceptedManifestVersion))
                }
                val downloadStates by modelRepo.downloadStates.collectAsState()
                var installedBytes by remember { mutableLongStateOf(modelRepo.totalInstalledBytes()) }
                var statusBanner by remember { mutableStateOf<String?>(null) }
                var pendingSafTarget by remember { mutableStateOf<ModelCatalogEntry?>(null) }
                val activeJobs = remember { mutableMapOf<String, Job>() }

                var libraryEntries by remember { mutableStateOf<List<VaultMediaEntry>>(emptyList()) }
                var videoClips by remember { mutableStateOf<List<StudioVideoClipItem>>(emptyList()) }
                var editorSession by remember { mutableStateOf<ActiveEditorSession?>(null) }

                val mediaPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted -> hasMediaPermission = granted }

                val photoPickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        scope.launch {
                            val bmp = withContext(Dispatchers.IO) { decodeBoundedBitmapFromUri(uri, 1600) }
                            if (bmp != null) {
                                editorSession = ActiveEditorSession(
                                    title = uri.lastPathSegment ?: "Imported Photo",
                                    bitmap = bmp
                                )
                            } else {
                                statusBanner = "Could not decode selected file (RAW/image format unsupported)."
                            }
                        }
                    }
                }

                val backupExporter = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/zip")
                ) { uri ->
                    if (uri != null) {
                        scope.launch(Dispatchers.IO) {
                            val res = runCatching {
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    CatalogBackupManager.exportCatalogArchive(filesDir, out)
                                }
                            }.getOrNull()
                            withContext(Dispatchers.Main) {
                                statusBanner = if (res != null) {
                                    "Exported .efbackup (${res.filesArchived} files, ${res.totalBytes / 1024} KB)"
                                } else {
                                    "Backup export cancelled."
                                }
                            }
                        }
                    }
                }

                val backupImporter = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        scope.launch(Dispatchers.IO) {
                            val res = runCatching {
                                contentResolver.openInputStream(uri)?.use { input ->
                                    CatalogBackupManager.importCatalogArchive(input, filesDir)
                                }
                            }.getOrNull()
                            withContext(Dispatchers.Main) {
                                if (res != null) {
                                    catalog = catalogStore.load()
                                    settings = settingsStore.load(tierReport.marketedRamGb)
                                    statusBanner = "Restored .efbackup (${res.filesArchived} files)"
                                } else {
                                    statusBanner = "Backup restore failed."
                                }
                            }
                        }
                    }
                }

                val safModelImporter = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    val target = pendingSafTarget ?: return@rememberLauncherForActivityResult
                    pendingSafTarget = null
                    if (uri != null) {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.use { stream ->
                                    modelRepo.importLocalModelStream(stream, target.fileName, target)
                                } ?: Result.failure(IllegalStateException("Could not open selected file"))
                            }
                            installedBytes = modelRepo.totalInstalledBytes()
                            statusBanner = res.fold(
                                onSuccess = { rec ->
                                    val next = settings.copy(activeModelSlots = settings.activeModelSlots + (rec.pillar to rec.id))
                                    settings = next
                                    settingsStore.save(next)
                                    "Imported ${rec.fileName} via SAF (${rec.sha256.take(12)}…)"
                                },
                                onFailure = { err -> "Import rejected: ${err.message}" }
                            )
                        }
                    }
                }

                val debugLogExporter = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("text/plain")
                ) { uri ->
                    if (uri != null) {
                        scope.launch(Dispatchers.IO) {
                            val report = buildString {
                                appendLine("EmberFrost Studio Diagnostics (Local-Only)")
                                appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.PRIVACY_FLAVOR})")
                                appendLine("Android API: ${Build.VERSION.SDK_INT} · RAM: ${tierReport.marketedRamGb} GB (${tierReport.tier.name})")
                                appendLine("RAM Cap: ${settings.engineRamCeilingMb} MB · Tile: ${settings.tileSizePx}px")
                                appendLine("LocalAI=${settings.enableLocalAi} LiteRT=${settings.enableLiteRtVision} ONNX=${settings.enableOnnxRuntimeVision} LLM=${settings.enableLocalLlmAssistant}")
                                appendLine("Installed Models: ${modelRepo.loadInstalledIndex().records.keys.joinToString()}")
                            }
                            contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray(Charsets.UTF_8)) }
                        }
                    }
                }

                LaunchedEffect(hasMediaPermission) {
                    if (hasMediaPermission) {
                        val (photos, vids) = withContext(Dispatchers.IO) {
                            scanDeviceMediaStore()
                        }
                        libraryEntries = photos
                        videoClips = vids
                    }
                }

                if (!settings.onboardingCompleted) {
                    StudioOnboardingDialog(
                        tierReport = tierReport,
                        onComplete = {
                            val next = settings.copy(onboardingCompleted = true)
                            settings = next
                            settingsStore.save(next)
                        }
                    )
                }

                BackHandler(enabled = editorSession != null) {
                    editorSession = null
                }

                if (editorSession != null) {
                    val active = editorSession!!
                    StudioDarkroomEditorScreen(
                        title = active.title,
                        sourceBitmap = active.bitmap,
                        tileSizePx = settings.tileSizePx,
                        onBack = { editorSession = null },
                        onExportBitmap = { bmp, opts, name ->
                            scope.launch(Dispatchers.IO) {
                                val savedMsg = exportBitmapToGalleryAndXmp(bmp, opts, name)
                                withContext(Dispatchers.Main) {
                                    statusBanner = savedMsg
                                    editorSession = null
                                }
                            }
                        }
                    )
                } else {
                    var activeTab by remember { mutableStateOf(StudioNavTab.LIBRARY) }

                    Scaffold(
                        containerColor = StudioColors.ObsidianBg,
                        bottomBar = {
                            NavigationBar(containerColor = StudioColors.SurfaceDark) {
                                NavigationBarItem(
                                    selected = activeTab == StudioNavTab.LIBRARY,
                                    onClick = { activeTab = StudioNavTab.LIBRARY },
                                    icon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = "Library") },
                                    label = { Text("Library") }
                                )
                                NavigationBarItem(
                                    selected = activeTab == StudioNavTab.MODEL_HUB,
                                    onClick = { activeTab = StudioNavTab.MODEL_HUB },
                                    icon = {
                                        Icon(
                                            if (BuildConfig.HAS_MODEL_HUB_NETWORK) Icons.Outlined.CloudDownload
                                            else Icons.Outlined.FolderOpen,
                                            contentDescription = "Model Hub"
                                        )
                                    },
                                    label = {
                                        Text(if (BuildConfig.HAS_MODEL_HUB_NETWORK) "Models (${manifest.models.size})" else "Local Models")
                                    }
                                )
                                NavigationBarItem(
                                    selected = activeTab == StudioNavTab.AI_SETTINGS,
                                    onClick = { activeTab = StudioNavTab.AI_SETTINGS },
                                    icon = { Icon(Icons.Outlined.Tune, contentDescription = "Engine Settings") },
                                    label = { Text("Engine") }
                                )
                            }
                        }
                    ) { innerPadding ->
                        Surface(
                            modifier = Modifier.fillMaxSize().padding(innerPadding),
                            color = StudioColors.ObsidianBg
                        ) {
                            when (activeTab) {
                                StudioNavTab.LIBRARY -> StudioProLibraryScreen(
                                    tierReport = tierReport,
                                    handoffPayload = activeHandoffPayload,
                                    handoffUri = activeHandoffUri,
                                    entries = libraryEntries,
                                    videos = videoClips,
                                    catalog = catalog,
                                    installedModelCount = modelRepo.loadInstalledIndex().records.size,
                                    hasMediaPermission = hasMediaPermission,
                                    statusMessage = statusBanner,
                                    onRequestMediaPermission = {
                                        mediaPermissionLauncher.launch(requiredMediaReadPermission())
                                    },
                                    onOpenPhotoPicker = {
                                        photoPickerLauncher.launch(arrayOf("image/*", "*/*"))
                                    },
                                    onOpenSampleInEditor = {
                                        editorSession = ActiveEditorSession(
                                            title = "EmberFrost Calibration Scene",
                                            bitmap = createStudioCalibrationTestBitmap()
                                        )
                                    },
                                    onOpenEntryInEditor = { entry ->
                                        scope.launch {
                                            val bmp = withContext(Dispatchers.IO) {
                                                decodeBoundedBitmapFromUri(Uri.parse(entry.uriOrPath), 1600)
                                            }
                                            if (bmp != null) {
                                                editorSession = ActiveEditorSession(entry.displayName, bmp)
                                            }
                                        }
                                    },
                                    onOpenHandoffInEditor = {
                                        scope.launch {
                                            val bmp = activeHandoffUri?.let { u ->
                                                withContext(Dispatchers.IO) { decodeBoundedBitmapFromUri(u, 1600) }
                                            } ?: createStudioCalibrationTestBitmap()
                                            editorSession = ActiveEditorSession(
                                                title = activeHandoffPayload?.displayTitle?.ifBlank { "Camera Capture" } ?: "Camera Capture",
                                                bitmap = bmp
                                            )
                                        }
                                    },
                                    onUpdatePhotoMeta = { meta ->
                                        val next = catalog.copy(metadataByMediaId = catalog.metadataByMediaId + (meta.mediaId to meta))
                                        catalog = next
                                        catalogStore.save(next)
                                    },
                                    onExportBackup = { backupExporter.launch("emberfrost_studio_catalog.efbackup") },
                                    onImportBackup = { backupImporter.launch(arrayOf("application/zip", "*/*")) },
                                    onTrimVideoClip = { clip, mute ->
                                        scope.launch(Dispatchers.IO) {
                                            val res = runCatching {
                                                val tmpIn = File(cacheDir, "trim_in_${clip.id}.mp4")
                                                val tmpOut = File(cacheDir, "trim_out_${clip.id}.mp4")
                                                contentResolver.openInputStream(clip.uri)?.use { it.copyTo(tmpIn.outputStream()) }
                                                val trim = StudioVideoTrimAndGradeEngine.trimMp4Lossless(
                                                    inputFile = tmpIn,
                                                    outputFile = tmpOut,
                                                    recipe = StudioVideoGradeRecipe(
                                                        trimStartMs = 0L,
                                                        trimEndMs = clip.durationMs,
                                                        muteAudio = mute
                                                    )
                                                )
                                                tmpIn.delete()
                                                "Trimmed ${clip.displayName} (${trim.videoSamplesCopied} video frames, audioMuted=$mute)"
                                            }.getOrElse { "Video trim failed: ${it.message}" }
                                            withContext(Dispatchers.Main) { statusBanner = res }
                                        }
                                    }
                                )

                                StudioNavTab.MODEL_HUB -> ModelHubScreen(
                                    tierReport = tierReport,
                                    manifest = manifest,
                                    settings = settings,
                                    downloadStates = downloadStates,
                                    installedTotalBytes = installedBytes,
                                    syncStatusBanner = statusBanner,
                                    onSyncSignedManifest = {
                                        if (!BuildConfig.HAS_MODEL_HUB_NETWORK) return@ModelHubScreen
                                        scope.launch {
                                            statusBanner = "Verifying Ed25519 signature from SniperOfTDM/emberfrost-models…"
                                            val res = modelRepo.syncSignedManifestFromHub(settings.lastAcceptedManifestVersion)
                                            when (res) {
                                                is ManifestVerificationResult.Valid -> {
                                                    manifest = res.manifest
                                                    val next = settings.copy(lastAcceptedManifestVersion = res.manifest.manifestVersion)
                                                    settings = next
                                                    settingsStore.save(next)
                                                    statusBanner = "Verified manifest v${res.manifest.manifestVersion} (${res.downloadableModels.size} ready)"
                                                }
                                                is ManifestVerificationResult.Invalid -> {
                                                    statusBanner = "Manifest rejected: ${res.reason}"
                                                }
                                            }
                                        }
                                    },
                                    onDownloadModel = { entry ->
                                        if (!BuildConfig.HAS_MODEL_HUB_NETWORK) return@ModelHubScreen
                                        activeJobs[entry.id]?.cancel()
                                        activeJobs[entry.id] = scope.launch {
                                            val res = modelRepo.downloadVerifiedModel(entry)
                                            installedBytes = modelRepo.totalInstalledBytes()
                                            res.onSuccess { rec ->
                                                val next = settings.copy(activeModelSlots = settings.activeModelSlots + (rec.pillar to rec.id))
                                                settings = next
                                                settingsStore.save(next)
                                                statusBanner = "Verified & installed ${rec.fileName}"
                                            }
                                        }
                                    },
                                    onPauseModel = { id ->
                                        activeJobs[id]?.cancel()
                                        activeJobs.remove(id)
                                    },
                                    onImportModelSaf = { entry ->
                                        pendingSafTarget = entry
                                        safModelImporter.launch(arrayOf("*/*"))
                                    },
                                    onDeleteModel = { id ->
                                        activeJobs[id]?.cancel()
                                        activeJobs.remove(id)
                                        modelRepo.deleteInstalledModel(id)
                                        installedBytes = modelRepo.totalInstalledBytes()
                                    },
                                    onActivateSlot = { entry ->
                                        val next = settings.copy(activeModelSlots = settings.activeModelSlots + (entry.pillar to entry.id))
                                        settings = next
                                        settingsStore.save(next)
                                    }
                                )

                                StudioNavTab.AI_SETTINGS -> StudioEngineSettingsScreen(
                                    tierReport = tierReport,
                                    settings = settings,
                                    onUpdateSettings = { next ->
                                        settings = next
                                        settingsStore.save(next)
                                    },
                                    onResetCircuitBreakers = {
                                        val next = settings.copy(modelFailureCounts = emptyMap())
                                        settings = next
                                        settingsStore.save(next)
                                    },
                                    onExportDebugLog = {
                                        debugLogExporter.launch("emberfrost_studio_diagnostics.txt")
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(incoming: Intent?) {
        if (incoming == null) return
        val rawPayload = incoming.getStringExtra(EmberfrostHandoffContract.EXTRA_PAYLOAD_JSON)
        val parsed = EmberfrostHandoffContract.decodePayload(rawPayload)
        if (parsed != null) {
            activeHandoffPayload = parsed
            activeHandoffUri = incoming.data
        } else if (incoming.action == Intent.ACTION_SEND || incoming.action == Intent.ACTION_EDIT) {
            @Suppress("DEPRECATION")
            val sharedUri: Uri? = incoming.data ?: incoming.getParcelableExtra(Intent.EXTRA_STREAM)
            if (sharedUri != null) {
                activeHandoffUri = sharedUri
                activeHandoffPayload = StudioHandoffPayload(
                    displayTitle = sharedUri.lastPathSegment ?: "Shared Media"
                )
            }
        }
    }

    private fun scanDeviceMediaStore(): Pair<List<VaultMediaEntry>, List<StudioVideoClipItem>> {
        val photos = mutableListOf<VaultMediaEntry>()
        val videos = mutableListOf<StudioVideoClipItem>()

        runCatching {
            val proj = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT
            )
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                proj,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                var count = 0
                while (cursor.moveToNext() && count < 120) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "IMG_$id.jpg"
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    photos += VaultMediaEntry(
                        id = "ms_$id",
                        source = VaultMediaSource.SYSTEM_GALLERY,
                        displayName = name,
                        uriOrPath = uri.toString(),
                        capturedEpochMs = cursor.getLong(dateCol),
                        widthPx = cursor.getInt(wCol).coerceAtLeast(1),
                        heightPx = cursor.getInt(hCol).coerceAtLeast(1),
                        hasRawDng = name.endsWith(".dng", ignoreCase = true)
                    )
                    count++
                }
            }
        }

        runCatching {
            val vProj = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION
            )
            contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                vProj,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                var count = 0
                while (cursor.moveToNext() && count < 40) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    videos += StudioVideoClipItem(
                        id = "vid_$id",
                        displayName = cursor.getString(nameCol) ?: "VID_$id.mp4",
                        uri = uri,
                        durationMs = cursor.getLong(durCol)
                    )
                    count++
                }
            }
        }
        return photos to videos
    }

    private fun decodeBoundedBitmapFromUri(uri: Uri, maxEdge: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (longest / sample > maxEdge * 2) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

    private fun exportBitmapToGalleryAndXmp(
        bitmap: Bitmap,
        opts: StudioProExportOptions,
        sourceTitle: String
    ): String {
        val baseName = sourceTitle.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "${baseName}_EFStudio_${System.currentTimeMillis()}.${opts.format.extension}"

        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, opts.format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/EmberFrostStudio")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
            ?: return "Export failed: MediaStore insert returned null."

        val compressFormat = when (opts.format) {
            StudioExportFormat.PNG -> Bitmap.CompressFormat.PNG
            StudioExportFormat.WEBP -> Bitmap.CompressFormat.WEBP_LOSSY
            else -> Bitmap.CompressFormat.JPEG
        }
        contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(compressFormat, opts.qualityPercent.coerceIn(50, 100), out)
        }

        // Write companion standard XMP metadata + provenance sidecar in app filesDir/xmp/
        val xmpDir = File(filesDir, "xmp").apply { mkdirs() }
        val xmpXml = XmpSidecarCodec.encodeXmpXml(
            XmpSidecarMetadata(
                title = baseName,
                processingType = opts.provenanceType
            ),
            includeProvenance = opts.includeProvenanceTag
        )
        File(xmpDir, "$baseName.xmp").writeText(xmpXml, Charsets.UTF_8)

        return "Saved $fileName to Pictures/EmberFrostStudio (${bitmap.width}x${bitmap.height})"
    }

    private fun createStudioCalibrationTestBitmap(): Bitmap {
        val w = 720
        val h = 480
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val skyPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.6f,
                intArrayOf(0xFF1D4ED8.toInt(), 0xFF38BDF8.toInt(), 0xFFF59E0B.toInt()),
                floatArrayOf(0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.6f, skyPaint)
        val landPaint = Paint().apply {
            shader = LinearGradient(
                0f, h * 0.6f, 0f, h.toFloat(),
                intArrayOf(0xFF1E293B.toInt(), 0xFF14532D.toInt(), 0xFF0F172A.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, h * 0.6f, w.toFloat(), h.toFloat(), landPaint)
        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF3C4.toInt() }
        canvas.drawCircle(w * 0.68f, h * 0.44f, 52f, sunPaint)
        return bmp
    }
}
