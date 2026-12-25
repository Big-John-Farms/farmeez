package com.farmos.mobile.feature.tablet

import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.feature.tasks.CompleteTaskDialog
import com.farmos.mobile.ui.theme.FarmTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * SRP A3.3: Compose rememberSaveable state survives recreation (StateRestorationTester),
 * which is the Compose-level equivalent of turning the device. No emulator or Pixel tablet
 * was used; a real rotation run still needs a device/emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class G33FormRestorationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun completionNoteSurvivesComposeStateRestoration() {
        val restorationTester = StateRestorationTester(composeRule)
        val task = TaskEntity(id = "task-note", title = "Treat the pigs")
        restorationTester.setContent {
            FarmTheme {
                CompleteTaskDialog(
                    task = task,
                    pickerEntries = emptyList(),
                    onDismiss = {},
                    onConfirm = { _, _ -> }
                )
            }
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("Gave 2 ml each")
        composeRule.onNodeWithText("Gave 2 ml each").assertExists()

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Gave 2 ml each").assertExists()
    }

    @Test
    fun rememberSaveableKeepsTypedTextAcrossStateRestoration() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            var text by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Field") }
            )
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("typed before turn")
        composeRule.onNodeWithText("typed before turn").assertExists()

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("typed before turn").assertExists()
    }
}
