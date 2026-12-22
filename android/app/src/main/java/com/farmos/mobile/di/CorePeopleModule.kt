package com.farmos.mobile.di

import app.farmeez.model.NavEntry
import app.farmeez.model.PairLoginField
import app.farmeez.sync.PayloadEnricher
import com.farmos.mobile.feature.people.CoreActivityFieldsEntry
import com.farmos.mobile.feature.people.CoreActivityListEntry
import com.farmos.mobile.feature.people.CoreTaskCompletionEntry
import com.farmos.mobile.feature.people.CoreTaskFieldsEntry
import com.farmos.mobile.feature.people.CoreTaskInfoEntry
import com.farmos.mobile.feature.people.CoreTaskListEntry
import com.farmos.mobile.feature.people.PinLoginField
import com.farmos.mobile.feature.people.TaskListFilter
import com.farmos.mobile.feature.people.TaskPayloadEnricher
import com.farmos.mobile.feature.workers.WorkersAssetHubEntry
import com.farmos.mobile.feature.workers.WorkersNavEntry
import com.farmos.mobile.feature.workers.WorkersTileEntry
import com.farmos.mobile.feature.workers.WorkersTopBarEntry
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.extension.ActivityFieldsEntry
import com.farmos.mobile.extension.ActivityListEntry
import com.farmos.mobile.extension.AssetHubEntry
import com.farmos.mobile.extension.CompletionEntry
import com.farmos.mobile.extension.ExtraTilesEntry
import com.farmos.mobile.extension.TaskFieldsEntry
import com.farmos.mobile.extension.TaskInfoEntry
import com.farmos.mobile.extension.TaskListEntry
import com.farmos.mobile.extension.TaskListFilterEntry
import com.farmos.mobile.extension.TopBarEntry
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** M2.5 core registrations: helpers, task reminders/assignment and person fields. */
@Module
@InstallIn(SingletonComponent::class)
object CorePeopleModule {

    @Provides
    @IntoSet
    fun coreWorkersNavEntry(): NavEntry = WorkersNavEntry

    @Provides
    @IntoSet
    fun coreWorkersAssetHubEntry(): AssetHubEntry = WorkersAssetHubEntry

    @Provides
    @IntoSet
    fun coreWorkersTopBarEntry(): TopBarEntry = WorkersTopBarEntry

    @Provides
    @IntoSet
    fun coreWorkersTileEntry(): ExtraTilesEntry = WorkersTileEntry

    @Provides
    @IntoSet
    fun coreTaskFieldsEntry(): TaskFieldsEntry = CoreTaskFieldsEntry

    @Provides
    @IntoSet
    fun coreTaskInfoEntry(): TaskInfoEntry = CoreTaskInfoEntry

    @Provides
    @IntoSet
    fun coreTaskCompletionEntry(): CompletionEntry = CoreTaskCompletionEntry

    @Provides
    @IntoSet
    fun coreTaskListEntry(): TaskListEntry = CoreTaskListEntry

    @Provides
    @IntoSet
    fun coreActivityFieldsEntry(): ActivityFieldsEntry = CoreActivityFieldsEntry

    @Provides
    @IntoSet
    fun coreActivityListEntry(): ActivityListEntry = CoreActivityListEntry

    @Provides
    @IntoSet
    fun corePinLoginField(): PairLoginField = PinLoginField

    @Provides
    @IntoSet
    fun coreTaskPayloadEnricher(workerRepository: WorkerRepository): PayloadEnricher =
        TaskPayloadEnricher(workerRepository)

    @Provides
    @IntoSet
    fun coreTaskListFilter(): TaskListFilterEntry = TaskListFilter
}
