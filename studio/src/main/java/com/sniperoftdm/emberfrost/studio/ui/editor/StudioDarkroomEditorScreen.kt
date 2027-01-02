package com.sniperoftdm.emberfrost.studio.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.enhance.AiEnhanceConfig
import com.sniperoftdm.emberfrost.ml.enhance.AiEnhancePipeline
import com.sniperoftdm.emberfrost.ml.enhance.AiEnhanceProfile
import com.sniperoftdm.emberfrost.storage.editor.AdaptivePresetAndAssistantEngine
import com.sniperoftdm.emberfrost.storage.editor.AdaptiveQuickAction
import com.sniperoftdm.emberfrost.storage.editor.AutoDevelopAnalyzer
import com.sniperoftdm.emberfrost.storage.editor.CompressedHistoryStack
import com.sniperoftdm.emberfrost.storage.editor.HybridStudioPixelEngine
import com.sniperoftdm.emberfrost.storage.editor.HybridStudioRecipe
import com.sniperoftdm.emberfrost.storage.editor.LookFamily
import com.sniperoftdm.emberfrost.storage.editor.MaskBooleanOp
import com.sniperoftdm.emberfrost.storage.editor.MaskComponent
import com.sniperoftdm.emberfrost.storage.editor.MaskComponentType
import com.sniperoftdm.emberfrost.storage.editor.MaskOverlayPalette
import com.sniperoftdm.emberfrost.storage.editor.RecipeLensDna
import com.sniperoftdm.emberfrost.storage.editor.SocialCropPreset
import com.sniperoftdm.emberfrost.storage.editor.StudioLayerItem
import com.sniperoftdm.emberfrost.storage.editor.StudioLayerStack
import com.sniperoftdm.emberfrost.storage.editor.StudioLayerType
import com.sniperoftdm.emberfrost.storage.editor.StudioLooksCatalog
import com.sniperoftdm.emberfrost.storage.editor.StudioScopeAnalyzer
import com.sniperoftdm.emberfrost.storage.editor.StudioScopeSnapshot
import com.sniperoftdm.emberfrost.storage.editor.SuperMaskEngine
import com.sniperoftdm.emberfrost.storage.editor.SuperMaskGroup
import com.sniperoftdm.emberfrost.storage.editor.SuperMaskLocalAdjustments
import com.sniperoftdm.emberfrost.storage.editor.UprightMode
import com.sniperoftdm.emberfrost.storage.export.StudioColorSpaceTarget
import com.sniperoftdm.emberfrost.storage.export.OutputSharpeningMode
import com.sniperoftdm.emberfrost.storage.export.StudioExportFormat
import com.sniperoftdm.emberfrost.storage.export.StudioProExportOptions
import com.sniperoftdm.emberfrost.storage.xmp.ProcessingProvenanceType
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

enum class EditorToolTab(val label: String) {
    AI_ENHANCE("AI Enhance"),
    LIGHT("Light"),
    COLOR("Color"),
    EFFECTS("Effects"),
    LOOKS("Looks (88)"),
    MASKS("Masks"),
    GEOMETRY("Crop & Geo"),
    LAYERS("Layers"),
    ASSISTANT("AI Assistant")
}

enum class CompareMode(val label: String) {
    OFF("After"),
    HOLD_BEFORE("Before"),
    SPLIT_CURTAIN("Split"),
    SIDE_BY_SIDE("Side-by-Side")
}

/**
 * Zero-Jump Hybrid Darkroom Studio combining Lightroom Mobile, LightSpot, LightCraft, and Droidtable.
 * Locked viewport prevents layout jumps when switching tools; renders real pixel updates on a bounded proxy.
 */
@Composable
fun StudioDarkroomEditorScreen(
    title: String,
    sourceBitmap: Bitmap,
    tileSizePx: Int,
    onBack: () -> Unit,
    onExportBitmap: (Bitmap, StudioProExportOptions, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val json = remember { Json { encodeDefaults = true; ignoreUnknownKeys = true } }

    // Pre-extract bounded proxy float buffer for fast 60fps interactive editing
    val proxyData = remember(sourceBitmap) {
        val maxEdge = 480
        val scale = (maxEdge.toFloat() / maxOf(sourceBitmap.width, sourceBitmap.height).coerceAtLeast(1)).coerceAtMost(1f)
        val pw = (sourceBitmap.width * scale).toInt().coerceAtLeast(16)
        val ph = (sourceBitmap.height * scale).toInt().coerceAtLeast(16)
        val scaled = if (pw != sourceBitmap.width || ph != sourceBitmap.height) {
            Bitmap.createScaledBitmap(sourceBitmap, pw, ph, true)
        } else {
            sourceBitmap
        }
        val pixels = IntArray(pw * ph)
        scaled.getPixels(pixels, 0, pw, 0, 0, pw, ph)
        val rgb = FloatArray(pw * ph * 3)
        for (i in pixels.indices) {
            val c = pixels[i]
            rgb[i * 3] = ((c shr 16) and 0xFF) / 255f
            rgb[i * 3 + 1] = ((c shr 8) and 0xFF) / 255f
            rgb[i * 3 + 2] = (c and 0xFF) / 255f
        }
        Triple(scaled, rgb, pw to ph)
    }
    val originalProxyBitmap = proxyData.first
    val originalProxyRgb = proxyData.second
    val (proxyW, proxyH) = proxyData.third

    var recipe by remember { mutableStateOf(HybridStudioRecipe()) }
    var aiEnhanceConfig by remember { mutableStateOf(AiEnhanceConfig.forProfile(AiEnhanceProfile.AUTO_STUDIO).copy(masterIntensity = 0f)) }
    var maskGroups by remember { mutableStateOf<List<SuperMaskGroup>>(emptyList()) }
    var layerStack by remember {
        mutableStateOf(
            StudioLayerStack().addLayer(
                StudioLayerItem(type = StudioLayerType.DEVELOP_LIGHT, label = "Develop Base", parameterSummary = "Linear AgX")
            )
        )
    }
    var history by remember {
        mutableStateOf(CompressedHistoryStack().pushState("Original", json.encodeToString(HybridStudioRecipe())))
    }
    var copiedSyncRecipe by remember { mutableStateOf<HybridStudioRecipe?>(null) }

    var activeTab by remember { mutableStateOf(EditorToolTab.AI_ENHANCE) }
    var compareMode by remember { mutableStateOf(CompareMode.OFF) }
    var splitPosition by remember { mutableFloatStateOf(0.5f) }
    var showScopes by remember { mutableStateOf(false) }
    var showNodeGraph by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("Ready · Proxy ${proxyW}x${proxyH}") }

    var renderedBitmap by remember { mutableStateOf(originalProxyBitmap) }
    var scopeSnapshot by remember { mutableStateOf<StudioScopeSnapshot?>(null) }
    var isHoldingCompare by remember { mutableStateOf(false) }

    fun pushHistory(label: String, nextRecipe: HybridStudioRecipe) {
        recipe = nextRecipe
        history = history.pushState(label, json.encodeToString(nextRecipe))
    }

    LaunchedEffect(recipe, aiEnhanceConfig, maskGroups, layerStack) {
        val t0 = System.nanoTime()
        val (outBmp, scopes) = withContext(Dispatchers.Default) {
            var rgb = HybridStudioPixelEngine.renderRgbFloat(originalProxyRgb, proxyW, proxyH, recipe)
            if (maskGroups.isNotEmpty()) {
                rgb = SuperMaskEngine.applyMaskGroupsToRgbFloat(rgb, proxyW, proxyH, maskGroups)
            }
            if (aiEnhanceConfig.masterIntensity > 1e-3f) {
                rgb = AiEnhancePipeline.processRgbFloat(
                    rgbInput = rgb,
                    width = proxyW,
                    height = proxyH,
                    config = aiEnhanceConfig,
                    tileSizePx = tileSizePx
                ).outputRgb
            }
            val sc = StudioScopeAnalyzer.analyzeRgbFloat(rgb, proxyW, proxyH)
            floatRgbToBitmap(rgb, proxyW, proxyH) to sc
        }
        renderedBitmap = outBmp
        scopeSnapshot = scopes
        val dtMs = (System.nanoTime() - t0) / 1_000_000L
        statusBanner = "Rendered ${dtMs}ms · ${proxyW}x${proxyH} · Layers ${layerStack.layers.size} · Masks ${maskGroups.size}"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.ObsidianBg)
    ) {
        // 1. Locked Top Workstation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(StudioColors.SurfaceDark)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) { Text("← Back", color = StudioColors.TextPrimary) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(title.take(22), style = MaterialTheme.typography.titleMedium)
                Text(statusBanner, style = MaterialTheme.typography.labelSmall, color = StudioColors.FrostCyan)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = history.canUndo(),
                    onClick = {
                        history = history.undo()
                        val entry = history.entries.getOrNull(history.currentIndex)
                        if (entry != null && entry.snapshotJson.isNotBlank()) {
                            runCatching { recipe = json.decodeFromString(entry.snapshotJson) }
                        }
                    }
                ) { Text("Undo") }
                Button(
                    onClick = { showExportDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
                ) {
                    Text("Export")
                }
            }
        }

        // 2. Fixed-Height Zero-Jump Viewport (never shifts when switching tools!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.46f)
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onLongPress = { isHoldingCompare = true },
                        onPress = {
                            tryAwaitRelease()
                            isHoldingCompare = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val showingBefore = isHoldingCompare || compareMode == CompareMode.HOLD_BEFORE
            when {
                compareMode == CompareMode.SIDE_BY_SIDE -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Image(
                            bitmap = originalProxyBitmap.asImageBitmap(),
                            contentDescription = "Before original photo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        Image(
                            bitmap = renderedBitmap.asImageBitmap(),
                            contentDescription = "After edited photo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
                compareMode == CompareMode.SPLIT_CURTAIN -> {
                    val splitBitmap = remember(originalProxyBitmap, renderedBitmap, splitPosition) {
                        blendSplitCurtainBitmap(originalProxyBitmap, renderedBitmap, splitPosition)
                    }
                    Image(
                        bitmap = splitBitmap.asImageBitmap(),
                        contentDescription = "Split before and after preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    Image(
                        bitmap = (if (showingBefore) originalProxyBitmap else renderedBitmap).asImageBitmap(),
                        contentDescription = if (showingBefore) "Original before edit" else "Edited photo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Live Scopes Overlay (Histogram + Clipping)
            if (showScopes && scopeSnapshot != null) {
                LiveHistogramOverlay(
                    scopes = scopeSnapshot!!,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .width(148.dp)
                        .height(64.dp)
                )
            }

            // Viewport quick action pills (Before/After + Scopes)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = compareMode != CompareMode.OFF,
                    onClick = {
                        val nextIdx = (compareMode.ordinal + 1) % CompareMode.entries.size
                        compareMode = CompareMode.entries[nextIdx]
                    },
                    label = { Text(compareMode.label, style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = showScopes,
                    onClick = { showScopes = !showScopes },
                    label = { Text("Scopes", style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        if (compareMode == CompareMode.SPLIT_CURTAIN) {
            Slider(
                value = splitPosition,
                onValueChange = { splitPosition = it },
                valueRange = 0.05f..0.95f,
                modifier = Modifier.padding(horizontal = 16.dp).height(28.dp)
            )
        }

        // 3. Tool Category Strip
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(StudioColors.SurfaceDark)
                .padding(vertical = 6.dp),
            contentPadding = PaddingValues(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(EditorToolTab.entries) { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = { Text(tab.label) }
                )
            }
        }

        // 4. Precision Active Tool Deck (weight 0.54)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.54f)
                .background(StudioColors.ObsidianBg)
        ) {
            when (activeTab) {
                EditorToolTab.AI_ENHANCE -> AiEnhanceAndAutoPanel(
                    config = aiEnhanceConfig,
                    onUpdateConfig = { aiEnhanceConfig = it },
                    onAutoAll = {
                        pushHistory("Auto All", AutoDevelopAnalyzer.computeAutoAll(originalProxyRgb, proxyW, proxyH, recipe))
                    },
                    onAutoTone = {
                        pushHistory("Auto Tone", AutoDevelopAnalyzer.computeAutoTone(originalProxyRgb, proxyW, proxyH, recipe))
                    },
                    onAutoWb = {
                        pushHistory("Auto WB", AutoDevelopAnalyzer.computeAutoWhiteBalance(originalProxyRgb, proxyW, proxyH, recipe))
                    },
                    onAutoDehaze = {
                        pushHistory("Auto Dehaze", AutoDevelopAnalyzer.computeAutoDehaze(originalProxyRgb, proxyW, proxyH, recipe))
                    }
                )

                EditorToolTab.LIGHT -> LightDevelopPanel(
                    recipe = recipe,
                    onUpdate = { pushHistory("Light", it) }
                )

                EditorToolTab.COLOR -> ColorDevelopPanel(
                    recipe = recipe,
                    onUpdate = { pushHistory("Color", it) }
                )

                EditorToolTab.EFFECTS -> EffectsAndCreativePanel(
                    recipe = recipe,
                    onUpdate = { pushHistory("Effects", it) }
                )

                EditorToolTab.LOOKS -> LooksAndAdaptivePanel(
                    recipe = recipe,
                    onSelectLook = { id -> pushHistory("Look $id", recipe.copy(lookId = id)) },
                    onUpdateLookAmount = { amt -> recipe = recipe.copy(lookAmount = amt) },
                    onApplyAdaptive = { action ->
                        val (nextR, addedMasks) = AdaptivePresetAndAssistantEngine.buildAdaptivePreset(action, recipe)
                        pushHistory(action.displayName, nextR)
                        if (addedMasks.isNotEmpty()) maskGroups = maskGroups + addedMasks
                    }
                )

                EditorToolTab.MASKS -> SuperMaskPanel(
                    maskGroups = maskGroups,
                    onAddMask = { type, op ->
                        val newComp = MaskComponent(type = type, op = op)
                        if (op == MaskBooleanOp.ADD && maskGroups.isEmpty()) {
                            maskGroups = listOf(
                                SuperMaskGroup(
                                    name = type.displayName,
                                    components = listOf(newComp),
                                    adjustments = SuperMaskLocalAdjustments(exposureEv = 0.25f)
                                )
                            )
                        } else if (op == MaskBooleanOp.ADD) {
                            maskGroups = maskGroups + SuperMaskGroup(
                                name = "${type.displayName} #${maskGroups.size + 1}",
                                components = listOf(newComp),
                                adjustments = SuperMaskLocalAdjustments(exposureEv = 0.25f)
                            )
                        } else {
                            // Subtract / Intersect modifies the top active mask group
                            val top = maskGroups.last()
                            maskGroups = maskGroups.dropLast(1) + top.copy(components = top.components + newComp)
                        }
                    },
                    onUpdateGroup = { updated ->
                        maskGroups = maskGroups.map { if (it.id == updated.id) updated else it }
                    },
                    onDeleteGroup = { id -> maskGroups = maskGroups.filterNot { it.id == id } }
                )

                EditorToolTab.GEOMETRY -> GeometryAndOpticsPanel(
                    recipe = recipe,
                    onUpdate = { pushHistory("Geometry", it) }
                )

                EditorToolTab.LAYERS -> LayersAndHistoryPanel(
                    layerStack = layerStack,
                    history = history,
                    showNodeGraph = showNodeGraph,
                    hasCopiedSync = copiedSyncRecipe != null,
                    onToggleNodeGraph = { showNodeGraph = !showNodeGraph },
                    onMoveLayer = { from, to -> layerStack = layerStack.moveLayer(from, to) },
                    onToggleBypass = { id -> layerStack = layerStack.toggleBypass(id) },
                    onDuplicateLayer = { id -> layerStack = layerStack.duplicateLayer(id) },
                    onRemoveLayer = { id -> layerStack = layerStack.removeLayer(id) },
                    onCompressHistory = { history = history.compressToCurrent(json.encodeToString(recipe)) },
                    onCopyRecipe = { copiedSyncRecipe = recipe },
                    onResetAll = {
                        pushHistory("Reset All", HybridStudioRecipe())
                        maskGroups = emptyList()
                        aiEnhanceConfig = aiEnhanceConfig.copy(masterIntensity = 0f)
                    }
                )

                EditorToolTab.ASSISTANT -> LocalAiAssistantPanel(
                    onRunPrompt = { promptText ->
                        val plan = AdaptivePresetAndAssistantEngine.compileNaturalLanguageEdit(promptText, recipe)
                        pushHistory("Assistant: ${promptText.take(18)}", plan.updatedRecipe)
                        if (plan.addedMasks.isNotEmpty()) {
                            maskGroups = maskGroups + plan.addedMasks
                        }
                        plan.summary
                    }
                )
            }
        }
    }

    if (showExportDialog) {
        StudioProExportDialog(
            usedLocalAi = aiEnhanceConfig.masterIntensity > 0.01f || maskGroups.any { g -> g.components.any { it.type.isAiGenerated } },
            onDismiss = { showExportDialog = false },
            onConfirmExport = { opts ->
                showExportDialog = false
                scope.launch(Dispatchers.Default) {
                    val outBmp = renderFullResExportBitmap(sourceBitmap, recipe, maskGroups, aiEnhanceConfig, opts, tileSizePx)
                    withContext(Dispatchers.Main) {
                        onExportBitmap(outBmp, opts, title)
                    }
                }
            }
        )
    }
}

@Composable
private fun PrecisionBipolarSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float = 0f,
    formatValue: (Float) -> String = { String.format("%+.2f", it) },
    onValueChange: (Float) -> Unit
) {
    var showTypeDialog by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label slider" }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                formatValue(value),
                style = MaterialTheme.typography.labelMedium,
                color = StudioColors.FrostCyan,
                modifier = Modifier
                    .clickable { showTypeDialog = true }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }

    if (showTypeDialog) {
        var textInput by remember { mutableStateOf(String.format("%.2f", value)) }
        AlertDialog(
            onDismissRequest = { showTypeDialog = false },
            containerColor = StudioColors.SurfaceElevated,
            title = { Text("Exact Value: $label") },
            text = {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    singleLine = true,
                    label = { Text("${range.start} .. ${range.endInclusive}") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    textInput.toFloatOrNull()?.let { onValueChange(it.coerceIn(range.start, range.endInclusive)) }
                    showTypeDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onValueChange(defaultValue)
                    showTypeDialog = false
                }) { Text("Reset") }
            }
        )
    }
}

@Composable
private fun AiEnhanceAndAutoPanel(
    config: AiEnhanceConfig,
    onUpdateConfig: (AiEnhanceConfig) -> Unit,
    onAutoAll: () -> Unit,
    onAutoTone: () -> Unit,
    onAutoWb: () -> Unit,
    onAutoDehaze: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text("One-Tap Analytical Auto", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Button(onClick = onAutoAll) { Text("Auto All") } }
                item { OutlinedButton(onClick = onAutoTone) { Text("Auto Tone") } }
                item { OutlinedButton(onClick = onAutoWb) { Text("Auto WB") } }
                item { OutlinedButton(onClick = onAutoDehaze) { Text("Auto Dehaze") } }
            }
        }
        item {
            Text("Customizable AI Enhance Profiles", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AiEnhanceProfile.entries.filter { it != AiEnhanceProfile.CUSTOM }) { prof ->
                    FilterChip(
                        selected = config.profile == prof && config.masterIntensity > 0f,
                        onClick = { onUpdateConfig(AiEnhanceConfig.forProfile(prof)) },
                        label = { Text(prof.displayName) }
                    )
                }
            }
        }
        item {
            PrecisionBipolarSlider("AI Enhance Intensity", config.masterIntensity, 0f..1f, 0f, { "${(it * 100).roundToInt()}%" }) {
                onUpdateConfig(config.copy(masterIntensity = it, profile = AiEnhanceProfile.CUSTOM))
            }
            PrecisionBipolarSlider("AI Denoise Weight", config.aiDenoiseWeight, 0f..1f, 0.45f, { "${(it * 100).roundToInt()}%" }) {
                onUpdateConfig(config.copy(aiDenoiseWeight = it, profile = AiEnhanceProfile.CUSTOM))
            }
            PrecisionBipolarSlider("Low-Light Recovery", config.lowLightRecovery, 0f..1f, 0.35f, { "${(it * 100).roundToInt()}%" }) {
                onUpdateConfig(config.copy(lowLightRecovery = it, profile = AiEnhanceProfile.CUSTOM))
            }
            PrecisionBipolarSlider("Micro-Detail Boost", config.microDetailBoost, 0f..1f, 0.30f, { "${(it * 100).roundToInt()}%" }) {
                onUpdateConfig(config.copy(microDetailBoost = it, profile = AiEnhanceProfile.CUSTOM))
            }
            PrecisionBipolarSlider("Skin Pore Protection", config.skinTextureProtection, 0.5f..1f, 0.90f, { "${(it * 100).roundToInt()}%" }) {
                onUpdateConfig(config.copy(skinTextureProtection = it, profile = AiEnhanceProfile.CUSTOM))
            }
            PrecisionBipolarSlider("Tone & Sky Balance", config.toneAndSkyBalance, 0f..1f, 0.35f, { "${(it * 100).roundToInt()}%" }) {
                onUpdateConfig(config.copy(toneAndSkyBalance = it, profile = AiEnhanceProfile.CUSTOM))
            }
        }
    }
}

@Composable
private fun LightDevelopPanel(recipe: HybridStudioRecipe, onUpdate: (HybridStudioRecipe) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            PrecisionBipolarSlider("Exposure (EV)", recipe.base.exposureEv, -4f..4f, 0f) {
                onUpdate(recipe.copy(base = recipe.base.copy(exposureEv = it)))
            }
            PrecisionBipolarSlider("Contrast (AgX)", recipe.base.agxContrast, 0.6f..1.5f, 1.0f, { String.format("%.2f", it) }) {
                onUpdate(recipe.copy(base = recipe.base.copy(agxContrast = it)))
            }
            PrecisionBipolarSlider("Highlights (Halo-Free)", recipe.base.highlightsTrim, -1f..1f, 0f) {
                onUpdate(recipe.copy(base = recipe.base.copy(highlightsTrim = it)))
            }
            PrecisionBipolarSlider("Shadows (Halo-Free)", recipe.base.shadowsLift, -1f..1f, 0f) {
                onUpdate(recipe.copy(base = recipe.base.copy(shadowsLift = it)))
            }
            PrecisionBipolarSlider("Whites", recipe.whites, -1f..1f, 0f) {
                onUpdate(recipe.copy(whites = it))
            }
            PrecisionBipolarSlider("Blacks", recipe.blacks, -1f..1f, 0f) {
                onUpdate(recipe.copy(blacks = it))
            }
        }
    }
}

@Composable
private fun ColorDevelopPanel(recipe: HybridStudioRecipe, onUpdate: (HybridStudioRecipe) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            PrecisionBipolarSlider(
                "Temperature (K)",
                recipe.base.whiteBalanceKelvin.toFloat(),
                2500f..10000f,
                6500f,
                { "${it.roundToInt()} K" }
            ) {
                onUpdate(recipe.copy(base = recipe.base.copy(whiteBalanceKelvin = it.roundToInt())))
            }
            PrecisionBipolarSlider("Tint", recipe.base.whiteBalanceTint, -1f..1f, 0f) {
                onUpdate(recipe.copy(base = recipe.base.copy(whiteBalanceTint = it)))
            }
            PrecisionBipolarSlider("Vibrance (Skin-Safe)", recipe.vibrance, -1f..1f, 0f) {
                onUpdate(recipe.copy(vibrance = it))
            }
            PrecisionBipolarSlider("Saturation", recipe.saturation, -1f..1f, 0f) {
                onUpdate(recipe.copy(saturation = it))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("1-Tap Black & White (8-Band Mix)", style = MaterialTheme.typography.titleMedium)
                Switch(
                    checked = recipe.bwMix.enabled,
                    onCheckedChange = { onUpdate(recipe.copy(bwMix = recipe.bwMix.copy(enabled = it))) }
                )
            }
            PrecisionBipolarSlider("Shadows Wheel (Cool <-> Warm)", recipe.colorGrading.shadows.bShift, -0.15f..0.15f, 0f) {
                onUpdate(recipe.copy(colorGrading = recipe.colorGrading.copy(shadows = recipe.colorGrading.shadows.copy(bShift = it))))
            }
            PrecisionBipolarSlider("Highlights Wheel (Cool <-> Warm)", recipe.colorGrading.highlights.bShift, -0.15f..0.15f, 0f) {
                onUpdate(recipe.copy(colorGrading = recipe.colorGrading.copy(highlights = recipe.colorGrading.highlights.copy(bShift = it))))
            }
            PrecisionBipolarSlider("Global Grading Shift", recipe.colorGrading.global.aShift, -0.12f..0.12f, 0f) {
                onUpdate(recipe.copy(colorGrading = recipe.colorGrading.copy(global = recipe.colorGrading.global.copy(aShift = it))))
            }
        }
    }
}

@Composable
private fun EffectsAndCreativePanel(recipe: HybridStudioRecipe, onUpdate: (HybridStudioRecipe) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text("Lightroom Effects & M3 Optical Lens DNA", style = MaterialTheme.typography.titleMedium)
            PrecisionBipolarSlider("Texture", recipe.texture, -1f..1f, 0f) { onUpdate(recipe.copy(texture = it)) }
            PrecisionBipolarSlider("Clarity", recipe.clarity, -1f..1f, 0f) { onUpdate(recipe.copy(clarity = it)) }
            PrecisionBipolarSlider("Dehaze (Koschmieder / DCP)", recipe.base.dehazeBeta, 0f..2f, 0f) {
                onUpdate(recipe.copy(base = recipe.base.copy(dehazeBeta = it)))
            }
            PrecisionBipolarSlider("Post-Crop Vignette", recipe.postCropVignette.amount, -1f..1f, 0f) {
                onUpdate(recipe.copy(postCropVignette = recipe.postCropVignette.copy(amount = it)))
            }
            PrecisionBipolarSlider("Film Grain", recipe.grain.amount, 0f..1f, 0f) {
                onUpdate(recipe.copy(grain = recipe.grain.copy(amount = it)))
            }
            Text("Optical Lens Blur DNA", style = MaterialTheme.typography.labelMedium, color = StudioColors.FrostCyan)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(RecipeLensDna.entries) { dna ->
                    FilterChip(
                        selected = recipe.base.lensDna == dna,
                        onClick = { onUpdate(recipe.copy(base = recipe.base.copy(lensDna = dna, maxBokehRadiusPx = if (dna == RecipeLensDna.NONE) 0f else 14f))) },
                        label = { Text(dna.displayName) }
                    )
                }
            }
            PrecisionBipolarSlider("Portrait Key Light (3D Relight)", recipe.base.keyLightIntensity, 0f..2f, 0f) {
                onUpdate(recipe.copy(base = recipe.base.copy(relightEnabled = it > 0.01f, keyLightIntensity = it)))
            }
            Text("Snapseed Creative Suite", style = MaterialTheme.typography.titleMedium)
            PrecisionBipolarSlider("Ambiance", recipe.creative.ambiance, -1f..1f, 0f) {
                onUpdate(recipe.copy(creative = recipe.creative.copy(ambiance = it)))
            }
            PrecisionBipolarSlider("HDR Scape", recipe.creative.hdrScape, 0f..1f, 0f) {
                onUpdate(recipe.copy(creative = recipe.creative.copy(hdrScape = it)))
            }
            PrecisionBipolarSlider("Drama", recipe.creative.drama, 0f..1f, 0f) {
                onUpdate(recipe.copy(creative = recipe.creative.copy(drama = it)))
            }
            PrecisionBipolarSlider("Glamour Glow", recipe.creative.glamourGlow, 0f..1f, 0f) {
                onUpdate(recipe.copy(creative = recipe.creative.copy(glamourGlow = it)))
            }
            PrecisionBipolarSlider("Vintage Print", recipe.creative.vintageStrength, 0f..1f, 0f) {
                onUpdate(recipe.copy(creative = recipe.creative.copy(vintageStrength = it)))
            }
            PrecisionBipolarSlider("Gallery Frame Border", recipe.creative.borderWidthFraction, 0f..0.10f, 0f, { "${(it * 100).roundToInt()}%" }) {
                onUpdate(recipe.copy(creative = recipe.creative.copy(borderWidthFraction = it)))
            }
        }
    }
}

@Composable
private fun LooksAndAdaptivePanel(
    recipe: HybridStudioRecipe,
    onSelectLook: (String?) -> Unit,
    onUpdateLookAmount: (Float) -> Unit,
    onApplyAdaptive: (AdaptiveQuickAction) -> Unit
) {
    var selectedFamily by remember { mutableStateOf(LookFamily.SLIDE_CHROME) }
    val looks = remember(selectedFamily) { StudioLooksCatalog.ALL_LOOKS.filter { it.family == selectedFamily } }

    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Adaptive AI Presets (Mask-Bound)", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AdaptiveQuickAction.entries) { action ->
                    OutlinedButton(onClick = { onApplyAdaptive(action) }) { Text(action.displayName) }
                }
            }
        }
        item {
            PrecisionBipolarSlider(
                "Look Strength (0% - 200%)",
                recipe.lookAmount,
                0f..2f,
                1f,
                { "${(it * 100).roundToInt()}%" },
                onUpdateLookAmount
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LookFamily.entries) { fam ->
                    FilterChip(
                        selected = selectedFamily == fam,
                        onClick = { selectedFamily = fam },
                        label = { Text(fam.displayName) }
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = recipe.lookId == null, onClick = { onSelectLook(null) }, label = { Text("None") })
                }
                items(looks, key = { it.id }) { look ->
                    FilterChip(
                        selected = recipe.lookId == look.id,
                        onClick = { onSelectLook(look.id) },
                        label = { Text(look.name) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SuperMaskPanel(
    maskGroups: List<SuperMaskGroup>,
    onAddMask: (MaskComponentType, MaskBooleanOp) -> Unit,
    onUpdateGroup: (SuperMaskGroup) -> Unit,
    onDeleteGroup: (String) -> Unit
) {
    var pendingOp by remember { mutableStateOf(MaskBooleanOp.ADD) }

    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MaskBooleanOp.entries.forEach { op ->
                    FilterChip(selected = pendingOp == op, onClick = { pendingOp = op }, label = { Text(op.label) })
                }
            }
            Spacer(Modifier.height(4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(MaskComponentType.entries) { mType ->
                    OutlinedButton(onClick = { onAddMask(mType, pendingOp) }) {
                        Text(mType.displayName)
                    }
                }
            }
        }

        items(maskGroups, key = { it.id }) { group ->
            Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard), shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${group.name} (${group.components.size} ops)", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { onUpdateGroup(group.copy(inverted = !group.inverted)) }) {
                                Text(if (group.inverted) "Inverted" else "Invert")
                            }
                            TextButton(onClick = { onDeleteGroup(group.id) }) { Text("Delete") }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MaskOverlayPalette.entries) { pal ->
                            FilterChip(
                                selected = group.overlayPalette == pal,
                                onClick = { onUpdateGroup(group.copy(overlayPalette = pal)) },
                                label = { Text(pal.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    PrecisionBipolarSlider("Local Exposure", group.adjustments.exposureEv, -3f..3f, 0f) {
                        onUpdateGroup(group.copy(adjustments = group.adjustments.copy(exposureEv = it)))
                    }
                    PrecisionBipolarSlider("Local Temp", group.adjustments.tempShift, -1f..1f, 0f) {
                        onUpdateGroup(group.copy(adjustments = group.adjustments.copy(tempShift = it)))
                    }
                    PrecisionBipolarSlider("Local Dehaze", group.adjustments.dehaze, -1f..1f, 0f) {
                        onUpdateGroup(group.copy(adjustments = group.adjustments.copy(dehaze = it)))
                    }
                }
            }
        }
    }
}

@Composable
private fun GeometryAndOpticsPanel(recipe: HybridStudioRecipe, onUpdate: (HybridStudioRecipe) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Social & Aspect Crop Presets", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SocialCropPreset.entries) { preset ->
                    FilterChip(
                        selected = recipe.geometry.cropPreset == preset,
                        onClick = { onUpdate(recipe.copy(geometry = recipe.geometry.copy(cropPreset = preset))) },
                        label = { Text(preset.label) }
                    )
                }
            }
            Text("Upright Perspective", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(UprightMode.entries) { mode ->
                    FilterChip(
                        selected = recipe.geometry.uprightMode == mode,
                        onClick = { onUpdate(recipe.copy(geometry = recipe.geometry.copy(uprightMode = mode))) },
                        label = { Text(mode.displayName) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    onUpdate(recipe.copy(geometry = recipe.geometry.copy(flipHorizontal = !recipe.geometry.flipHorizontal)))
                }) { Text("Flip Horizontal") }
                OutlinedButton(onClick = {
                    onUpdate(recipe.copy(geometry = recipe.geometry.copy(flipVertical = !recipe.geometry.flipVertical)))
                }) { Text("Flip Vertical") }
            }
            PrecisionBipolarSlider("Straighten (deg)", recipe.geometry.rotateFineDeg, -45f..45f, 0f) {
                onUpdate(recipe.copy(geometry = recipe.geometry.copy(rotateFineDeg = it)))
            }
            PrecisionBipolarSlider("Lateral CA Defringe", recipe.optics.lateralCaDefringe, 0f..1f, 0f) {
                onUpdate(recipe.copy(optics = recipe.optics.copy(lateralCaDefringe = it)))
            }
        }
    }
}

@Composable
private fun LayersAndHistoryPanel(
    layerStack: StudioLayerStack,
    history: CompressedHistoryStack,
    showNodeGraph: Boolean,
    hasCopiedSync: Boolean,
    onToggleNodeGraph: () -> Unit,
    onMoveLayer: (Int, Int) -> Unit,
    onToggleBypass: (String) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onRemoveLayer: (String) -> Unit,
    onCompressHistory: () -> Unit,
    onCopyRecipe: () -> Unit,
    onResetAll: () -> Unit
) {
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = showNodeGraph, onClick = onToggleNodeGraph, label = { Text("Node Graph (RO)") })
                OutlinedButton(onClick = onCopyRecipe) { Text(if (hasCopiedSync) "Copied" else "Copy Recipe") }
                OutlinedButton(onClick = onCompressHistory) { Text("Compress (${history.entries.size})") }
                TextButton(onClick = onResetAll) { Text("Reset") }
            }
        }

        if (showNodeGraph) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceElevated)) {
                    Text(
                        "Read-Only Pipeline Inspector:\nLinear RAW/Proxy -> N4 Dehaze -> M4 Material -> Super-Masks -> M3 Optics/Relight -> N5 AgX -> 88 Film Looks -> AI Enhance",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.FrostCyan
                    )
                }
            }
        }

        itemsIndexed(layerStack.layers, key = { _, l -> l.id }) { idx, layer ->
            Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard), shape = RoundedCornerShape(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${idx + 1}. ${layer.label}", style = MaterialTheme.typography.titleMedium)
                        Text(layer.parameterSummary.ifBlank { layer.type.displayName }, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (idx > 0) TextButton(onClick = { onMoveLayer(idx, idx - 1) }) { Text("↑") }
                        if (idx < layerStack.layers.lastIndex) TextButton(onClick = { onMoveLayer(idx, idx + 1) }) { Text("↓") }
                        TextButton(onClick = { onToggleBypass(layer.id) }) { Text(if (layer.enabled) "On" else "Off") }
                        TextButton(onClick = { onDuplicateLayer(layer.id) }) { Text("Dup") }
                        if (layerStack.layers.size > 1) TextButton(onClick = { onRemoveLayer(layer.id) }) { Text("✕") }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceDark)) {
                Text(
                    "0. Original (Immutable Base Layer)",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun LocalAiAssistantPanel(
    onRunPrompt: (String) -> String
) {
    var prompt by remember { mutableStateOf("") }
    var lastSummary by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Local Executable AI Assistant (100% On-Device)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("e.g. warm golden sunset, lift shadows, pop sky, add slight film grain") },
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (prompt.isNotBlank()) {
                        lastSummary = onRunPrompt(prompt)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
            ) {
                Text("Apply Edit Delta")
            }
            OutlinedButton(onClick = {
                val quick = "warm sunset, pop sky, crisp clarity, subtle grain"
                prompt = quick
                lastSummary = onRunPrompt(quick)
            }) { Text("Try Sunset") }
        }
        if (!lastSummary.isNullOrBlank()) {
            Text("Applied: $lastSummary", style = MaterialTheme.typography.labelMedium, color = StudioColors.EmeraldOk)
        }
    }
}

@Composable
private fun LiveHistogramOverlay(scopes: StudioScopeSnapshot, modifier: Modifier = Modifier) {
    ComposeCanvas(
        modifier = modifier.background(Color(0xBB07090F), RoundedCornerShape(8.dp)).padding(4.dp)
    ) {
        val maxVal = scopes.lumaBins.maxOrNull()?.coerceAtLeast(1) ?: 1
        val stepX = size.width / 256f
        for (i in 0 until 256 step 2) {
            val h = (scopes.lumaBins[i].toFloat() / maxVal) * size.height
            drawLine(
                color = Color(0xCCFFFFFF),
                start = Offset(i * stepX, size.height),
                end = Offset(i * stepX, size.height - h),
                strokeWidth = stepX * 1.8f
            )
        }
    }
}

@Composable
private fun StudioProExportDialog(
    usedLocalAi: Boolean,
    onDismiss: () -> Unit,
    onConfirmExport: (StudioProExportOptions) -> Unit
) {
    var opts by remember {
        mutableStateOf(
            StudioProExportOptions(
                provenanceType = if (usedLocalAi) ProcessingProvenanceType.AI_ENHANCED else ProcessingProvenanceType.COMPUTATIONAL
            )
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.SurfaceElevated,
        title = { Text("Export Studio") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(StudioExportFormat.entries) { fmt ->
                            FilterChip(
                                selected = opts.format == fmt,
                                onClick = { opts = opts.copy(format = fmt) },
                                label = { Text(fmt.label) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(StudioColorSpaceTarget.entries) { cs ->
                            FilterChip(
                                selected = opts.colorSpace == cs,
                                onClick = { opts = opts.copy(colorSpace = cs) },
                                label = { Text(cs.label) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(0 to "Full", 4096 to "4096px", 2048 to "2048px")) { (px, lbl) ->
                            FilterChip(
                                selected = opts.maxLongEdgePx == px,
                                onClick = { opts = opts.copy(maxLongEdgePx = px) },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(OutputSharpeningMode.entries) { sh ->
                            FilterChip(
                                selected = opts.outputSharpening == sh,
                                onClick = { opts = opts.copy(outputSharpening = sh) },
                                label = { Text(sh.label) }
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Strip GPS Location")
                        Switch(checked = opts.stripGpsLocation, onCheckedChange = { opts = opts.copy(stripGpsLocation = it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Watermark Overlay")
                        Switch(checked = opts.watermarkEnabled, onCheckedChange = { opts = opts.copy(watermarkEnabled = it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Provenance Tag (${opts.provenanceType.name})")
                        Switch(checked = opts.includeProvenanceTag, onCheckedChange = { opts = opts.copy(includeProvenanceTag = it) })
                    }
                    Text(
                        "Note: Social platforms typically strip EXIF/XMP metadata on upload.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.TextMuted
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmExport(opts) },
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
            ) { Text("Save to Gallery") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun floatRgbToBitmap(rgb: FloatArray, w: Int, h: Int): Bitmap {
    val pixels = IntArray(w * h)
    for (i in pixels.indices) {
        val r = (rgb[i * 3].coerceIn(0f, 1f) * 255f).toInt()
        val g = (rgb[i * 3 + 1].coerceIn(0f, 1f) * 255f).toInt()
        val b = (rgb[i * 3 + 2].coerceIn(0f, 1f) * 255f).toInt()
        pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

private fun blendSplitCurtainBitmap(before: Bitmap, after: Bitmap, splitFraction: Float): Bitmap {
    val w = after.width
    val h = after.height
    val out = after.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    val splitX = (w * splitFraction).toInt().coerceIn(1, w - 1)
    val srcRect = android.graphics.Rect(0, 0, splitX, h)
    canvas.drawBitmap(before, srcRect, srcRect, null)
    val linePaint = Paint().apply {
        color = android.graphics.Color.WHITE
        strokeWidth = 3f
    }
    canvas.drawLine(splitX.toFloat(), 0f, splitX.toFloat(), h.toFloat(), linePaint)
    return out
}

private fun renderFullResExportBitmap(
    source: Bitmap,
    recipe: HybridStudioRecipe,
    masks: List<SuperMaskGroup>,
    aiConfig: AiEnhanceConfig,
    opts: StudioProExportOptions,
    tileSizePx: Int
): Bitmap {
    val (targetW, targetH) = opts.computeOutputDimensions(source.width, source.height)
    val workingBmp = if (targetW != source.width || targetH != source.height) {
        Bitmap.createScaledBitmap(source, targetW, targetH, true)
    } else {
        source
    }
    val pixels = IntArray(targetW * targetH)
    workingBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
    val rgb = FloatArray(targetW * targetH * 3)
    for (i in pixels.indices) {
        val c = pixels[i]
        rgb[i * 3] = ((c shr 16) and 0xFF) / 255f
        rgb[i * 3 + 1] = ((c shr 8) and 0xFF) / 255f
        rgb[i * 3 + 2] = (c and 0xFF) / 255f
    }
    var outRgb = HybridStudioPixelEngine.renderRgbFloat(rgb, targetW, targetH, recipe)
    if (masks.isNotEmpty()) {
        outRgb = SuperMaskEngine.applyMaskGroupsToRgbFloat(outRgb, targetW, targetH, masks)
    }
    if (aiConfig.masterIntensity > 1e-3f) {
        outRgb = AiEnhancePipeline.processRgbFloat(outRgb, targetW, targetH, aiConfig, tileSizePx).outputRgb
    }
    val outBmp = floatRgbToBitmap(outRgb, targetW, targetH)
    if (opts.watermarkEnabled && opts.watermarkText.isNotBlank()) {
        val canvas = Canvas(outBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((opts.watermarkOpacity * 255).toInt(), 255, 255, 255)
            textSize = (minOf(targetW, targetH) * 0.035f).coerceAtLeast(18f)
        }
        val tw = paint.measureText(opts.watermarkText)
        val margin = minOf(targetW, targetH) * 0.03f
        canvas.drawText(opts.watermarkText, targetW - tw - margin, targetH - margin, paint)
    }
    return outBmp
}
