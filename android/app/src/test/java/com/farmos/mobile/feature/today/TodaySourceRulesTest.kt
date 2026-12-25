package com.farmos.mobile.feature.today

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G21 source rules: "Order: alarm, late, to do, done; counts last" (the alarm layer is the
 * global AlarmHost, so the source rules cover the checklist order and the counts-last move),
 * the task "Record feed" flow (task row -> task "Record feed" -> Save in the prefilled
 * FEED flow), and the clipped-card rule: no fixed-height card on Today.
 */
class TodaySourceRulesTest {

    private fun source(path: String): String {
        val file = File(path)
        assertTrue("missing source file " + path, file.exists())
        return file.readText()
    }

    @Test
    fun countsBlockIsLastAfterDone() {
        val src = source("src/main/java/com/farmos/mobile/feature/today/TodayScreen.kt")
        val counts = src.indexOf("d5_farm_today")
        val done = src.indexOf("if (state.done.isNotEmpty())")
        val late = src.indexOf("if (state.late.isNotEmpty())")
        val todo = src.indexOf("if (state.todo.isNotEmpty())")
        val upcoming = src.indexOf("if (extra.upcoming.isNotEmpty())")
        val recent = src.indexOf("if (extra.recent.isNotEmpty())")
        assertTrue("counts block must exist", counts >= 0)
        assertTrue("done section must exist", done >= 0)
        assertTrue("upcoming section must exist", upcoming >= 0)
        assertTrue("recent section must exist", recent >= 0)
        // Work comes first: late -> todo -> done, then Upcoming and Recent, counts last.
        assertTrue("late must come before todo", late >= 0 && late < todo)
        assertTrue("todo must come before done", todo >= 0 && todo < done)
        assertTrue("Upcoming (index $upcoming) must be below done (index $done)", upcoming > done)
        assertTrue("Recent (index $recent) must be below Upcoming (index $upcoming)", recent > upcoming)
        assertTrue("counts (index $counts) must be after Recent (index $recent)", counts > recent)
        assertTrue("counts (index $counts) must be after done (index $done)", counts > done)
    }

    @Test
    fun taskDetailHasRecordFeedActionGatedOnFeedCompatibility() {
        val src = source("src/main/java/com/farmos/mobile/feature/tasks/TaskDetailScreen.kt")
        assertTrue(src.contains("internal fun TaskDetailContent("))
        assertTrue(src.contains("activitiesForType[state.assetType]?.contains(ActivityType.FEED) == true"))
        assertTrue(src.contains("task.assetId?.let { onRecordFeed(it, task.id) }"))
    }

    @Test
    fun farmNavHostRoutesRecordFeedToThePrefilledQuickLog() {
        val src = source("src/main/java/com/farmos/mobile/ui/navigation/FarmNavHost.kt")
        assertTrue(src.contains("onRecordFeed = { assetId, taskId ->"))
        assertTrue(src.contains("Screen.QuickLog(assetId = assetId, activityType = \"FEED\", taskId = taskId)"))
    }

    @Test
    fun noFixedHeightCardOnToday() {
        val today = source("src/main/java/com/farmos/mobile/feature/today/TodayScreen.kt")
        assertTrue("Today must use heightIn(min) for adaptive cards, found .height(", !today.contains(".height("))
        val taskDetail = source("src/main/java/com/farmos/mobile/feature/tasks/TaskDetailScreen.kt")
        assertTrue("TaskDetail buttons must use heightIn(min), found .height(", !taskDetail.contains(".height("))
    }
}
