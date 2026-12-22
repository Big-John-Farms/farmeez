package com.farmos.mobile.ui.navigation

import app.farmeez.model.DashboardCard
import app.farmeez.model.NavEntry
import app.farmeez.model.PairLoginField
import app.farmeez.model.SettingsEntry
import app.farmeez.sync.SyncEntityMapper
import app.farmeez.sync.WriteHook
import com.farmos.mobile.extension.ActivityFieldsEntry
import com.farmos.mobile.extension.ActivityListEntry
import com.farmos.mobile.extension.AssetDocumentsEntry
import com.farmos.mobile.extension.AssetHubEntry
import com.farmos.mobile.extension.CompletionEntry
import com.farmos.mobile.extension.ExtraTilesEntry
import com.farmos.mobile.extension.ReportActionEntry
import com.farmos.mobile.extension.StartupEntry
import com.farmos.mobile.extension.TaskFieldsEntry
import com.farmos.mobile.extension.TaskInfoEntry
import com.farmos.mobile.extension.TaskListEntry
import com.farmos.mobile.extension.TopBarEntry
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Holds the multibound extension contributions so composables can render
 * them (FarmNavHost destinations, dashboard cards, settings sections).
 */
@HiltViewModel
class ExtensionHostViewModel @Inject constructor(
    val navEntries: @JvmSuppressWildcards Set<NavEntry>,
    val dashboardCards: @JvmSuppressWildcards Set<DashboardCard>,
    val settingsEntries: @JvmSuppressWildcards Set<SettingsEntry>,
    val syncEntityMappers: @JvmSuppressWildcards Set<SyncEntityMapper>,
    val writeHooks: @JvmSuppressWildcards Set<WriteHook>,
    val pairLoginFields: @JvmSuppressWildcards Set<PairLoginField>,
    val startupEntries: @JvmSuppressWildcards Set<StartupEntry>,
    val taskFieldsEntries: @JvmSuppressWildcards Set<TaskFieldsEntry>,
    val taskInfoEntries: @JvmSuppressWildcards Set<TaskInfoEntry>,
    val completionEntries: @JvmSuppressWildcards Set<CompletionEntry>,
    val taskListEntries: @JvmSuppressWildcards Set<TaskListEntry>,
    val activityFieldsEntries: @JvmSuppressWildcards Set<ActivityFieldsEntry>,
    val activityListEntries: @JvmSuppressWildcards Set<ActivityListEntry>,
    val assetHubEntries: @JvmSuppressWildcards Set<AssetHubEntry>,
    val topBarEntries: @JvmSuppressWildcards Set<TopBarEntry>,
    val reportActionEntries: @JvmSuppressWildcards Set<ReportActionEntry>,
    val extraTilesEntries: @JvmSuppressWildcards Set<ExtraTilesEntry>,
    val assetDocumentsEntries: @JvmSuppressWildcards Set<AssetDocumentsEntry>
) : ViewModel()
