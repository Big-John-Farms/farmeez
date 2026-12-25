package com.farmos.mobile.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.local.FarmDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The demo seed runs once: two callers at the same time still leave five assets. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeedDataInitializerTest {
    private lateinit var db: FarmDatabase
    private lateinit var seeder: SeedDataInitializer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        seeder = SeedDataInitializer(
            db, db.assetDao(), db.plantDetailsDao(), db.animalDetailsDao(), db.equipmentDetailsDao(),
            db.inventoryDetailsDao(), db.fieldDetailsDao(), db.taskDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun two_seeders_at_once_still_make_five_assets() = runBlocking {
        coroutineScope {
            repeat(2) { launch(Dispatchers.IO) { seeder.seedIfEmpty() } }
        }
        assertEquals(5, db.assetDao().count())
        // A later call adds nothing either.
        seeder.seedIfEmpty()
        assertEquals(5, db.assetDao().count())
    }
}
