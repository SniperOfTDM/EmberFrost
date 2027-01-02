package com.sniperoftdm.emberfrost.storage.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HybridDevelopAndSuperMaskTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun layerStack_historyCompression_andSnapshots_workEndToEnd() {
        var stack = StudioLayerStack()
            .addLayer(StudioLayerItem(id = "l1", type = StudioLayerType.DEVELOP_LIGHT, parameterSummary = "EV +0.4"))
            .addLayer(StudioLayerItem(id = "l2", type = StudioLayerType.FILM_LOOK, parameterSummary = "Alpen Chrome"))
            .duplicateLayer("l1")

        assertEquals(3, stack.layers.size)
        assertEquals("Light #2", stack.layers[1].label)

        stack = stack.moveLayer(0, 2).toggleBypass("l2")
        assertEquals("l1", stack.layers[2].id)
        assertFalse(stack.layers.first { it.id == "l2" }.enabled)

        var history = CompressedHistoryStack(maxSteps = 20, keyframeInterval = 5)
        for (i in 0 until 25) {
            history = history.pushState("Edit $i", "{\"step\":$i}", mapOf("step" to "$i"))
        }
        assertEquals(20, history.entries.size)
        assertTrue(history.entries.first().isKeyframe)
        assertTrue(history.canUndo())
        history = history.undo().compressToCurrent("{\"step\":23}")
        assertEquals(2, history.entries.size)

        val snapStore = SnapshotStore(tempFolder.newFile("snapshots.json"))
        val snap = snapStore.saveSnapshot("Warm Print", "{\"exposure\":0.5}")
        assertEquals(1, snapStore.loadAll().size)
        snapStore.deleteSnapshot(snap.id)
        assertTrue(snapStore.loadAll().isEmpty())
    }

    @Test
    fun looksCatalog_has88OriginalLooks_andPixelEngineRendersAllFeaturesCleanly() {
        assertEquals(88, StudioLooksCatalog.ALL_LOOKS.size)
        assertEquals(8, LookFamily.entries.size)

        val w = 48
        val h = 36
        val src = FloatArray(w * h * 3) { idx ->
            when (idx % 3) {
                0 -> 0.55f
                1 -> 0.35f
                else -> 0.25f
            }
        }

        val autoRecipe = AutoDevelopAnalyzer.computeAutoAll(src, w, h, HybridStudioRecipe())
        val styled = autoRecipe.copy(
            lookId = StudioLooksCatalog.ALL_LOOKS.first().id,
            lookAmount = 1.4f, // 140% Look Amount
            pointColors = listOf(PointColorTarget(id = "pc1", targetHueDeg = 15f, satShift = 0.25f)),
            colorGrading = FourWayColorGrading(
                shadows = ColorWheelShift(bShift = -0.04f),
                highlights = ColorWheelShift(bShift = 0.04f)
            ),
            creative = SnapseedCreativeParams(
                ambiance = 0.25f,
                hdrScape = 0.20f,
                vintageStrength = 0.15f,
                borderWidthFraction = 0.04f
            ),
            postCropVignette = PostCropVignetteParams(amount = -0.35f),
            grain = FilmGrainParams(amount = 0.20f)
        )

        val rendered = HybridStudioPixelEngine.renderRgbFloat(src, w, h, styled)
        assertEquals(src.size, rendered.size)
        assertTrue(rendered.all { it in 0f..1f && !it.isNaN() })

        // Verify selective sync copies only requested groups
        val target = HybridStudioRecipe().applySelectiveSync(
            source = styled,
            mask = EditSyncMask(light = true, color = false, effects = false, lookPreset = true)
        )
        assertEquals(styled.lookId, target.lookId)
        assertEquals(styled.base.exposureEv, target.base.exposureEv, 1e-4f)
        assertEquals(0, target.pointColors.size)

        // Verify monochrome 8-band mix produces neutral R==G==B
        val monoOut = HybridStudioPixelEngine.renderRgbFloat(
            src, w, h, HybridStudioRecipe(bwMix = BlackAndWhiteMix(enabled = true))
        )
        assertEquals(monoOut[0], monoOut[1], 1e-5f)
        assertEquals(monoOut[1], monoOut[2], 1e-5f)
    }

    @Test
    fun superMaskBooleanCompositing_andLocalAiAssistantCompiler_workAccurately() {
        val w = 40
        val h = 40
        val img = FloatArray(w * h * 3) { 0.35f }

        val radialAdd = MaskComponent(
            type = MaskComponentType.RADIAL_SPOTLIGHT,
            op = MaskBooleanOp.ADD,
            centerX = 0.5f,
            centerY = 0.5f,
            radiusX = 0.45f,
            radiusY = 0.45f,
            feather = 0.1f
        )
        val innerSubtract = MaskComponent(
            type = MaskComponentType.RADIAL_SPOTLIGHT,
            op = MaskBooleanOp.SUBTRACT,
            centerX = 0.5f,
            centerY = 0.5f,
            radiusX = 0.15f,
            radiusY = 0.15f,
            feather = 0.05f
        )
        val donutGroup = SuperMaskGroup(
            name = "Spotlight Ring",
            refineWithGuidedFilter = false,
            components = listOf(radialAdd, innerSubtract),
            adjustments = SuperMaskLocalAdjustments(exposureEv = 1.0f)
        )

        val matte = SuperMaskEngine.rasterizeMaskGroup(donutGroup, img, w, h)
        val centerAlpha = matte[(h / 2) * w + (w / 2)]
        val ringAlpha = matte[(h / 2) * w + (w / 2 + 10)]
        val cornerAlpha = matte[0]
        assertTrue("Center should be subtracted (<0.2), got $centerAlpha", centerAlpha < 0.2f)
        assertTrue("Ring should be active (>0.7), got $ringAlpha", ringAlpha > 0.7f)
        assertTrue("Corner should be outside (<0.1), got $cornerAlpha", cornerAlpha < 0.1f)

        val graded = SuperMaskEngine.applyMaskGroupsToRgbFloat(img, w, h, listOf(donutGroup))
        val ringLuma = graded[((h / 2) * w + (w / 2 + 10)) * 3]
        val cornerLuma = graded[0]
        assertTrue("Ring should brighten relative to corner", ringLuma > cornerLuma + 0.15f)

        // Executable Local AI Assistant natural language prompt -> EditRecipe + Masks
        val plan = AdaptivePresetAndAssistantEngine.compileNaturalLanguageEdit(
            "warm golden sunset, lift shadows, pop sky, add slight film grain",
            HybridStudioRecipe()
        )
        assertTrue(plan.updatedRecipe.base.whiteBalanceKelvin > 6500)
        assertTrue(plan.updatedRecipe.base.shadowsLift > 0f)
        assertTrue(plan.updatedRecipe.grain.amount > 0f)
        assertTrue(plan.addedMasks.any { it.name.contains("Sky") })
    }
}
