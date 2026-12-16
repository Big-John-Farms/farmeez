package app.farmeez.go.di

import android.content.Context
import androidx.room.Room
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.ActivityDao
import app.farmeez.go.data.local.dao.AnimalDetailsDao
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.DocumentDao
import app.farmeez.go.data.local.dao.EquipmentDetailsDao
import app.farmeez.go.data.local.dao.FarmProfileDao
import app.farmeez.go.data.local.dao.FieldDetailsDao
import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.local.dao.NotificationDao
import app.farmeez.go.data.local.dao.PhotoDao
import app.farmeez.go.data.local.dao.PlantDetailsDao
import app.farmeez.go.data.local.dao.ReminderDao
import app.farmeez.go.data.local.dao.TaskDao
import app.farmeez.go.data.local.dao.WeatherCacheDao
import app.farmeez.go.data.local.dao.WorkerDao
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
            .addMigrations(
                FarmDatabase.MIGRATION_1_2,
                FarmDatabase.MIGRATION_2_3,
                FarmDatabase.MIGRATION_3_4
            )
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
}
