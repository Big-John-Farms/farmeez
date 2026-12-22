package com.farmos.mobile.di

import app.farmeez.model.DashboardCard
import app.farmeez.model.NavEntry
import app.farmeez.sync.PayloadEnricher
import com.farmos.mobile.data.alarms.AlarmRepository
import com.farmos.mobile.data.alarms.AlarmSource
import com.farmos.mobile.data.sync.CashSyncRowHandler
import com.farmos.mobile.data.sync.UploadPreflight
import com.farmos.mobile.extension.ExtraTilesEntry
import com.farmos.mobile.extension.SyncPreflightEntry
import com.farmos.mobile.extension.SyncRowHandler
import com.farmos.mobile.feature.money.MoneyDashboardCard
import com.farmos.mobile.feature.money.MoneyEnricher
import com.farmos.mobile.feature.money.MoneyNavEntry
import com.farmos.mobile.feature.money.MoneyTileEntry
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Contributions of the simple cash book. */
@Module
@InstallIn(SingletonComponent::class)
object CoreMoneyModule {

    /** The Hub alarm reader behind the urgent alarm and its bar. */
    @Provides
    fun alarmSource(repo: AlarmRepository): AlarmSource = repo

    @Provides
    @IntoSet
    fun coreMoneyNavEntry(): NavEntry = MoneyNavEntry

    @Provides
    @IntoSet
    fun coreMoneyTileEntry(): ExtraTilesEntry = MoneyTileEntry

    @Provides
    @IntoSet
    fun coreMoneyDashboardCard(): DashboardCard = MoneyDashboardCard

    @Provides
    @IntoSet
    fun coreMoneyEnricher(): PayloadEnricher = MoneyEnricher

    @Provides
    @IntoSet
    fun coreCashSyncRowHandler(handler: CashSyncRowHandler): SyncRowHandler = handler

    @Provides
    @IntoSet
    fun coreUploadPreflight(preflight: UploadPreflight): SyncPreflightEntry = preflight
}
