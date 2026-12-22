package com.farmos.mobile.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/**
 * System Back behavior on the bottom-bar destinations (field test bug, 17 Dec):
 * Back on any tab page other than Home (Dashboard) returns to Home; the app is
 * left only from Home. The Scan destination behaves like a tab page too.
 */
enum class BackAction { EXIT_APP, GO_HOME }

/** Decides what Back does while the TabHost pager is showing [pagerPage]. */
fun tabBackAction(pagerPage: Int, homePage: Int): BackAction =
    if (pagerPage == homePage) BackAction.EXIT_APP else BackAction.GO_HOME

/**
 * Registers the system Back handler for the bottom-bar destinations. Enabled
 * only when Back should go Home (non-Home pager page or the Scan screen); on
 * Home it stays disabled so the system leaves the app, and on pushed screens
 * the navigation stack's own back handling pops one step.
 */
@Composable
fun BottomBarBackHandler(
    onTabHost: Boolean,
    pagerPage: Int,
    onScan: Boolean,
    homePage: Int,
    onGoHome: () -> Unit
) {
    val goesHome =
        onScan || (onTabHost && tabBackAction(pagerPage, homePage) == BackAction.GO_HOME)
    BackHandler(enabled = goesHome) { onGoHome() }
}

/** Shared destinations for the quick action tiles on Home and Quick Actions. */
object QuickActionTargets {
    fun scan(): Screen = Screen.QrScanner
    fun newActivity(): Screen = Screen.QuickLog()
    fun addAsset(): Screen = Screen.AssetHub
    fun newTask(): Screen = Screen.AddTask()
    fun allActions(): Screen = Screen.QuickActions
}
