package com.sniperoftdm.emberfrost.studio

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.HardwareTierDetector
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.ml.registry.BundledCatalogSnapshot
import com.sniperoftdm.emberfrost.ml.registry.ModelCatalogEntry
import com.sniperoftdm.emberfrost.ml.registry.ModelHubManifestVerifier
import com.sniperoftdm.emberfrost.ml.registry.ModelPillar
import com.sniperoftdm.emberfrost.storage.handoff.EmberfrostHandoffContract
import com.sniperoftdm.emberfrost.storage.handoff.StudioHandoffPayload
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioTheme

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

        setContent {
            StudioTheme {
                StudioRootScreen(
                    tierReport = tierReport,
                    handoffPayload = activeHandoffPayload,
                    handoffUri = activeHandoffUri
                )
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
private fun StudioRootScreen(
    tierReport: HardwareTierReport,
    handoffPayload: StudioHandoffPayload?,
    handoffUri: Uri?
) {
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
                        Text(if (BuildConfig.HAS_MODEL_HUB_NETWORK) "Models (24)" else "Local Models")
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
                    handoffPayload = handoffPayload,
                    handoffUri = handoffUri
                )
                StudioNavTab.MODEL_HUB -> StudioModelHubPreview(tierReport = tierReport)
                StudioNavTab.AI_SETTINGS -> StudioEngineSettingsPreview(tierReport = tierReport)
            }
        }
    }
}

@Composable
private fun StudioLibraryOverview(
    tierReport: HardwareTierReport,
    handoffPayload: StudioHandoffPayload?,
    handoffUri: Uri?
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
                    Text("EmberFrost Studio", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                    Text(
                        if (BuildConfig.HAS_MODEL_HUB_NETWORK) {
                            "Flavor: onlineHub · Scoped Ed25519 Model Hub · 100% On-Device Inference"
                        } else {
                            "Flavor: offlinePure · ZERO Internet Permissions · Pure Offline"
                        },
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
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
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium
                        )
                        Text("Scene: ${handoffPayload.displayTitle.ifBlank { handoffPayload.sceneId }}")
                        Text(
                            "Mode: ${handoffPayload.captureMode} · Media: ${handoffPayload.mediaType.name} · v${handoffPayload.contractVersion}",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium
                        )
                        if (handoffUri != null) {
                            Text(
                                "URI: $handoffUri",
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall
                            )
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
                    Text("Device Hardware Profile", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                    Text(
                        "Tier: ${tierReport.tier.name} · RAM: ${tierReport.marketedRamGb} GB · API ${Build.VERSION.SDK_INT}",
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium
                    )
                    Text(
                        "Interactive proxy editing keeps 50 MP RAWs bounded inside :darkroom memory budgets.",
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioModelHubPreview(tierReport: HardwareTierReport) {
    var selectedPillar by remember { mutableStateOf<ModelPillar?>(null) }
    val allModels = BundledCatalogSnapshot.DEFAULT_MANIFEST.models
    val filtered = if (selectedPillar == null) allModels else allModels.filter { it.pillar == selectedPillar }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                if (BuildConfig.HAS_MODEL_HUB_NETWORK) "Audited 24-Model Hub" else "Offline Model Import (SAF)",
                style = androidx.compose.material3.MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Ed25519 Key: ${ModelHubManifestVerifier.PINNED_ED25519_PUBLIC_KEY_HEX.take(16)}… · Device RAM: ${tierReport.marketedRamGb} GB",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = StudioColors.FrostCyan
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedPillar == null,
                        onClick = { selectedPillar = null },
                        label = { Text("All (${allModels.size})") }
                    )
                }
                items(ModelPillar.entries) { pillar ->
                    FilterChip(
                        selected = selectedPillar == pillar,
                        onClick = { selectedPillar = if (selectedPillar == pillar) null else pillar },
                        label = { Text(pillar.displayName) }
                    )
                }
            }
        }

        items(filtered, key = { it.id }) { model ->
            ModelCatalogCard(model = model, deviceRamGb = tierReport.marketedRamGb.coerceAtLeast(1))
        }
    }
}

@Composable
private fun ModelCatalogCard(model: ModelCatalogEntry, deviceRamGb: Int) {
    val fitsDevice = deviceRamGb >= model.minRamGb
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(model.displayName, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                Text(
                    if (fitsDevice) model.tier.displayName else "Needs ${model.minRamGb} GB+",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = if (fitsDevice) StudioColors.EmeraldOk else StudioColors.AmberWarn
                )
            }
            Text(
                "${model.runtime.displayName} · Code: ${model.codeLicenseSpdx} · Weights: ${model.weightLicenseSpdx}",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = StudioColors.FrostCyan
            )
            Text(model.description, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            if (model.datasetNotice.isNotBlank()) {
                Text(
                    model.datasetNotice,
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = StudioColors.AmberWarn
                )
            }
        }
    }
}

@Composable
private fun StudioEngineSettingsPreview(tierReport: HardwareTierReport) {
    val isFlagship = tierReport.marketedRamGb >= 8
    var enableLocalAi by remember { mutableStateOf(true) }
    var enableOnnxRuntime by remember { mutableStateOf(isFlagship) }
    var enableLocalLlm by remember { mutableStateOf(false) }
    var ramLimitMb by remember { mutableIntStateOf(if (isFlagship) 1024 else 512) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Optional AI & Engine Settings", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            Text(
                "All ML runtimes are hardware-optional. Zero telemetry; 100% local execution.",
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
            )
        }

        item {
            SettingToggleCard(
                title = "Enable Local AI Features",
                subtitle = "Master switch. Turn OFF for pure analytical GLES/C++20 editing with 0 MB ML overhead.",
                checked = enableLocalAi,
                onCheckedChange = { enableLocalAi = it }
            )
        }

        item {
            SettingToggleCard(
                title = "Enable ONNX Runtime Vision",
                subtitle = "Optional backend for BiRefNet, Depth Anything V2, MobileSAM, NAFNet, SigLIP 2. Auto-recommended on 8 GB+ phones.",
                checked = enableOnnxRuntime && enableLocalAi,
                onCheckedChange = { enableOnnxRuntime = it }
            )
        }

        item {
            SettingToggleCard(
                title = "Enable Optional Local LLM Assistant",
                subtitle = "Strictly opt-in (Gemma 4 E2B / Gemma 3n E2B). Never bundled or loaded unless enabled here.",
                checked = enableLocalLlm && enableLocalAi,
                onCheckedChange = { enableLocalLlm = it }
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Accelerator Strategy (Android ${Build.VERSION.SDK_INT})", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                    Text(
                        if (Build.VERSION.SDK_INT >= 35) {
                            "LiteRT CompiledModel -> Vendor NPU (NeuroPilot/QNN/ENN) -> GPU -> XNNPACK CPU (NNAPI bypassed on API 35+)"
                        } else {
                            "LiteRT CompiledModel -> GPU -> Legacy NNAPI Fallback -> XNNPACK CPU"
                        },
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        color = StudioColors.FrostCyan
                    )
                    Text(
                        "Isolated :darkroom RAM cap: $ramLimitMb MB",
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StudioColors.SurfaceCard)
                .padding(14.dp)
                .semantics { contentDescription = title },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                Text(subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
