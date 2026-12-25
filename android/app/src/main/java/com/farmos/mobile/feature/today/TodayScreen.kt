package com.farmos.mobile.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.ui.design5.D5CheckCircle
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5WorkAnimals
import com.farmos.mobile.ui.design5.D5WorkFields
import com.farmos.mobile.ui.design5.D5WorkPlants
import com.farmos.mobile.ui.design5.activityWorkColor
import com.farmos.mobile.ui.design5.activityWorkIcon
import com.farmos.mobile.ui.design5.assetTypeIcon
import com.farmos.mobile.ui.design5.assetWorkColor
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.D5ToolbarTextButton
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import com.farmos.mobile.ui.design5.D5UndoBar
import com.farmos.mobile.ui.design5.D5IconLate
import com.farmos.mobile.ui.design5.d5bg
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5line
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.design5.d5tint
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Design 5 Today: checklist of today's jobs (late, to do, done) with undo. */
@Composable
fun TodayScreen(
    viewModel: TodayViewModel = hiltViewModel(),
    onOpenTask: (String) -> Unit = {},
    onAddTask: () -> Unit = {},
    onAllTasks: () -> Unit = {},
    onOpenHubPairing: () -> Unit = {}
) {
    val state = viewModel.state.collectAsState().value
    val extra = viewModel.extra.collectAsState().value
    val hubStatus by viewModel.hubStatus.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val undo by viewModel.undo.collectAsState()
    val recordUndo by viewModel.recordUndo.collectAsState()
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val dateFormatter = rememberFormatter()
    val allDone = state.late.isEmpty() && state.todo.isEmpty()

    Column(Modifier.fillMaxSize().background(c.d5bg)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            D5LargeTitle(
                title = stringResource(R.string.d5_today),
                sayText = listOf(state.late, state.todo).flatten()
                    .joinToString(", ") { it.title }.ifBlank { stringResource(R.string.d5_all_done) }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = Instant.ofEpochMilli(viewModel.todayLabel())
                        .atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter),
                    style = t.Body,
                    color = c.d5sub,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                )
                D5ToolbarTextButton(stringResource(R.string.d5_add), onAddTask)
            }
            if (prefs.demoMode) {
                D5Group(Modifier.padding(top = 12.dp)) {
                    D5Row(
                        title = stringResource(R.string.demo_mode_title),
                        subtitle = stringResource(R.string.demo_mode_subtitle),
                        icon = Icons.Rounded.Info,
                        divider = false
                    )
                }
            }
            // unpaired phones get one clear way into Hub pairing (dismissable).
            if (!prefs.demoMode && !hubStatus.paired && !prefs.hubCardDismissed) {
                D5Group(Modifier.padding(top = 12.dp)) {
                    D5Row(
                        title = stringResource(R.string.hub_connect_title),
                        subtitle = stringResource(R.string.hub_connect_subtitle),
                        icon = Icons.Rounded.Link,
                        chevron = true,
                        divider = true,
                        onClick = onOpenHubPairing
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        D5ToolbarTextButton(stringResource(R.string.demo_try)) { viewModel.startDemo() }
                        D5ToolbarTextButton(stringResource(R.string.hub_not_now)) { viewModel.dismissHubCard() }
                    }
                }
            }
            if (state.late.isNotEmpty()) {
                D5SectionHeader(stringResource(R.string.d5_late), red = true, icon = D5IconLate)
                D5Group {
                    state.late.forEachIndexed { index, task ->
                        JobRow(task, done = false, last = index == state.late.lastIndex,
                            onToggle = { viewModel.finish(task) },
                            onClick = { onOpenTask(task.id) })
                    }
                }
            }
            if (state.todo.isNotEmpty()) {
                D5SectionHeader(stringResource(R.string.d5_to_do))
                D5Group {
                    state.todo.forEachIndexed { index, task ->
                        JobRow(task, done = false, last = index == state.todo.lastIndex,
                            onToggle = { viewModel.finish(task) },
                            onClick = { onOpenTask(task.id) })
                    }
                }
            }
            if (allDone) {
                D5Group(Modifier.padding(top = 20.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.d5_all_done), style = t.SectionHeader, color = c.d5ink)
                        Text(stringResource(R.string.d5_all_done_hint), style = t.Detail, color = c.d5sub)
                    }
                }
            }
            if (state.done.isNotEmpty()) {
                D5SectionHeader(stringResource(R.string.d5_done))
                D5Group {
                    state.done.forEachIndexed { index, task ->
                        JobRow(task, done = true, last = index == state.done.lastIndex,
                            onToggle = {},
                            onClick = { onOpenTask(task.id) })
                    }
                }
            }
            // work first (late, to do, done); Upcoming and Recent sit below the work.
            if (extra.upcoming.isNotEmpty()) {
                D5SectionHeader(stringResource(R.string.calendar_upcoming))
                D5Group {
                    extra.upcoming.forEachIndexed { index, task ->
                        val day = task.dueDate?.let {
                            java.time.Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                                .toLocalDate().format(dateFormatter)
                        } ?: ""
                        D5Row(
                            title = task.title,
                            subtitle = day,
                            chevron = true,
                            divider = index != extra.upcoming.lastIndex,
                            onClick = { onOpenTask(task.id) }
                        )
                    }
                }
            }
            if (extra.recent.isNotEmpty()) {
                D5SectionHeader(stringResource(R.string.d5_recent))
                D5Group {
                    extra.recent.forEachIndexed { index, activity ->
                        D5Row(
                            title = activity.activity.activityType.name.lowercase()
                                .replaceFirstChar { it.uppercase() },
                            subtitle = java.time.Instant.ofEpochMilli(activity.activity.startedAt)
                                .atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter),
                            icon = activityWorkIcon(activity.activity.activityType),
                            iconColor = activityWorkColor(activity.activity.activityType),
                            divider = index != extra.recent.lastIndex
                        )
                    }
                }
            }
            // counts last, after the work and the below-the-fold lists.
            D5SectionHeader(stringResource(R.string.d5_farm_today))
            D5Group {
                D5Row(
                    title = stringResource(R.string.asset_type_animal),
                    value = extra.animals.toString(),
                    icon = assetTypeIcon(com.farmos.mobile.data.local.entity.AssetType.ANIMAL),
                    iconColor = D5WorkAnimals,
                    divider = true,
                    onClick = { onAllTasks() }
                )
                D5Row(
                    title = stringResource(R.string.asset_type_plant),
                    value = extra.plants.toString(),
                    icon = assetTypeIcon(com.farmos.mobile.data.local.entity.AssetType.PLANT),
                    iconColor = D5WorkPlants,
                    divider = true,
                    onClick = { onAllTasks() }
                )
                D5Row(
                    title = stringResource(R.string.asset_type_field),
                    value = extra.fields.toString(),
                    icon = assetTypeIcon(com.farmos.mobile.data.local.entity.AssetType.FIELD),
                    iconColor = D5WorkFields,
                    divider = false,
                    onClick = { onAllTasks() }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp)
                    .heightIn(min = 44.dp)
                    .clickable(onClick = onAllTasks),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(stringResource(R.string.d5_all_tasks), style = t.NavButton, color = c.d5tint)
            }
        }
        D5UndoBar(
            visible = undo != null || recordUndo != null,
            message = if (undo == null && recordUndo?.messageRes != null) {
                stringResource(recordUndo!!.messageRes!!)
            } else {
                stringResource(R.string.d5_saved)
            },
            undoLabel = stringResource(R.string.d5_undo),
            onUndo = {
                if (undo != null) viewModel.undoFinish() else viewModel.undoRecord()
            }
        )
    }
}

@Composable
private fun rememberFormatter(): DateTimeFormatter {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales.get(0)
    return DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)
}

@Composable
internal fun JobRow(
    task: TaskEntity,
    done: Boolean,
    last: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val subtitle = buildString {
        task.description?.takeIf { it.isNotBlank() }?.let { append(it) }
        task.dueDate?.let {
            if (isNotEmpty()) append(" · ")
            append(DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(it)))
        }
    }.ifBlank { stringResource(R.string.d5_no_details) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(end = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            D5CheckCircle(checked = done, label = stringResource(R.string.d5_done)) {
                if (!done) onToggle()
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 60.dp)
                    .clickable(onClick = onClick)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = if (done) t.Body else t.RowName,
                        color = if (done) c.d5sub else c.d5ink,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = t.Detail,
                        color = c.d5sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = c.d5sub,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        if (!last) {
            androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.padding(start = 0.dp, end = 14.dp),
                color = c.d5line
            )
        }
    }
}
