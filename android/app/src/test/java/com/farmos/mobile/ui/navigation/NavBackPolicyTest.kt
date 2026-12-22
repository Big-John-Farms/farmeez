package com.farmos.mobile.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

/** Back policy: every tab page returns to Home (Today); only Home leaves the app. */
class NavBackPolicyTest {

    private val home = PAGE_TODAY

    @Test
    fun backLeavesAppOnlyFromHome() {
        assertEquals(BackAction.EXIT_APP, tabBackAction(PAGE_TODAY, home))
    }

    @Test
    fun backGoesHomeFromEveryOtherTabPage() {
        listOf(PAGE_RECORD, PAGE_FARM).forEach { page ->
            assertEquals("page $page", BackAction.GO_HOME, tabBackAction(page, home))
        }
    }

    @Test
    fun newTaskTargetOpensAddTaskNotTaskList() {
        val target = QuickActionTargets.newTask()
        assertEquals(Screen.AddTask(), target)
        assert(target != Screen.TaskList)
    }

    @Test
    fun newActivityTargetIsThePushedQuickLogRoute() {
        assertEquals(Screen.QuickLog(), QuickActionTargets.newActivity())
    }
}
