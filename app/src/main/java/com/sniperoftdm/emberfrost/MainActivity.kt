package com.sniperoftdm.emberfrost

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.sniperoftdm.emberfrost.handoff.CameraStudioHandoffLauncher
import com.sniperoftdm.emberfrost.ml.HardwareTierDetector
import com.sniperoftdm.emberfrost.storage.darkroom.DefaultHandlersProvider
import com.sniperoftdm.emberfrost.storage.darkroom.TiledDarkroomStageHandlers
import com.sniperoftdm.emberfrost.storage.editor.CustomLutStore
import com.sniperoftdm.emberfrost.ui.camera.QuickLookLutFactory
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.storage.vault.OfflineVaultIndexer
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.ui.EmberfrostPreferencesStore
import com.sniperoftdm.emberfrost.ui.astro.AstroSunCompassScreen
import com.sniperoftdm.emberfrost.ui.astro.OfflineDeviceLocationHelper
import com.sniperoftdm.emberfrost.ui.camera.EmberfrostViewfinderScreen
import com.sniperoftdm.emberfrost.ui.darkroom.DarkroomStudioScreen
import com.sniperoftdm.emberfrost.ui.library.DeviceMediaVaultScanner
import com.sniperoftdm.emberfrost.ui.library.OfflineTestLibrarySeeder
import com.sniperoftdm.emberfrost.ui.library.VaultGalleryScreen
import com.sniperoftdm.emberfrost.ui.library.VaultPhotoDetailScreen
import com.sniperoftdm.emberfrost.ui.settings.SettingsAndLabScreen
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class EmberfrostDestination {
    VIEWFINDER,
    VAULT_GALLERY,
    VAULT_DETAIL,
    DARKROOM_STUDIO,
    ASTRO_RADAR,
    SETTINGS_LAB
}

class MainActivity : ComponentActivity() {

    private var hasCameraPermission by mutableStateOf(false)
    private var hasAudioPermission by mutableStateOf(false)
    private var hasMediaPermission by mutableStateOf(false)

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
    }

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMediaPermission = granted
    }

    override fun onResume() {
        super.onResume()
        hasCameraPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        hasMediaPermission = ContextCompat.checkSelfPermission(
            this, requiredMediaReadPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredMediaReadPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        // Wire concrete tiled GLES 3.2 render handlers + preset/custom LUT resolver into :darkroom
        DefaultHandlersProvider.handlers = TiledDarkroomStageHandlers(
            context = applicationContext,
            lutLoader = { lutId ->
                CustomLutStore.getFromMemory(lutId) ?: runCatching {
                    QuickLookLutFactory.PREVIEW_LUT_SIZE to QuickLookLutFactory.buildRgba16fForPreset(lutId)
                }.getOrNull()
            }
        )

        hasCameraPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        hasAudioPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        hasMediaPermission = ContextCompat.checkSelfPermission(
            this, requiredMediaReadPermission()
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        val tierReport = HardwareTierDetector.detect(this)
        val prefsStore = EmberfrostPreferencesStore(this)
        val packetStore = ScenePacketStore(File(filesDir, "scenes")).also { it.initialize() }
        val vaultIndexer = OfflineVaultIndexer(File(filesDir, "vault_index.json"))

        setContent {
            EmberfrostTheme {
                val scope = rememberCoroutineScope()
                var userPrefs by remember { mutableStateOf(prefsStore.load()) }
                var destination by remember { mutableStateOf(EmberfrostDestination.VIEWFINDER) }
                var selectedEntryId by remember { mutableStateOf<String?>(null) }
                var vaultEntries by remember {
                    mutableStateOf(vaultIndexer.loadDatabase().entries.values.toList())
                }
                val indexProgress by vaultIndexer.progress.collectAsState()

                fun runOfflineLibraryScan(forceReindex: Boolean = false) {
                    scope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            val devLoc = OfflineDeviceLocationHelper.resolveOrFallback(applicationContext)
                            val candidates = DeviceMediaVaultScanner.collectAllCandidates(
                                context = applicationContext,
                                packetStore = packetStore,
                                includeSystemGallery = hasMediaPermission
                            )
                            vaultIndexer.indexCandidates(
                                candidates = candidates,
                                forceReindex = forceReindex,
                                fallbackLatitudeDeg = devLoc.latitudeDeg,
                                fallbackLongitudeDeg = devLoc.longitudeDeg
                            )
                        }
                        vaultEntries = updated.entries.values.toList()
                    }
                }

                // First-launch / permission-grant automatic offline smart indexing (Q2)
                LaunchedEffect(hasMediaPermission) {
                    runOfflineLibraryScan(forceReindex = false)
                }

                BackHandler(enabled = destination != EmberfrostDestination.VIEWFINDER) {
                    destination = when (destination) {
                        EmberfrostDestination.DARKROOM_STUDIO -> EmberfrostDestination.VAULT_DETAIL
                        EmberfrostDestination.VAULT_DETAIL -> EmberfrostDestination.VAULT_GALLERY
                        EmberfrostDestination.VAULT_GALLERY,
                        EmberfrostDestination.ASTRO_RADAR,
                        EmberfrostDestination.SETTINGS_LAB -> EmberfrostDestination.VIEWFINDER
                        EmberfrostDestination.VIEWFINDER -> EmberfrostDestination.VIEWFINDER
                    }
                }

                Surface(modifier = Modifier.fillMaxSize()) {
                    when (destination) {
                        EmberfrostDestination.VIEWFINDER -> {
                            EmberfrostViewfinderScreen(
                                hasCameraPermission = hasCameraPermission,
                                hasAudioPermission = hasAudioPermission,
                                tierReport = tierReport,
                                packetStore = packetStore,
                                defaultExportFormat = userPrefs.defaultExportFormat,
                                publishExportsToGallery = userPrefs.publishExportsToGallery,
                                embedC2paIntegrityProof = userPrefs.embedC2paIntegrityProof,
                                leftHandedErgonomics = userPrefs.leftHandedErgonomics,
                                defaultCinemaHudPro = userPrefs.defaultCinemaHudPro,
                                defaultSimpleMode = userPrefs.defaultSimpleMode,
                                gridLinesEnabled = userPrefs.gridLinesEnabled,
                                horizonTickEnabled = userPrefs.horizonTickEnabled,
                                hapticsEnabled = userPrefs.hapticsEnabled,
                                showTelemetryStripR7 = userPrefs.rootSettings.enableReadOnlyTelemetryStripR7,
                                probeVendorCapabilities = userPrefs.probeVendorCapabilities,
                                enableVendorHighFps = userPrefs.enableVendorHighFps,
                                vaultCount = vaultEntries.size,
                                onUpdateExportFormat = { nextFmt ->
                                    val next = userPrefs.copy(defaultExportFormat = nextFmt)
                                    userPrefs = next
                                    prefsStore.save(next)
                                },
                                onRequestCameraPermission = {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                onRequestAudioPermission = {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                onOpenVault = {
                                    destination = EmberfrostDestination.VAULT_GALLERY
                                    runOfflineLibraryScan(forceReindex = false)
                                },
                                onOpenAstroCompass = { destination = EmberfrostDestination.ASTRO_RADAR },
                                onOpenSettings = { destination = EmberfrostDestination.SETTINGS_LAB },
                                onPhotoSaved = { runOfflineLibraryScan(forceReindex = false) }
                            )
                        }

                        EmberfrostDestination.VAULT_GALLERY -> {
                            VaultGalleryScreen(
                                entries = vaultEntries,
                                indexProgress = indexProgress,
                                hasMediaPermission = hasMediaPermission,
                                onRequestMediaPermission = {
                                    mediaPermissionLauncher.launch(requiredMediaReadPermission())
                                },
                                onTriggerRescan = { runOfflineLibraryScan(forceReindex = true) },
                                onSeedEmulatorDemoLibrary = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            OfflineTestLibrarySeeder.seedOfflineScenePackets(
                                                packetStore = packetStore,
                                                softwareVersion = BuildConfig.VERSION_NAME
                                            )
                                        }
                                        runOfflineLibraryScan(forceReindex = true)
                                    }
                                },
                                onToggleFavorite = { entryId ->
                                    val updated = vaultIndexer.toggleFavorite(entryId)
                                    vaultEntries = updated.entries.values.toList()
                                },
                                onOpenEntryDetail = { entry ->
                                    selectedEntryId = entry.id
                                    destination = EmberfrostDestination.VAULT_DETAIL
                                },
                                onOpenEntryInDarkroom = { entry ->
                                    val previewFile = entry.uriOrPath
                                        .takeIf { !it.startsWith("content://") }
                                        ?.let { File(it) }
                                    val handedOff = CameraStudioHandoffLauncher.openSceneInStudio(
                                        context = this@MainActivity,
                                        sceneId = entry.id,
                                        previewFile = previewFile,
                                        captureMode = entry.captureModeTag ?: "AUTO_HDR",
                                        hasLinearHdr = entry.hasLinearHdr,
                                        hasDngSource = entry.hasRawDng
                                    )
                                    if (!handedOff) {
                                        selectedEntryId = entry.id
                                        destination = EmberfrostDestination.DARKROOM_STUDIO
                                    }
                                },
                                onBackToCamera = { destination = EmberfrostDestination.VIEWFINDER }
                            )
                        }

                        EmberfrostDestination.VAULT_DETAIL -> {
                            val currentEntry: VaultMediaEntry? = vaultEntries.firstOrNull { it.id == selectedEntryId }
                            if (currentEntry == null) {
                                destination = EmberfrostDestination.VAULT_GALLERY
                            } else {
                                VaultPhotoDetailScreen(
                                    entry = currentEntry,
                                    onBack = { destination = EmberfrostDestination.VAULT_GALLERY },
                                    onToggleFavorite = { entryId ->
                                        val updated = vaultIndexer.toggleFavorite(entryId)
                                        vaultEntries = updated.entries.values.toList()
                                    },
                                    onOpenInDarkroom = {
                                        val previewFile = currentEntry.uriOrPath
                                            .takeIf { !it.startsWith("content://") }
                                            ?.let { File(it) }
                                        val handedOff = CameraStudioHandoffLauncher.openSceneInStudio(
                                            context = this@MainActivity,
                                            sceneId = currentEntry.id,
                                            previewFile = previewFile,
                                            captureMode = currentEntry.captureModeTag ?: "AUTO_HDR",
                                            hasLinearHdr = currentEntry.hasLinearHdr,
                                            hasDngSource = currentEntry.hasRawDng
                                        )
                                        if (!handedOff) {
                                            destination = EmberfrostDestination.DARKROOM_STUDIO
                                        }
                                    }
                                )
                            }
                        }

                        EmberfrostDestination.DARKROOM_STUDIO -> {
                            val currentEntry: VaultMediaEntry? = vaultEntries.firstOrNull { it.id == selectedEntryId }
                            if (currentEntry == null) {
                                destination = EmberfrostDestination.VAULT_GALLERY
                            } else {
                                DarkroomStudioScreen(
                                    entry = currentEntry,
                                    tierReport = tierReport,
                                    defaultExportFormat = userPrefs.defaultExportFormat,
                                    defaultPublishGallery = userPrefs.publishExportsToGallery,
                                    defaultEmbedC2pa = userPrefs.embedC2paIntegrityProof,
                                    onBack = { destination = EmberfrostDestination.VAULT_DETAIL }
                                )
                            }
                        }

                        EmberfrostDestination.ASTRO_RADAR -> {
                            AstroSunCompassScreen(
                                onBack = { destination = EmberfrostDestination.VIEWFINDER }
                            )
                        }

                        EmberfrostDestination.SETTINGS_LAB -> {
                            SettingsAndLabScreen(
                                prefs = userPrefs,
                                tierReport = tierReport,
                                onUpdatePrefs = { next ->
                                    userPrefs = next
                                    prefsStore.save(next)
                                },
                                onBack = { destination = EmberfrostDestination.VIEWFINDER }
                            )
                        }
                    }
                }
            }
        }
    }
}
