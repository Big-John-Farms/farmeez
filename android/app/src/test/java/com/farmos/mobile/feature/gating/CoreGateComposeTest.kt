package com.farmos.mobile.feature.gating

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.farmos.mobile.di.CoreMoneyModule
import com.farmos.mobile.di.CorePeopleModule
import com.farmos.mobile.feature.assets.AssetHubScreen
import com.farmos.mobile.feature.money.moneyAllowed
import com.farmos.mobile.feature.workers.WorkersAssetHubEntry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * M2.5 gating: the app itself owns helpers, reminders/task
 * assignment and simple money. Core sources name no extension classes or
 * routes; owner/manager screens stay away from helpers (worker PIN role).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoreGateComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun coreModulesProvideHelpersTasksAndMoney() {
        assertEquals("team-workers", CorePeopleModule.coreWorkersNavEntry().route)
        assertNotNull(CorePeopleModule.coreTaskFieldsEntry())
        assertNotNull(CorePeopleModule.coreTaskInfoEntry())
        assertNotNull(CorePeopleModule.coreTaskCompletionEntry())
        assertNotNull(CorePeopleModule.coreTaskListEntry())
        assertNotNull(CorePeopleModule.coreActivityFieldsEntry())
        assertNotNull(CorePeopleModule.coreActivityListEntry())
        assertNotNull(CorePeopleModule.corePinLoginField())
        assertNotNull(CorePeopleModule.coreTaskListFilter())
        assertEquals("core-money", CoreMoneyModule.coreMoneyNavEntry().route)
        assertNotNull(CoreMoneyModule.coreMoneyTileEntry())
        assertNotNull(CoreMoneyModule.coreMoneyDashboardCard())
        assertNotNull(CoreMoneyModule.coreMoneyEnricher())
        // Worker gate regression: helpers never see the cash book, even offline.
        assertTrue(moneyAllowed("owner"))
        assertTrue(moneyAllowed("manager"))
        assertTrue(!moneyAllowed("worker"))
        assertTrue(!moneyAllowed(null)) // fail closed until role is loaded
        assertTrue(!moneyAllowed("")) // paired legacy row without a role
    }

    @Test
    fun coreSourcesHaveNoExtensionReferences() {
        val roots = listOf(File("src/main/java"))
        // The app may use its own shared modules, and nothing else under this package.
        val other = Regex("""\bapp\.farmeez\.(?!model\b|sync\b|go\b)\w+""")
        val hits = roots.filter { it.exists() }.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    other.find(line)?.let { "${file.name}:${i + 1}: ${it.value}" }
                }
            }
        }
        assertTrue("extension reference leaked into core main:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun assetHubShowsCategories() {
        composeRule.setContent {
            MaterialTheme {
                AssetHubScreen(onOpenType = {})
            }
        }

        val hasCategory =
            composeRule.onAllNodesWithText("Plants").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("พืช").fetchSemanticsNodes().isNotEmpty()
        assertTrue("asset category should be visible", hasCategory)
        composeRule.onNodeWithText("Plants", substring = true).assertExistsOrThaiPlants()
    }

    @Test
    fun workersCardShowsAndNavigates() {
        var navigatedTo: String? = null
        composeRule.setContent {
            MaterialTheme {
                WorkersAssetHubEntry.Content(onNavigate = { navigatedTo = it })
            }
        }
        composeRule.onNodeWithText("Workers").assertExists()
        composeRule.onNodeWithText("Workers").performClick()
        assertEquals("team-workers", navigatedTo)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsOrThaiPlants() {
        val english = runCatching { assertExists() }
        if (english.isFailure) {
            composeRule.onNodeWithText("พืช").assertIsDisplayed()
        }
    }
}
