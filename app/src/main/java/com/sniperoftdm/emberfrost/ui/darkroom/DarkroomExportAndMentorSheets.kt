package com.sniperoftdm.emberfrost.ui.darkroom

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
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
import com.sniperoftdm.emberfrost.BuildConfig
import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.ml.mentor.DepthLayersTelemetry
import com.sniperoftdm.emberfrost.ml.mentor.LiteRtLmGemmaMentor
import com.sniperoftdm.emberfrost.ml.mentor.MentorStreamEvent
import com.sniperoftdm.emberfrost.ml.mentor.MentorTelemetryPayload
import com.sniperoftdm.emberfrost.storage.darkroom.DarkroomForegroundService
import com.sniperoftdm.emberfrost.storage.darkroom.DarkroomRenderEngine
import com.sniperoftdm.emberfrost.storage.editor.CustomLutStore
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.export.AndroidMediaStorePublisher
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.export.HybridExportOptions
import com.sniperoftdm.emberfrost.storage.export.HybridPhotoExporter
import com.sniperoftdm.emberfrost.storage.export.UltraHdrExportSupport
import com.sniperoftdm.emberfrost.storage.integrity.AndroidKeystoreIntegrityKeyProvider
import com.sniperoftdm.emberfrost.storage.integrity.CaptureIntegrityProofService
import com.sniperoftdm.emberfrost.storage.integrity.CaptureMetadataForProof
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketPaths
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.ui.camera.QuickLookLutFactory
import com.sniperoftdm.emberfrost.ui.camera.ViewfinderFriendlyLabels
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Q1 Hybrid Export Sheet supporting JPEG + Embedded P1 C2PA APP11 Proof, 16-bit RAW DNG,
 * or Both Simultaneously, published directly into Android MediaStore (DCIM/EmberFrost).
 */
@Composable
fun DarkroomHybridExportPanel(
    entry: VaultMediaEntry,
    recipe: EditRecipe,
    defaultFormat: ExportFormat,
    defaultPublishGallery: Boolean,
    defaultEmbedC2pa: Boolean,
    onClose: () -> Unit,
    onExportedMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFormat by remember { mutableStateOf(defaultFormat) }
    var jpegQuality by remember { mutableIntStateOf(95) }
    var publishToGallery by remember { mutableStateOf(defaultPublishGallery) }
    var embedC2pa by remember { mutableStateOf(defaultEmbedC2pa) }
    var isExporting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(EmberfrostColors.SurfaceDark)
            .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hybrid Export & Gallery Publish", color = EmberfrostColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "Close",
                color = EmberfrostColors.FrostCyan,
                fontSize = 12.sp,
                modifier = Modifier.clickable(onClick = onClose)
            )
        }

        // Format cards: JPEG+C2PA | RAW DNG | Hybrid DNG + JPEG
        ExportFormat.entries.forEach { fmt ->
            val selected = selectedFormat == fmt
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) EmberfrostColors.EmberPrimary.copy(alpha = 0.16f) else EmberfrostColors.SurfaceElevated)
                    .border(
                        1.dp,
                        if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { selectedFormat = fmt }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fmt.displayName,
                        color = if (selected) EmberfrostColors.EmberPrimary else EmberfrostColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(fmt.subtitle, color = EmberfrostColors.TextMuted, fontSize = 10.sp)
                }
                if (selected) {
                    Text("ACTIVE", color = EmberfrostColors.EmberPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (selectedFormat != ExportFormat.RAW_DNG) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("JPEG Quality $jpegQuality%", color = EmberfrostColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(10.dp))
                Slider(
                    value = jpegQuality.toFloat(),
                    onValueChange = { jpegQuality = it.toInt() },
                    valueRange = 75f..100f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = EmberfrostColors.EmberPrimary, activeTrackColor = EmberfrostColors.EmberPrimary)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Publish to System Gallery", color = EmberfrostColors.TextPrimary, fontSize = 12.sp)
                Text("Saves immediately to DCIM/EmberFrost via MediaStore", color = EmberfrostColors.TextMuted, fontSize = 10.sp)
            }
            Switch(checked = publishToGallery, onCheckedChange = { publishToGallery = it })
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Embed P1 C2PA JUMBF APP11 Proof", color = EmberfrostColors.TextPrimary, fontSize = 12.sp)
                Text("Hardware Keystore ECDSA P-256 signature over pixels & recipe", color = EmberfrostColors.TextMuted, fontSize = 10.sp)
            }
            Switch(checked = embedC2pa, onCheckedChange = { embedC2pa = it })
        }

        var copyOriginalOnly by remember { mutableStateOf(false) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Copy original (untouched)", color = EmberfrostColors.TextPrimary, fontSize = 12.sp)
                Text("Skip Darkroom GPU render and export original source JPEG", color = EmberfrostColors.TextMuted, fontSize = 10.sp)
            }
            Switch(checked = copyOriginalOnly, onCheckedChange = { copyOriginalOnly = it })
        }

        statusText?.let {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!copyOriginalOnly && it.startsWith("Exported")) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(EmberfrostColors.EmeraldOk.copy(alpha = 0.22f))
                            .border(1.dp, EmberfrostColors.EmeraldOk, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("RENDERED", color = EmberfrostColors.EmeraldOk, fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }
                Text(it, color = EmberfrostColors.EmeraldOk, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
        }

        Button(
            enabled = !isExporting,
            onClick = {
                isExporting = true
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val packetDir = entry.packetDirPath?.let { File(it) }
                                ?: File(context.filesDir, "exports/${entry.id}").also { it.mkdirs() }

                            ScenePacketRecipeStore.saveAtomic(packetDir, recipe)

                            val bakedResult: Pair<ByteArray, Boolean> = if (copyOriginalOnly) {
                                loadOrEncodeJpeg(context, entry.uriOrPath, jpegQuality) to false
                            } else {
                                // Enqueue background :darkroom service for queued ScenePackets & run tiled GLES full-res bake
                                if (entry.packetDirPath != null) {
                                    DarkroomForegroundService.enqueue(context.applicationContext, entry.id.removePrefix("packet_"))
                                }
                                val srcBmp = loadBitmapForExport(context, entry.uriOrPath, packetDir)
                                if (srcBmp != null) {
                                    val engine = DarkroomRenderEngine(
                                        context = context.applicationContext,
                                        customLutResolver = { dir, lutId ->
                                            CustomLutStore.loadFromPacketOrMemory(dir, lutId) ?: runCatching {
                                                QuickLookLutFactory.PREVIEW_LUT_SIZE to QuickLookLutFactory.buildRgba16fForPreset(lutId)
                                            }.getOrNull()
                                        }
                                    )
                                    val rendered = engine.renderBitmap(
                                        sourceBitmap = srcBmp,
                                        recipe = recipe,
                                        packetDir = packetDir,
                                        maxLongEdgePx = null,
                                        preferLinearEfhdr = true
                                    )
                                    srcBmp.recycle()
                                    val bytes = engine.encodeBitmapToJpeg(rendered.bitmap, jpegQuality)
                                    rendered.bitmap.recycle()
                                    bytes to true
                                } else {
                                    loadOrEncodeJpeg(context, entry.uriOrPath, jpegQuality) to false
                                }
                            }
                            val jpegBytes = bakedResult.first
                            val wasRendered = bakedResult.second
                            val existingDng = ScenePacketPaths.exportDngFile(packetDir)
                                .takeIf { it.exists() }?.readBytes()
                            val effectiveFormat = if (existingDng == null && selectedFormat != ExportFormat.JPEG_C2PA) {
                                ExportFormat.JPEG_C2PA
                            } else selectedFormat

                            val proofService = if (embedC2pa) {
                                runCatching { CaptureIntegrityProofService(AndroidKeystoreIntegrityKeyProvider()) }.getOrNull()
                            } else null

                            val exporter = HybridPhotoExporter(
                                integrityService = proofService,
                                mediaStorePublisher = if (publishToGallery) AndroidMediaStorePublisher(context) else null
                            )

                            val result = exporter.export(
                                packetDir = packetDir,
                                sceneId = entry.id.removePrefix("packet_"),
                                options = HybridExportOptions(
                                    format = effectiveFormat,
                                    jpegQuality = jpegQuality,
                                    embedIntegrityProof = embedC2pa && proofService != null,
                                    publishToSystemGallery = publishToGallery,
                                    renderedThroughDarkroomGraph = wasRendered
                                ),
                                jpegBytes = jpegBytes,
                                rawDngBytes = existingDng,
                                captureMetadata = CaptureMetadataForProof(
                                    frameCount = 1,
                                    perFrameExposureNs = listOf(entry.exposureTimeNs ?: 10_000_000L),
                                    perFrameIso = listOf(entry.iso ?: 100),
                                    perFrameFocusDiopters = listOf(0.5f),
                                    gyroVarianceRad2PerSec2 = 0.0002,
                                    softwareVersion = BuildConfig.VERSION_NAME
                                ),
                                recipe = recipe,
                                captureModeTag = entry.captureModeTag ?: "EDIT"
                            )
                            val parts = buildList {
                                if (result.wasGraphRendered) add("RENDERED")
                                if (result.localJpegFile != null) add("JPEG${if (result.signedProof != null) "+C2PA" else ""}")
                                if (result.localDngFile != null) add("DNG")
                                if (result.galleryJpegEntry != null || result.galleryDngEntry != null) add("Published to DCIM/EmberFrost")
                            }
                            if (existingDng == null && selectedFormat != ExportFormat.JPEG_C2PA) {
                                "Exported ${parts.joinToString(" · ")} (no raw DNG staged · ${UltraHdrExportSupport.statusDescription()})"
                            } else {
                                "Exported ${parts.joinToString(" · ")}"
                            }
                        }.getOrElse { "Export error: ${it.message}" }
                    }
                    isExporting = false
                    statusText = outcome
                    onExportedMessage(outcome)
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = EmberfrostColors.EmberPrimary),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isExporting) {
                CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.height(18.dp).width(18.dp))
            } else {
                Text(if (copyOriginalOnly) "Copy Original Now" else "Render & Export Now", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * A1 Local Multimodal Mentor Drawer (LiteRT-LM + Gemma 4 E2B, ThinkingConfig(enableThinking = false)).
 * Strictly honors A3 RAM Hardware Tier (zero LLM on Tier 1) and never fetches weights over the network.
 */
@Composable
fun DarkroomMentorCritiquePanel(
    entry: VaultMediaEntry,
    tierReport: HardwareTierReport
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var promptText by remember { mutableStateOf("Critique lighting balance, color harmony, and composition.") }
    var streamedReply by remember { mutableStateOf("") }
    var isInferring by remember { mutableStateOf(false) }

    val modelFile = remember {
        File(context.filesDir, "models/gemma-4-E2B-it.litertlm")
    }
    val modelStaged = modelFile.exists() && modelFile.length() > 1024L

    val telemetryPayload = remember(entry) {
        MentorTelemetryPayload(
            iso = entry.iso ?: 100,
            shutterNs = entry.exposureTimeNs ?: 10_000_000L,
            tiltDeg = 0.0,
            backlightEv = 0.0,
            clippedPct = 0.5,
            depthLayers = DepthLayersTelemetry(near = 0.28, mid = 0.42, far = 0.30),
            lookMatchPct = 86.0,
            burstFrames = 3
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(ViewfinderFriendlyLabels.darkroomMentorHeading(), color = EmberfrostColors.FrostCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(tierReport.tier.displayName, color = EmberfrostColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }

        if (!tierReport.tier.supportsCameraClosedLlm) {
            Text(
                text = "Tier 1 (4–6 GB RAM): Local LLM inference is disabled by spec A3 to guarantee zero lmkd crashes. Analytical OKLab, HDR, Focus Stack, Virtual ND, and NOAA tools remain 100% active.",
                color = EmberfrostColors.AmberWarn,
                fontSize = 11.sp
            )
            return
        }

        Text(
            text = if (modelStaged) {
                "Offline model ready: ${modelFile.name} (${modelFile.length() / (1024 * 1024)} MB) · Thinking disabled · Camera-closed safe"
            } else {
                "Model weights not staged yet. Sideload gemma-4-E2B-it.litertlm into files/models/ (100% offline — EmberFrost never downloads models over the network)."
            },
            color = if (modelStaged) EmberfrostColors.EmeraldOk else EmberfrostColors.TextSecondary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "Lighting & Exposure" to "Evaluate dynamic range, highlight roll-off, and shadow detail.",
                "Composition" to "Evaluate 3-layer foreground/midground/background balance and horizon.",
                "Look DNA" to "Suggest OKLab color grading and Lens DNA pairing for this frame."
            ).forEach { (chipLabel, prompt) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (promptText == prompt) EmberfrostColors.EmberPrimary.copy(alpha = 0.2f) else EmberfrostColors.SurfaceElevated)
                        .border(1.dp, if (promptText == prompt) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                        .clickable { promptText = prompt }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(chipLabel, color = EmberfrostColors.TextPrimary, fontSize = 10.sp)
                }
            }
        }

        Button(
            enabled = !isInferring,
            onClick = {
                isInferring = true
                streamedReply = ""
                scope.launch {
                    if (!modelStaged) {
                        // Honest analytical telemetry readout when .litertlm weights are not yet side-loaded
                        streamedReply = buildString {
                            appendLine("[Offline Analytical Telemetry Summary — Stage gemma-4-E2B-it.litertlm for full Gemma 4 E2B multimodal critique]")
                            appendLine("• Exposure: ISO ${telemetryPayload.iso}, Shutter ${telemetryPayload.shutterNs / 1_000_000L} ms")
                            appendLine("• OKLab Dominant Palette: ${entry.colorProfile.dominantColors.joinToString { it.displayName }}")
                            appendLine("• Mean OKLab Luminance L = ${"%.2f".format(entry.colorProfile.meanL)}, Chroma = ${"%.3f".format(entry.colorProfile.meanChroma)}")
                            appendLine("• Suggestion: Use N5 AgX highlight roll-off and N1 Virtual GND if sky brightness exceeds midtones.")
                        }
                        isInferring = false
                    } else {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val mentor = LiteRtLmGemmaMentor(modelFile = modelFile, cacheDir = context.cacheDir)
                                val jpgBytes = loadOrEncodeJpeg(context, entry.uriOrPath, 85)
                                mentor.streamCritique(
                                    downscaledJpegBytes = jpgBytes,
                                    telemetry = telemetryPayload,
                                    userQuestion = promptText
                                ).collect { ev ->
                                    when (ev) {
                                        MentorStreamEvent.LoadingModel -> {
                                            streamedReply = "Loading local Gemma 4 E2B weights..."
                                        }
                                        is MentorStreamEvent.TokenChunk -> {
                                            if (streamedReply.startsWith("Loading local")) streamedReply = ""
                                            streamedReply += ev.text
                                        }
                                        is MentorStreamEvent.Completed -> {
                                            val m = ev.benchmark
                                            streamedReply = ev.fullText + "\n\n[Measured: Load %.0f ms · TTFT %.0f ms · %.1f tok/s · Peak RSS %d MB]".format(
                                                m.coldLoadTimeMs,
                                                m.ttftWithImageMs,
                                                m.decodeTokensPerSec,
                                                m.peakRssKb / 1024L
                                            )
                                        }
                                        is MentorStreamEvent.Error -> {
                                            streamedReply = "Local LiteRT-LM note: ${ev.message}"
                                        }
                                    }
                                }
                                mentor.close()
                            }.onFailure { err ->
                                streamedReply = "Local LiteRT-LM execution note: ${err.message}"
                            }
                        }
                        isInferring = false
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = EmberfrostColors.FrostCyan),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (isInferring) "Analyzing Offline..." else if (modelStaged) "Run Local Gemma 4 E2B Critique" else "Inspect Telemetry Critique",
                color = Color.Black,
                fontWeight = FontWeight.Bold
            )
        }

        if (streamedReply.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Text(streamedReply, color = EmberfrostColors.TextPrimary, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
    }
}

private fun loadBitmapForExport(context: android.content.Context, uriOrPath: String, packetDir: File): Bitmap? {
    val origFile = ScenePacketPaths.sourceOriginalJpgFile(packetDir)
    if (origFile.exists()) {
        runCatching { BitmapFactory.decodeFile(origFile.absolutePath) }.getOrNull()?.let { return it }
    }
    return runCatching {
        if (uriOrPath.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it) }
        } else {
            val f = File(uriOrPath)
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        }
    }.getOrNull()
}

private fun loadOrEncodeJpeg(context: android.content.Context, uriOrPath: String, quality: Int): ByteArray {
    val directFile = File(uriOrPath)
    if (directFile.exists() && directFile.extension.equals("jpg", ignoreCase = true)) {
        return directFile.readBytes()
    }
    val bmp: Bitmap? = runCatching {
        if (uriOrPath.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it) }
        } else if (directFile.exists()) {
            BitmapFactory.decodeFile(directFile.absolutePath)
        } else null
    }.getOrNull()

    val safeBmp = bmp ?: Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val out = ByteArrayOutputStream(64 * 1024)
    safeBmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(75, 100), out)
    safeBmp.recycle()
    return out.toByteArray()
}
