package com.farmos.mobile.feature.accessibility

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.feature.tasks.TaskDetailContent
import com.farmos.mobile.feature.tasks.TaskDetailUiState
import com.farmos.mobile.feature.tasks.jobReadAloudText
import com.farmos.mobile.ui.components.WorkKind
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.workKindIcon
import com.farmos.mobile.ui.design5.D5CheckCircle
import com.farmos.mobile.ui.design5.D5IconToday
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5MainButton
import com.farmos.mobile.ui.design5.D5Segmented
import com.farmos.mobile.ui.design5.D5Tab
import com.farmos.mobile.ui.design5.D5TabBar
import com.farmos.mobile.ui.design5.D5WorkFeed
import com.farmos.mobile.ui.design5.D5WorkTile
import com.farmos.mobile.ui.theme.FarmTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * G32 (SRP A3.2, A3.4): a picture for every work type, Listen on jobs,
 * labels on every button, and 200% text that grows instead of clipping.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class G32AccessibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val job = TaskEntity(
        id = "task-g32",
        title = "Feed the pond",
        description = "Two bags of feed",
        assetId = "pond-1",
        priority = TaskPriority.HIGH,
        dueDate = 1_800_000_000_000L,
        notes = "Use the new bag"
    )

    @Test
    fun everyWorkTypeHasItsOwnPicture() {
        val names = ActivityType.entries.map { activityTypeIcon(it).name }
        assertTrue("every activity type needs an icon name", names.all { it.startsWith("Work") && it.isNotBlank() })
        assertEquals(WorkKind.entries.size, names.toSet().size)
        WorkKind.entries.forEach { kind ->
            val icon = workKindIcon(kind)
            assertEquals(24f, icon.viewportWidth, 0f)
            assertEquals(24f, icon.viewportHeight, 0f)
        }
    }

    @Test
    fun jobReadAloudTextReadsOutTheWholeJob() {
        val text = jobReadAloudText(
            task = job,
            statusLine = "High",
            dueLabel = "Due date",
            notesLabel = "Notes"
        )
        assertTrue(text, text.contains("Feed the pond"))
        assertTrue(text, text.contains("High"))
        assertTrue(text, text.startsWith("Feed the pond. High. Due date "))
        assertTrue(text, text.contains("Two bags of feed"))
        assertTrue(text, text.contains("Notes Use the new bag"))

        val done = jobReadAloudText(job.copy(notes = null), "Done", "Due date", "Notes")
        assertTrue(done.contains("Done"))
        assertTrue(!done.contains("Notes"))
    }

    @Test
    fun jobDetailHasALabeledListenButtonThatGrowsAt200PercentText() {
        val fontScale = mutableStateOf(1f)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale.value)) {
                FarmTheme {
                    TaskDetailContent(
                        state = TaskDetailUiState.Success(job, assetType = AssetType.ANIMAL),
                        onComplete = {},
                        onStart = {},
                        onRecordFeed = { _, _ -> },
                        infoEntries = emptyList()
                    )
                }
            }
        }
        val listen = composeRule.onNodeWithText("Listen")
        listen.assertExists().assertHasClickAction()
        listen.performClick()
        val h1 = listen.fetchSemanticsNode().size.height
        assertTrue("Listen button must have height at 100%", h1 > 0)

        composeRule.runOnIdle { fontScale.value = 2f }
        composeRule.onNodeWithText("Listen").assertExists().assertHasClickAction()
        val h2 = composeRule.onNodeWithText("Listen").fetchSemanticsNode().size.height
        assertTrue("Listen button must not clip at 200% font scale (h1=$h1 h2=$h2)", h2 >= h1)
    }

    @Test
    fun uncheckedDoneCircleIsLabeledAndClickable() {
        var clicks = 0
        composeRule.setContent {
            FarmTheme { D5CheckCircle(checked = false, label = "Done") { clicks++ } }
        }
        composeRule.onNodeWithContentDescription("Done").assertHasClickAction().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun headerReadAloudButtonHasALabelAndClickAction() {
        composeRule.setContent {
            FarmTheme { D5LargeTitle(title = "Today", sayText = "Feed the pond") }
        }
        composeRule.onNode(hasContentDescription("Read aloud") and hasClickAction())
            .assertExists()
            .performClick()
    }

    @Test
    fun controlsGrowAt200PercentText() {
        val fontScale = mutableStateOf(1f)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale.value)) {
                FarmTheme {
                    Column {
                        D5MainButton("Record feed") {}
                        D5WorkTile(workKindIcon(WorkKind.FEEDING), "Feed", D5WorkFeed) {}
                        D5Segmented(listOf("Normal", "Large", "Larger"), 0) {}
                        D5TabBar(listOf(D5Tab("Today", D5IconToday, true) {}))
                    }
                }
            }
        }
        val h1 = composeRule.onNodeWithText("Record feed").fetchSemanticsNode().size.height
        composeRule.runOnIdle { fontScale.value = 2f }
        composeRule.onNodeWithText("Record feed").assertExists().assertHasClickAction()
        composeRule.onNodeWithText("Feed").assertExists()
        composeRule.onNodeWithText("Larger").assertExists()
        composeRule.onNodeWithText("Today").assertExists()
        val h2 = composeRule.onNodeWithText("Record feed").fetchSemanticsNode().size.height
        assertTrue("Main button must grow at 200% text (h1=$h1 h2=$h2)", h2 >= h1 && h1 > 0)
    }
}

/** G32 source rule: every icon button in core screens has a spoken label. */
class G32ButtonLabelSourceTest {

    private fun kotlinFiles(): List<File> {
        val root = File("src/main/java")
        return if (root.exists()) root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        else emptyList()
    }

    private fun iconButtonBlocks(source: String): List<String> {
        val blocks = mutableListOf<String>()
        val pattern = Regex("\\b(?:FilledTonal)?IconButton\\(")
        var searchFrom = 0
        while (searchFrom < source.length) {
            val match = pattern.find(source, searchFrom) ?: break
            var i = match.range.last + 1
            var depth = 1
            while (i < source.length && depth > 0) {
                when (source[i]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                i++
            }
            while (i < source.length && source[i].isWhitespace()) i++
            if (i < source.length && source[i] == '{') {
                val start = i
                var braces = 0
                while (i < source.length) {
                    if (source[i] == '{') braces++
                    else if (source[i] == '}') {
                        braces--
                        if (braces == 0) {
                            i++
                            break
                        }
                    }
                    i++
                }
                blocks.add(source.substring(start, i))
            }
            searchFrom = i
        }
        return blocks
    }

    @Test
    fun everyIconButtonHasALabel() {
        val files = kotlinFiles()
        assertTrue("core sources must be readable from the app module", files.isNotEmpty())
        val unlabeled = mutableListOf<String>()
        files.forEach { file ->
            iconButtonBlocks(file.readText()).forEach { block ->
                if (Regex("contentDescription\\s*=\\s*null").containsMatchIn(block)) {
                    unlabeled.add(file.name)
                }
            }
        }
        assertTrue("icon buttons without a content description: $unlabeled", unlabeled.isEmpty())
    }
}
