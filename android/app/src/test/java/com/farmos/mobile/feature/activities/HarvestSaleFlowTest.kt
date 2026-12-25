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
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.CashRowStore
import com.farmos.mobile.data.sync.CashSyncRowHandler
import com.farmos.mobile.data.sync.RoomSyncRecorder
import com.farmos.mobile.data.sync.SyncEnqueuer
import com.farmos.mobile.data.weigh.WeighSampleRepository
import com.farmos.mobile.feature.money.MoneyEnricher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * G24 proof: harvest credits stock, a simple sale takes stock out and carries the
 * money once with the Hub's satang, and selling more than is on hand asks first
 * and never goes below zero.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HarvestSaleFlowTest {

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var recorder: RoomSyncRecorder
    private lateinit var vm: QuickLogViewModel

    private val plant = AssetEntity(
        id = "plant-1", type = AssetType.PLANT, name = "Jasmine rice", status = AssetStatus.HEALTHY
    )
    private val bin = AssetEntity(
        id = "inv-rice", type = AssetType.INVENTORY_ITEM, name = "Milled rice", status = AssetStatus.HEALTHY
    )
    private val animal = AssetEntity(
        id = "animal-1", type = AssetType.ANIMAL, name = "Goat group", status = AssetStatus.HEALTHY
    )

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("activity_picker", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.syncKvDao().put(SyncKvEntity("device_id", "dev-g24"))
        recorder = RoomSyncRecorder(db, SyncEnqueuer {}, setOf(MoneyEnricher))
        db.assetDao().insert(plant)
        db.assetDao().insert(bin)
        db.inventoryDetailsDao().insert(
            InventoryDetailsEntity(bin.id, category = "Rice", quantity = 10.0, unit = "kg")
        )
        db.assetDao().insert(animal)
        db.animalDetailsDao().insert(
            AnimalDetailsEntity(animal.id, species = "Capra", isGroup = true, groupCount = 3)
        )
        vm = newViewModel()
        waitFor { vm.assets.value.size >= 3 }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun newViewModel(): QuickLogViewModel {
        val invDao = db.inventoryDetailsDao()
        val assetRepo = AssetRepository(db.assetDao(), db, recorder)
        val activityRepo = ActivityRepository(db.activityDao(), db, recorder)
        val store = StoreActivityUseCase(activityRepo, invDao, db, recorder)
        val harvest = RecordHarvestUseCase(invDao, db, recorder)
        val lifecycle = ActivityLifecycleUseCase(
            db.assetDao(), db.animalDetailsDao(), invDao, db, recorder
        )
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = store,
            recordHarvestUseCase = harvest,
            activityLifecycleUseCase = lifecycle,
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = recorder,
            photoStorage = PhotoStorageManager(context),
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            animalDetailsDao = db.animalDetailsDao(),
            pickerPrefs = ActivityPickerPreferences(context),
            undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), PhotoStorageManager(context), db),
            treatmentHoldRepository = TreatmentHoldRepository(db, recorder),
            weighSampleRepository = WeighSampleRepository(db, recorder),
            assetRepository = assetRepo,
            taskRepository = TaskRepository(db.taskDao(), db, recorder),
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

    private fun ops(entity: String): List<SyncOutboxEntity> =
        runBlocking { db.syncOutboxDao().getAll().filter { it.entity == entity } }

    private fun payload(op: SyncOutboxEntity) =
        Json.parseToJsonElement(op.payloadJson).jsonObject

    private fun quantitiesOf(op: SyncOutboxEntity): List<JsonObject> =
        (payload(op)["quantities"] as JsonArray).map { it.jsonObject }

    @Test
    fun harvestToStock_addsYieldToStock_andSyncsOneStockChange() = runBlocking {
        vm.setType(ActivityType.HARVEST)
        vm.setAssetId(plant.id)
        vm.setHarvestToInventoryId(bin.id)
        vm.setYieldUnit("kg")
        vm.setYieldKg("12")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("harvest should save", vm.saveFailed.value)

        assertEquals(22.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)
        assertEquals(1, db.activityDao().getAllOnce().size)
        val logOp = ops("log").single()
        val logQty = quantitiesOf(logOp).single()
        assertEquals("WEIGHT", logQty["measure"]!!.jsonPrimitive.content)
        assertEquals(12.0, logQty["value"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("kg", logQty["unit"]!!.jsonPrimitive.content)

        val assetOp = ops("asset").single()
        assertEquals(bin.id, assetOp.entityId)
        assertEquals(22.0, payload(assetOp)["details"]!!.jsonObject["quantity"]!!.jsonPrimitive.doubleOrNull)
    }

    @Test
    fun simpleSale_takesStockOut_andMoneyIsOneSatangExactHubEntry() = runBlocking {
        vm.setType(ActivityType.SALE)
        vm.setAssetId(bin.id)
        waitFor { vm.amountUnit.value == "kg" }
        vm.setAmountText("4")
        vm.setSaleMoneyText("1250.5")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("sale should save", vm.saveFailed.value)

        assertEquals(6.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)
        val activity = db.activityDao().getAllOnce().single()
        val rows = db.activityDao().getQuantitiesFor(activity.id)
        val soldRow = rows.single { it.measure == "QUANTITY" }
        assertEquals(4.0, soldRow.value, 0.0)
        assertEquals("kg", soldRow.unit)
        val moneyRow = rows.single { it.measure == "AMOUNT" }
        assertEquals(1250.5, moneyRow.value, 0.0)
        assertEquals("THB", moneyRow.unit)

        // One log op for the sale, one asset op for the stock drop (no second money or stock row).
        val logOp = ops("log").single()
        val assetOp = ops("asset").single()
        assertEquals(listOf("details.quantity"), changed(assetOp))
        assertEquals(6.0, payload(assetOp)["details"]!!.jsonObject["quantity"]!!.jsonPrimitive.doubleOrNull)

        val details = payload(logOp)["details"]!!.jsonObject
        assertEquals("1250.50", details["amount_thb"]!!.jsonPrimitive.contentOrNull)
        assertEquals("in", details["cash_direction"]!!.jsonPrimitive.contentOrNull)
        val syncedRows = quantitiesOf(logOp)
        assertEquals(2, syncedRows.size)
        val syncedQty = syncedRows.single { it["measure"]!!.jsonPrimitive.content == "QUANTITY" }
        assertEquals(4.0, syncedQty["value"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("kg", syncedQty["unit"]!!.jsonPrimitive.content)
        val syncedMoney = syncedRows.single { it["measure"]!!.jsonPrimitive.content == "AMOUNT" }
        assertEquals("THB", syncedMoney["unit"]!!.jsonPrimitive.content)
        assertEquals(1250.5, syncedMoney["value"]!!.jsonPrimitive.doubleOrNull)

        // The Hub's one cash entry for this log (amount Text -> Decimal 1250.50) comes
        // back once even when pulled twice, and the phone stores the same satang.
        val store = CashRowStore(db, SyncEnqueuer {}, context)
        assertTrue("sale writes no local cash row; the Hub log owns the one entry",
            store.listJson(CashRowStore.ENTITY_CASH).isEmpty())
        val handler = CashSyncRowHandler(db)
        val hubEntry = buildJsonObject {
            put("id", JsonPrimitive("hub-sale-1"))
            put("day", JsonPrimitive("2026-12-23"))
            put("direction", JsonPrimitive("in"))
            put("amount", JsonPrimitive("1250.50"))
            put("category", JsonPrimitive("crop_sales"))
            put("logId", JsonPrimitive(activity.id))
        }
        handler.onPull("cash_entry", "hub-sale-1", 5, false, hubEntry, emptySet(), 100)
        handler.onPull("cash_entry", "hub-sale-1", 5, false, hubEntry, emptySet(), 200)
        val cash = store.listJson(CashRowStore.ENTITY_CASH)
        assertEquals(1, cash.size)
        assertEquals("1250.50", cash[0]["amount"]!!.jsonPrimitive.content)
        assertEquals(activity.id, cash[0]["logId"]!!.jsonPrimitive.content)
    }

    @Test
    fun oversellStock_asks_thenCancelWritesNothing_andConfirmFloorsAtZero() = runBlocking {
        // Only 5 kg left, trying to sell 8 kg.
        db.inventoryDetailsDao().update(
            InventoryDetailsEntity(bin.id, category = "Rice", quantity = 5.0, unit = "kg")
        )
        vm.setType(ActivityType.SALE)
        vm.setAssetId(bin.id)
        waitFor { vm.amountUnit.value == "kg" }
        vm.setAmountText("8")
        vm.setSaleMoneyText("100")
        vm.save(null)
        waitFor { vm.oversellAsk.value != null }
        val ask = vm.oversellAsk.value!!
        assertEquals(OversellKind.STOCK, ask.kind)
        assertEquals(5.0, ask.available, 0.0)
        assertEquals(8.0, ask.requested, 0.0)
        assertEquals("kg", ask.unit)
        assertTrue("nothing is written before the question is answered", db.activityDao().getAllOnce().isEmpty())
        assertEquals(5.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)
        assertTrue("no sync op before confirmation", db.syncOutboxDao().getAll().isEmpty())

        vm.dismissOversell()
        assertNull(vm.oversellAsk.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())
        assertEquals(5.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)

        vm.save(null)
        waitFor { vm.oversellAsk.value != null }
        vm.confirmOversell(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("confirmed oversell saves", vm.saveFailed.value)
        assertEquals(1, db.activityDao().getAllOnce().size)
        assertEquals("stock floors at zero, never below", 0.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)
        val assetOp = ops("asset").single()
        assertEquals(0.0, payload(assetOp)["details"]!!.jsonObject["quantity"]!!.jsonPrimitive.doubleOrNull)
    }

    @Test
    fun oversellAnimalGroup_asks_thenConfirmShrinksToZeroAndMarksSold() = runBlocking {
        vm.setType(ActivityType.SALE)
        vm.setAssetId(animal.id)
        waitFor { vm.amountUnit.value == "heads" }
        vm.setAmountText("5")
        vm.setSaleMoneyText("250.00")
        vm.save(null)
        waitFor { vm.oversellAsk.value != null }
        val ask = vm.oversellAsk.value!!
        assertEquals(OversellKind.HEADS, ask.kind)
        assertEquals(3.0, ask.available, 0.0)
        assertEquals(5.0, ask.requested, 0.0)
        assertEquals(3, db.animalDetailsDao().getById(animal.id)!!.groupCount)

        vm.confirmOversell(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertEquals(0, db.animalDetailsDao().getById(animal.id)!!.groupCount)
        assertEquals(AssetStatus.SOLD, db.assetDao().getByIdOnce(animal.id)!!.status)
    }

    @Test
    fun saleRefusesBadUnitOrMissingMoney_beforeAnyWrite() = runBlocking {
        vm.setType(ActivityType.SALE)
        vm.setAssetId(bin.id)
        waitFor { vm.amountUnit.value == "kg" }
        vm.setAmountText("2")
        vm.setAmountUnit("L")
        vm.setSaleMoneyText("100")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertTrue(vm.saveFailed.value)
        assertEquals(R.string.activity_save_sale_unit_mismatch, vm.saveErrorRes.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())
        assertEquals(10.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)

        vm.setAmountUnit("kg")
        vm.setSaleMoneyText("")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertTrue(vm.saveFailed.value)
        assertEquals(R.string.activity_save_sale_money, vm.saveErrorRes.value)
        assertTrue(db.activityDao().getAllOnce().isEmpty())

        vm.setSaleMoneyText("50.50")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse(vm.saveFailed.value)
        assertEquals(1, db.activityDao().getAllOnce().size)
        assertEquals(8.0, db.inventoryDetailsDao().getById(bin.id)!!.quantity, 0.0)
    }

    @Test
    fun saleOfPlantWorks_andMarksItSoldWithOneMoneyLine() = runBlocking {
        vm.setType(ActivityType.SALE)
        vm.setAssetId(plant.id)
        waitFor { vm.amountUnit.value == "piece" }
        vm.setAmountText("1")
        vm.setSaleMoneyText("99.95")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("plant sale should save", vm.saveFailed.value)
        assertEquals(AssetStatus.SOLD, db.assetDao().getByIdOnce(plant.id)!!.status)
        val logOp = ops("log").single()
        val details = payload(logOp)["details"]!!.jsonObject
        assertEquals("99.95", details["amount_thb"]!!.jsonPrimitive.contentOrNull)
        assertEquals("in", details["cash_direction"]!!.jsonPrimitive.contentOrNull)
    }

    private fun changed(op: SyncOutboxEntity): List<String> =
        op.changedJson.removeSurrounding("[", "]").split(",")
            .map { it.trim().trim('"') }.filter { it.isNotEmpty() }
}
