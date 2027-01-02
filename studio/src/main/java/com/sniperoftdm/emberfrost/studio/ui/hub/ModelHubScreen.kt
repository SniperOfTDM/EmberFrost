package com.sniperoftdm.emberfrost.studio.ui.hub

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.ml.registry.ModelCatalogEntry
import com.sniperoftdm.emberfrost.ml.registry.ModelDownloadPhase
import com.sniperoftdm.emberfrost.ml.registry.ModelHubManifestVerifier
import com.sniperoftdm.emberfrost.ml.registry.ModelPillar
import com.sniperoftdm.emberfrost.ml.registry.SignedModelHubManifest
import com.sniperoftdm.emberfrost.ml.registry.StudioEngineSettings
import com.sniperoftdm.emberfrost.studio.BuildConfig
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors

@Composable
fun ModelHubScreen(
    tierReport: HardwareTierReport,
    manifest: SignedModelHubManifest,
    settings: StudioEngineSettings,
    downloadStates: Map<String, ModelDownloadPhase>,
    installedTotalBytes: Long,
    syncStatusBanner: String?,
    onSyncSignedManifest: () -> Unit,
    onDownloadModel: (ModelCatalogEntry) -> Unit,
    onPauseModel: (String) -> Unit,
    onImportModelSaf: (ModelCatalogEntry) -> Unit,
    onDeleteModel: (String) -> Unit,
    onActivateSlot: (ModelCatalogEntry) -> Unit
) {
    var selectedPillar by remember { mutableStateOf<ModelPillar?>(null) }
    var onlyVerified by remember { mutableStateOf(false) }

    val filtered = remember(manifest, selectedPillar, onlyVerified) {
        manifest.models.filter { entry ->
            (selectedPillar == null || entry.pillar == selectedPillar) &&
                (!onlyVerified || entry.verified)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (BuildConfig.HAS_MODEL_HUB_NETWORK) "Signed 24-Model Hub" else "Offline Local Models (SAF)",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        "v${manifest.manifestVersion} · Ed25519 ${ModelHubManifestVerifier.PINNED_ED25519_PUBLIC_KEY_HEX.take(12)}… · Installed: ${formatMb(installedTotalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.FrostCyan
                    )
                }
                if (BuildConfig.HAS_MODEL_HUB_NETWORK) {
                    OutlinedButton(onClick = onSyncSignedManifest) {
                        Text("Sync")
                    }
                }
            }
        }

        if (!syncStatusBanner.isNullOrBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceElevated),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        syncStatusBanner,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.EmeraldOk
                    )
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = onlyVerified,
                        onClick = { onlyVerified = !onlyVerified },
                        label = { Text("Verified Ready (${manifest.models.count { it.verified }})") }
                    )
                }
                item {
                    FilterChip(
                        selected = selectedPillar == null,
                        onClick = { selectedPillar = null },
                        label = { Text("All (${manifest.models.size})") }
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
            val phase = downloadStates[model.id] ?: ModelDownloadPhase.Idle
            val isActive = settings.activeModelSlots[model.pillar] == model.id
            val runtimeAllowed = settings.isRuntimeAllowed(model.runtime)
            ModelHubEntryCard(
                model = model,
                deviceRamGb = tierReport.marketedRamGb.coerceAtLeast(1),
                phase = phase,
                isActive = isActive,
                runtimeAllowed = runtimeAllowed,
                circuitBroken = settings.isModelCircuitBroken(model.id),
                onDownload = { onDownloadModel(model) },
                onPause = { onPauseModel(model.id) },
                onImportSaf = { onImportModelSaf(model) },
                onDelete = { onDeleteModel(model.id) },
                onActivate = { onActivateSlot(model) }
            )
        }
    }
}

@Composable
private fun ModelHubEntryCard(
    model: ModelCatalogEntry,
    deviceRamGb: Int,
    phase: ModelDownloadPhase,
    isActive: Boolean,
    runtimeAllowed: Boolean,
    circuitBroken: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onImportSaf: () -> Unit,
    onDelete: () -> Unit,
    onActivate: () -> Unit
) {
    val fitsRam = deviceRamGb >= model.minRamGb
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) StudioColors.SurfaceElevated else StudioColors.SurfaceCard
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "${model.displayName}, ${model.pillar.displayName}" }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    model.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    when {
                        isActive -> "ACTIVE"
                        !fitsRam -> "Needs ${model.minRamGb} GB+"
                        else -> model.tier.displayName
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        isActive -> StudioColors.EmberPrimary
                        !fitsRam -> StudioColors.AmberWarn
                        else -> StudioColors.EmeraldOk
                    }
                )
            }

            val sizeLabel = if (model.sizeBytes > 0L) formatMb(model.sizeBytes) else "Pending build"
            Text(
                "${model.runtime.displayName} · $sizeLabel · Code ${model.codeLicenseSpdx} · Weights ${model.weightLicenseSpdx}",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.FrostCyan
            )
            Text(model.description, style = MaterialTheme.typography.bodyMedium)

            if (model.datasetNotice.isNotBlank()) {
                Text(
                    model.datasetNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.AmberWarn
                )
            }
            if (!runtimeAllowed) {
                Text(
                    "Enable ${model.runtime.displayName} in Engine Settings to run this model.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextMuted
                )
            }
            if (circuitBroken) {
                Text(
                    "Auto-disabled after repeated device errors. Try a lighter INT8 model.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.CrimsonClip
                )
            }

            when (phase) {
                is ModelDownloadPhase.Downloading -> {
                    LinearProgressIndicator(
                        progress = { phase.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = StudioColors.EmberPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${formatMb(phase.bytesRead)} / ${formatMb(phase.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        OutlinedButton(onClick = onPause) { Text("Pause") }
                    }
                }

                is ModelDownloadPhase.Verifying -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = StudioColors.FrostCyan)
                    Text("Verifying SHA-256 digest…", style = MaterialTheme.typography.labelSmall)
                }

                is ModelDownloadPhase.Installed -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onActivate,
                            enabled = !isActive,
                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
                        ) {
                            Text(if (isActive) "Active Slot" else "Set Active")
                        }
                        OutlinedButton(onClick = onDelete) { Text("Remove") }
                    }
                }

                is ModelDownloadPhase.Paused -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (BuildConfig.HAS_MODEL_HUB_NETWORK && model.verified) {
                            Button(onClick = onDownload) {
                                Text("Resume (${formatMb(phase.bytesRead)})")
                            }
                        }
                        OutlinedButton(onClick = onDelete) { Text("Cancel") }
                    }
                }

                is ModelDownloadPhase.Failed -> {
                    Text(phase.reason, style = MaterialTheme.typography.labelSmall, color = StudioColors.CrimsonClip)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (BuildConfig.HAS_MODEL_HUB_NETWORK && model.verified) {
                            Button(onClick = onDownload) { Text("Retry") }
                        }
                        OutlinedButton(onClick = onImportSaf) { Text("Import Local") }
                    }
                }

                ModelDownloadPhase.Idle, ModelDownloadPhase.Queued -> {
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (BuildConfig.HAS_MODEL_HUB_NETWORK && model.verified) {
                            Button(
                                onClick = onDownload,
                                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
                            ) {
                                Text("Download")
                            }
                        }
                        OutlinedButton(onClick = onImportSaf) {
                            Text(if (BuildConfig.HAS_MODEL_HUB_NETWORK) "Import Local" else "Import via SAF")
                        }
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb < 1.0) "${bytes / 1024} KB" else String.format("%.1f MB", mb)
}
