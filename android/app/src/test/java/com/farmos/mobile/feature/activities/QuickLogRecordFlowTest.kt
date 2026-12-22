package com.farmos.mobile.feature.activities

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.domain.RecordUndoManager
import com.farmos.mobile.data.domain.StoreActivityUseCase
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.media.CapturedPhotoRef
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.sync.NoopSyncRecorder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** B1-B7: the Record flow keeps one physical unit per type, saves no default 5, never
 * writes two AMOUNT rows, and Undo removes the activity, quantities and photos. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuickLogRecordFlowTest {

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var photoStorage: PhotoStorageManager
    private lateinit var pickerPrefs: ActivityPickerPreferences
    private lateinit var undoManager: RecordUndoManager
    private lateinit var vm: QuickLogViewModel

    private val animal = AssetEntity(id = "animal-1", type = AssetType.ANIMAL, name = "Moo Moo")
    private val plant = AssetEntity(id = "plant-1", type = AssetType.PLANT, name = "Jasmine rice")
    private val field = AssetEntity(id = "field-1", type = AssetType.FIELD, name = "Paddy 1")
    private val equipment = AssetEntity(id = "equip-1", type = AssetType.EQUIPMENT, name = "Pump")
    private val building = AssetEntity(id = "bld-1", type = AssetType.BUILDING, name = "Shed")
    private val inventory = AssetEntity(id = "inv-1", type = AssetType.INVENTORY_ITEM, name = "Feed bag")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("activity_picker", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        photoStorage = PhotoStorageManager(context)
        pickerPrefs = ActivityPickerPreferences(context)
        undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), photoStorage, db)
        runBlocking {
            db.assetDao().insert(animal)
            db.assetDao().insert(plant)
            db.assetDao().insert(field)
            db.assetDao().insert(equipment)
            db.assetDao().insert(building)
            db.assetDao().insert(inventory)
        }
        vm = newViewModel()
        waitFor { vm.assets.value.size >= 6 }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun newViewModel(): QuickLogViewModel {
        val assetRepo = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        val activityRepo = ActivityRepository(db.activityDao(), db, NoopSyncRecorder)
        val invDao = db.inventoryDetailsDao()
        val store = StoreActivityUseCase(activityRepo, invDao, db, NoopSyncRecorder)
        val harvest = RecordHarvestUseCase(invDao, db, NoopSyncRecorder)
        val lifecycle = ActivityLifecycleUseCase(
            db.assetDao(), db.animalDetailsDao(), invDao, db, NoopSyncRecorder
        )
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = store,
            recordHarvestUseCase = harvest,
            activityLifecycleUseCase = lifecycle,
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = NoopSyncRecorder,
            photoStorage = photoStorage,
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            pickerPrefs = pickerPrefs,
            undoManager = undoManager,
            assetRepository = assetRepo,
            savedStateHandle = SavedStateHandle()
        )
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    private fun saveAndWait(type: ActivityType, assetId: String, yield: String? = null) {
        vm.setType(type)
        vm.setAssetId(assetId)
        if (yield != null) vm.setYieldKg(yield)
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("save failed", vm.saveFailed.value)
    }

    private fun savedActivity() = runBlocking {
        val all = db.activityDao().getAllOnce()
        assertEquals(1, all.size)
        all.first()
    }

    private fun clearActivities() = runBlocking {
        db.activityDao().getAllOnce().forEach { db.activityDao().deleteById(it.id) }
    }

    @Test
    fun b1_physicalUnitPerType_andNoAmountForCheckFixNotePlant() = runBlocking {
        saveAndWait(ActivityType.FEED, animal.id, "5")
        var rows = db.activityDao().getQuantitiesFor(savedActivity().id)
        assertEquals(1, rows.size)
        assertEquals("AMOUNT", rows[0].measure)
        assertEquals("kg", rows[0].unit)
        assertEquals(5.0, rows[0].value, 0.0)
        clearActivities()
        vm.consumeSaved()

        saveAndWait(ActivityType.WATER, plant.id, "2")
        rows = db.activityDao().getQuantitiesFor(savedActivity().id)
        assertEquals(1, rows.size)
        assertEquals("L", rows[0].unit)
        clearActivities()
        vm.consumeSaved()

        saveAndWait(ActivityType.HARVEST, plant.id, "12")
        rows = db.activityDao().getQuantitiesFor(savedActivity().id)
        assertEquals(1, rows.size)
        assertEquals("WEIGHT", rows[0].measure)
        assertEquals("kg", rows[0].unit)
        clearActivities()
        vm.consumeSaved()

        saveAndWait(ActivityType.VACCINATE, animal.id, "4")
        rows = db.activityDao().getQuantitiesFor(savedActivity().id)
        assertEquals(1, rows.size)
        assertEquals("ml", rows[0].unit)
        clearActivities()
        vm.consumeSaved()

        // No-amount types: even a leftover value on the stepper must not be saved.
        for ((type, assetId) in listOf(
            ActivityType.INSPECTION to field.id,
            ActivityType.MAINTENANCE to equipment.id,
            ActivityType.NOTE to building.id,
            ActivityType.PLANT to plant.id
        )) {
            saveAndWait(type, assetId, "5")
            rows = db.activityDao().getQuantitiesFor(savedActivity().id)
            assertTrue("$type must save no quantity", rows.isEmpty())
            clearActivities()
            vm.consumeSaved()
        }
    }

    @Test
    fun b2_noDefaultFive_savesNothingUntilTouched_andRemembersLastAmountPerTypeAndPlace() = runBlocking {
        vm.setType(ActivityType.FEED)
        vm.setAssetId(animal.id)
        vm.prefillRecordAmount(ActivityType.FEED, animal.id)
        assertEquals("", vm.yieldKg.value) // no hard-coded 5

        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertTrue(db.activityDao().getQuantitiesFor(savedActivity().id).isEmpty())
        clearActivities()
        vm.consumeSaved()

        // After using 7 kg at this animal, the next Feed there starts at 7; another place does not.
        saveAndWait(ActivityType.FEED, animal.id, "7")
        vm.consumeSaved()
        vm.setType(ActivityType.FEED)
        vm.setAssetId(animal.id)
        vm.prefillRecordAmount(ActivityType.FEED, animal.id)
        assertEquals("7", vm.yieldKg.value)
        vm.prefillRecordAmount(ActivityType.FEED, "other-animal")
        assertEquals("", vm.yieldKg.value)
    }

    @Test
    fun b3_defaultWhereFitsType_andDoesNotGuessWhenMultipleChoices() {
        // Feed prefers the animal and picks it when it is the only choice.
        assertEquals(animal.id, defaultAssetIdFor(ActivityType.FEED, listOf(animal, plant)))
        // Water prefers plants/fields over animals.
        assertEquals(plant.id, defaultAssetIdFor(ActivityType.WATER, listOf(animal, plant)))
        // More than one fitting choice -> no guess.
        assertNull(defaultAssetIdFor(ActivityType.WATER, listOf(animal, plant, field)))
        // Two animals for feed -> no guess.
        val animal2 = animal.copy(id = "animal-2", name = "Goat")
        assertNull(defaultAssetIdFor(ActivityType.FEED, listOf(animal, animal2)))
        // Only one compatible choice overall may be chosen.
        assertEquals(plant.id, defaultAssetIdFor(ActivityType.NOTE, listOf(plant)))
        // Compatible assets include every type that supports the activity (Water: all three),
        // while the default still prefers plants/fields and never guesses between them.
        val compatible = compatibleAssetsFor(ActivityType.WATER, listOf(animal, plant, field))
        assertEquals(listOf(animal.id, plant.id, field.id), compatible.map { it.id })
    }

    @Test
    fun b4_when_savesChosenDate() = runBlocking {
        val zone = ZoneId.systemDefault()
        val chosen = LocalDate.now(zone).minusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        vm.setType(ActivityType.FEED)
        vm.setAssetId(animal.id)
        vm.setDate(chosen)
        vm.setYieldKg("3")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertEquals(chosen, savedActivity().startedAt)
    }

    @Test
    fun b5_attachedPhotosAreShownInState() {
        val full = File(context.filesDir, "b5-photo.jpg").apply { writeText("x") }
        val thumb = File(context.filesDir, "b5-photo-thumb.jpg").apply { writeText("y") }
        val ref = CapturedPhotoRef("b5-photo", full.absolutePath, thumb.absolutePath)
        vm.addPhotos(listOf(ref))
        waitFor { vm.capturedPhotos.value.size == 1 }
        assertEquals("b5-photo", vm.capturedPhotos.value.first().id)
        vm.removePhoto("b5-photo")
        assertTrue(vm.capturedPhotos.value.isEmpty())
    }

    @Test
    fun b6_undoAfterSave_deletesActivityQuantitiesAndPhotoFiles() = runBlocking {
        val full = File(context.filesDir, "b6-photo.jpg").apply { writeText("x") }
        val thumb = File(context.filesDir, "b6-photo-thumb.jpg").apply { writeText("y") }
        vm.addPhotos(listOf(CapturedPhotoRef("b6-photo", full.absolutePath, thumb.absolutePath)))
        vm.setType(ActivityType.FEED)
        vm.setAssetId(animal.id)
        vm.setYieldKg("3")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)

        val activity = savedActivity()
        assertTrue(db.activityDao().getQuantitiesFor(activity.id).isNotEmpty())
        assertEquals("b6-photo", db.photoDao().getById("b6-photo")?.id)
        assertEquals(activity.id, undoManager.undo.value?.activityId)

        assertTrue(undoManager.undoNow())
        assertNull(undoManager.undo.value)
        assertNull(db.activityDao().getByIdOnce(activity.id))
        assertTrue(db.activityDao().getQuantitiesFor(activity.id).isEmpty())
        assertNull(db.photoDao().getById("b6-photo"))
        assertFalse(full.exists())
        assertFalse(thumb.exists())
    }

    @Test
    fun b7_saleSpoilagePurchase_saveOnlyOneAmountRow() = runBlocking {
        vm.setType(ActivityType.PURCHASE)
        vm.setAssetId(inventory.id)
        vm.setYieldKg("5")
        vm.setAmountText("3")
        vm.setAmountUnit("kg")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)

        val rows = db.activityDao().getQuantitiesFor(savedActivity().id).filter { it.measure == "AMOUNT" }
        assertEquals(1, rows.size)
        assertEquals(3.0, rows[0].value, 0.0)
        assertEquals("kg", rows[0].unit)
    }

    @Test
    fun a5_harvest_unit_mismatch_fails_before_writing_activity_or_stock() = runBlocking {
        // Target inventory item is in kg; a yield recorded in a different unit must fail
        // loudly instead of saving the activity and silently skipping the stock credit.
        saveAndWait(ActivityType.HARVEST, plant.id, "12")
        val first = savedActivity()
        clearActivities()
        vm.consumeSaved()
        // Target stock item has no usable unit -> validation must fail before any write
        // instead of committing an activity whose stock credit is silently skipped.
        vm.setType(ActivityType.HARVEST)
        vm.setAssetId(plant.id)
        vm.setHarvestToInventoryId("missing-inv")
        vm.setYieldUnit("L")
        vm.setYieldKg("5")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertTrue("unknown harvest unit must fail closed", vm.saveFailed.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())
        assertNull(first.notes)
    }

    @Test
    fun harvestUnitMismatchIsRefusedBeforeAnyWrite() = runBlocking {
        db.assetDao().insert(AssetEntity(id = "inv-kg", type = AssetType.INVENTORY_ITEM, name = "Feed kg"))
        db.inventoryDetailsDao().insert(
            InventoryDetailsEntity("inv-kg", category = "Feed", quantity = 100.0, unit = "kg")
        )
        vm.setType(ActivityType.HARVEST)
        vm.setAssetId(plant.id)
        vm.setHarvestToInventoryId("inv-kg")
        vm.setYieldUnit("lb")
        vm.setYieldKg("10")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertTrue("a harvest unit mismatch must fail", vm.saveFailed.value)
        assertEquals(R.string.activity_save_harvest_unit_mismatch, vm.saveErrorRes.value)
        assertTrue("nothing is written", db.activityDao().getAllOnce().isEmpty())
    }

    @Test
    fun saleNeedsAPositiveWholeCount_andGroupCountShrinksByIt() = runBlocking {
        db.animalDetailsDao().insert(
            AnimalDetailsEntity(animal.id, species = "Bos", isGroup = true, groupCount = 5)
        )
        vm.setType(ActivityType.SALE)
        vm.setAssetId(animal.id)
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertTrue("a sale with no amount must fail", vm.saveFailed.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())
        assertEquals(5, db.animalDetailsDao().getById(animal.id)!!.groupCount)

        vm.setAmountText("2")
        vm.save(null)
        waitFor { vm.saved.value }
        assertEquals(3, db.animalDetailsDao().getById(animal.id)!!.groupCount)
    }

    @Test
    fun spoilageUnitMismatchRollsBackTheWholeRecord() = runBlocking {
        db.inventoryDetailsDao().insert(
            InventoryDetailsEntity(inventory.id, category = "Feed", quantity = 10.0, unit = "kg")
        )
        vm.setType(ActivityType.SPOILAGE)
        vm.setAssetId(inventory.id)
        vm.setAmountText("5")
        vm.setAmountUnit("ton")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertTrue(vm.saveFailed.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())
        assertEquals(10.0, db.inventoryDetailsDao().getById(inventory.id)!!.quantity, 0.0)
    }

    @Test
    fun birthKeepsTheLoggedDate() = runBlocking {
        db.animalDetailsDao().insert(AnimalDetailsEntity(animal.id, species = "Bos"))
        val zone = ZoneId.systemDefault()
        val chosen = LocalDate.now(zone).minusDays(30).atStartOfDay(zone).toInstant().toEpochMilli()
        vm.setType(ActivityType.BIRTH)
        vm.setAssetId(animal.id)
        vm.setDate(chosen)
        vm.save(null)
        waitFor { vm.saved.value }
        assertEquals(chosen, db.animalDetailsDao().getById(animal.id)!!.birthDate)
    }
}
