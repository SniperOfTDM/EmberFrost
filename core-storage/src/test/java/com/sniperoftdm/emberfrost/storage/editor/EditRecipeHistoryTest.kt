package com.sniperoftdm.emberfrost.storage.editor

import com.sniperoftdm.emberfrost.gl.OpticalLensProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditRecipeHistoryTest {

    @Rule
    @JvmField
    val tmpFolder = TemporaryFolder()

    @Test
    fun editRecipe_sanitizesOutOfRangeValuesAndMapsToGlParams() {
        val wild = EditRecipe(
            exposureEv = 99f,
            structureMicroContrast = 5.0f,
            skinTexturePreserve = 0.1f,
            dehazeBeta = 10f,
            softwareGlareSuppression = -3f,
            lensDna = RecipeLensDna.ANAMORPHIC_18X,
            maxBokehRadiusPx = 22f,
            halationEnabled = true,
            halationStrength = 0.6f,
            relightEnabled = true,
            keyLightIntensity = 1.2f,
            rimLightIntensity = 0.8f,
            filmGrainEnabled = true,
            filmGrainSigma = 0.04f
        ).sanitized()

        assertEquals(4.0f, wild.exposureEv, 1e-4f)
        assertEquals(EditRecipe.MAX_SAFE_MICRO_CONTRAST, wild.structureMicroContrast, 1e-4f)
        assertEquals(0.75f, wild.skinTexturePreserve, 1e-4f)
        assertEquals(2.0f, wild.dehazeBeta, 1e-4f)
        assertEquals(0.0f, wild.softwareGlareSuppression, 1e-4f)

        val vg = wild.toVirtualGlassParams()
        assertEquals(OpticalLensProfile.ANAMORPHIC_18X, vg.lensProfile)
        assertEquals(22f, vg.maxBokehRadiusPx, 1e-4f)
        assertEquals(0.6f, vg.halationStrength, 1e-4f)
        assertEquals(1.2f, vg.keyIntensity, 1e-4f)
        assertEquals(0.8f, vg.rimIntensity, 1e-4f)

        val dsp = wild.toMaterialDspParams()
        assertEquals(0.04f, dsp.grainStrength, 1e-4f)

        // When lensDna == NONE, bokeh radius is strictly zeroed in GL params
        val nativeLens = wild.copy(lensDna = RecipeLensDna.NONE, halationEnabled = false, relightEnabled = false)
        val vgOff = nativeLens.toVirtualGlassParams()
        assertEquals(0.0f, vgOff.maxBokehRadiusPx, 1e-4f)
        assertEquals(0.0f, vgOff.halationStrength, 1e-4f)
        assertEquals(0.0f, vgOff.keyIntensity, 1e-4f)
    }

    @Test
    fun editRecipeHistory_supportsUndoRedoBranchingAndSelectivePaste() {
        val history = EditRecipeHistory()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertFalse(history.current.isModifiedFromDefault())

        history.commit(history.current.copy(exposureEv = 0.7f), "Exposure +0.7 EV")
        history.commit(history.current.copy(lutAssetId = "l1_ember_frost", lutStrength = 0.85f), "Apply Ember & Frost")
        assertTrue(history.canUndo)
        assertEquals(3, history.historyCount)

        history.undo()
        assertEquals(0.7f, history.current.exposureEv, 1e-4f)
        assertEquals(null, history.current.lutAssetId)
        assertTrue(history.canRedo)

        // Branching edit discards previous redo step
        history.commit(history.current.copy(dehazeBeta = 0.9f, softwareGlareSuppression = 0.5f), "Dehaze & Glare")
        assertFalse(history.canRedo)
        assertEquals(3, history.historyCount)

        // Selective paste only Look DNA + Virtual Glass from a template recipe
        val template = EditRecipe(
            exposureEv = -2.0f,
            lutAssetId = "l2_night_city",
            lutStrength = 0.9f,
            lensDna = RecipeLensDna.HELIOS_44_2_SWIRL,
            maxBokehRadiusPx = 18f,
            dehazeBeta = 0.0f
        )
        EditRecipeClipboard.copy(template)
        val pasted = history.applySelectivePaste(
            source = EditRecipeClipboard.peek()!!,
            categories = setOf(RecipeCategory.LOOK_DNA, RecipeCategory.VIRTUAL_GLASS)
        )
        // Tone & Atmosphere untouched; Look DNA & Virtual Glass updated
        assertEquals(0.7f, pasted.exposureEv, 1e-4f)
        assertEquals(0.9f, pasted.dehazeBeta, 1e-4f)
        assertEquals("l2_night_city", pasted.lutAssetId)
        assertEquals(RecipeLensDna.HELIOS_44_2_SWIRL, pasted.lensDna)
        assertEquals(18f, pasted.maxBokehRadiusPx, 1e-4f)

        EditRecipeClipboard.clear()
    }

    @Test
    fun scenePacketRecipeStore_persistsAndReloadsAtomically() {
        val dir = tmpFolder.newFolder("scene_demo01")
        assertEquals(EditRecipe.DEFAULT, ScenePacketRecipeStore.loadOrDefault(dir))

        val recipe = EditRecipe(
            exposureEv = 1.15f,
            gndEnabled = true,
            gndSkyTrimEv = -2.0f,
            lutAssetId = "l1_ember_frost",
            lutStrength = 0.75f,
            lensDna = RecipeLensDna.NOCTILUX_50_F12,
            maxBokehRadiusPx = 16f,
            softwareGlareSuppression = 0.65f
        )
        ScenePacketRecipeStore.saveAtomic(dir, recipe)
        val reloaded = ScenePacketRecipeStore.loadOrDefault(dir)
        assertEquals(recipe.sanitized(), reloaded)
        assertNotNull(reloaded.canonicalJson())
        assertTrue(reloaded.canonicalJson().contains("l1_ember_frost"))
    }
}
