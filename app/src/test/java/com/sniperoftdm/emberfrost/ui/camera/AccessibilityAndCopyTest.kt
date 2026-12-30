package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityAndCopyTest {

    @Test
    fun simpleModeInteractiveItemsMeet48dpTouchTargetAndHaveContentDescriptions() {
        val state = ViewfinderStateReducer.initialFirstLaunchState()
        val desc = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = state,
            manualControl = ManualCameraControlState(),
            videoConfig = ViewfinderFriendlyLabels.defaultSimpleVideoConfig(),
            lensLabel = "1×",
            rollDeg = 0.0
        )

        val allItems = desc.topBarItems + desc.thumbZoneItems + desc.modeFamilyPills
        assertTrue(allItems.isNotEmpty())
        allItems.forEach { item ->
            assertTrue(
                "${item.id} touch target ${item.minTouchTargetDp}dp must be >= 48dp",
                item.minTouchTargetDp >= ViewfinderAccessibilitySpec.MIN_SIMPLE_TAP_TARGET_DP
            )
            assertTrue(
                "${item.id} must have non-blank contentDescription",
                item.contentDescription.isNotBlank()
            )
        }
    }

    @Test
    fun themeLabelColorsMeetWcag45ContrastOnObsidianAndElevatedSurfaces() {
        val obsidian = 0xFF06080DL
        val surfaceElevated = 0xFF161E2EL
        val labelColors = mapOf(
            "TextPrimary" to 0xFFF8FAFCL,
            "TextSecondary" to 0xFFCBD5E1L,
            "TextMuted" to 0xFF94A3B8L,
            "EmberPrimary" to 0xFFF27B43L,
            "FrostCyan" to 0xFF38BDF8L,
            "AmberWarn" to 0xFFF59E0BL
        )

        for ((name, fg) in labelColors) {
            val onObsidian = ViewfinderAccessibilitySpec.contrastRatio(fg, obsidian)
            val onElevated = ViewfinderAccessibilitySpec.contrastRatio(fg, surfaceElevated)
            assertTrue("$name on Obsidian contrast $onObsidian must be >= 4.5", onObsidian >= 4.5)
            assertTrue("$name on SurfaceElevated contrast $onElevated must be >= 4.5", onElevated >= 4.5)
        }
    }

    @Test
    fun consumerFriendlyLabelsAvoidInternalJargon() {
        assertEquals("WB Auto", ViewfinderFriendlyLabels.whiteBalanceLabel(null))
        assertEquals("WB 5600K", ViewfinderFriendlyLabels.whiteBalanceLabel(5600))
        assertEquals("Focus: Auto", ViewfinderFriendlyLabels.focusLabel(null, false))
        assertEquals("Focus: Manual 2.5m", ViewfinderFriendlyLabels.focusLabel(0.4f, false))
        assertEquals("Focus: ∞", ViewfinderFriendlyLabels.focusLabel(null, true))
        assertEquals("Auto scene · Twilight", ViewfinderFriendlyLabels.autoSceneLabel("TWILIGHT_CIVIL"))

        val simpleDesc = ViewfinderStateReducer.buildSimpleModeDescriptor(
            state = ViewfinderStateReducer.initialFirstLaunchState(),
            manualControl = ManualCameraControlState(),
            videoConfig = ViewfinderFriendlyLabels.defaultSimpleVideoConfig(),
            lensLabel = "1×",
            rollDeg = 0.0
        )
        val combinedLabels = (simpleDesc.topBarItems + simpleDesc.thumbZoneItems).joinToString(" ") { it.label }
        assertFalse("Simple Mode must not display raw AWB jargon", combinedLabels.contains("AWB"))
        assertFalse("Simple Mode must not display raw MF AF jargon", combinedLabels.contains("MF AF"))
        assertFalse("Simple Mode must not display TWILIGHT -42 jargon", combinedLabels.contains("TWILIGHT"))
    }
}
