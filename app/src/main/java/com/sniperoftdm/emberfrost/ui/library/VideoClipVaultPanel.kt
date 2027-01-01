package com.sniperoftdm.emberfrost.ui.library

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sniperoftdm.emberfrost.storage.export.AndroidMediaStorePublisher
import com.sniperoftdm.emberfrost.storage.vault.VideoClipFilter
import com.sniperoftdm.emberfrost.storage.vault.VideoClipSidecarRecord
import com.sniperoftdm.emberfrost.storage.vault.VideoClipVaultStore
import com.sniperoftdm.emberfrost.ui.components.EmberfrostCapsuleChip
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Offline Cinema Video Clip Vault with codec/fps/HDR filtering, metadata & marker inspector,
 * honest 10-bit HDR-to-SDR playback badge, and batch delete with automatic paired proxy cleanup.
 */
@Composable
fun VideoClipVaultPanel(
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { VideoClipVaultStore(File(context.filesDir, "video_vault")) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var codecFilter by remember { mutableStateOf<String?>(null) }
    var minFpsFilter by remember { mutableStateOf<Int?>(null) }
    var hdrOnly by remember { mutableStateOf(false) }
    var selectedClipIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var inspectedClip by remember { mutableStateOf<VideoClipSidecarRecord?>(null) }
    var playingVideoPath by remember { mutableStateOf<String?>(null) }
    var exportingToGallery by remember { mutableStateOf(false) }

    val clips = remember(refreshTick, codecFilter, minFpsFilter, hdrOnly) {
        store.listClips(
            VideoClipFilter(
                codecLabel = codecFilter,
                minFps = minFpsFilter,
                hdrOnly = hdrOnly
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Codec / FPS / HDR Filter Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VideoFilterPill("All Codecs", codecFilter == null) { codecFilter = null }
            listOf("HEVC", "H.264", "AV1").forEach { codec ->
                VideoFilterPill(codec, codecFilter == codec) {
                    codecFilter = if (codecFilter == codec) null else codec
                }
            }
            VideoFilterPill("60fps+", minFpsFilter == 60) {
                minFpsFilter = if (minFpsFilter == 60) null else 60
            }
            VideoFilterPill("HDR 10-bit", hdrOnly) { hdrOnly = !hdrOnly }
        }

        // One-tap Save All Vault Videos to System Gallery (DCIM/EmberFrost) — migrates older clips cleanly
        if (clips.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(EmberfrostColors.CardFillBrush)
                    .border(0.75.dp, EmberfrostColors.CardRimBrush, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${clips.size} video clip(s) in Vault",
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Export older app clips to system Gallery (DCIM/EmberFrost)",
                        color = EmberfrostColors.TextMuted,
                        fontSize = 9.sp
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (exportingToGallery) EmberfrostColors.SurfacePill else EmberfrostColors.EmberPrimary)
                        .clickable(enabled = !exportingToGallery) {
                            exportingToGallery = true
                            val targets = clips.toList()
                            scope.launch {
                                val (exported, skipped, missing) = withContext(Dispatchers.IO) {
                                    val publisher = AndroidMediaStorePublisher(context.applicationContext)
                                    var exp = 0
                                    var skip = 0
                                    var miss = 0
                                    for (c in targets) {
                                        val f = File(c.filePath)
                                        if (!f.exists() || f.length() <= 1024L) {
                                            miss++
                                            continue
                                        }
                                        if (publisher.isVideoAlreadyInGallery(f.name)) {
                                            skip++
                                            continue
                                        }
                                        if (publisher.publishVideoFile(sourceFile = f) != null) {
                                            exp++
                                        } else {
                                            miss++
                                        }
                                    }
                                    Triple(exp, skip, miss)
                                }
                                exportingToGallery = false
                                val parts = buildList {
                                    if (exported > 0) add("Saved $exported video(s) to Gallery")
                                    if (skipped > 0) add("$skipped already in Gallery")
                                    if (missing > 0) add("$missing empty/unavailable")
                                }
                                onMessage(parts.ifEmpty { listOf("No videos exported") }.joinToString(" · "))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Outlined.Download,
                        contentDescription = null,
                        tint = if (exportingToGallery) EmberfrostColors.TextMuted else EmberfrostColors.TextOnAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (exportingToGallery) "Saving…" else "Save All to Gallery",
                        color = if (exportingToGallery) EmberfrostColors.TextMuted else EmberfrostColors.TextOnAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Batch Delete Bar (automatically cleans up master + paired 1080p proxy!)
        if (selectedClipIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.CrimsonClip.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${selectedClipIds.size} clip(s) selected",
                    color = EmberfrostColors.TextPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Clear",
                        color = EmberfrostColors.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { selectedClipIds = emptySet() }
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(EmberfrostColors.CrimsonClip)
                            .clickable {
                                val rep = store.batchDeleteClips(selectedClipIds)
                                selectedClipIds = emptySet()
                                inspectedClip = null
                                refreshTick++
                                val mb = rep.freedBytes / (1024.0 * 1024.0)
                                onMessage("Deleted ${rep.deletedClipCount} clip(s) + ${rep.deletedProxyCount} proxy(s) (${"%.1f".format(mb)} MB freed)")
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text("Delete + Proxies", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Embedded Compose VideoView Player when a clip is playing
        playingVideoPath?.let { path ->
            val clipFile = File(path)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(1.dp, EmberfrostColors.EmberPrimary, RoundedCornerShape(12.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PLAYING · ${clipFile.name}",
                        color = EmberfrostColors.EmberPrimary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "CLOSE PLAYER",
                        color = EmberfrostColors.FrostCyan,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { playingVideoPath = null }
                    )
                }
                if (clipFile.exists()) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        factory = { ctx ->
                            val initialUri = Uri.fromFile(clipFile)
                            VideoView(ctx).apply {
                                tag = initialUri.toString()
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoURI(initialUri)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    start()
                                }
                                setOnErrorListener { _, what, extra ->
                                    onMessage("Playback error ($what/$extra)")
                                    true
                                }
                            }
                        },
                        update = { vv ->
                            val targetUri = Uri.fromFile(clipFile)
                            if (vv.tag != targetUri.toString()) {
                                vv.tag = targetUri.toString()
                                vv.setVideoURI(targetUri)
                                vv.start()
                            }
                        }
                    )
                } else {
                    Text(
                        text = "Video file not found on disk: $path",
                        color = EmberfrostColors.CrimsonClip,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Metadata & Timeline Marker Inspector Card
        inspectedClip?.let { clip ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(clip.displayName, color = EmberfrostColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(EmberfrostColors.EmberPrimary)
                                .clickable { playingVideoPath = clip.filePath }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Play clip", tint = Color.Black, modifier = Modifier.size(14.dp))
                            Text("Play", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        if (clip.proxyPath != null && File(clip.proxyPath!!).exists()) {
                            Text(
                                text = "Play 1080p Proxy",
                                color = EmberfrostColors.FrostCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { playingVideoPath = clip.proxyPath }
                            )
                        }
                        Text("Close", color = EmberfrostColors.TextSecondary, fontSize = 10.sp, modifier = Modifier.clickable { inspectedClip = null })
                    }
                }
                clip.playbackToneMapNotice?.let { notice ->
                    Text(
                        text = notice,
                        color = EmberfrostColors.AmberWarn,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "Codec: ${clip.codecLabel} · ${clip.widthPx}×${clip.heightPx} @ ${clip.fps}fps · ${"%.1f".format(clip.bitrateMbps)} Mbps",
                    color = EmberfrostColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "TC: ${clip.startTimecode} · Reel: ${clip.reelName} · ${if (clip.vfrDetected) "VFR" else "CFR"} · Proxy: ${if (clip.proxyFilePath != null) "1080p Paired" else "None"}",
                    color = EmberfrostColors.FrostCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (clip.markers.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text("Timeline Markers (${clip.markers.size}):", color = EmberfrostColors.EmberPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    clip.markers.forEach { m ->
                        Text("  • ${m.smpteTimecode} — ${m.label}", color = EmberfrostColors.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        if (clips.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(EmberfrostColors.SurfaceDark)
                    .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Movie, contentDescription = null, tint = EmberfrostColors.TextMuted, modifier = Modifier.size(30.dp))
                    Text("No offline cinema clips match this filter", color = EmberfrostColors.TextSecondary, fontSize = 12.sp)
                    Text("Switch to VIDEO mode in the viewfinder to record 100% offline.", color = EmberfrostColors.TextMuted, fontSize = 10.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(clips, key = { it.clipId }) { clip ->
                    val selected = clip.clipId in selectedClipIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .then(
                                if (selected) Modifier.background(EmberfrostColors.EmberSoftFill)
                                else Modifier.background(EmberfrostColors.CardFillBrush)
                            )
                            .border(
                                width = if (selected) 1.dp else 0.75.dp,
                                color = if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.BorderSubtle,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .clickable { inspectedClip = clip }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(clip.displayName, color = EmberfrostColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                if (clip.isHdr10Bit) {
                                    Text(
                                        text = "HDR",
                                        color = Color.Black,
                                        fontSize = 8.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(EmberfrostColors.AmberWarn)
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${clip.resolutionBadge} ${clip.fps}fps · ${clip.codecLabel} · ${"%.1f".format(clip.bitrateMbps)} Mbps · TC ${clip.startTimecode}",
                                color = EmberfrostColors.TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            if (clip.markers.isNotEmpty() || clip.proxyFilePath != null) {
                                Text(
                                    text = buildString {
                                        if (clip.markers.isNotEmpty()) append("${clip.markers.size} markers")
                                        if (clip.proxyFilePath != null) {
                                            if (isNotEmpty()) append(" · ")
                                            append("1080p proxy")
                                        }
                                    },
                                    color = EmberfrostColors.FrostCyan,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Gallery",
                                color = EmberfrostColors.TextOnAccent,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(EmberfrostColors.FrostCyan)
                                    .clickable(enabled = !exportingToGallery) {
                                        exportingToGallery = true
                                        scope.launch {
                                            val msg = withContext(Dispatchers.IO) {
                                                val f = File(clip.filePath)
                                                if (!f.exists() || f.length() <= 1024L) {
                                                    "Clip file missing or empty on disk"
                                                } else {
                                                    val pub = AndroidMediaStorePublisher(context.applicationContext)
                                                    if (pub.isVideoAlreadyInGallery(f.name)) {
                                                        "${f.name} is already in Gallery (DCIM/EmberFrost)"
                                                    } else if (pub.publishVideoFile(sourceFile = f) != null) {
                                                        "Saved ${f.name} to Gallery (DCIM/EmberFrost)"
                                                    } else {
                                                        "Failed to publish ${f.name} to Gallery"
                                                    }
                                                }
                                            }
                                            exportingToGallery = false
                                            onMessage(msg)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                            Text(
                                text = if (selected) "SEL" else "PICK",
                                color = if (selected) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfacePill)
                                    .clickable {
                                        selectedClipIds = if (selected) selectedClipIds - clip.clipId else selectedClipIds + clip.clipId
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoFilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    EmberfrostCapsuleChip(
        label = label,
        selected = selected,
        accent = EmberfrostColors.FrostCyan,
        minHeight = 34.dp,
        onClick = onClick
    )
}
