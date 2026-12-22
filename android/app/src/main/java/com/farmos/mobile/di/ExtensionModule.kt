package com.farmos.mobile.di

import app.farmeez.model.DashboardCard
import app.farmeez.model.NavEntry
import app.farmeez.model.PairLoginField
import app.farmeez.model.SettingsEntry
import app.farmeez.sync.SyncEntityMapper
import app.farmeez.sync.WriteHook
import app.farmeez.sync.PayloadEnricher
import com.farmos.mobile.extension.ActivityFieldsEntry
import com.farmos.mobile.extension.ActivityListEntry
import com.farmos.mobile.extension.AssetDocumentsEntry
import com.farmos.mobile.extension.AssetHubEntry
import com.farmos.mobile.extension.CompletionEntry
import com.farmos.mobile.extension.ExtraTilesEntry
import com.farmos.mobile.extension.ReportActionEntry
import com.farmos.mobile.extension.StartupEntry
import com.farmos.mobile.extension.SyncPreflightEntry
import com.farmos.mobile.extension.SyncRowHandler
import com.farmos.mobile.extension.TaskFieldsEntry
import com.farmos.mobile.extension.TaskInfoEntry
import com.farmos.mobile.extension.TaskListEntry
import com.farmos.mobile.extension.TaskListFilterEntry
import com.farmos.mobile.extension.TopBarEntry
import dagger.Module
import dagger.multibindings.Multibinds
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Extension contribution points (core). Core contributes its own elements in
 * app code later; extension modules add theirs with @IntoSet bindings.
 * An absent extension simply leaves these sets without its entries.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ExtensionModule {

    @Multibinds
    abstract fun navEntries(): Set<NavEntry>

    @Multibinds
    abstract fun dashboardCards(): Set<DashboardCard>

    @Multibinds
    abstract fun settingsEntries(): Set<SettingsEntry>

    @Multibinds
    abstract fun syncEntityMappers(): Set<SyncEntityMapper>

    @Multibinds
    abstract fun writeHooks(): Set<WriteHook>

    @Multibinds
    abstract fun pairLoginFields(): Set<PairLoginField>

    @Multibinds
    abstract fun startupEntries(): Set<StartupEntry>

    @Multibinds
    abstract fun taskFieldsEntries(): Set<TaskFieldsEntry>

    @Multibinds
    abstract fun taskInfoEntries(): Set<TaskInfoEntry>

    @Multibinds
    abstract fun completionEntries(): Set<CompletionEntry>

    @Multibinds
    abstract fun taskListEntries(): Set<TaskListEntry>

    @Multibinds
    abstract fun activityFieldsEntries(): Set<ActivityFieldsEntry>

    @Multibinds
    abstract fun activityListEntries(): Set<ActivityListEntry>

    @Multibinds
    abstract fun assetHubEntries(): Set<AssetHubEntry>

    @Multibinds
    abstract fun topBarEntries(): Set<TopBarEntry>

    @Multibinds
    abstract fun reportActionEntries(): Set<ReportActionEntry>

    @Multibinds
    abstract fun extraTilesEntries(): Set<ExtraTilesEntry>

    @Multibinds
    abstract fun payloadEnrichers(): Set<PayloadEnricher>

    @Multibinds
    abstract fun taskListFilterEntries(): Set<TaskListFilterEntry>

    @Multibinds
    abstract fun syncRowHandlers(): Set<SyncRowHandler>

    @Multibinds
    abstract fun syncPreflightEntries(): Set<SyncPreflightEntry>

    @Multibinds
    abstract fun assetDocumentsEntries(): Set<AssetDocumentsEntry>
}
