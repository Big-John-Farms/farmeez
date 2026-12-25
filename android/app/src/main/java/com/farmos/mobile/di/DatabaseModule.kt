package com.farmos.mobile.di

import android.content.Context
import androidx.room.Room
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.DocumentDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.ExtRowDao
import com.farmos.mobile.data.local.dao.FarmProfileDao
import com.farmos.mobile.data.local.dao.FieldDetailsDao
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.NotificationDao
import com.farmos.mobile.data.local.dao.PhotoDao
import com.farmos.mobile.data.local.dao.PlantDetailsDao
import com.farmos.mobile.data.local.dao.ReminderDao
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.dao.WeatherCacheDao
import com.farmos.mobile.data.local.dao.HubAreaDao
import com.farmos.mobile.data.local.dao.HubUserDao
import com.farmos.mobile.data.local.dao.SyncKvDao
import com.farmos.mobile.data.local.dao.SyncOutboxDao
import com.farmos.mobile.data.local.dao.TreatmentHoldDao
import com.farmos.mobile.data.local.dao.WorkerDao
import com.farmos.mobile.data.sync.RoomSyncRecorder
import com.farmos.mobile.data.sync.SyncEnqueuer
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.data.sync.WorkManagerSyncEnqueuer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

// docs/04 §2 — Room database + DAO bindings. Single source of truth for the offline store.
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): FarmDatabase =
        Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .build()

    @Provides fun provideAssetDao(db: FarmDatabase): AssetDao = db.assetDao()
    @Provides fun provideActivityDao(db: FarmDatabase): ActivityDao = db.activityDao()
    @Provides fun providePlantDetailsDao(db: FarmDatabase): PlantDetailsDao = db.plantDetailsDao()
    @Provides fun provideAnimalDetailsDao(db: FarmDatabase): AnimalDetailsDao = db.animalDetailsDao()
    @Provides fun provideEquipmentDetailsDao(db: FarmDatabase): EquipmentDetailsDao = db.equipmentDetailsDao()
    @Provides fun provideInventoryDetailsDao(db: FarmDatabase): InventoryDetailsDao = db.inventoryDetailsDao()
    @Provides fun provideFieldDetailsDao(db: FarmDatabase): FieldDetailsDao = db.fieldDetailsDao()
    @Provides fun provideWorkerDao(db: FarmDatabase): WorkerDao = db.workerDao()
    @Provides fun provideTaskDao(db: FarmDatabase): TaskDao = db.taskDao()
    @Provides fun providePhotoDao(db: FarmDatabase): PhotoDao = db.photoDao()
    @Provides fun provideDocumentDao(db: FarmDatabase): DocumentDao = db.documentDao()
    @Provides fun provideReminderDao(db: FarmDatabase): ReminderDao = db.reminderDao()
    @Provides fun provideNotificationDao(db: FarmDatabase): NotificationDao = db.notificationDao()
    @Provides fun provideFarmProfileDao(db: FarmDatabase): FarmProfileDao = db.farmProfileDao()
    @Provides fun provideWeatherCacheDao(db: FarmDatabase): WeatherCacheDao = db.weatherCacheDao()
    @Provides fun provideSyncOutboxDao(db: FarmDatabase): SyncOutboxDao = db.syncOutboxDao()
    @Provides fun provideSyncKvDao(db: FarmDatabase): SyncKvDao = db.syncKvDao()
    @Provides fun provideHubAreaDao(db: FarmDatabase): HubAreaDao = db.hubAreaDao()
    @Provides fun provideHubUserDao(db: FarmDatabase): HubUserDao = db.hubUserDao()
    @Provides fun provideExtRowDao(db: FarmDatabase): ExtRowDao = db.extRowDao()
    @Provides fun provideTreatmentHoldDao(db: FarmDatabase): TreatmentHoldDao = db.treatmentHoldDao()
    @Provides @Singleton fun provideSyncRecorder(impl: RoomSyncRecorder): SyncRecorder = impl
    @Provides @Singleton fun provideSyncEnqueuer(impl: WorkManagerSyncEnqueuer): SyncEnqueuer = impl
    @Provides fun provideRecordHarvestUseCase(
        dao: InventoryDetailsDao,
        database: FarmDatabase,
        syncRecorder: SyncRecorder
    ): RecordHarvestUseCase = RecordHarvestUseCase(dao, database, syncRecorder)
}
