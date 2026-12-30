package com.sniperoftdm.emberfrost.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.storage.vault.DuplicateAndBestShotAnalyzer
import com.sniperoftdm.emberfrost.storage.vault.DuplicateCandidateInput
import com.sniperoftdm.emberfrost.storage.vault.ExifXmpTagStore
import com.sniperoftdm.emberfrost.storage.vault.MediaTagMetadata
import com.sniperoftdm.emberfrost.storage.vault.VaultAlbumStore
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.storage.vault.VaultTrashStore
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.delay
import java.io.File

enum class VaultUtilityPanel {
    NONE,
    ALBUMS,
    DUPLICATES,
    TRASH,
    TAG_EDITOR,
    SLIDESHOW_360
}

/**
 * Unified Pro Vault Management Panel:
 *   - User Albums / Collections Manager
 *   - Perceptual 64-bit dHash + OKLab Duplicate Finder
 *   - 30-Day / 10 GB FIFO-Capped Recycle-Bin Trash Tray
 *   - Inline EXIF/XMP Tag Editor
 *   - Offline Slideshow & 360° Gyro Panorama Orientation Reader
 */
@Composable
fun VaultProUtilityDrawer(
    panel: VaultUtilityPanel,
    entries: List<VaultMediaEntry>,
    selectedMediaId: String?,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    if (panel == VaultUtilityPanel.NONE) return
    val context = LocalContext.current
    val albumStore = remember { VaultAlbumStore(File(context.filesDir, "vault_albums.json")) }
    val trashStore = remember { VaultTrashStore(File(context.filesDir, "vault_trash.json")) }
    val tagStore = remember { ExifXmpTagStore(File(context.filesDir, "vault_tags.json")) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val title = when (panel) {
                VaultUtilityPanel.ALBUMS -> "User Albums & Collections"
                VaultUtilityPanel.DUPLICATES -> "Perceptual dHash Duplicate Finder"
                VaultUtilityPanel.TRASH -> "Recycle Bin (30d · 10 GB FIFO Cap)"
                VaultUtilityPanel.TAG_EDITOR -> "Inline EXIF / XMP Tag Editor"
                VaultUtilityPanel.SLIDESHOW_360 -> "Offline Slideshow & 360° Gyro Mode"
                VaultUtilityPanel.NONE -> ""
            }
            Text(title, color = EmberfrostColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "CLOSE",
                color = EmberfrostColors.EmberPrimary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp)
            )
        }

        when (panel) {
            VaultUtilityPanel.ALBUMS -> {
                var newName by remember { mutableStateOf("") }
                var albums by remember { mutableStateOf(albumStore.load().albums) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New album name...", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "CREATE",
                        color = Color.Black,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(EmberfrostColors.EmberPrimary)
                            .clickable {
                                if (newName.isNotBlank()) {
                                    albumStore.createAlbum(newName, listOfNotNull(selectedMediaId))
                                    albums = albumStore.load().albums
                                    onMessage("Created album '$newName'")
                                    newName = ""
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
                if (albums.isEmpty()) {
                    Text("No custom albums yet. Create one above to group scenes offline.", color = EmberfrostColors.TextMuted, fontSize = 10.sp)
                } else {
                    albums.forEach { alb ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(EmberfrostColors.SurfaceElevated)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${alb.name} (${alb.mediaIds.size})", color = EmberfrostColors.TextPrimary, fontSize = 11.sp)
                            Text(
                                text = "DELETE",
                                color = EmberfrostColors.CrimsonClip,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.clickable {
                                    albums = albumStore.deleteAlbum(alb.id).albums
                                }
                            )
                        }
                    }
                }
            }

            VaultUtilityPanel.DUPLICATES -> {
                val entryById = remember(entries) { entries.associateBy { it.id } }
                val clusters by produceState(initialValue = emptyList(), key1 = entries) {
                    value = withContext(Dispatchers.IO) {
                        val inputs = entries.take(120).map { e ->
                            val realSize = resolveRealFileSizeBytes(context, e.uriOrPath)
                            val (realDHash, realSharp) = computeRealPixelDHashAndSharpness(context, e.uriOrPath)
                                ?: (0L to ((1f - e.colorProfile.flatAreaFraction) * 100f))
                            DuplicateCandidateInput(
                                mediaId = e.id,
                                displayName = e.displayName,
                                dHash64 = realDHash,
                                colorProfile = e.colorProfile,
                                sharpnessScore = realSharp,
                                sizeBytes = realSize
                            )
                        }
                        DuplicateAndBestShotAnalyzer.findDuplicateClusters(inputs)
                    }
                }
                Text(
                    text = "Found ${clusters.size} near-duplicate cluster(s) using real pixel 64-bit dHash + Laplacian sharpness.",
                    color = EmberfrostColors.TextSecondary,
                    fontSize = 10.sp
                )
                clusters.take(4).forEach { cl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(EmberfrostColors.SurfaceElevated)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Keep sharpest: ${cl.items.first().displayName}", color = EmberfrostColors.EmeraldOk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("${cl.items.size} shots · ~${"%.1f".format(cl.reclaimableBytes / (1024.0 * 1024.0))} MB reclaimable", color = EmberfrostColors.TextMuted, fontSize = 9.sp)
                        }
                        Text(
                            text = "TRASH EXTRAS",
                            color = EmberfrostColors.AmberWarn,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                cl.items.drop(1).forEach { dup ->
                                    val path = entryById[dup.mediaId]?.uriOrPath ?: dup.mediaId
                                    trashStore.moveToTrash(dup.mediaId, dup.displayName, path, dup.sizeBytes)
                                }
                                onMessage("Moved ${cl.items.size - 1} duplicate(s) to 30-day Recycle Bin")
                            }
                        )
                    }
                }
            }

            VaultUtilityPanel.TRASH -> {
                var trashDb by remember { mutableStateOf(trashStore.load()) }
                val usedMb = trashDb.totalSizeBytes / (1024.0 * 1024.0)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "${trashDb.items.size} items · ${"%.1f".format(usedMb)} MB / 10 GB cap",
                        color = EmberfrostColors.FrostCyan,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    if (trashDb.items.isNotEmpty()) {
                        Text(
                            text = "EMPTY TRASH",
                            color = EmberfrostColors.CrimsonClip,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                trashStore.emptyTrash()
                                trashDb = trashStore.load()
                                onMessage("Recycle Bin emptied")
                            }
                        )
                    }
                }
                trashDb.items.take(5).forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(EmberfrostColors.SurfaceElevated)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(item.displayName, color = EmberfrostColors.TextPrimary, fontSize = 10.sp, modifier = Modifier.weight(1f))
                        Text(
                            text = "RESTORE",
                            color = EmberfrostColors.EmeraldOk,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                trashStore.restore(item.mediaId)
                                trashDb = trashStore.load()
                                onMessage("Restored ${item.displayName}")
                            }
                        )
                    }
                }
            }

            VaultUtilityPanel.TAG_EDITOR -> {
                val targetId = selectedMediaId ?: entries.firstOrNull()?.id ?: "none"
                val existing = remember(targetId) { tagStore.getTags(targetId) }
                var titleText by remember(targetId) { mutableStateOf(existing.title) }
                var locText by remember(targetId) { mutableStateOf(existing.locationName) }
                var kwText by remember(targetId) { mutableStateOf(existing.keywords.joinToString(", ")) }
                OutlinedTextField(value = titleText, onValueChange = { titleText = it }, label = { Text("EXIF/XMP Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = locText, onValueChange = { locText = it }, label = { Text("Location Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = kwText, onValueChange = { kwText = it }, label = { Text("Keywords (comma-separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmberfrostColors.EmberPrimary)
                        .clickable {
                            tagStore.saveTags(
                                MediaTagMetadata(
                                    mediaId = targetId,
                                    title = titleText,
                                    locationName = locText,
                                    keywords = kwText.split(",")
                                )
                            )
                            onMessage("Saved EXIF/XMP metadata offline")
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Save Metadata Offline", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            VaultUtilityPanel.SLIDESHOW_360 -> {
                var slideIndex by remember { mutableIntStateOf(0) }
                var yawDeg by remember { mutableFloatStateOf(0f) }
                var pitchDeg by remember { mutableFloatStateOf(0f) }

                LaunchedEffect(entries.size) {
                    while (entries.isNotEmpty()) {
                        delay(3000L)
                        slideIndex = (slideIndex + 1) % entries.size
                    }
                }
                DisposableEffect(context) {
                    val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
                    val rot = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                    val mat = FloatArray(9)
                    val ori = FloatArray(3)
                    val l = object : SensorEventListener {
                        override fun onSensorChanged(e: SensorEvent) {
                            SensorManager.getRotationMatrixFromVector(mat, e.values)
                            SensorManager.getOrientation(mat, ori)
                            yawDeg = Math.toDegrees(ori[0].toDouble()).toFloat()
                            pitchDeg = Math.toDegrees(ori[1].toDouble()).toFloat()
                        }
                        override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
                    }
                    if (rot != null) sm.registerListener(l, rot, SensorManager.SENSOR_DELAY_UI)
                    onDispose { sm.unregisterListener(l) }
                }

                val currentName = entries.getOrNull(slideIndex)?.displayName ?: "No media"
                Text("Offline Slideshow Active · Frame ${slideIndex + 1}/${entries.size.coerceAtLeast(1)}", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Text("Now showing: $currentName", color = EmberfrostColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text("360° Gyro Panorama Pan: Yaw ${"%+.1f°".format(yawDeg)} · Pitch ${"%+.1f°".format(pitchDeg)}", color = EmberfrostColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }

            VaultUtilityPanel.NONE -> Unit
        }
    }
}

private fun resolveRealFileSizeBytes(context: Context, uriOrPath: String): Long {
    if (uriOrPath.isBlank()) return 0L
    if (!uriOrPath.startsWith("content://")) {
        val f = File(uriOrPath)
        return if (f.exists() && f.isFile) f.length() else 0L
    }
    return runCatching {
        context.contentResolver.openAssetFileDescriptor(Uri.parse(uriOrPath), "r")?.use { afd ->
            afd.length.coerceAtLeast(0L)
        } ?: 0L
    }.getOrDefault(0L)
}

private fun computeRealPixelDHashAndSharpness(context: Context, uriOrPath: String): Pair<Long, Float>? {
    if (uriOrPath.isBlank()) return null
    return runCatching {
        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
        val decoded: Bitmap = if (uriOrPath.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } else {
            val f = File(uriOrPath)
            if (f.exists() && f.isFile) BitmapFactory.decodeFile(f.absolutePath, opts) else null
        } ?: return null

        val small = Bitmap.createScaledBitmap(decoded, 32, 32, true)
        if (small !== decoded) decoded.recycle()
        val pixels = IntArray(32 * 32)
        small.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        small.recycle()

        val hash = DuplicateAndBestShotAnalyzer.computeDHash64(pixels, 32, 32)
        val sharp = DuplicateAndBestShotAnalyzer.computeThumbnailSharpness(pixels, 32, 32)
        hash to sharp
    }.getOrNull()
}
