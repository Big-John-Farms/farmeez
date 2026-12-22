package com.farmos.mobile.feature.quickactions

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.farmos.mobile.feature.dashboard.HomeQuickActionsRow
import com.farmos.mobile.ui.navigation.Screen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The New Task tile on Home and in Quick Actions opens the Add Task form, not the list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuickActionTilesComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun quickActionsNewTaskTileOpensAddTask() {
        var target: Screen? = null
        composeRule.setContent {
            MaterialTheme {
                QuickActionsScreen(onBack = {}, onNavigate = { target = it })
            }
        }
        composeRule.onNodeWithText("New Task").performClick()
        assertEquals(Screen.AddTask(), target)
    }

    @Test
    fun homeNewTaskTileOpensAddTask() {
        var target: Screen? = null
        composeRule.setContent {
            MaterialTheme {
                HomeQuickActionsRow(onNavigate = { target = it })
            }
        }
        composeRule.onNodeWithText("New Task").performClick()
        assertEquals(Screen.AddTask(), target)
    }

    @Test
    fun quickActionsNewActivityStillOpensQuickLog() {
        var target: Screen? = null
        composeRule.setContent {
            MaterialTheme {
                QuickActionsScreen(onBack = {}, onNavigate = { target = it })
            }
        }
        composeRule.onNodeWithText("New Activity").performClick()
        assertEquals(Screen.QuickLog(), target)
    }
}
