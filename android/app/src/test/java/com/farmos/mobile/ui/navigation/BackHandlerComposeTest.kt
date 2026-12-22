package com.farmos.mobile.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** System Back on bottom-bar pages: Home first, leave the app only from Home. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackHandlerComposeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun pressBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    @Test
    fun backOnQuickLogPagerPageGoesHomeAndDoesNotFinishActivity() {
        var wentHome = 0
        composeRule.setContent {
            BottomBarBackHandler(
                onTabHost = true,
                pagerPage = PAGE_RECORD,
                onScan = false,
                homePage = PAGE_TODAY
            ) { wentHome++ }
        }
        pressBack()
        assertEquals(1, wentHome)
        assertFalse(composeRule.activity.isFinishing)
    }

    @Test
    fun backOnEveryNonHomeTabPageGoesHome() {
        val page = androidx.compose.runtime.mutableStateOf(PAGE_RECORD)
        var wentHome = 0
        composeRule.setContent {
            BottomBarBackHandler(
                onTabHost = true,
                pagerPage = page.value,
                onScan = false,
                homePage = PAGE_TODAY
            ) { wentHome++ }
        }
        listOf(PAGE_RECORD, PAGE_FARM).forEach { target ->
            val before = wentHome
            composeRule.runOnUiThread { page.value = target }
            composeRule.waitForIdle()
            pressBack()
            assertEquals("page $target", before + 1, wentHome)
            assertFalse(composeRule.activity.isFinishing)
        }
    }

    @Test
    fun backOnHomeIsNotIntercepted() {
        var wentHome = 0
        composeRule.setContent {
            BottomBarBackHandler(
                onTabHost = true,
                pagerPage = PAGE_TODAY,
                onScan = false,
                homePage = PAGE_TODAY
            ) { wentHome++ }
        }
        pressBack()
        assertEquals(0, wentHome)
    }

    @Test
    fun backOnScanGoesHome() {
        var wentHome = 0
        composeRule.setContent {
            BottomBarBackHandler(
                onTabHost = false,
                pagerPage = PAGE_TODAY,
                onScan = true,
                homePage = PAGE_TODAY
            ) { wentHome++ }
        }
        pressBack()
        assertEquals(1, wentHome)
    }
}
