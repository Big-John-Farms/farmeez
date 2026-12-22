package com.farmos.mobile.data.repository

import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.FarmProfileDao
import com.farmos.mobile.data.local.dao.FieldDetailsDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.PlantDetailsDao
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.dao.TypeCount
import com.farmos.mobile.data.local.dao.WorkerDao
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.data.report.ReportTable
import com.farmos.mobile.data.report.ReportType
import com.farmos.mobile.data.report.toLocalDateText
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

// docs/01 §10 — read-only aggregation across the domain; CSV/PDF export arrives with Reports (step 21).
class ReportRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val activityDao: ActivityDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val taskDao: TaskDao,
    private val workerDao: WorkerDao,
    private val plantDetailsDao: PlantDetailsDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val fieldDetailsDao: FieldDetailsDao,
    private val farmProfileDao: FarmProfileDao
) {
    suspend fun countActiveByType(): List<TypeCount> = assetDao.countActiveByType()

    fun countActiveByTypeFlow(): Flow<List<TypeCount>> = assetDao.countActiveByTypeFlow()

    fun todayActivities(start: Long, end: Long): Flow<List<ActivityWithDetails>> =
        activityDao.getBetween(start, end)

    fun lowStockAssets(): Flow<List<AssetWithInventoryDetails>> = inventoryDetailsDao.getLowStockAssets()

    fun maintenanceDue(horizon: Long): Flow<List<AssetWithEquipmentDetails>> =
        equipmentDetailsDao.getMaintenanceDue(horizon)

    // build49 — the single-row farm profile powers the report header (name on screen + PDF).
    suspend fun farmName(): String? = farmProfileDao.getProfile()?.name

    // docs/02 §15 — dispatch to the per-type builder; every builder returns a flat table
    // with headers + rows (empty rows when nothing matches the range, never a crash).
    suspend fun buildReport(type: ReportType, start: Long, end: Long): ReportTable = when (type) {
        ReportType.ACTIVITY_SUMMARY -> activitySummary(start, end)
        ReportType.HARVEST_SUMMARY -> harvestSummary(start, end)
        ReportType.INVENTORY_LEVELS -> inventoryLevels()
        ReportType.EQUIPMENT_SERVICE -> equipmentService()
        ReportType.ASSET_REGISTER -> assetRegister()
        ReportType.TASK_COMPLETION -> taskCompletion()
        ReportType.EXPENSE_SUMMARY -> expenseSummary(start, end)
        ReportType.WORKER_ACTIVITY -> workerActivity(start, end)
    }

    private suspend fun activitySummary(start: Long, end: Long): ReportTable {
        val activities = activityDao.getBetween(start, end).first()
        val names = assetNameLookup()
        val workers = workerNameLookup()
        return ReportTable(
            title = ReportType.ACTIVITY_SUMMARY.label,
            headers = listOf("Date", "Type", "Asset", "Worker", "Notes", "Qty"),
            rows = activities.map { a ->
                listOf(
                    a.activity.startedAt.toLocalDateText(),
                    a.activity.activityType.name,
                    names[a.activity.assetId] ?: "—",
                    a.activity.workerId?.let { workers[it] } ?: "—",
                    a.activity.notes ?: "",
                    quantityText(a)
                )
            }
        )
    }

    private suspend fun harvestSummary(start: Long, end: Long): ReportTable {
        val activities = activityDao.getHarvestBetween(start, end)
        val names = assetNameLookup()
        return ReportTable(
            title = ReportType.HARVEST_SUMMARY.label,
            headers = listOf("Date", "Asset", "Yield", "Unit"),
            rows = activities.flatMap { a ->
                a.quantities.firstOrNull()?.let { q ->
                    listOf(
                        listOf(
                            a.activity.startedAt.toLocalDateText(),
                            names[a.activity.assetId] ?: "—",
                            trimNumber(q.value),
                            q.unit
                        )
                    )
                } ?: emptyList()
            }
        )
    }

    private suspend fun inventoryLevels(): ReportTable {
        val details = inventoryDetailsDao.getAllDetails()
        val names = assetNameLookup()
        return ReportTable(
            title = ReportType.INVENTORY_LEVELS.label,
            headers = listOf("Name", "Category", "Quantity", "Unit", "Minimum", "Status"),
            rows = details.map { d ->
                val low = d.quantity <= d.minimumStock
                listOf(
                    names[d.assetId] ?: "—",
                    d.category,
                    trimNumber(d.quantity),
                    d.unit,
                    trimNumber(d.minimumStock),
                    if (low) "LOW" else "OK"
                )
            }
        )
    }

    private suspend fun equipmentService(): ReportTable {
        val details = equipmentDetailsDao.getAllDetails()
        val names = assetNameLookup()
        return ReportTable(
            title = ReportType.EQUIPMENT_SERVICE.label,
            headers = listOf("Name", "Type", "Running Hours", "Next Service", "Interval"),
            rows = details.map { d ->
                listOf(
                    names[d.assetId] ?: "—",
                    d.equipmentType,
                    trimNumber(d.runningHours),
                    d.nextServiceDate?.toLocalDateText() ?: "—",
                    intervalText(d.serviceIntervalDays, d.serviceIntervalHours)
                )
            }
        )
    }

    private suspend fun assetRegister(): ReportTable {
        val assets = assetDao.getAll().first()
        return ReportTable(
            title = ReportType.ASSET_REGISTER.label,
            headers = listOf("Type", "Name", "Status", "Detail", "Created"),
            rows = assets.map { a ->
                listOf(
                    a.type.name,
                    a.name,
                    a.status.name,
                    registerDetail(a.type, a.id),
                    a.createdAt.toLocalDateText()
                )
            }
        )
    }

    private suspend fun taskCompletion(): ReportTable {
        val tasks = taskDao.getAllTasks()
        val workers = workerNameLookup()
        return ReportTable(
            title = ReportType.TASK_COMPLETION.label,
            headers = listOf("Title", "Priority", "Status", "Due", "Completed", "Assignee"),
            rows = tasks.map { t ->
                listOf(
                    t.title,
                    t.priority.name,
                    t.status.name,
                    t.dueDate?.toLocalDateText() ?: "—",
                    t.completedAt?.toLocalDateText() ?: "—",
                    t.assignedWorkerId?.let { workers[it] } ?: "—"
                )
            }
        )
    }

    private suspend fun expenseSummary(start: Long, end: Long): ReportTable {
        val expenses = activityDao.getExpenseActivities(start, end)
        val names = assetNameLookup()
        val unitCosts = inventoryDetailsDao.getAllDetails().associate { it.assetId to (it.unitCost ?: 0.0) }
        return ReportTable(
            title = ReportType.EXPENSE_SUMMARY.label,
            headers = listOf("Date", "Type", "Item", "Quantity", "Unit Cost", "Total"),
            rows = expenses.map { a ->
                val q = a.quantities.firstOrNull()
                val qty = q?.value
                val unitCost = a.inventoryUsed.firstOrNull()?.let { unitCosts[it.inventoryAssetId] }
                val total = if (qty != null && unitCost != null) qty * unitCost else null
                listOf(
                    a.activity.startedAt.toLocalDateText(),
                    a.activity.activityType.name,
                    names[a.activity.assetId] ?: "—",
                    qty?.let { "${trimNumber(it)}${q.unit?.takeIf { u -> u.isNotBlank() }?.let { " $it" } ?: ""}" } ?: "—",
                    unitCost?.let { trimNumber(it) } ?: "—",
                    total?.let { trimNumber(it) } ?: "—"
                )
            }
        )
    }

    private suspend fun workerActivity(start: Long, end: Long): ReportTable {
        val activities = activityDao.getBetween(start, end).first()
        val workers = workerNameLookup()
        val byWorker = activities.filter { it.activity.workerId != null }
            .groupBy { it.activity.workerId!! }
        return ReportTable(
            title = ReportType.WORKER_ACTIVITY.label,
            headers = listOf("Worker", "Activities", "Last Activity", "Total Qty"),
            rows = byWorker.map { (workerId, list) ->
                val qtySum = list.sumOf { a -> a.quantities.sumOf { it.value } }
                listOf(
                    workers[workerId] ?: "—",
                    list.size.toString(),
                    list.maxOf { it.activity.startedAt }.toLocalDateText(),
                    trimNumber(qtySum)
                )
            }.sortedBy { it[0] }
        )
    }

    private suspend fun assetNameLookup(): Map<String, String> =
        assetDao.getAll().first().associate { it.id to it.name }

    private suspend fun workerNameLookup(): Map<String, String> =
        workerDao.getAllWorkers().associate { it.id to it.name }

    private suspend fun registerDetail(type: AssetType, assetId: String): String = when (type) {
        AssetType.PLANT -> plantDetailsDao.getById(assetId)?.let {
            listOfNotNull(it.variety ?: it.species, it.health).joinToString(" · ")
        } ?: "—"
        AssetType.ANIMAL -> animalDetailsDao.getById(assetId)?.let {
            listOfNotNull(it.breed ?: it.species, if (it.isGroup) "Group ×${it.groupCount}" else null, it.health).joinToString(" · ")
        } ?: "—"
        AssetType.EQUIPMENT -> equipmentDetailsDao.getById(assetId)?.let {
            listOfNotNull(it.brand, it.model).joinToString(" · ")
        } ?: "—"
        AssetType.INVENTORY_ITEM -> inventoryDetailsDao.getById(assetId)?.category ?: "—"
        AssetType.FIELD -> fieldDetailsDao.getById(assetId)?.let {
            "${trimNumber(it.areaValue)} ${it.areaUnit}"
        } ?: "—"
        AssetType.BUILDING, AssetType.INFRASTRUCTURE, AssetType.LOCATION -> "—"
    }

    private fun quantityText(a: ActivityWithDetails): String =
        if (a.quantities.isEmpty()) "" else {
            a.quantities.joinToString("; ") { "${trimNumber(it.value)} ${it.unit}" }
        }

    private fun intervalText(days: Int?, hours: Int?): String = when {
        days != null -> "$days days"
        hours != null -> "$hours hours"
        else -> "—"
    }

    private fun trimNumber(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else String.format("%.2f", v)
}
