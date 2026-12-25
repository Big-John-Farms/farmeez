package com.farmos.mobile.data.sync

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.SyncOp
import app.farmeez.model.SyncOpResult
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import app.farmeez.sync.HubApi
import app.farmeez.sync.HubApiException
import app.farmeez.sync.PendingSyncOp
import app.farmeez.sync.SyncBackend
import app.farmeez.sync.coalescePendingOps
import app.farmeez.sync.SyncEngine
import app.farmeez.sync.SyncState
import app.farmeez.sync.SyncStatus
import app.farmeez.sync.createHubApi
import app.farmeez.sync.rootCaDer
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.SeedDataInitializer
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.CompleteTaskUseCase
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
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.InventoryRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.data.weigh.WeighSampleRepository
import com.farmos.mobile.feature.activities.QuickLogViewModel
import com.farmos.mobile.data.holds.HoldGateRules
import com.farmos.mobile.feature.money.MoneyEnricher
import com.farmos.mobile.feature.people.TaskPayloadEnricher
import com.farmos.mobile.feature.today.TodayViewModel
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * proof (plan section /Gate, ten jobs 1, 2, 3, 4, 6 and 7):
 * record each job with airplane mode on (network disabled in the sync backend, so the
 * outbox keeps the operation and no Hub call runs), then sync the real Go stack
 * (Room -> RoomSyncBackend -> SyncEngine -> KtorHubApi with pinned TLS) to a throwaway
 * Hub. Every test checks 0 lost, 0 doubled (the same outbox ops pushed again change
 * nothing) and equal figures on the phone and the Hub.
 *
 * The throwaway Hub is started by tools/e2e/run_offline_jobs_e2e.py (adapted from the
 * Hub's tests/e2e/run_pairing_e2e.py) which exports:
 *   GO_E2E_HUB_URL, GO_E2E_CA_FILE, GO_E2E_OWNER_TOKEN
 * Without those variables the class is skipped (normal unit test runs stay offline).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineJobsHubSyncTest {
    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var tokens: FakeTokens
    private lateinit var pairing: PairingRepository
    private lateinit var recorder: RoomSyncRecorder
    private lateinit var ownerApi: HubApi
    private lateinit var hubUrl: String
    private lateinit var hubId: String
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class FakeTokens : TokenStore {
        var token: String? = null
        override suspend fun saveToken(token: String) { this.token = token }
        override suspend fun loadToken(): String? = token
        override suspend fun clearToken() { token = null }
    }

    /** Simulates airplane mode: the app's network gate says no network and no call leaves. */
    private class NetworkGateBackend(
        private val delegate: SyncBackend,
        var online: Boolean
    ) : SyncBackend by delegate {
        override suspend fun networkAllowed(): Boolean = online
    }

    @Before
    fun setUp() = runBlocking {
        val env = System.getenv()
        hubUrl = env["GO_E2E_HUB_URL"].orEmpty().trimEnd('/')
        val caFile = env["GO_E2E_CA_FILE"].orEmpty()
        val ownerToken = env["GO_E2E_OWNER_TOKEN"].orEmpty()
        assumeTrue(
            "Set GO_E2E_HUB_URL, GO_E2E_CA_FILE and GO_E2E_OWNER_TOKEN (run tools/e2e/run_offline_jobs_e2e.py)",
            hubUrl.isNotBlank() && caFile.isNotBlank() && ownerToken.isNotBlank() &&
                File(caFile).isFile && ownerToken.isNotBlank()
        )
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("activity_picker", Context.MODE_PRIVATE).edit().clear().commit()
        UserPrefsRepository(context).setDemoMode(false)
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        val caDer = rootCaDer(File(caFile).readBytes())
        val httpClient = PinnedTrust.okHttpClient(caDer)
        ownerApi = createHubApi(httpClient, hubUrl) { ownerToken }
        tokens = FakeTokens()
        pairing = PairingRepository(db, tokens)
        recorder = RoomSyncRecorder(
            db,
            SyncEnqueuer.NONE,
            setOf(MoneyEnricher, TaskPayloadEnricher(WorkerRepository(db.workerDao())))
        )
        seedCode = 0
        val info = ownerApi.hubInfo()
        hubId = info.hubId
        val code = (ownerApi.hubSend("POST", "/api/pair/codes", buildJsonObject {}) as JsonObject)
            .str("code") ?: error("no pairing code from Hub")
        val prepared = PreparedPairing(
            hubUrl = hubUrl,
            hubId = info.hubId,
            hubName = info.name,
            caDer = caDer,
            code = code,
            singleScan = true
        )
        val paired = pairing.pair(prepared, username = "", password = null)
        assertEquals("owner", paired.role)
    }

    @After
    fun tearDown() {
        bg.cancel()
        if (::db.isInitialized) db.close()
        Dispatchers.resetMain()
    }

    // ── The six jobs ───────────────────────────────────────────────────────

    @Test
    fun job1_morningCheck_taskDoneOfflineSyncsOnceAndTodayCountsMatchHub() = runBlocking {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val lateTask = TaskEntity(
            id = uuid(), title = "Check water pump", dueDate = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 43_200_000L
        )
        val todayTask = TaskEntity(
            id = uuid(), title = "Check the pond", dueDate = dayEnd - 60_000L
        )
        val taskRepo = TaskRepository(db.taskDao(), db, recorder)
        db.withTransaction {
            db.taskDao().insert(lateTask)
            recorder.task(lateTask.id, "upsert")
            db.taskDao().insert(todayTask)
            recorder.task(todayTask.id, "upsert")
        }
        assertSynced(sync(online = true))

        val vm = TodayViewModel(
            taskRepository = taskRepo,
            completeTaskUseCase = CompleteTaskUseCase(taskRepo),
            recordUndoManager = RecordUndoManager(db.activityDao(), db.photoDao(), PhotoStorageManager(context), db),
            pairingRepository = pairing,
            prefsRepository = UserPrefsRepository(context),
            seedDataInitializer = SeedDataInitializer(
                db, db.assetDao(), db.plantDetailsDao(), db.animalDetailsDao(),
                db.equipmentDetailsDao(), db.inventoryDetailsDao(), db.fieldDetailsDao(), db.taskDao()
            ),
            assetRepository = AssetRepository(db.assetDao(), db, recorder),
            activityRepository = ActivityRepository(db.activityDao(), db, recorder)
        )
        bg.launch { vm.state.collect {} }
        waitFor {
            vm.state.value.late.any { it.id == lateTask.id } &&
                vm.state.value.todo.any { it.id == todayTask.id } &&
                vm.state.value.done.none { it.id == todayTask.id || it.id == lateTask.id }
        }

        // Airplane mode: tick the morning job on Today.
        vm.finish(todayTask)
        waitFor { db.taskDao().getByIdOnce(todayTask.id)?.status == TaskStatus.COMPLETED }
        val held = pendingRows()
        assertEquals(listOf("task"), held.map { it.entity })
        assertEquals(listOf("complete"), held.map { it.action })
        waitFor {
            vm.state.value.done.any { it.id == todayTask.id } &&
                vm.state.value.todo.none { it.id == todayTask.id } &&
                vm.state.value.late.any { it.id == lateTask.id }
        }

        assertOfflineHolds()
        assertEquals("the offline tick must not reach the Hub yet",
            "pending", hubJson("/api/logs/${todayTask.id}").str("status"))

        assertSynced(sync(online = true))
        val hubDone = hubJson("/api/logs/${todayTask.id}")
        assertEquals("done", hubDone.str("status"))
        assertNotNull(hubDone.str("completed_at") ?: hubDone.str("completedAt"))
        assertEquals("pending", hubJson("/api/logs/${lateTask.id}").str("status"))
        val hubDoneCount = hubGetArray("/api/tasks?status=done&limit=1000")
            .map { it.jsonObject }.count { it.str("id") == todayTask.id || it.str("id") == lateTask.id }
        assertEquals(1, hubDoneCount)
        val phoneTask = db.taskDao().getByIdOnce(todayTask.id)!!
        assertEquals(TaskStatus.COMPLETED, phoneTask.status)
        assertEquals("done", hubDone.str("status"))
        // The phone's done count equals the Hub's finished records for these two jobs.
        assertEquals(1, vm.state.value.done.count { it.id == todayTask.id })
        assertTrue(db.taskDao().getOverdue(System.currentTimeMillis()).first().any { it.id == lateTask.id })

        // 0 doubled: re-push the exact outbox op; Hub stays with one finished task.
        replay(held)
        assertSynced(sync(online = true))
        assertEquals("done", hubJson("/api/logs/${todayTask.id}").str("status"))
        assertEquals("pending", hubJson("/api/logs/${lateTask.id}").str("status"))
        assertEquals(1, vm.state.value.done.count { it.id == todayTask.id })
        assertEquals(1, held.size)
    }

    @Test
    fun job2_feedPond_offlineRecordSyncsStockAndTaskOnce() = runBlocking {
        val fishId = uuid()
        val feedId = uuid()
        val taskId = uuid()
        seedAnimal(fishId, "Pond fish", AnimalDetailsEntity(assetId = fishId, species = "Oreochromis", isGroup = true, groupCount = 100))
        InventoryRepository(db.assetDao(), db.inventoryDetailsDao(), db, recorder).insert(
            AssetEntity(id = feedId, type = AssetType.INVENTORY_ITEM, name = "Feed bag", qrCodeId = newCode(), status = AssetStatus.HEALTHY),
            InventoryDetailsEntity(assetId = feedId, category = "Feed", quantity = 100.0, unit = "bag", unitCost = 10.0)
        )
        val task = TaskEntity(id = taskId, title = "Feed the pond", assetId = fishId, dueDate = System.currentTimeMillis() - 3_600_000L)
        db.withTransaction {
            db.taskDao().insert(task)
            recorder.task(taskId, "upsert")
        }
        assertSynced(sync(online = true))
        assertEquals(100.0, hubStock(feedId).toDouble(), 0.0)

        // Airplane mode: the today job opens the feed flow prefilled and the farmer saves 2 bags.
        val vm = quickLogVm(SavedStateHandle(mapOf(
            "assetId" to fishId,
            "activityType" to ActivityType.FEED.name,
            "taskId" to taskId
        )))
        waitFor { vm.assets.value.any { it.id == fishId } && vm.inventoryAssets.value.any { it.id == feedId } }
        vm.addInventoryRow()
        val row = vm.inventoryRows.value.last()
        vm.setInventoryRowAsset(row.id, feedId)
        vm.setInventoryRowUnit(row.id, "bag")
        vm.setInventoryRowQuantity(row.id, "2")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("feed save failed", vm.saveFailed.value)

        // Local figures changed exactly once.
        assertEquals(98.0, db.inventoryDetailsDao().getById(feedId)!!.quantity, 0.0)
        val activity = db.activityDao().getAllOnce().single { it.assetId == fishId }
        assertEquals(1, db.activityDao().getInventoryUsageFor(activity.id).size)
        val usage = db.activityDao().getInventoryUsageFor(activity.id).single()
        assertEquals(2.0, usage.quantityUsed, 0.0)
        assertEquals(20.0, usage.quantityUsed * (db.inventoryDetailsDao().getById(feedId)!!.unitCost ?: 0.0), 0.0)
        assertEquals(TaskStatus.COMPLETED, db.taskDao().getByIdOnce(taskId)!!.status)
        val held = pendingRows()
        assertEquals(setOf("log", "asset", "task"), held.map { it.entity }.toSet())
        assertEquals(3, held.size)

        assertOfflineHolds()
        assertNull(hubGetOrNull("/api/logs/${activity.id}"))
        assertEquals(100.0, hubStock(feedId).toDouble(), 0.0)
        assertEquals("pending", hubJson("/api/logs/$taskId").str("status"))

        assertSynced(sync(online = true))
        val hubLog = hubJson("/api/logs/${activity.id}")
        assertEquals("feeding", hubLog.str("type"))
        assertEquals("done", hubLog.str("status"))
        assertEquals("done", hubJson("/api/logs/$taskId").str("status"))
        assertEquals(1, hubLogs("feeding", fishId).size)
        assertEquals(98.0, hubStock(feedId).toDouble(), 0.0)
        assertEqualsDecimal(98.0, hubFieldQuantity(feedId))
        val moves = hubMoves(feedId)
        assertEquals(2, moves.size) // opening 10 + one +50 restock, no stock from baht
        assertEquals(0, BigDecimal("98").compareTo(moves.fold(BigDecimal.ZERO) { acc, m -> acc + m.str("delta")!!.toBigDecimal() }))

        // 0 doubled: re-push the same ops; stock, usage and moves stay the same.
        replay(held)
        assertSynced(sync(online = true))
        assertEquals(98.0, db.inventoryDetailsDao().getById(feedId)!!.quantity, 0.0)
        assertEquals(1, db.activityDao().getAllOnce().count { it.assetId == fishId })
        assertEquals(1, db.activityDao().getInventoryUsageFor(activity.id).size)
        assertEquals(1, hubLogs("feeding", fishId).size)
        assertEquals(98.0, hubStock(feedId).toDouble(), 0.0)
        assertEquals(moves.size, hubMoves(feedId).size)
        assertEquals("done", hubJson("/api/logs/$taskId").str("status"))
    }

    @Test
    fun job3_treatGoat_holdAndLogOfflineSyncOnceWarnAndMatchHub() = runBlocking {
        val goatId = uuid()
        seedAnimal(goatId, "Moo Moo", AnimalDetailsEntity(assetId = goatId, species = "Capra", isGroup = false))
        assertSynced(sync(online = true))

        // Airplane mode: vaccinated, 14 days typed from the label, date never prefilled.
        val vm = quickLogVm()
        waitFor { vm.assets.value.any { it.id == goatId } }
        vm.setType(ActivityType.VACCINATE)
        vm.setAssetId(goatId)
        vm.setHoldProduct("Oxytetracycline")
        vm.setHoldReason("Wound")
        vm.setHoldSource("Product label")
        vm.setHoldDays("14")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("vaccinate save failed: ${vm.saveErrorRes.value} / ${vm.holdErrorRes.value}", vm.saveFailed.value)

        val hold = db.treatmentHoldDao().getAllOnce().single { it.assetId == goatId }
        val log = db.activityDao().getAllOnce().single { it.assetId == goatId }
        val expectedRelease = LocalDate.now().plusDays(14).toString()
        assertEquals(expectedRelease, hold.releaseDate)
        assertEquals("Oxytetracycline", hold.productName)
        assertNull(hold.releasedAt)
        val held = pendingRows()
        assertEquals(setOf("log", "treatment_hold"), held.map { it.entity }.toSet())
        assertEquals(2, held.size)
        val gate = HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset(goatId))
        assertNotNull("offline warning must see the phone hold", gate)
        assertEquals(expectedRelease, gate!!.releaseDate)

        assertOfflineHolds()
        assertNull(hubGetOrNull("/api/logs/${log.id}"))
        assertTrue(hubHolds(goatId).isEmpty())

        assertSynced(sync(online = true))
        val hubLog = hubJson("/api/logs/${log.id}")
        assertEquals("treatment", hubLog.str("type"))
        val holds = hubHolds(goatId)
        assertEquals(1, holds.size)
        val hubHold = holds.single()
        assertEquals(expectedRelease, hubHold.str("release_date"))
        assertEquals("Oxytetracycline", hubHold.str("product_name"))
        assertEquals(hold.treatedOn, hubHold.str("treated_on"))
        assertEquals("meat", hubHold.str("output_type"))
        assertEquals(true, hubHold["blocking"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals(hold.releaseDate, db.treatmentHoldDao().getById(hold.id)!!.releaseDate)
        assertEquals(1, db.treatmentHoldDao().getAllOnce().count { it.assetId == goatId })
        assertEquals(1, hubLogs("treatment", goatId).size)
        val gateAfterSync = HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset(goatId))
        assertNotNull("the pulled hold must still warn on the phone", gateAfterSync)
        assertEquals(expectedRelease, gateAfterSync!!.releaseDate)

        // 0 doubled: same ops again leave one hold and one log; phone still warns once.
        replay(held)
        assertSynced(sync(online = true))
        assertEquals(1, hubHolds(goatId).size)
        assertEquals(1, hubLogs("treatment", goatId).size)
        assertEquals(1, db.treatmentHoldDao().getAllOnce().count { it.assetId == goatId })
        assertEquals(1, db.activityDao().getAllOnce().count { it.assetId == goatId })
        assertEquals(expectedRelease, hubHolds(goatId).single().str("release_date"))
    }

    @Test
    fun job4_weighBatch_offlineAverageSyncsOnceAndMatchesHub() = runBlocking {
        val groupId = uuid()
        seedAnimal(groupId, "Calf group", AnimalDetailsEntity(assetId = groupId, species = "Bos", isGroup = true, groupCount = 5))
        assertSynced(sync(online = true))

        // Airplane mode: 5 animals, 25 kg -> 5 kg average.
        val vm = quickLogVm()
        waitFor { vm.assets.value.any { it.id == groupId } }
        vm.setType(ActivityType.WEIGHT)
        vm.setAssetId(groupId)
        vm.setWeighCount("5")
        vm.setWeighTotal("25")
        vm.setWeighUnit("kg")
        vm.setNotes("morning")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("weigh save failed: ${vm.weighErrorRes.value}", vm.saveFailed.value)

        val sample = WeighSampleRepository(db, recorder).getAllOnce().single { it.assetId == groupId }
        assertEquals(5, sample.sampleCount)
        assertEquals(BigDecimal("25.000"), sample.totalWeight)
        assertEquals(BigDecimal("5.000"), sample.avgWeight)
        assertTrue(db.activityDao().getAllOnce().none { it.assetId == groupId })
        val held = pendingRows()
        assertEquals(listOf("weigh_sample"), held.map { it.entity })
        assertEquals("upsert", held.single().action)

        assertOfflineHolds()
        assertTrue(hubWeighs(groupId).isEmpty())

        assertSynced(sync(online = true))
        val hub = hubWeighs(groupId)
        assertEquals(1, hub.size)
        assertEquals(5, hub.single().str("sample_count")?.toInt())
        assertEqualsDecimal("25.000", hub.single().str("total_weight")!!)
        assertEqualsDecimal("5.000", hub.single().str("avg_weight")!!)
        assertEquals("kg", hub.single().str("unit"))
        assertEquals(sample.day, hub.single().str("day"))
        val synced = db.extRowDao().get("weigh_sample", sample.id)!!
        assertEquals("SYNCED", synced.state)
        assertEquals(5, WeighSampleRepository(db, recorder).getAllOnce().single { it.assetId == groupId }.sampleCount)

        // 0 doubled: re-push the same op; Hub and phone keep one sample with the same average.
        replay(held)
        assertSynced(sync(online = true))
        assertEquals(1, hubWeighs(groupId).size)
        assertEquals(1, WeighSampleRepository(db, recorder).getAllOnce().count { it.assetId == groupId })
        assertEqualsDecimal("5.000", hubWeighs(groupId).single().str("avg_weight")!!)
    }

    @Test
    fun job6_harvestAndSell_offlineSyncMatchesStockAndSatangOnce() = runBlocking {
        val plantId = uuid()
        val binId = uuid()
        db.withTransaction {
            db.assetDao().insert(
                AssetEntity(id = plantId, type = AssetType.PLANT, name = "Jasmine rice", qrCodeId = newCode(), status = AssetStatus.HEALTHY)
            )
            db.plantDetailsDao().insert(PlantDetailsEntity(assetId = plantId, species = "Oryza sativa", variety = "Jasmine"))
            recorder.asset(plantId, "upsert")
        }
        InventoryRepository(db.assetDao(), db.inventoryDetailsDao(), db, recorder).insert(
            AssetEntity(id = binId, type = AssetType.INVENTORY_ITEM, name = "Milled rice", qrCodeId = newCode(), status = AssetStatus.HEALTHY),
            InventoryDetailsEntity(assetId = binId, category = "Rice", quantity = 10.0, unit = "kg", unitCost = 25.0)
        )
        assertSynced(sync(online = true))
        assertEquals(10.0, hubStock(binId).toDouble(), 0.0)

        // Airplane mode: harvest 12 kg to the bin, then sell 4 kg for 1250.50 baht.
        val vm = quickLogVm()
        waitFor { vm.assets.value.any { it.id == plantId } && vm.assets.value.any { it.id == binId } }
        vm.setType(ActivityType.HARVEST)
        vm.setAssetId(plantId)
        vm.setHarvestToInventoryId(binId)
        vm.setYieldUnit("kg")
        vm.setYieldKg("12")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("harvest save failed: ${vm.saveErrorRes.value}", vm.saveFailed.value)
        assertEquals(22.0, db.inventoryDetailsDao().getById(binId)!!.quantity, 0.0)
        vm.consumeSaved()

        waitFor { vm.assets.value.any { it.id == binId } }
        vm.setType(ActivityType.SALE)
        vm.setAssetId(binId)
        waitFor { vm.amountUnit.value == "kg" }
        vm.setAmountUnit("kg")
        vm.setAmountText("4")
        vm.setSaleMoneyText("1250.5")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("sale save failed: ${vm.saveErrorRes.value}", vm.saveFailed.value)

        assertEquals(18.0, db.inventoryDetailsDao().getById(binId)!!.quantity, 0.0)
        val logs = db.activityDao().getAllOnce().filter { it.assetId == plantId || it.assetId == binId }
        assertEquals(2, logs.size)
        val harvestLog = logs.single { it.activityType == ActivityType.HARVEST }
        val saleLog = logs.single { it.activityType == ActivityType.SALE }
        val saleMoney = db.activityDao().getQuantitiesFor(saleLog.id).single { it.measure == "AMOUNT" }
        assertEquals(1250.5, saleMoney.value, 0.0)
        val held = pendingRows()
        assertEquals(4, held.size)
        assertEquals(listOf("log", "asset", "log", "asset"), held.map { it.entity })

        assertOfflineHolds()
        assertNull(hubGetOrNull("/api/logs/${harvestLog.id}"))
        assertNull(hubGetOrNull("/api/logs/${saleLog.id}"))
        assertEquals(10.0, hubStock(binId).toDouble(), 0.0)

        assertSynced(sync(online = true))
        val hubHarvest = hubJson("/api/logs/${harvestLog.id}")
        assertEquals("harvest", hubHarvest.str("type"))
        val hubHarvestQty = (hubHarvest["quantities"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
            .single { it.str("label") == "WEIGHT" }
        assertEqualsDecimal("12", hubHarvestQty.str("value")!!)
        assertEquals("kg", hubHarvestQty.str("unit"))
        val hubSale = hubJson("/api/logs/${saleLog.id}")
        assertEquals("sale", hubSale.str("type"))
        val hubSaleRows = (hubSale["quantities"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
        assertEqualsDecimal("4", hubSaleRows.single { it.str("label") == "QUANTITY" }.str("value")!!)
        assertEquals("kg", hubSaleRows.single { it.str("label") == "QUANTITY" }.str("unit"))
        assertEqualsDecimal("1250.5", hubSaleRows.single { it.str("label") == "AMOUNT" }.str("value")!!)
        assertEquals("THB", hubSaleRows.single { it.str("label") == "AMOUNT" }.str("unit"))
        assertEquals("1250.50", hubSale.obj("details")?.str("amount_thb"))
        assertEquals("in", hubSale.obj("details")?.str("cash_direction"))
        assertEquals(18.0, hubStock(binId).toDouble(), 0.0)
        assertEqualsDecimal(18.0, hubFieldQuantity(binId))
        assertEquals(18.0, db.inventoryDetailsDao().getById(binId)!!.quantity, 0.0)

        // The Hub's one money entry for the sale (reconcile/from-log) comes back once.
        val firstEntry = cashFromLog(saleLog.id)
        val secondEntry = cashFromLog(saleLog.id)
        assertEquals(firstEntry.str("id"), secondEntry.str("id"))
        assertEquals("in", firstEntry.str("direction"))
        assertEqualsDecimal("1250.50", firstEntry.str("amount")!!)
        val cashRows = hubCashForLog(saleLog.id)
        assertEquals(1, cashRows.size)
        assertEqualsDecimal("1250.50", cashRows.single().str("amount")!!)

        assertSynced(sync(online = true))
        val phoneCash = CashRowStore(db, SyncEnqueuer.NONE, context)
            .listJson(CashRowStore.ENTITY_CASH).filter { it["logId"]?.jsonPrimitive?.contentOrNull == saleLog.id }
        assertEquals(1, phoneCash.size)
        assertEqualsDecimal("1250.50", phoneCash.single()["amount"]!!.jsonPrimitive.contentOrNull!!)

        // 0 doubled: re-push the same ops; stock, logs and the one cash row stay put.
        replay(held)
        assertSynced(sync(online = true))
        assertEquals(18.0, hubStock(binId).toDouble(), 0.0)
        assertEquals(1, hubLogs("harvest", plantId).size)
        assertEquals(1, hubLogs("sale", binId).size)
        assertEquals(1, hubCashForLog(saleLog.id).size)
        assertEquals(1, CashRowStore(db, SyncEnqueuer.NONE, context)
            .listJson(CashRowStore.ENTITY_CASH).count { it["logId"]?.jsonPrimitive?.contentOrNull == saleLog.id })
        assertEquals(18.0, db.inventoryDetailsDao().getById(binId)!!.quantity, 0.0)
    }

    @Test
    fun job7_buyFeed_offlineRestockAndPurchaseGiveOneMoneyEntryEachSide() = runBlocking {
        val feedId = uuid()
        InventoryRepository(db.assetDao(), db.inventoryDetailsDao(), db, recorder).insert(
            AssetEntity(id = feedId, type = AssetType.INVENTORY_ITEM, name = "Feed", qrCodeId = newCode(), status = AssetStatus.HEALTHY),
            InventoryDetailsEntity(assetId = feedId, category = "Feed", quantity = 10.0, unit = "kg", unitCost = 18.0)
        )
        assertSynced(sync(online = true))
        assertEquals(10.0, hubStock(feedId).toDouble(), 0.0)

        // Airplane mode: stock +50 kg and one priced purchase of 900 baht (one money entry).
        InventoryRepository(db.assetDao(), db.inventoryDetailsDao(), db, recorder).restock(feedId, 50.0)
        assertEquals(60.0, db.inventoryDetailsDao().getById(feedId)!!.quantity, 0.0)
        val vm = quickLogVm()
        waitFor { vm.assets.value.any { it.id == feedId } }
        vm.setType(ActivityType.PURCHASE)
        assertEquals("THB", vm.amountUnit.value)
        vm.setAssetId(feedId)
        vm.setAmountText("900")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("purchase save failed: ${vm.saveErrorRes.value}", vm.saveFailed.value)

        val purchase = db.activityDao().getAllOnce().single { it.assetId == feedId }
        assertEquals(ActivityType.PURCHASE, purchase.activityType)
        val rows = db.activityDao().getQuantitiesFor(purchase.id)
        assertEquals(1, rows.size)
        assertEquals("AMOUNT", rows.single().measure)
        assertEquals("THB", rows.single().unit)
        assertEquals(900.0, rows.single().value, 0.0)
        assertTrue(CashRowStore(db, SyncEnqueuer.NONE, context).listJson(CashRowStore.ENTITY_CASH)
            .none { it["logId"]?.jsonPrimitive?.contentOrNull == purchase.id })
        val held = pendingRows()
        assertEquals(setOf("asset", "log"), held.map { it.entity }.toSet())
        assertEquals(2, held.size)

        assertOfflineHolds()
        assertNull(hubGetOrNull("/api/logs/${purchase.id}"))
        assertEquals(10.0, hubStock(feedId).toDouble(), 0.0)

        assertSynced(sync(online = true))
        val hubLog = hubJson("/api/logs/${purchase.id}")
        assertEquals("input", hubLog.str("type"))
        assertEquals("900.00", hubLog.obj("details")?.str("amount_thb"))
        assertEquals("out", hubLog.obj("details")?.str("cash_direction"))
        assertTrue((hubLog["quantities"] as? JsonArray).orEmpty().isEmpty())
        assertEquals(60.0, hubStock(feedId).toDouble(), 0.0)
        assertEqualsDecimal(60.0, hubFieldQuantity(feedId))
        assertEquals(60.0, db.inventoryDetailsDao().getById(feedId)!!.quantity, 0.0)
        val moves = hubMoves(feedId)
        assertEquals(2, moves.size) // opening 10 + one +50 restock, no stock from baht
        assertEquals(0, BigDecimal("60").compareTo(moves.fold(BigDecimal.ZERO) { acc, m -> acc + m.str("delta")!!.toBigDecimal() }))

        val firstEntry = cashFromLog(purchase.id)
        val secondEntry = cashFromLog(purchase.id)
        assertEquals(firstEntry.str("id"), secondEntry.str("id"))
        assertEquals("out", firstEntry.str("direction"))
        assertEqualsDecimal("900.00", firstEntry.str("amount")!!)
        assertEquals(1, hubCashForLog(purchase.id).size)

        assertSynced(sync(online = true))
        val phoneCash = CashRowStore(db, SyncEnqueuer.NONE, context)
            .listJson(CashRowStore.ENTITY_CASH).filter { it["logId"]?.jsonPrimitive?.contentOrNull == purchase.id }
        assertEquals(1, phoneCash.size)
        assertEqualsDecimal("900.00", phoneCash.single()["amount"]!!.jsonPrimitive.contentOrNull!!)
        assertEquals("out", phoneCash.single()["direction"]?.jsonPrimitive?.contentOrNull)

        // 0 doubled: re-push the same ops; stock and the one purchase money entry stay put.
        replay(held)
        assertSynced(sync(online = true))
        assertEquals(60.0, hubStock(feedId).toDouble(), 0.0)
        assertEquals(2, hubMoves(feedId).size)
        assertEquals(1, hubLogs("input", feedId).size)
        assertEquals(1, hubCashForLog(purchase.id).size)
        assertEquals(1, CashRowStore(db, SyncEnqueuer.NONE, context)
            .listJson(CashRowStore.ENTITY_CASH).count { it["logId"]?.jsonPrimitive?.contentOrNull == purchase.id })
        assertEquals(1, db.activityDao().getAllOnce().count { it.assetId == feedId })
        assertEquals(60.0, db.inventoryDetailsDao().getById(feedId)!!.quantity, 0.0)
    }

    // ── Phone setup / sync helpers ─────────────────────────────────────────

    private var seedCode = 0
    private fun newCode(): String = "G34" + (++seedCode).toString().padStart(4, '0') + UUID.randomUUID().toString().take(6).uppercase()
    private fun uuid(): String = UUID.randomUUID().toString()

    private suspend fun seedAnimal(id: String, name: String, details: AnimalDetailsEntity) {
        db.withTransaction {
            db.assetDao().insert(
                AssetEntity(id = id, type = AssetType.ANIMAL, name = name, qrCodeId = newCode(), status = AssetStatus.HEALTHY)
            )
            db.animalDetailsDao().insert(details.copy(assetId = id))
            recorder.asset(id, "upsert")
        }
    }

    private fun quickLogVm(savedState: SavedStateHandle = SavedStateHandle()): QuickLogViewModel {
        val assetRepo = AssetRepository(db.assetDao(), db, recorder)
        val activityRepo = ActivityRepository(db.activityDao(), db, recorder)
        val invDao = db.inventoryDetailsDao()
        val photoStorage = PhotoStorageManager(context)
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = StoreActivityUseCase(activityRepo, invDao, db, recorder),
            recordHarvestUseCase = RecordHarvestUseCase(invDao, db, recorder),
            activityLifecycleUseCase = ActivityLifecycleUseCase(db.assetDao(), db.animalDetailsDao(), invDao, db, recorder),
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = recorder,
            photoStorage = photoStorage,
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            animalDetailsDao = db.animalDetailsDao(),
            pickerPrefs = ActivityPickerPreferences(context),
            undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), photoStorage, db),
            treatmentHoldRepository = TreatmentHoldRepository(db, recorder),
            weighSampleRepository = WeighSampleRepository(db, recorder),
            assetRepository = assetRepo,
            taskRepository = TaskRepository(db.taskDao(), db, recorder),
            savedStateHandle = savedState
        )
    }

    private suspend fun sync(online: Boolean): SyncStatus {
        // The backend is built by SyncManager (the production wiring), not hand-wired
        // here: row handlers and preflight entries come from SyncManager's DI-wired
        // sets, so this test proves production cash pull/upload behavior.
        val manager = SyncManager(
            context = context,
            database = db,
            pairingRepository = pairing,
            photoStorage = PhotoStorageManager(context),
            prefsRepository = UserPrefsRepository(context),
            rowHandlers = setOf(CashSyncRowHandler(db)),
            preflightEntries = setOf(UploadPreflight(db, pairing))
        )
        return SyncEngine(NetworkGateBackend(manager.buildBackend(), online)).run()
    }

    private suspend fun assertSynced(status: SyncStatus) {
        assertEquals("sync failed: ${status.lastError}", SyncState.SYNCED, status.state)
        assertEquals(0, status.waiting)
        assertEquals(0, status.failed)
        assertTrue("failed ops: " + db.syncOutboxDao().byState("FAILED").map { "${it.entity}:${it.lastError}" },
            db.syncOutboxDao().byState("FAILED").isEmpty())
    }

    /** Airplane mode: the sync run is stopped by the network gate and every pending op stays. */
    private suspend fun assertOfflineHolds() {
        val before = db.syncOutboxDao().byState("PENDING")
        assertTrue("there must be pending work to hold", before.isNotEmpty())
        val status = sync(online = false)
        assertEquals(SyncState.WAITING, status.state)
        assertEquals(before.size, status.waiting)
        assertEquals(0, status.failed)
        val after = db.syncOutboxDao().byState("PENDING")
        assertEquals(before.map { it.opId }, after.map { it.opId })
        assertTrue(db.syncOutboxDao().byState("FAILED").isEmpty())
    }

    private suspend fun pendingRows(): List<SyncOutboxEntity> =
        db.syncOutboxDao().byState("PENDING").sortedBy { it.createdAt }

    /** Sends the same coalesced ops the engine pushed, with their exact op ids. */
    private suspend fun replay(rows: List<SyncOutboxEntity>): List<SyncOpResult> {
        val deviceId = db.syncKvDao().get(PairingRepository.KEY_DEVICE_ID)!!
        val api = pairing.storedHubApi() ?: error("phone is not paired")
        val json = Json { ignoreUnknownKeys = true }
        fun parseChanged(raw: String): List<String> =
            (json.parseToJsonElement(raw) as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val pending = rows.sortedBy { it.createdAt }.map { row ->
            PendingSyncOp(
                opId = row.opId,
                entity = row.entity,
                entityId = row.entityId,
                action = row.action,
                payloadJson = row.payloadJson,
                changed = parseChanged(row.changedJson),
                baseRev = row.baseRev,
                createdAt = row.createdAt,
                attempts = row.attempts
            )
        }
        val ops = coalescePendingOps(pending).map { op ->
            SyncOp(
                opId = op.opId,
                entity = op.entity,
                action = op.action,
                id = op.entityId,
                baseRev = op.baseRev,
                changed = op.changed,
                data = json.parseToJsonElement(op.payloadJson).jsonObject
            )
        }
        val response: SyncPushResponse = api.push(SyncPushRequest(deviceId, ops))
        for (result in response.results) {
            assertTrue("replay of ${result.opId} was refused: ${result.error}",
                result.status == "applied" || result.status == "duplicate")
        }
        return response.results
    }

    // ── Hub read helpers (owner token) ─────────────────────────────────────

    private suspend fun hubGetOrNull(path: String): JsonElement? =
        try {
            ownerApi.hubGet(path)
        } catch (e: HubApiException) {
            if (e.status == 404) null else throw e
        }

    private suspend fun hubJson(path: String): JsonObject =
        (hubGetOrNull(path) ?: error("Hub $path returned 404")).jsonObject

    private suspend fun hubGetArray(path: String): JsonArray = ownerApi.hubGet(path).jsonArray

    private suspend fun hubStock(itemId: String): BigDecimal {
        val row = hubGetArray("/api/stock/levels").map { it.jsonObject }
            .singleOrNull { it.str("item_asset_id") == itemId }
            ?: error("no stock level for $itemId")
        return row.str("quantity")!!.toBigDecimal()
    }

    private suspend fun hubFieldQuantity(itemId: String): BigDecimal {
        val asset = hubJson("/api/assets/$itemId")
        val details = asset.obj("details") ?: JsonObject(emptyMap())
        val inv = details.obj("inventory") ?: details
        return (inv.str("quantity") ?: error("no quantity in details for $itemId")).toBigDecimal()
    }

    private suspend fun hubMoves(itemId: String): List<JsonObject> =
        hubGetArray("/api/stock/moves?item_asset_id=$itemId").map { it.jsonObject }

    private suspend fun hubLogs(type: String, assetId: String): List<JsonObject> =
        hubGetArray("/api/logs?type=$type&asset_id=$assetId&limit=500").map { it.jsonObject }
            .filter { it.str("id") != null }

    private suspend fun hubHolds(assetId: String): List<JsonObject> =
        hubGetArray("/api/treatment-holds?asset_id=$assetId&active_only=true").map { it.jsonObject }

    private suspend fun hubWeighs(assetId: String): List<JsonObject> =
        hubGetArray("/api/weigh-samples?asset_id=$assetId").map { it.jsonObject }

    private suspend fun cashFromLog(logId: String): JsonObject =
        ownerApi.hubSend("POST", "/api/cash/from-log/$logId", null).jsonObject

    private suspend fun hubCashForLog(logId: String): List<JsonObject> =
        hubGetArray("/api/cash-entries").map { it.jsonObject }.filter { it.str("log_id") == logId }

    private fun JsonObject.str(key: String): String? = this[key]?.let { el ->
        if (el is JsonPrimitive) el.contentOrNull else null
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun assertEqualsDecimal(expected: String, actual: String) {
        assertEquals("expected $expected but was $actual", 0, expected.toBigDecimal().compareTo(actual.toBigDecimal()))
    }

    private fun assertEqualsDecimal(expected: Double, actual: BigDecimal) {
        assertEquals(0, BigDecimal(expected.toString()).compareTo(actual))
    }

    private suspend fun waitFor(timeoutMs: Long = 8_000, condition: suspend () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }
}
