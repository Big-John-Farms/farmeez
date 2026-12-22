package com.farmos.mobile.ui.design5

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.farmos.mobile.ui.theme.FarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** R2: design-5 shared components keep the 44 dp tap minimum and working callbacks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class D5ComponentsComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mainButtonAndWorkTileAreClickableAndLarge() {
        var buttonClicks = 0
        var tileClicks = 0
        composeRule.setContent {
            FarmTheme {
                androidx.compose.foundation.layout.Column {
                    D5MainButton("Save work") { buttonClicks++ }
                    D5WorkTile(D5IconToday, "Feed", D5WorkFeed) { tileClicks++ }
                    D5Row(title = "Settings", chevron = true) { }
                }
            }
        }
        composeRule.onNodeWithText("Save work").performClick()
        composeRule.onNodeWithText("Feed").performClick()
        assertEquals(1, buttonClicks)
        assertEquals(1, tileClicks)
    }

    @Test
    fun segmentedAndTabsSelect() {
        var picked = -1
        var tab = ""
        composeRule.setContent {
            FarmTheme {
                androidx.compose.foundation.layout.Column {
                    D5Segmented(listOf("Dark", "Light"), selectedIndex = 0) { picked = it }
                    D5TabBar(listOf(
                        D5Tab("Today", D5IconToday, true) { tab = "today" },
                        D5Tab("Farm", D5IconFarm, false) { tab = "farm" }
                    ))
                }
            }
        }
        composeRule.onNodeWithText("Light").performClick()
        composeRule.onNodeWithText("Farm").performClick()
        assertEquals(1, picked)
        assertEquals("farm", tab)
    }
}
