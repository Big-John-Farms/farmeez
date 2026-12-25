package com.farmos.mobile.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import com.farmos.mobile.ui.design5.d5line
import com.farmos.mobile.ui.theme.LocalFarmeezColors

/**
 * SRP A3.3: tablet two-panel layout. A window at or above the Material expanded width
 * class (840dp) shows a list panel beside a detail panel; both portrait and landscape
 * tablet windows reach this width. Phones below it keep the single-panel layout.
 */
const val TABLET_TWO_PANE_MIN_WIDTH_DP = 840

data class WindowLayout(val widthDp: Int, val heightDp: Int) {
    val isTwoPane: Boolean get() = widthDp >= TABLET_TWO_PANE_MIN_WIDTH_DP
    val isLandscape: Boolean get() = widthDp > heightDp
}

/** Window size read from the current configuration (updates when the device is turned). */
@Composable
fun rememberWindowLayout(): WindowLayout {
    val configuration = LocalConfiguration.current
    return WindowLayout(configuration.screenWidthDp, configuration.screenHeightDp)
}

const val TWO_PANE_LIST_TAG = "two_pane_list"
const val TWO_PANE_DETAIL_TAG = "two_pane_detail"

/**
 * Two panels side by side when the window is tablet-wide; otherwise the list (or the
 * single screen) fills the window as before. Both panels stay composed side by side in
 * portrait and landscape tablet sizes, and the caller keeps its state in a ViewModel or
 * rememberSaveable so turning the device does not lose typing.
 */
@Composable
fun TwoPaneLayout(
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    layout: WindowLayout = rememberWindowLayout(),
    listWeight: Float = 0.42f,
    detailWeight: Float = 0.58f
) {
    if (!layout.isTwoPane) {
        Box(modifier.fillMaxSize().testTag(TWO_PANE_LIST_TAG)) { list() }
        return
    }
    Row(modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(listWeight)
                .fillMaxHeight()
                .testTag(TWO_PANE_LIST_TAG)
        ) { list() }
        VerticalDivider(color = LocalFarmeezColors.current.d5line)
        Box(
            Modifier
                .weight(detailWeight)
                .fillMaxHeight()
                .testTag(TWO_PANE_DETAIL_TAG)
        ) { detail() }
    }
}
