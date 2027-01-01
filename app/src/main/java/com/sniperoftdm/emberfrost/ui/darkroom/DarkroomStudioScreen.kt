package com.sniperoftdm.emberfrost.ui.darkroom

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.gl.DarkroomNodeStage
import com.sniperoftdm.emberfrost.gl.DarkroomRenderConfig
import com.sniperoftdm.emberfrost.gl.DehazeGlareParams
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.nativecore.EmberfrostNative
import com.sniperoftdm.emberfrost.storage.darkroom.DarkroomRenderEngine
import com.sniperoftdm.emberfrost.storage.darkroom.DarkroomRenderResult
import com.sniperoftdm.emberfrost.storage.darkroom.TiledDarkroomStageHandlers
import com.sniperoftdm.emberfrost.storage.editor.CropAspectRatio
import com.sniperoftdm.emberfrost.storage.editor.CustomLutStore
import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.EditRecipeClipboard
import com.sniperoftdm.emberfrost.storage.editor.EditRecipeHistory
import com.sniperoftdm.emberfrost.storage.editor.RecipeLensDna
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.export.ExportFormat
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.ui.camera.QuickLookLutFactory
import com.sniperoftdm.emberfrost.ui.components.EmberfrostSheetDragHandle
import com.sniperoftdm.emberfrost.ui.components.SplitCurtainHandleOverlay
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.pow

private enum class DarkroomTab(val label: String) {
    TONE("Tone"),
    PRO_COLOR("Color+"),
    LOOK_DNA("Look"),
    OPTICS("Optics"),
    MATERIAL("Anti-Slop"),
    ATMOSPHERE("Dehaze"),
    MENTOR("Mentor")
}

/**
 * Q6-C Hybrid Non-Destructive Darkroom Studio:
 *   - Combines BOTH the thumb-friendly 6-Tab Tool Dock + Draggable Before/After Split Curtain
 *     AND the toggleable Visual Linear-to-AgX Pipeline Node-Graph View!
 *   - Includes Single-Photo Look DNA 33^3 OKLab LUT extraction, 5 Optical Lens DNA profiles,
 *     interactive 3D Key/Rim Relighting XY/Z Touch Pad, Material Anti-Slop controls,
 *     honestly labeled Software Specular Glare Suppression (never CPL), A1 Gemma Mentor,
 *     and Q1 Hybrid Export (JPEG+C2PA / RAW DNG / Both -> MediaStore).
 */
@Composable
fun DarkroomStudioScreen(
    entry: VaultMediaEntry,
    tierReport: HardwareTierReport,
    defaultExportFormat: ExportFormat,
    defaultPublishGallery: Boolean,
    defaultEmbedC2pa: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initialRecipe = remember(entry.packetDirPath) {
        entry.packetDirPath?.let { ScenePacketRecipeStore.loadOrDefault(File(it)) } ?: EditRecipe.DEFAULT
    }
    val history = remember(entry.id) { EditRecipeHistory(initialRecipe) }
    var recipe by remember(entry.id) { mutableStateOf(history.current) }
    var historyRev by remember(entry.id) { mutableIntStateOf(0) }

    var activeTab by remember { mutableStateOf(DarkroomTab.TONE) }
    var showNodeGraph by remember { mutableStateOf(false) }
    var splitCompareOn by remember { mutableStateOf(true) }
    var splitFraction by remember { mutableFloatStateOf(0.5f) }
    var showExportSheet by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var activeMaskPreview by remember { mutableStateOf<String?>(null) }

    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = entry.uriOrPath) {
        value = withContext(Dispatchers.IO) { loadEditableBitmap(context, entry.uriOrPath) }
    }

    /** Instant 120 FPS in-memory update while dragging sliders (zero disk I/O on UI thread). */
    fun previewRecipe(transform: (EditRecipe) -> EditRecipe) {
        recipe = transform(recipe).sanitized()
    }

    /** Commits current recipe to undo history and persists atomically off the main thread. */
    fun commitRecipe(label: String, nextRecipe: EditRecipe = recipe) {
        val committed = history.commit(nextRecipe, label)
        recipe = committed
        historyRev++
        entry.packetDirPath?.let { dir ->
            scope.launch(Dispatchers.IO) {
                runCatching { ScenePacketRecipeStore.saveAtomic(File(dir), committed) }
            }
        }
    }

    fun updateRecipe(label: String, transform: (EditRecipe) -> EditRecipe) {
        commitRecipe(label, transform(recipe))
    }

    // Single-Photo Look DNA Reference Picker (M2 OKLab Moment Transfer -> 33^3 LUT via C++20 JNI)
    val referencePhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && bitmap != null) {
            runCatching {
                val refBmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (refBmp != null) {
                    val srcScaled = Bitmap.createScaledBitmap(bitmap!!, 64, 64, true)
                    val refScaled = Bitmap.createScaledBitmap(refBmp, 64, 64, true)
                    val srcRgb = bitmapToRgb888(srcScaled)
                    val refRgb = bitmapToRgb888(refScaled)
                    srcScaled.recycle(); refScaled.recycle(); refBmp.recycle()
                    val baked = EmberfrostNative.bakeReinhardLutRgba16f(srcRgb, 64, 64, refRgb, 64, 64, 33)
                    if (baked != null) {
                        val customLutId = "custom_reinhard_33"
                        CustomLutStore.putInMemory(customLutId, 33, baked)
                        entry.packetDirPath?.let { dir ->
                            scope.launch(Dispatchers.IO) {
                                runCatching { CustomLutStore.saveToPacketAtomic(File(dir), customLutId, 33, baked) }
                            }
                        }
                        updateRecipe("Single-Photo Look DNA") {
                            it.copy(lutAssetId = customLutId, lutStrength = 0.85f)
                        }
                        statusBanner = "Baked & wired 33³ OKLab Reinhard LUT (${baked.size} half-floats)"
                    } else {
                        statusBanner = "Unable to bake LUT from selected photo"
                    }
                }
            }.onFailure {
                statusBanner = "Look DNA extraction error: ${it.message}"
            }
        }
    }

    val renderEngine = remember(context) {
        DarkroomRenderEngine(
            context = context.applicationContext,
            customLutResolver = { dir, lutId ->
                CustomLutStore.loadFromPacketOrMemory(dir, lutId) ?: runCatching {
                    QuickLookLutFactory.PREVIEW_LUT_SIZE to QuickLookLutFactory.buildRgba16fForPreset(lutId)
                }.getOrNull()
            }
        )
    }

    var renderedPreview by remember(entry.id) { mutableStateOf<DarkroomRenderResult?>(null) }

    // Real tiled GLES 3.2 DarkroomGlGraph preview (1024px long edge, 256x256 tiles + glFenceSync,
    // fast 33^3 LUT path when heavy spatial passes are default; replaces ColorMatrix placeholder)
    LaunchedEffect(bitmap, recipe) {
        val src = bitmap ?: return@LaunchedEffect
        val pktDir = entry.packetDirPath?.let { File(it) }
        val result = withContext(Dispatchers.Default) {
            runCatching {
                renderEngine.renderBitmap(
                    sourceBitmap = src,
                    recipe = recipe,
                    packetDir = pktDir,
                    maxLongEdgePx = DarkroomRenderConfig.DEFAULT_PREVIEW_MAX_EDGE_PX,
                    preferLinearEfhdr = false
                )
            }.getOrNull()
        }
        if (result != null) {
            renderedPreview = result
        }
    }

    val pipelineNodes = remember(recipe, entry.widthPx, entry.heightPx) {
        TiledDarkroomStageHandlers.buildRenderConfig(recipe)
            .describePipelineNodes(entry.widthPx.coerceAtLeast(256), entry.heightPx.coerceAtLeast(256))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Darkroom Command Bar (borderless sleek header with filled pill actions)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EmberfrostColors.ObsidianBg)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(EmberfrostColors.SurfaceElevated)
                        .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = EmberfrostColors.TextPrimary, modifier = Modifier.size(19.dp))
                }
                IconButton(
                    enabled = historyRev >= 0 && history.canUndo,
                    onClick = { recipe = history.undo(); historyRev++ },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Undo",
                        tint = if (history.canUndo) EmberfrostColors.TextPrimary else EmberfrostColors.TextMuted
                    )
                }
                IconButton(
                    enabled = historyRev >= 0 && history.canRedo,
                    onClick = { recipe = history.redo(); historyRev++ },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Redo,
                        contentDescription = "Redo",
                        tint = if (history.canRedo) EmberfrostColors.TextPrimary else EmberfrostColors.TextMuted
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Q6-C Hybrid Toggle: Tool Dock Preview <-> Visual Linear-to-AgX Node Graph
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (showNodeGraph) EmberfrostColors.FrostCyan else EmberfrostColors.SurfaceElevated)
                        .then(
                            if (!showNodeGraph) {
                                Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                            } else Modifier
                        )
                        .clickable { showNodeGraph = !showNodeGraph }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (showNodeGraph) Icons.Outlined.Tune else Icons.Outlined.AccountTree,
                            contentDescription = "Toggle Node Graph",
                            tint = if (showNodeGraph) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (showNodeGraph) "Preview" else "Graph",
                            color = if (showNodeGraph) EmberfrostColors.TextOnAccent else EmberfrostColors.TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                IconButton(onClick = { splitCompareOn = !splitCompareOn }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Outlined.Compare,
                        contentDescription = "Split Compare",
                        tint = if (splitCompareOn) EmberfrostColors.EmberPrimary else EmberfrostColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = {
                        EditRecipeClipboard.copy(recipe)
                        statusBanner = "Copied Darkroom recipe to clipboard"
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Recipe", tint = EmberfrostColors.TextSecondary, modifier = Modifier.size(17.dp))
                }
                IconButton(
                    onClick = {
                        recipe = history.resetToDefault()
                        historyRev++
                        statusBanner = "Reset all non-destructive adjustments"
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset", tint = EmberfrostColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(EmberfrostColors.EmberPrimary)
                        .clickable { showExportSheet = !showExportSheet }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Download, contentDescription = "Export", tint = Color.Black, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Export", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        statusBanner?.let { msg ->
            Text(
                text = msg,
                color = EmberfrostColors.FrostCyan,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(EmberfrostColors.SurfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        // Center Workspace: Live Split-Curtain Preview OR Visual Linear-to-AgX Node Graph
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (showNodeGraph) {
                DarkroomNodeGraphView(
                    nodes = pipelineNodes,
                    onSelectStage = { stage ->
                        showNodeGraph = false
                        activeTab = when (stage) {
                            DarkroomNodeStage.LINEAR_INPUT, DarkroomNodeStage.N5_AGX_TONEMAP -> DarkroomTab.TONE
                            DarkroomNodeStage.N4_DEHAZE_GLARE -> DarkroomTab.ATMOSPHERE
                            DarkroomNodeStage.M4_MATERIAL_DSP -> DarkroomTab.MATERIAL
                            DarkroomNodeStage.M3_VIRTUAL_GLASS, DarkroomNodeStage.M3_FILM_HALATION -> DarkroomTab.OPTICS
                            DarkroomNodeStage.M2_OKLAB_LUT -> DarkroomTab.LOOK_DNA
                        }
                    }
                )
            } else {
                if (bitmap != null) {
                    val rotMod = Modifier
                        .fillMaxSize()
                        .graphicsLayer(rotationZ = recipe.straightenDeg)
                    // Graded right side rendered through real GLES 3.2 DarkroomGlGraph / 33^3 LUT
                    val gradedBmp = renderedPreview?.bitmap ?: bitmap!!
                    Image(
                        bitmap = gradedBmp.asImageBitmap(),
                        contentDescription = "Graded Preview",
                        contentScale = ContentScale.Fit,
                        modifier = rotMod
                    )
                    // Original unadjusted left side
                    if (splitCompareOn) {
                        Image(
                            bitmap = bitmap!!.asImageBitmap(),
                            contentDescription = "Original Preview",
                            contentScale = ContentScale.Fit,
                            modifier = rotMod.drawWithContent {
                                clipRect(right = size.width * splitFraction) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                        )
                    }
                    renderedPreview?.let { previewStats ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xB806080D))
                                .border(1.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${previewStats.backend.label} · ${previewStats.renderTimeMs}ms (${"%.0f".format(previewStats.estimatedFps)} fps)",
                                color = EmberfrostColors.FrostCyan,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                } else {
                    val swatches = entry.colorProfile.dominantSwatchesRgb
                    val c1 = swatches.getOrNull(0)?.let { Color(it) } ?: EmberfrostColors.FrostDeep
                    val c2 = swatches.getOrNull(1)?.let { Color(it) } ?: EmberfrostColors.EmberPrimary
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(c1, c2))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "LINEAR RGB16F · EV ${"%+.2f".format(recipe.exposureEv)}",
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Optional M4 Semantic Mask tint badge
                activeMaskPreview?.let { maskName ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC06080D))
                            .border(1.dp, EmberfrostColors.FrostCyan, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("Mask Preview: $maskName (Guided-Filter Refined)", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                if (splitCompareOn) {
                    SplitCurtainHandleOverlay(
                        splitFraction = splitFraction,
                        onSplitChange = { splitFraction = it }
                    )
                }
            }
        }

        // Hybrid Export Overlay OR Bottom 6-Tab Darkroom Studio Dock
        if (showExportSheet) {
            DarkroomHybridExportPanel(
                entry = entry,
                recipe = recipe,
                defaultFormat = defaultExportFormat,
                defaultPublishGallery = defaultPublishGallery,
                defaultEmbedC2pa = defaultEmbedC2pa,
                onClose = { showExportSheet = false },
                onExportedMessage = { statusBanner = it }
            )
        } else {
            val dockShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(282.dp)
                    .clip(dockShape)
                    .background(EmberfrostColors.SheetFillBrush)
                    .border(0.75.dp, EmberfrostColors.CardRimBrush, dockShape)
                    .padding(top = 8.dp)
            ) {
                EmberfrostSheetDragHandle(modifier = Modifier.padding(bottom = 4.dp))
                // Active Tab Controls
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (activeTab) {
                        DarkroomTab.TONE -> ToneAndGndControls(recipe, ::previewRecipe, ::commitRecipe, ::updateRecipe)
                        DarkroomTab.PRO_COLOR -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            DarkroomProColorAndLocalSuite(
                                recipe = recipe,
                                onPreviewRecipe = { next -> previewRecipe { next } },
                                onCommitRecipe = { next -> updateRecipe("Color+") { next } }
                            )
                        }
                        DarkroomTab.LOOK_DNA -> LookDnaControls(
                            recipe = recipe,
                            onPreview = ::previewRecipe,
                            onCommit = ::commitRecipe,
                            onUpdate = ::updateRecipe,
                            onPickReferencePhoto = { referencePhotoLauncher.launch("image/*") }
                        )
                        DarkroomTab.OPTICS -> VirtualGlassAnd3dRelightControls(recipe, ::previewRecipe, ::commitRecipe, ::updateRecipe)
                        DarkroomTab.MATERIAL -> MaterialAntiSlopControls(
                            recipe = recipe,
                            activeMaskPreview = activeMaskPreview,
                            onSelectMaskPreview = { activeMaskPreview = if (activeMaskPreview == it) null else it },
                            onPreview = ::previewRecipe,
                            onCommit = ::commitRecipe,
                            onUpdate = ::updateRecipe
                        )
                        DarkroomTab.ATMOSPHERE -> AtmosphereDehazeGlareControls(recipe, ::previewRecipe, ::commitRecipe)
                        DarkroomTab.MENTOR -> DarkroomMentorCritiquePanel(entry, tierReport)
                    }
                }

                // Bottom 7-Tab Scrollable Filled Capsule Dock Strip
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(EmberfrostColors.BorderSubtle)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EmberfrostColors.ObsidianBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DarkroomTab.entries.forEach { tab ->
                        val active = activeTab == tab
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                                .clickable { activeTab = tab }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = tab.label,
                                color = if (active) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneAndGndControls(
    recipe: EditRecipe,
    onPreview: ((EditRecipe) -> EditRecipe) -> Unit,
    onCommit: (String) -> Unit,
    onUpdate: (String, (EditRecipe) -> EditRecipe) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        StudioSlider("N5 Exposure", "%+.2f EV".format(recipe.exposureEv), recipe.exposureEv, -4f..4f, onFinished = { onCommit("Exposure") }) { v ->
            onPreview { it.copy(exposureEv = v) }
        }
        StudioSlider("AgX Contrast", "%.2f×".format(recipe.agxContrast), recipe.agxContrast, 0.6f..1.5f, onFinished = { onCommit("Contrast") }) { v ->
            onPreview { it.copy(agxContrast = v) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("N1 Semantic Horizon-Locked Virtual GND", color = EmberfrostColors.FrostCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Switch(checked = recipe.gndEnabled, onCheckedChange = { on -> onUpdate("Virtual GND") { it.copy(gndEnabled = on) } })
        }
        if (recipe.gndEnabled) {
            StudioSlider("Sky Trim EV", "%+.2f EV".format(recipe.gndSkyTrimEv), recipe.gndSkyTrimEv, -4f..1f, onFinished = { onCommit("GND Sky Trim") }) { v ->
                onPreview { it.copy(gndSkyTrimEv = v) }
            }
        }
        StudioSlider("N7 Straighten", "%+.1f°".format(recipe.straightenDeg), recipe.straightenDeg, -15f..15f, onFinished = { onCommit("Straighten") }) { v ->
            onPreview { it.copy(straightenDeg = v) }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CropAspectRatio.entries.forEach { ar ->
                StudioChip(ar.label, recipe.cropAspectRatio == ar) {
                    onUpdate("Crop ${ar.label}") { it.copy(cropAspectRatio = ar) }
                }
            }
        }
    }
}

@Composable
private fun LookDnaControls(
    recipe: EditRecipe,
    onPreview: ((EditRecipe) -> EditRecipe) -> Unit,
    onCommit: (String) -> Unit,
    onUpdate: (String, (EditRecipe) -> EditRecipe) -> Unit,
    onPickReferencePhoto: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                null to "Native (Off)",
                "l1_ember_frost" to "L1 Ember & Frost",
                "l2_night_city" to "L2 Night City",
                "custom_reinhard_33" to "Reference DNA"
            ).forEach { (id, label) ->
                StudioChip(label, recipe.lutAssetId == id) {
                    onUpdate("LUT $label") { it.copy(lutAssetId = id, lutStrength = if (id == null) 0f else 0.85f) }
                }
            }
        }
        Button(
            onClick = onPickReferencePhoto,
            colors = ButtonDefaults.buttonColors(containerColor = EmberfrostColors.SurfaceElevated),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Extract Single-Photo Look DNA (33³ OKLab Reinhard)", color = EmberfrostColors.FrostCyan, fontSize = 11.sp)
        }
        StudioSlider("3D LUT Strength", "${(recipe.lutStrength * 100).toInt()}%", recipe.lutStrength, 0f..1f, onFinished = { onCommit("LUT Strength") }) { v ->
            onPreview { it.copy(lutStrength = v) }
        }
        StudioSlider("White Balance", "${recipe.whiteBalanceKelvin}K", recipe.whiteBalanceKelvin.toFloat(), 2000f..10000f, onFinished = { onCommit("WB Kelvin") }) { v ->
            onPreview { it.copy(whiteBalanceKelvin = v.toInt()) }
        }
        StudioSlider("Tint (M ↔ G)", "%+.2f".format(recipe.whiteBalanceTint), recipe.whiteBalanceTint, -1f..1f, onFinished = { onCommit("WB Tint") }) { v ->
            onPreview { it.copy(whiteBalanceTint = v) }
        }
    }
}

@Composable
private fun VirtualGlassAnd3dRelightControls(
    recipe: EditRecipe,
    onPreview: ((EditRecipe) -> EditRecipe) -> Unit,
    onCommit: (String) -> Unit,
    onUpdate: (String, (EditRecipe) -> EditRecipe) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("M3 Optical Lens DNA (Artistic Relative-Depth Bokeh)", color = EmberfrostColors.EmberPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RecipeLensDna.entries.forEach { dna ->
                StudioChip(dna.displayName, recipe.lensDna == dna) {
                    onUpdate(dna.displayName) {
                        it.copy(lensDna = dna, maxBokehRadiusPx = if (dna == RecipeLensDna.NONE) 0f else it.maxBokehRadiusPx.coerceAtLeast(14f))
                    }
                }
            }
        }
        if (recipe.lensDna != RecipeLensDna.NONE) {
            StudioSlider("Bokeh Radius", "${recipe.maxBokehRadiusPx.toInt()} px", recipe.maxBokehRadiusPx, 0f..36f, onFinished = { onCommit("Bokeh Radius") }) { v ->
                onPreview { it.copy(maxBokehRadiusPx = v) }
            }
            StudioSlider("Focus Depth", "%.2f".format(recipe.focusDepth), recipe.focusDepth, 0f..1f, onFinished = { onCommit("Focus Plane") }) { v ->
                onPreview { it.copy(focusDepth = v) }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Dual-Kawase Physical Film Halation", color = EmberfrostColors.TextPrimary, fontSize = 11.sp)
            Switch(checked = recipe.halationEnabled, onCheckedChange = { on -> onUpdate("Halation") { it.copy(halationEnabled = on) } })
        }
        if (recipe.halationEnabled) {
            StudioSlider("Halation Glow", "${(recipe.halationStrength * 100).toInt()}%", recipe.halationStrength, 0f..1f, onFinished = { onCommit("Halation") }) { v ->
                onPreview { it.copy(halationStrength = v) }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Movable 3D Key & Rim Relighting (Artistic)", color = EmberfrostColors.FrostCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Switch(checked = recipe.relightEnabled, onCheckedChange = { on ->
                onUpdate("3D Relighting") {
                    it.copy(relightEnabled = on, keyLightIntensity = if (on && it.keyLightIntensity < 0.1f) 0.75f else it.keyLightIntensity)
                }
            })
        }

        if (recipe.relightEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(EmberfrostColors.ObsidianBg)
                        .border(1.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { onCommit("Move Key Light") }
                            ) { change, _ ->
                                change.consume()
                                val nx = ((change.position.x / size.width.toFloat()) * 2f - 1f).coerceIn(-1f, 1f)
                                val ny = (1f - (change.position.y / size.height.toFloat()) * 2f).coerceIn(-1f, 1f)
                                onPreview { it.copy(keyLightX = nx, keyLightY = ny) }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        drawLine(EmberfrostColors.HairlineBorder, Offset(cx, 0f), Offset(cx, size.height), 1f)
                        drawLine(EmberfrostColors.HairlineBorder, Offset(0f, cy), Offset(size.width, cy), 1f)
                        val kx = ((recipe.keyLightX + 1f) * 0.5f) * size.width
                        val ky = ((1f - recipe.keyLightY) * 0.5f) * size.height
                        drawCircle(Color(recipe.keyLightColorHex), radius = 8.dp.toPx(), center = Offset(kx, ky))
                        drawCircle(Color.White, radius = 8.dp.toPx(), center = Offset(kx, ky), style = Stroke(1.5.dp.toPx()))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    StudioSlider("Key Power", "%.2f".format(recipe.keyLightIntensity), recipe.keyLightIntensity, 0f..2f, onFinished = { onCommit("Key Intensity") }) { v ->
                        onPreview { it.copy(keyLightIntensity = v) }
                    }
                    StudioSlider("Rim Graze", "%.2f".format(recipe.rimLightIntensity), recipe.rimLightIntensity, 0f..2f, onFinished = { onCommit("Rim Intensity") }) { v ->
                        onPreview { it.copy(rimLightIntensity = v) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialAntiSlopControls(
    recipe: EditRecipe,
    activeMaskPreview: String?,
    onSelectMaskPreview: (String) -> Unit,
    onPreview: ((EditRecipe) -> EditRecipe) -> Unit,
    onCommit: (String) -> Unit,
    onUpdate: (String, (EditRecipe) -> EditRecipe) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text("M4 Material-Aware Anti-Slop DSP (Zero Plastic Skin · Zero Foliage Crunch)", color = EmberfrostColors.FrostCyan, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("Sky", "Water", "Skin", "Foliage", "Structure").forEach { mask ->
                StudioChip("Mask: $mask", activeMaskPreview == mask) { onSelectMaskPreview(mask) }
            }
        }
        StudioSlider("Skin Pore Texture Keep", "${(recipe.skinTexturePreserve * 100).toInt()}%", recipe.skinTexturePreserve, 0.75f..1.0f, onFinished = { onCommit("Skin Texture") }) { v ->
            onPreview { it.copy(skinTexturePreserve = v) }
        }
        StudioSlider("Structure Micro-Contrast", "%.2f".format(recipe.structureMicroContrast), recipe.structureMicroContrast, 0f..EditRecipe.MAX_SAFE_MICRO_CONTRAST, onFinished = { onCommit("Structure Contrast") }) { v ->
            onPreview { it.copy(structureMicroContrast = v) }
        }
        StudioSlider("Sky Bilateral Denoise", "%.1f σ".format(recipe.skyDenoiseSpatial), recipe.skyDenoiseSpatial, 0.5f..4.0f, onFinished = { onCommit("Sky Denoise") }) { v ->
            onPreview { it.copy(skyDenoiseSpatial = v) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Luminance-Zoned Film Grain (4·Y·(1−Y))", color = EmberfrostColors.TextPrimary, fontSize = 11.sp)
            Switch(checked = recipe.filmGrainEnabled, onCheckedChange = { on -> onUpdate("Film Grain") { it.copy(filmGrainEnabled = on) } })
        }
        if (recipe.filmGrainEnabled) {
            StudioSlider("Grain Sigma", "%.3f".format(recipe.filmGrainSigma), recipe.filmGrainSigma, 0f..0.08f, onFinished = { onCommit("Grain Amount") }) { v ->
                onPreview { it.copy(filmGrainSigma = v) }
            }
        }
    }
}

@Composable
private fun AtmosphereDehazeGlareControls(
    recipe: EditRecipe,
    onPreview: ((EditRecipe) -> EditRecipe) -> Unit,
    onCommit: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(DehazeGlareParams.FEATURE_LABEL, color = EmberfrostColors.FrostCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "Honesty Note: Software dichromatic specular glare suppression operates on water & foliage masks and is NOT a physical circular polarizer (CPL).",
            color = EmberfrostColors.AmberWarn,
            fontSize = 10.sp
        )
        StudioSlider("Koschmieder Dehaze β", "%.2f".format(recipe.dehazeBeta), recipe.dehazeBeta, 0f..2.0f, onFinished = { onCommit("Dehaze") }) { v ->
            onPreview { it.copy(dehazeBeta = v) }
        }
        StudioSlider("Software Glare Suppression", "${(recipe.softwareGlareSuppression * 100).toInt()}%", recipe.softwareGlareSuppression, 0f..1.0f, onFinished = { onCommit("Software Glare") }) { v ->
            onPreview { it.copy(softwareGlareSuppression = v) }
        }
    }
}

@Composable
private fun StudioSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onFinished: () -> Unit = {},
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = EmberfrostColors.TextSecondary, fontSize = 11.sp)
            Text(valueText, color = EmberfrostColors.EmberPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = EmberfrostColors.EmberPrimary,
                activeTrackColor = EmberfrostColors.EmberPrimary,
                inactiveTrackColor = EmberfrostColors.SurfaceElevated
            ),
            modifier = Modifier.height(38.dp)
        )
    }
}

@Composable
private fun StudioChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) EmberfrostColors.EmberPrimary.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
            .border(1.dp, if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}

private fun loadEditableBitmap(context: android.content.Context, uriOrPath: String): Bitmap? {
    return runCatching {
        if (uriOrPath.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it) }
        } else {
            val f = File(uriOrPath)
            if (f.exists() && f.isFile) BitmapFactory.decodeFile(f.absolutePath) else null
        }
    }.getOrNull()
}

private fun bitmapToRgb888(bmp: Bitmap): ByteArray {
    val w = bmp.width
    val h = bmp.height
    val argb = IntArray(w * h)
    bmp.getPixels(argb, 0, w, 0, 0, w, h)
    val rgb = ByteArray(w * h * 3)
    var dst = 0
    for (px in argb) {
        rgb[dst++] = ((px ushr 16) and 0xFF).toByte()
        rgb[dst++] = ((px ushr 8) and 0xFF).toByte()
        rgb[dst++] = (px and 0xFF).toByte()
    }
    return rgb
}
