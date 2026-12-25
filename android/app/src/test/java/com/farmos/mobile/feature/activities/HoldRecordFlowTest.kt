package com.farmos.mobile.feature.activities

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.R
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.domain.RecordUndoManager
import com.farmos.mobile.data.domain.StoreActivityUseCase
import com.farmos.mobile.data.holds.TreatmentHoldRepository
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AnimalRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.sync.NoopSyncRecorder
import com.farmos.mobile.feature.animals.AnimalDetailViewModel
import com.farmos.mobile.data.holds.HoldGateKind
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.farmos.mobile.data.repository.TaskRepository
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * proof on the record screen: the days typed from the label store the hold, the field is
 * never filled in, a sale or slaughter during a hold is always warned (also offline), and a
 * retried save stores one hold.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HoldRecordFlowTest {

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var holdRepository: TreatmentHoldRepository
    private lateinit var undoManager: RecordUndoManager
    private lateinit var vm: QuickLogViewModel

    private val animal = AssetEntity(
        id = "animal-1", type = AssetType.ANIMAL, name = "Moo Moo", status = AssetStatus.HEALTHY
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        holdRepository = TreatmentHoldRepository(db, NoopSyncRecorder)
        undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), PhotoStorageManager(context), db)
        runBlocking {
            db.assetDao().insert(animal)
            db.animalDetailsDao().insert(AnimalDetailsEntity(animal.id, species = "Bos", isGroup = false))
        }
        vm = newViewModel()
        waitFor { vm.assets.value.any { it.id == animal.id } }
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
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = StoreActivityUseCase(activityRepo, invDao, db, NoopSyncRecorder),
            recordHarvestUseCase = RecordHarvestUseCase(invDao, db, NoopSyncRecorder),
            activityLifecycleUseCase = ActivityLifecycleUseCase(
                db.assetDao(), db.animalDetailsDao(), invDao, db, NoopSyncRecorder
            ),
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = NoopSyncRecorder,
            photoStorage = PhotoStorageManager(context),
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            animalDetailsDao = db.animalDetailsDao(),
            pickerPrefs = ActivityPickerPreferences(context),
            undoManager = undoManager,
            treatmentHoldRepository = holdRepository,
            weighSampleRepository = com.farmos.mobile.data.weigh.WeighSampleRepository(db, NoopSyncRecorder),
            assetRepository = assetRepo,
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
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

    private fun insertHold(
        id: String = "hub-hold",
        release: String? = "2099-01-01",
        releasedAt: String? = null
    ) = runBlocking {
        db.treatmentHoldDao().upsert(
            TreatmentHoldEntity(
                id = id, assetId = animal.id, productName = "Oxytetracycline",
                reason = "Wound", outputType = "meat", treatedOn = "2026-12-20",
                releaseDate = release, releaseSource = "Product label",
                releasedAt = releasedAt, rev = 3
            )
        )
    }

    private fun localDay(millis: Long = System.currentTimeMillis()): String =
        java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    @Test
    fun daysFromTheLabelStoreTheHold_andTheFieldStartsEmpty() = runBlocking {
        // Never prefilled: the days field is empty before the farmer types.
        assertEquals("", vm.holdDays.value)
        val zone = ZoneId.systemDefault()
        val treated = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        vm.setType(ActivityType.VACCINATE)
        vm.setAssetId(animal.id)
        vm.setDate(treated)
        vm.setHoldProduct("Oxytetracycline")
        vm.setHoldReason("Wound")
        vm.setHoldSource("Product label")
        vm.setHoldDays("14")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)

        val holds = db.treatmentHoldDao().getAllOnce()
        assertEquals(1, holds.size)
        val expected = LocalDate.now(zone).plusDays(14).toString()
        assertEquals(expected, holds[0].releaseDate)
        assertEquals("meat", holds[0].outputType)
        assertEquals("Product label", holds[0].releaseSource)
        assertNull(holds[0].releasedAt)
        assertEquals(1, db.activityDao().getAllOnce().size)
    }

    @Test
    fun noDaysMeansNoDateYet() = runBlocking {
        vm.setType(ActivityType.VACCINATE)
        vm.setAssetId(animal.id)
        vm.setHoldProduct("Oxytetracycline")
        vm.setHoldReason("Wound")
        vm.setHoldSource("Product label")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        val hold = db.treatmentHoldDao().getAllOnce().single()
        assertNull("a blank days field is an unknown date, never a guess", hold.releaseDate)
    }

    @Test
    fun everySaleDuringAHoldIsWarned_andOnlyRecordsAfterAnyway() = runBlocking {
        insertHold()
        vm.setType(ActivityType.SALE)
        vm.setAssetId(animal.id)
        vm.setAmountText("1")
        vm.setSaleMoneyText("100")
        vm.save(null)
        waitFor { vm.holdWarning.value != null }
        assertEquals(HoldGateKind.BLOCKED, vm.holdWarning.value!!.kind)
        assertTrue("nothing is stored before the warning is answered", db.activityDao().getAllOnce().isEmpty())
        assertFalse(vm.saved.value)

        vm.recordAnyway(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertEquals(1, db.activityDao().getAllOnce().size)
        // Record anyway keeps the incident record but does not mark the animal sold.
        val after = db.assetDao().getByIdOnce(animal.id)!!
        assertEquals(AssetStatus.HEALTHY, after.status)
        assertEquals(R.string.record_saved_hold_review, vm.saveNoticeRes.value)
        assertEquals(
            "Saved for the owner to check. The animal is not sold and no money was added.",
            context.getString(vm.saveNoticeRes.value!!)
        )
        assertEquals(
            "Today's undo bar shows the same message, not a plain Saved",
            R.string.record_saved_hold_review,
            undoManager.undo.value?.messageRes
        )
    }

    @Test
    fun recordAnywayOnAGroupHoldDoesNotReduceTheGroupCount() = runBlocking {
        val group = AssetEntity(
            id = "group-1", type = AssetType.ANIMAL, name = "Goat group", status = AssetStatus.HEALTHY
        )
        db.assetDao().insert(group)
        db.animalDetailsDao().insert(
            AnimalDetailsEntity(group.id, species = "Capra", isGroup = true, groupCount = 5)
        )
        db.treatmentHoldDao().upsert(
            TreatmentHoldEntity(
                id = "hub-hold-group", assetId = group.id, productName = "Oxytetracycline",
                reason = "Wound", outputType = "meat", treatedOn = "2026-12-20",
                releaseDate = "2099-01-01", releaseSource = "Product label",
                releasedAt = null, rev = 3
            )
        )
        waitFor { vm.assets.value.any { it.id == group.id } }
        vm.setType(ActivityType.SALE)
        vm.setAssetId(group.id)
        vm.setAmountText("2")
        vm.setSaleMoneyText("200")
        vm.save(null)
        waitFor { vm.holdWarning.value != null }
        vm.recordAnyway(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertEquals(1, db.activityDao().getAllOnce().count { it.assetId == group.id })
        val afterDetails = db.animalDetailsDao().getById(group.id)!!
        assertEquals(5, afterDetails.groupCount)
        assertEquals(AssetStatus.HEALTHY, db.assetDao().getByIdOnce(group.id)!!.status)
    }

    @Test
    fun recordAnywayKeepsTheSuppliesThatWereUsed() = runBlocking {
        insertHold()
        val feed = AssetEntity(
            id = "feed-1", type = AssetType.INVENTORY_ITEM, name = "Feed", status = AssetStatus.HEALTHY
        )
        db.assetDao().insert(feed)
        db.inventoryDetailsDao().insert(InventoryDetailsEntity(assetId = feed.id, category = "feed", quantity = 10.0, unit = "kg"))
        vm.setType(ActivityType.SALE)
        vm.setAssetId(animal.id)
        vm.setAmountText("1")
        vm.setSaleMoneyText("100")
        vm.addInventoryRow()
        val row = vm.inventoryRows.value.single().id
        vm.setInventoryRowAsset(row, feed.id)
        vm.setInventoryRowUnit(row, "kg")
        vm.setInventoryRowQuantity(row, "2")
        vm.save(null)
        waitFor { vm.holdWarning.value != null }
        vm.recordAnyway(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        // The supplies are gone, but the animal still waits for the owner.
        assertEquals(8.0, db.inventoryDetailsDao().getById(feed.id)!!.quantity, 0.001)
        assertEquals(AssetStatus.HEALTHY, db.assetDao().getByIdOnce(animal.id)!!.status)
    }

    @Test
    fun aSaleWithoutAHoldIsNotWarned() = runBlocking {
        vm.setType(ActivityType.SALE)
        vm.setAssetId(animal.id)
        vm.setAmountText("1")
        vm.setSaleMoneyText("100")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertNull(vm.holdWarning.value)
        assertNull("a normal completed sale has no owner-review notice", vm.saveNoticeRes.value)
    }

    @Test
    fun aHoldWithNoDateWarnsAsNotYet() = runBlocking {
        insertHold(release = null)
        vm.setType(ActivityType.BUTCHER)
        vm.setAssetId(animal.id)
        vm.save(null)
        waitFor { vm.holdWarning.value != null }
        assertEquals(HoldGateKind.UNKNOWN_DATE, vm.holdWarning.value!!.kind)
        vm.dismissHoldWarning()
        assertNull(vm.holdWarning.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())
    }

    @Test
    fun aReleasedHubHoldDoesNotWarn() = runBlocking {
        insertHold(releasedAt = "2026-12-21T10:00:00Z")
        vm.setType(ActivityType.SALE)
        vm.setAssetId(animal.id)
        vm.setAmountText("1")
        vm.setSaleMoneyText("100")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertNull(vm.holdWarning.value)
    }

    @Test
    fun aFailedHoldSaveRollsBackTheRecord_andTheRetryStoresOneHold() = runBlocking {
        vm.setType(ActivityType.VACCINATE)
        vm.setAssetId(animal.id)
        vm.setHoldReason("Wound")
        vm.setHoldDays("7")
        vm.setHoldSource("Product label")
        vm.setHoldProduct("x".repeat(129)) // too long: the Hub would refuse it
        vm.save(null)
        waitFor { vm.saveFailed.value }
        assertTrue(db.activityDao().getAllOnce().isEmpty())
        assertTrue(db.treatmentHoldDao().getAllOnce().isEmpty())

        vm.setHoldProduct("Oxytetracycline")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(
            "saved=${vm.saved.value} saveErrorRes=${vm.saveErrorRes.value} holdErrorRes=${vm.holdErrorRes.value}",
            vm.saveFailed.value
        )
        assertEquals(1, db.activityDao().getAllOnce().size)
        assertEquals(1, db.treatmentHoldDao().getAllOnce().size)
    }

    @Test
    fun slaughterOnTheAnimalScreenIsWarnedFirst() = runBlocking {
        insertHold()
        val animalRepo = AnimalRepository(db.assetDao(), db.animalDetailsDao(), db, NoopSyncRecorder)
        val activityRepo = ActivityRepository(db.activityDao(), db, NoopSyncRecorder)
        val animalVm = AnimalDetailViewModel(
            animalRepository = animalRepo,
            activityRepository = activityRepo,
            treatmentHoldRepository = holdRepository,
            weighSampleRepository = com.farmos.mobile.data.weigh.WeighSampleRepository(db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("assetId" to animal.id))
        )
        waitFor { animalVm.uiState.value is com.farmos.mobile.feature.animals.AnimalDetailUiState.Success }
        animalVm.butcher()
        waitFor { animalVm.holdWarning.value != null }
        assertEquals(AssetStatus.HEALTHY, db.assetDao().getByIdOnce(animal.id)!!.status)

        animalVm.butcherAnyway()
        waitFor { animalVm.undoButcher.value != null }
        assertEquals(AssetStatus.RETIRED, db.assetDao().getByIdOnce(animal.id)!!.status)
    }
}
