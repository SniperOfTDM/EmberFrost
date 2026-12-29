package com.sniperoftdm.emberfrost.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.export.ExportedJpegVerificationReport
import com.sniperoftdm.emberfrost.storage.export.HybridPhotoExporter
import com.sniperoftdm.emberfrost.storage.integrity.AndroidKeystoreIntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.TrustLevel
import com.sniperoftdm.emberfrost.storage.vault.SmartBookmarkCategory
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.ui.components.SplitCurtainHandleOverlay
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class InspectorDrawer { NONE, TELEMETRY, P1_PROOF }

/**
 * Fullscreen Gallery Companion Viewer featuring:
 *   - Pinch-to-zoom & pan inspection
 *   - Draggable Before/After Split Curtain (Q6) comparing Linear/Original vs Graded Look
 *   - Deep EXIF, Optical Telemetry & OKLab Color Swatch Breakdown
 *   - Live P1 Capture Integrity & C2PA JUMBF APP11 Proof Verifier Sheet
 */
@Composable
fun VaultPhotoDetailScreen(
    entry: VaultMediaEntry,
    onBack: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenInDarkroom: (VaultMediaEntry) -> Unit
) {
    val context = LocalContext.current
    var compareEnabled by remember { mutableStateOf(true) }
    var splitFraction by remember { mutableFloatStateOf(0.5f) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var activeDrawer by remember { mutableStateOf(InspectorDrawer.NONE) }

    val recipe = remember(entry.packetDirPath) {
        entry.packetDirPath?.let { ScenePacketRecipeStore.loadOrDefault(File(it)) }
    }

    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = entry.uriOrPath) {
        value = withContext(Dispatchers.IO) { loadFullBitmap(context, entry.uriOrPath) }
    }

    val verificationReport by produceState<ExportedJpegVerificationReport?>(initialValue = null, key1 = entry.uriOrPath) {
        value = withContext(Dispatchers.IO) {
            val file = File(entry.uriOrPath)
            if (file.exists() && file.extension.equals("jpg", ignoreCase = true) && recipe != null) {
                runCatching {
                    val service = CaptureIntegrityProofService(AndroidKeystoreIntegrityKeyProvider())
                    HybridPhotoExporter(service).verifyExportedJpeg(file.readBytes(), recipe, service)
                }.getOrNull()
            } else null
        }
    }

    val gradedFilter = remember(recipe) {
        val sat = if (recipe?.lutAssetId != null) 1.18f else 1.08f
        val contrast = recipe?.agxContrast ?: 1.05f
        val matrix = ColorMatrix().apply { setToSaturation(sat) }
        val scale = contrast.coerceIn(0.75f, 1.35f)
        val translate = (-0.5f * scale + 0.5f) * 255f
        matrix.timesAssign(
            ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, translate,
                    0f, scale, 0f, 0f, translate,
                    0f, 0f, scale, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        ColorFilter.colorMatrix(matrix)
    }

    val isFav = SmartBookmarkCategory.FAVORITE in entry.bookmarks

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xD906080D))
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = EmberfrostColors.TextPrimary)
                }
                Column {
                    Text(
                        text = entry.displayName,
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = "${entry.widthPx}×${entry.heightPx} · ${entry.captureModeTag ?: entry.source.name}",
                        color = EmberfrostColors.TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Row {
                IconButton(onClick = { compareEnabled = !compareEnabled }) {
                    Icon(
                        Icons.Outlined.Compare,
                        contentDescription = "Before After Curtain",
                        tint = if (compareEnabled) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary
                    )
                }
                IconButton(onClick = { onToggleFavorite(entry.id) }) {
                    Icon(
                        if (isFav) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFav) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary
                    )
                }
            }
        }

        // Main Pinch-to-Zoom + Before/After Split Curtain Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(compareEnabled) {
                    if (!compareEnabled) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            zoomScale = (zoomScale * zoom).coerceIn(1f, 5f)
                            if (zoomScale > 1f) {
                                panX += pan.x
                                panY += pan.y
                            } else {
                                panX = 0f
                                panY = 0f
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val previewModifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = zoomScale,
                    scaleY = zoomScale,
                    translationX = panX,
                    translationY = panY
                )

            if (bitmap != null) {
                // Base "After / Graded" full frame
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = entry.displayName,
                    contentScale = ContentScale.Fit,
                    colorFilter = gradedFilter,
                    modifier = previewModifier
                )
                // Left-clipped "Before / Linear Original" frame when split curtain active
                if (compareEnabled) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "Original",
                        contentScale = ContentScale.Fit,
                        modifier = previewModifier.drawWithContent {
                            clipRect(right = size.width * splitFraction) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    )
                }
            } else {
                // OKLab dominant palette studio preview card when viewing raw-only/synthetic packet
                val swatches = entry.colorProfile.dominantSwatchesRgb
                val c1 = swatches.getOrNull(0)?.let { Color(it) } ?: EmberfrostColors.FrostDeep
                val c2 = swatches.getOrNull(1)?.let { Color(it) } ?: EmberfrostColors.EmberPrimary
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(c1, c2))),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (entry.hasLinearHdr) "A4 LINEAR RGB16F SCENEPACKET" else "OFFLINE INDEXED MEDIA",
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Open in Darkroom Studio to develop & export",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (compareEnabled) {
                SplitCurtainHandleOverlay(
                    splitFraction = splitFraction,
                    onSplitChange = { splitFraction = it }
                )
            }
        }

        // Collapsible Telemetry / P1 Integrity Proof Drawer
        if (activeDrawer != InspectorDrawer.NONE) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(EmberfrostColors.SurfaceDark)
                    .border(1.dp, EmberfrostColors.HairlineBorder)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (activeDrawer) {
                    InspectorDrawer.TELEMETRY -> {
                        Text("Optical Telemetry & OKLab Palette", color = EmberfrostColors.FrostCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        val expStr = entry.exposureTimeNs?.let { ns ->
                            if (ns >= 500_000_000L) "%.1fs".format(ns / 1e9) else "1/${(1_000_000_000L / ns.coerceAtLeast(1L))}s"
                        } ?: "Auto"
                        Text(
                            text = "ISO ${entry.iso ?: "Auto"} · Shutter $expStr · ${entry.widthPx}×${entry.heightPx} · Mean OKLab L=${"%.2f".format(entry.colorProfile.meanL)}",
                            color = EmberfrostColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            entry.colorProfile.dominantColors.forEach { tag ->
                                val pct = (entry.colorProfile.scoreFor(tag) * 100).toInt()
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EmberfrostColors.SurfaceElevated)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(tag.swatchHex)))
                                    Spacer(Modifier.width(5.dp))
                                    Text("${tag.displayName.substringBefore(" /")} $pct%", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = EmberfrostColors.TextPrimary)
                                }
                            }
                        }
                        if (entry.bookmarks.isNotEmpty()) {
                            Text(
                                text = "Auto-Bookmarks: " + entry.bookmarks.joinToString(" · ") { it.displayName },
                                color = EmberfrostColors.AmberWarn,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    InspectorDrawer.P1_PROOF -> {
                        Text("P1 Capture Integrity & C2PA JUMBF Verifier", color = EmberfrostColors.EmeraldOk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        val rep = verificationReport
                        if (rep == null || !rep.hasEmbeddedProof) {
                            Text(
                                text = if (entry.hasP1IntegrityProof) {
                                    "ScenePacket carries signed capture telemetry. Export JPEG+C2PA from Darkroom Studio to embed and verify the APP11 JUMBF superbox."
                                } else {
                                    "No embedded C2PA JUMBF APP11 integrity proof found on this file."
                                },
                                color = EmberfrostColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        } else {
                            val badgeColor = when {
                                !rep.isCryptographicallyValid -> EmberfrostColors.CrimsonClip
                                rep.trustLevel == TrustLevel.LOWER_TRUST -> EmberfrostColors.AmberWarn
                                else -> EmberfrostColors.EmeraldOk
                            }
                            Text(
                                text = if (rep.isCryptographicallyValid) {
                                    "ECDSA P-256 VERIFIED (${rep.trustLevel?.name}) — File unmodified since signing"
                                } else {
                                    "VERIFICATION FAILED: ${rep.failureReason}"
                                },
                                color = badgeColor,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            rep.proof?.record?.let { rec ->
                                Text(
                                    text = "Frames: ${rec.frameCount} · App: ${rec.softwareVersion}\nImage SHA-256: ${rec.imageSha256.take(24)}…\nShader SHA-256: ${rec.shaderParamsSha256.take(24)}…",
                                    color = EmberfrostColors.TextSecondary,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                    InspectorDrawer.NONE -> Unit
                }
            }
        }

        // Bottom Studio Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.SurfaceDark)
                .border(1.dp, EmberfrostColors.HairlineBorder)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DetailActionButton("Darkroom", Icons.Outlined.Tune, EmberfrostColors.EmberPrimary) {
                onOpenInDarkroom(entry)
            }
            DetailActionButton(
                "Telemetry",
                Icons.Outlined.Info,
                if (activeDrawer == InspectorDrawer.TELEMETRY) EmberfrostColors.FrostCyan else EmberfrostColors.TextSecondary
            ) {
                activeDrawer = if (activeDrawer == InspectorDrawer.TELEMETRY) InspectorDrawer.NONE else InspectorDrawer.TELEMETRY
            }
            DetailActionButton(
                "P1 Proof",
                Icons.Outlined.VerifiedUser,
                if (activeDrawer == InspectorDrawer.P1_PROOF) EmberfrostColors.EmeraldOk else EmberfrostColors.TextSecondary
            ) {
                activeDrawer = if (activeDrawer == InspectorDrawer.P1_PROOF) InspectorDrawer.NONE else InspectorDrawer.P1_PROOF
            }
        }
    }
}

@Composable
private fun DetailActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

private fun loadFullBitmap(context: android.content.Context, uriOrPath: String): Bitmap? {
    return runCatching {
        if (uriOrPath.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } else {
            val file = File(uriOrPath)
            if (file.exists() && file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
        }
    }.getOrNull()
}
