package com.farmos.mobile.ui.layout

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SRP A3.3: tablet two-panel widths, portrait and landscape. */
class WindowLayoutTest {

    @Test
    fun tabletPortraitAndLandscapeAreBothTwoPane() {
        val portrait = WindowLayout(widthDp = 1200, heightDp = 1920)
        assertTrue(portrait.isTwoPane)
        assertFalse(portrait.isLandscape)

        val landscape = WindowLayout(widthDp = 1920, heightDp = 1200)
        assertTrue(landscape.isTwoPane)
        assertTrue(landscape.isLandscape)
    }

    @Test
    fun phonesAndMediumWindowsStaySinglePane() {
        assertFalse(WindowLayout(widthDp = 411, heightDp = 891).isTwoPane)
        assertFalse(WindowLayout(widthDp = 800, heightDp = 1280).isTwoPane)
        assertFalse(WindowLayout(widthDp = 839, heightDp = 1200).isTwoPane)
        assertTrue(WindowLayout(widthDp = 840, heightDp = 1200).isTwoPane)
    }
}
