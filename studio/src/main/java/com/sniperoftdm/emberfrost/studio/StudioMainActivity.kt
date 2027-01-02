package com.sniperoftdm.emberfrost.studio

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.HardwareTierDetector
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.ml.registry.LocalModelHubRepository
import com.sniperoftdm.emberfrost.ml.registry.ManifestVerificationResult
import com.sniperoftdm.emberfrost.ml.registry.ModelCatalogEntry
import com.sniperoftdm.emberfrost.ml.registry.StudioEngineSettingsStore
import com.sniperoftdm.emberfrost.storage.handoff.EmberfrostHandoffContract
import com.sniperoftdm.emberfrost.storage.handoff.StudioHandoffPayload
import com.sniperoftdm.emberfrost.studio.ui.hub.ModelHubScreen
import com.sniperoftdm.emberfrost.studio.ui.onboarding.StudioOnboardingDialog
import com.sniperoftdm.emberfrost.studio.ui.settings.StudioEngineSettingsScreen
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioTheme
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

class StudioMainActivity : ComponentActivity() {

    private var activeHandoffPayload by mutableStateOf<StudioHandoffPayload?>(null)
    private var activeHandoffUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        consumeIntent(intent)

        val tierReport = HardwareTierDetector.detect(this)
        val settingsStore = StudioEngineSettingsStore(File(filesDir, "studio_engine_settings.json"))
        val modelRepo = LocalModelHubRepository(File(filesDir, "models"))

        setContent {
            StudioTheme {
                val scope = rememberCoroutineScope()
                var settings by remember { mutableStateOf(settingsStore.load(tierReport.marketedRamGb)) }
                var manifest by remember {
                    mutableStateOf(modelRepo.loadCachedOrBundledManifest(settings.lastAcceptedManifestVersion))
                }
                val downloadStates by modelRepo.downloadStates.collectAsState()
                var installedBytes by remember { mutableLongStateOf(modelRepo.totalInstalledBytes()) }
                var syncStatus by remember { mutableStateOf<String?>(null) }
                var pendingSafTarget by remember { mutableStateOf<ModelCatalogEntry?>(null) }
                val activeJobs = remember { mutableMapOf<String, Job>() }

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
                            syncStatus = res.fold(
                                onSuccess = { rec ->
                                    val next = settings.copy(
                                        activeModelSlots = settings.activeModelSlots + (rec.pillar to rec.id)
                                    )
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
                            contentResolver.openOutputStream(uri)?.use {
                                it.write(report.toByteArray(Charsets.UTF_8))
                            }
                        }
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
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        color = StudioColors.ObsidianBg
                    ) {
                        when (activeTab) {
                            StudioNavTab.LIBRARY -> StudioLibraryOverview(
                                tierReport = tierReport,
                                handoffPayload = activeHandoffPayload,
                                handoffUri = activeHandoffUri,
                                installedModelCount = modelRepo.loadInstalledIndex().records.size
                            )
                            StudioNavTab.MODEL_HUB -> ModelHubScreen(
                                tierReport = tierReport,
                                manifest = manifest,
                                settings = settings,
                                downloadStates = downloadStates,
                                installedTotalBytes = installedBytes,
                                syncStatusBanner = syncStatus,
                                onSyncSignedManifest = {
                                    if (!BuildConfig.HAS_MODEL_HUB_NETWORK) return@ModelHubScreen
                                    scope.launch {
                                        syncStatus = "Verifying Ed25519 signature from SniperOfTDM/emberfrost-models…"
                                        val res = modelRepo.syncSignedManifestFromHub(settings.lastAcceptedManifestVersion)
                                        when (res) {
                                            is ManifestVerificationResult.Valid -> {
                                                manifest = res.manifest
                                                val next = settings.copy(lastAcceptedManifestVersion = res.manifest.manifestVersion)
                                                settings = next
                                                settingsStore.save(next)
                                                syncStatus = "Verified manifest v${res.manifest.manifestVersion} (${res.downloadableModels.size} ready, ${res.pendingVerificationModels.size} pending)"
                                            }
                                            is ManifestVerificationResult.Invalid -> {
                                                syncStatus = "Manifest rejected: ${res.reason}"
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
                                            val next = settings.copy(
                                                activeModelSlots = settings.activeModelSlots + (rec.pillar to rec.id)
                                            )
                                            settings = next
                                            settingsStore.save(next)
                                            syncStatus = "Verified & installed ${rec.fileName}"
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
                                    val next = settings.copy(
                                        activeModelSlots = settings.activeModelSlots + (entry.pillar to entry.id)
                                    )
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
}

@Composable
private fun StudioLibraryOverview(
    tierReport: HardwareTierReport,
    handoffPayload: StudioHandoffPayload?,
    handoffUri: Uri?,
    installedModelCount: Int
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("EmberFrost Studio", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (BuildConfig.HAS_MODEL_HUB_NETWORK) {
                            "onlineHub · Ed25519 Signed Hub · 100% On-Device Inference"
                        } else {
                            "offlinePure · ZERO Internet Permissions · Pure Offline"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (BuildConfig.HAS_MODEL_HUB_NETWORK) StudioColors.FrostCyan else StudioColors.EmeraldOk
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "Privacy verification active",
                    tint = StudioColors.EmeraldOk
                )
            }
        }

        if (handoffPayload != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceElevated),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Signed Camera Handoff Received",
                            color = StudioColors.EmberPrimary,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text("Scene: ${handoffPayload.displayTitle.ifBlank { handoffPayload.sceneId }}")
                        Text(
                            "Mode: ${handoffPayload.captureMode} · Media: ${handoffPayload.mediaType.name} · v${handoffPayload.contractVersion}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        if (handoffUri != null) {
                            Text("URI: $handoffUri", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Studio Engine Ready", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tier: ${tierReport.tier.name} · RAM: ${tierReport.marketedRamGb} GB · Installed Local Models: $installedModelCount",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        "Interactive proxy editing keeps 50 MP RAWs bounded inside :darkroom memory budgets.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
