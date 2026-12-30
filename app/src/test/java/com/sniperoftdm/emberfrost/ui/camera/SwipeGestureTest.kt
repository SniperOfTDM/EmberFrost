package com.sniperoftdm.emberfrost.ui.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeGestureTest {

    @Test
    fun swipeDownHidesStudioHud_secondSwipeDownReturnsToSimple_swipeUpExpandsStudio() {
        val studio = ViewfinderStateReducer.selectFamily(
            ViewfinderStateReducer.initialFirstLaunchState(),
            CaptureModeFamily.STUDIO
        )
        assertTrue(studio.isStudioMode)
        assertFalse(studio.studioHudHidden)

        // Movement under 48dp threshold is ignored
        val ignored = ViewfinderStateReducer.onVerticalSwipe(studio, deltaDp = 32f)
        assertFalse(ignored.studioHudHidden)

        // First swipe down >= 48dp hides Studio HUD
        val hidden = ViewfinderStateReducer.onVerticalSwipe(studio, deltaDp = 64f)
        assertTrue(hidden.isStudioMode)
        assertTrue(hidden.studioHudHidden)

        // Swipe up from hidden Studio HUD expands Studio HUD again
        val expanded = ViewfinderStateReducer.onVerticalSwipe(hidden, deltaDp = -64f)
        assertTrue(expanded.isStudioMode)
        assertFalse(expanded.studioHudHidden)

        // Swipe down twice from Studio returns to Simple Mode
        val hiddenAgain = ViewfinderStateReducer.onVerticalSwipe(expanded, deltaDp = 60f)
        val backToSimple = ViewfinderStateReducer.onVerticalSwipe(hiddenAgain, deltaDp = 60f)
        assertTrue(backToSimple.isSimpleMode)
        assertFalse(backToSimple.studioHudHidden)

        // Swipe up from Simple Mode enters Studio Mode
        val backToStudio = ViewfinderStateReducer.onVerticalSwipe(backToSimple, deltaDp = -60f)
        assertTrue(backToStudio.isStudioMode)
        assertFalse(backToStudio.studioHudHidden)
    }
}
