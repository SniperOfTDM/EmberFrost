package com.sniperoftdm.emberfrost.studio.ui.library

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.storage.handoff.StudioHandoffPayload
import com.sniperoftdm.emberfrost.storage.vault.CullFlag
import com.sniperoftdm.emberfrost.storage.vault.PhotoColorLabel
import com.sniperoftdm.emberfrost.storage.vault.PhotoLibraryMetadata
import com.sniperoftdm.emberfrost.storage.vault.ProLibraryCatalogDatabase
import com.sniperoftdm.emberfrost.storage.vault.StructuredLibrarySearchEngine
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.studio.BuildConfig
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors

data class StudioVideoClipItem(
    val id: String,
    val displayName: String,
    val uri: Uri,
    val durationMs: Long
)

@Composable
fun StudioProLibraryScreen(
    tierReport: HardwareTierReport,
    handoffPayload: StudioHandoffPayload?,
    handoffUri: Uri?,
    entries: List<VaultMediaEntry>,
    videos: List<StudioVideoClipItem>,
    catalog: ProLibraryCatalogDatabase,
    installedModelCount: Int,
    hasMediaPermission: Boolean,
    statusMessage: String?,
    onRequestMediaPermission: () -> Unit,
    onOpenPhotoPicker: () -> Unit,
    onOpenSampleInEditor: () -> Unit,
    onOpenEntryInEditor: (VaultMediaEntry) -> Unit,
    onOpenHandoffInEditor: () -> Unit,
    onUpdatePhotoMeta: (PhotoLibraryMetadata) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onTrimVideoClip: (StudioVideoClipItem, Boolean) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedSmartAlbumId by remember { mutableStateOf<String?>(null) }
    var showVideoSection by remember { mutableStateOf(false) }
    var muteVideoExport by remember { mutableStateOf(false) }

    val filteredEntries = remember(entries, catalog, searchQuery, selectedSmartAlbumId) {
        val byQuery = if (searchQuery.isBlank()) entries else {
            StructuredLibrarySearchEngine.filterEntries(entries, catalog, searchQuery)
        }
        val smartRule = catalog.smartAlbums.firstOrNull { it.id == selectedSmartAlbumId }
        if (smartRule == null) byQuery else byQuery.filter { smartRule.matches(it, catalog.metadataByMediaId[it.id]) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("EmberFrost Studio", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (BuildConfig.HAS_MODEL_HUB_NETWORK) {
                        "onlineHub · Ed25519 Signed Hub · $installedModelCount Local Models · ${tierReport.marketedRamGb} GB RAM"
                    } else {
                        "offlinePure · ZERO Internet Permissions · $installedModelCount Local Models"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (BuildConfig.HAS_MODEL_HUB_NETWORK) StudioColors.FrostCyan else StudioColors.EmeraldOk
                )
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceElevated)) {
                    Text(
                        statusMessage,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.EmeraldOk
                    )
                }
            }
        }

        if (handoffPayload != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceElevated),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Camera Handoff Ready", color = StudioColors.EmberPrimary, style = MaterialTheme.typography.titleMedium)
                        Text("${handoffPayload.displayTitle.ifBlank { handoffPayload.sceneId }} · ${handoffPayload.captureMode}")
                        if (handoffUri != null) {
                            Text(handoffUri.toString(), style = MaterialTheme.typography.labelSmall)
                        }
                        Button(
                            onClick = onOpenHandoffInEditor,
                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
                        ) {
                            Text("Develop in Hybrid Darkroom")
                        }
                    }
                }
            }
        }

        // Quick Actions Bar (Import Photo/RAW, Demo Calibration Chart, Catalog Backup/Restore)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Button(
                        onClick = onOpenPhotoPicker,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
                    ) { Text("+ Open Photo / RAW") }
                }
                item { OutlinedButton(onClick = onOpenSampleInEditor) { Text("Studio Test Chart") } }
                item { OutlinedButton(onClick = onExportBackup) { Text("Backup .efbackup") } }
                item { OutlinedButton(onClick = onImportBackup) { Text("Restore Backup") } }
            }
        }

        // Structured + Natural-Language Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Search: rating:>3 flag:pick format:raw \"sunset\"") }
            )
        }

        // Smart Albums & Photos/Videos Switcher
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = !showVideoSection && selectedSmartAlbumId == null,
                        onClick = { showVideoSection = false; selectedSmartAlbumId = null },
                        label = { Text("All Photos (${entries.size})") }
                    )
                }
                item {
                    FilterChip(
                        selected = showVideoSection,
                        onClick = { showVideoSection = !showVideoSection },
                        label = { Text("Cinema Videos (${videos.size})") }
                    )
                }
                items(catalog.smartAlbums, key = { it.id }) { smart ->
                    FilterChip(
                        selected = !showVideoSection && selectedSmartAlbumId == smart.id,
                        onClick = {
                            showVideoSection = false
                            selectedSmartAlbumId = if (selectedSmartAlbumId == smart.id) null else smart.id
                        },
                        label = { Text(smart.name) }
                    )
                }
            }
        }

        if (!hasMediaPermission) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Grant media access to browse your local photo & video library.", modifier = Modifier.weight(1f))
                        Button(onClick = onRequestMediaPermission) { Text("Grant") }
                    }
                }
            }
        }

        if (showVideoSection) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Video Quick-Grade & Lossless Trim", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Mute Audio", style = MaterialTheme.typography.labelSmall)
                        Switch(checked = muteVideoExport, onCheckedChange = { muteVideoExport = it })
                    }
                }
            }
            items(videos, key = { it.id }) { clip ->
                Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard), shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(clip.displayName, style = MaterialTheme.typography.titleMedium)
                            Text("${clip.durationMs / 1000}s · Local Cinema Clip", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { onTrimVideoClip(clip, muteVideoExport) }) {
                            Text("Trim Export")
                        }
                    }
                }
            }
        } else {
            items(filteredEntries.take(80), key = { it.id }) { entry ->
                val meta = catalog.metadataByMediaId[entry.id] ?: PhotoLibraryMetadata(mediaId = entry.id)
                RapidCullLibraryCard(
                    entry = entry,
                    meta = meta,
                    onEdit = { onOpenEntryInEditor(entry) },
                    onUpdateMeta = onUpdatePhotoMeta
                )
            }
        }
    }
}

@Composable
private fun RapidCullLibraryCard(
    entry: VaultMediaEntry,
    meta: PhotoLibraryMetadata,
    onEdit: () -> Unit,
    onUpdateMeta: (PhotoLibraryMetadata) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${entry.widthPx}x${entry.heightPx} · ★${meta.rating} · ${meta.flag.label}" +
                            if (entry.hasRawDng) " · RAW" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.FrostCyan
                    )
                }
                Button(
                    onClick = onEdit,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("Edit")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = {
                    val nextFlag = if (meta.flag == CullFlag.PICK) CullFlag.UNFLAGGED else CullFlag.PICK
                    onUpdateMeta(meta.copy(flag = nextFlag))
                }) { Text(if (meta.flag == CullFlag.PICK) "★ Picked" else "Pick") }
                TextButton(onClick = {
                    val nextFlag = if (meta.flag == CullFlag.REJECT) CullFlag.UNFLAGGED else CullFlag.REJECT
                    onUpdateMeta(meta.copy(flag = nextFlag))
                }) { Text(if (meta.flag == CullFlag.REJECT) "✕ Rejected" else "Reject") }
                TextButton(onClick = {
                    onUpdateMeta(meta.copy(rating = (meta.rating + 1) % 6))
                }) { Text("Rate (${meta.rating}/5)") }
                TextButton(onClick = {
                    val nextCol = PhotoColorLabel.entries[(meta.colorLabel.ordinal + 1) % PhotoColorLabel.entries.size]
                    onUpdateMeta(meta.copy(colorLabel = nextCol))
                }) { Text("Label: ${meta.colorLabel.label}") }
            }
        }
    }
}
