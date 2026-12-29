package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.storage.editor.EditRecipe
import com.sniperoftdm.emberfrost.storage.editor.RecipeLensDna
import com.sniperoftdm.emberfrost.storage.packet.DecodedSemanticMasks
import org.junit.Assert.assertEquals
import org.junit.Test

class TiledDarkroomStageHandlersTest {

    @Test
    fun expandRgb16fToRgba16f_insertsHalfFloatOneAlpha() {
        val rgb = shortArrayOf(0x3C00, 0x3800, 0x3400, 0x0000, 0x4000, 0x4200)
        val rgba = TiledDarkroomStageHandlers.expandRgb16fToRgba16f(rgb, width = 2, height = 1)
        assertEquals(8, rgba.size)
        assertEquals(0x3C00.toShort(), rgba[0])
        assertEquals(0x3800.toShort(), rgba[1])
        assertEquals(0x3400.toShort(), rgba[2])
        assertEquals(0x3C00.toShort(), rgba[3]) // alpha = 1.0h
        assertEquals(0x3C00.toShort(), rgba[7]) // alpha = 1.0h
    }

    @Test
    fun packMasksForGl_mapsFiveChannelsIntoRgba8AndR8() {
        val masks = DecodedSemanticMasks(
            width = 2,
            height = 1,
            sky = floatArrayOf(1.0f, 0.0f),
            water = floatArrayOf(0.5f, 1.0f),
            skin = floatArrayOf(0.0f, 0.5f),
            foliage = floatArrayOf(1.0f, 0.25f),
            structure = floatArrayOf(0.0f, 1.0f)
        )
        val (maskA, maskB) = TiledDarkroomStageHandlers.packMasksForGl(masks)
        assertEquals(8, maskA.size)
        assertEquals(2, maskB.size)
        assertEquals(255, maskA[0].toInt() and 0xFF) // pixel 0 sky
        assertEquals(128, maskA[1].toInt() and 0xFF) // pixel 0 water
        assertEquals(0, maskA[2].toInt() and 0xFF)   // pixel 0 skin
        assertEquals(255, maskA[3].toInt() and 0xFF) // pixel 0 foliage
        assertEquals(0, maskB[0].toInt() and 0xFF)   // pixel 0 structure
        assertEquals(255, maskB[1].toInt() and 0xFF) // pixel 1 structure
    }

    @Test
    fun buildRenderConfig_mapsRecipeAndLoadedLutCleanly() {
        val recipe = EditRecipe(
            exposureEv = 1.25f,
            lutAssetId = "l1_ember_frost",
            lutStrength = 0.8f,
            lensDna = RecipeLensDna.GM_85_F14,
            maxBokehRadiusPx = 14f,
            relightEnabled = true,
            keyLightIntensity = 0.7f,
            keyLightColorHex = 0xFFFF8000,
            dehazeBeta = 0.6f,
            softwareGlareSuppression = 0.4f
        )
        val fakeLut = ShortArray(33 * 33 * 33 * 4)
        val cfg = TiledDarkroomStageHandlers.buildRenderConfig(recipe) { id ->
            if (id == "l1_ember_frost") Pair(33, fakeLut) else null
        }
        assertEquals(1.25f, cfg.exposureEv, 1e-4f)
        assertEquals(0.8f, cfg.lutStrength, 1e-4f)
        assertEquals(14f, cfg.virtualGlass.maxBokehRadiusPx, 1e-4f)
        assertEquals(0.7f, cfg.virtualGlass.keyIntensity, 1e-4f)
        assertEquals(1.0f, cfg.keyLightColor[0], 1e-3f)
        assertEquals(128f / 255f, cfg.keyLightColor[1], 1e-3f)
        assertEquals(0.0f, cfg.keyLightColor[2], 1e-3f)
        assertEquals(0.6f, cfg.dehazeGlare.dehazeBeta, 1e-4f)
        assertEquals(0.4f, cfg.dehazeGlare.softwareGlareSuppression, 1e-4f)
    }
}
