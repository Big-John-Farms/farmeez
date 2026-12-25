package com.farmos.mobile.feature.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.farmos.mobile.data.sync.FailedSyncOp
import com.farmos.mobile.ui.theme.FarmTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * G26 proof: the failed-uploads list shows each refusal as a plain sentence with exactly
 * one "Try again" button, and the raw "code: detail" error never reaches the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FailedSyncOpsListComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val ops = listOf(
        FailedSyncOp(
            opId = "op-1", entity = "log", action = "upsert",
            entityId = "3f2a1b9c-1111", code = "invalid_data"
        ),
        FailedSyncOp(
            opId = "op-2", entity = "task", action = "supersede",
            entityId = "77ab99cd-2222", code = null
        )
    )

    @Test
    fun showsPlainSentencesAndOneTryAgainPerItem() {
        composeRule.setContent { FarmTheme { FailedSyncOpsList(ops, onRetry = {}) } }
        composeRule.onNodeWithText("The Hub could not read this record.", substring = true).assertExists()
        composeRule.onNodeWithText("The Hub could not take this record.", substring = true).assertExists()
        assertEquals(2, composeRule.onAllNodesWithText("Try again").fetchSemanticsNodes().size)
    }

    @Test
    fun noRawCodeReachesTheScreen() {
        composeRule.setContent { FarmTheme { FailedSyncOpsList(ops, onRetry = {}) } }
        composeRule.onNodeWithText("invalid_data").assertDoesNotExist()
        composeRule.onNodeWithText("invalid_data: invalid id required").assertDoesNotExist()
        composeRule.onNodeWithText("error").assertDoesNotExist()
    }

    @Test
    fun tryAgainFiresOnceWithTheOpId() {
        val retried = mutableListOf<String>()
        composeRule.setContent { FarmTheme { FailedSyncOpsList(ops, onRetry = { retried.add(it) }) } }
        composeRule.onAllNodesWithText("Try again")[0].performClick()
        assertEquals(listOf("op-1"), retried)
        composeRule.onAllNodesWithText("Try again")[1].performClick()
        assertEquals(listOf("op-1", "op-2"), retried)
    }
}
