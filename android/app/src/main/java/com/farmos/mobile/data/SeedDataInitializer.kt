package com.farmos.mobile.data

import com.farmos.mobile.BuildConfig
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.FieldDetailsDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.PlantDetailsDao
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.TaskStatus
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// First-launch demo seed: a brand-new install has zero assets, which leaves the dashboard
// empty and every QR scan "not found". These five rows match the printed QR labels the
// owner ships with the app (the printed label sheets), so scanning works
// out of the box. Gate = assets table completely empty; never overwrites user data.
@Singleton
class SeedDataInitializer @Inject constructor(
    private val database: FarmDatabase,
    private val assetDao: AssetDao,
    private val plantDetailsDao: PlantDetailsDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val fieldDetailsDao: FieldDetailsDao,
    private val taskDao: TaskDao
) {
    suspend fun seedIfEmpty() {
        // Demo data is for debug builds only; release installs start empty.
        if (!BuildConfig.DEBUG) return
        renameLegacySeedIds(database)
        seedRows()
    }

    private suspend fun seedRows() {
        database.withTransaction {
            // The check and the inserts are one transaction: two callers at once
            // (debug/demo only) cannot seed the same rows twice.
            if (assetDao.count() > 0) return@withTransaction
            assetDao.insert(jasmineRice)
            assetDao.insert(mooMoo)
            assetDao.insert(tractor)
            assetDao.insert(fertilizer)
            assetDao.insert(northField)
            plantDetailsDao.insert(PlantDetailsEntity(assetId = jasmineRice.id, species = "Oryza sativa", variety = "Jasmine 105"))
            animalDetailsDao.insert(AnimalDetailsEntity(assetId = mooMoo.id, species = "Bos taurus", breed = "Thai Native"))
            equipmentDetailsDao.insert(EquipmentDetailsEntity(assetId = tractor.id, equipmentType = "Tractor", brand = "Kubota", model = "L3301"))
            inventoryDetailsDao.insert(InventoryDetailsEntity(assetId = fertilizer.id, category = "Fertilizer", quantity = 62.0, unit = "kg", minimumStock = 20.0))
            fieldDetailsDao.insert(FieldDetailsEntity(assetId = northField.id, areaValue = 10.0, areaUnit = "rai"))
            demoWeek().forEach { taskDao.insert(it) }
        }
    }

    /** a full week of believable work, from three days ago to three days ahead. */
    private fun demoWeek(): List<TaskEntity> {
        fun due(days: Int, hour: Int = 8): Long =
            java.time.LocalDate.now()
                .plusDays(days.toLong())
                .atTime(hour, 0)
                .atZone(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        fun task(
            key: String,
            title: String,
            days: Int,
            assetId: String? = null,
            priority: TaskPriority = TaskPriority.NORMAL,
            done: Boolean = false,
            hour: Int = 8
        ) = TaskEntity(
            id = seedId("seed-task-$key"),
            title = title,
            description = "Sample task from the demo farm.",
            assetId = assetId,
            priority = priority,
            status = if (done) TaskStatus.COMPLETED else TaskStatus.OPEN,
            dueDate = due(days, hour),
            completedAt = if (done) due(days, hour) + 60 * 60 * 1000 else null
        )
        return listOf(
            task("water-seedlings", "Water the rice seedlings", -3, jasmineRice.id, done = true),
            task("clean-tractor", "Clean the tractor after plowing", -2, tractor.id, done = true),
            task("weigh-calf", "Weigh the calf", -1, mooMoo.id, done = true),
            task("feed-fish", "Feed the fish", 0, northField.id, TaskPriority.HIGH, hour = 7),
            task("check-pump", "Check the water pump", 0, tractor.id, TaskPriority.URGENT, hour = 16),
            task("fertilize-north", "Fertilize the north field", 1, northField.id),
            task("vaccinate-cow", "Vaccinate Moo Moo", 2, mooMoo.id, TaskPriority.HIGH),
            task("count-stock", "Count the fertilizer stock", 3, fertilizer.id),
            task("repair-fence", "Repair the field fence", 3, northField.id, hour = 15)
        )
    }

    /** store demo: sample farm data with no Hub account or credentials.
     * Returns false when the phone already has farm data: demo must never be
     * entered over real records (its exit would then delete them). */
    suspend fun seedDemo(): Boolean {
        renameLegacySeedIds(database)
        if (assetDao.count() > 0) return false
        seedRows()
        return true
    }

    private fun demoAssetIds() = listOf(jasmineRice.id, mooMoo.id, tractor.id, fertilizer.id, northField.id)

    private fun demoTaskIds() = demoWeek().map { it.id }

    /** Delete only the sample rows; real records, sync state and the outbox stay. */
    private suspend fun deleteDemoRows() {
        database.withTransaction {
            taskDao.deleteByIds(demoTaskIds())
            assetDao.deleteByIds(demoAssetIds())
        }
    }

    /** clear the sample farm and seed it again. Only used while demoMode is on. */
    suspend fun resetDemo() = withContext(Dispatchers.IO) {
        deleteDemoRows()
        seedRows()
    }

    /** leave demo mode and clear only the local sample data. */
    suspend fun clearDemoData() = withContext(Dispatchers.IO) {
        deleteDemoRows()
    }

    private val jasmineRice = AssetEntity(
        id = seedId("seed-plant-jasmine-rice"),
        type = AssetType.PLANT,
        name = "Jasmine Rice",
        qrCodeId = "FARM-CF4A070B",
        status = AssetStatus.HEALTHY
    )
    private val mooMoo = AssetEntity(
        id = seedId("seed-animal-moo-moo"),
        type = AssetType.ANIMAL,
        name = "Moo Moo",
        qrCodeId = "FARM-F4DCADAE",
        status = AssetStatus.HEALTHY
    )
    private val tractor = AssetEntity(
        id = seedId("seed-equipment-tractor"),
        type = AssetType.EQUIPMENT,
        name = "Tractor",
        qrCodeId = "FARM-E937CD6E",
        status = AssetStatus.HEALTHY
    )
    private val fertilizer = AssetEntity(
        id = seedId("seed-inventory-fertilizer"),
        type = AssetType.INVENTORY_ITEM,
        name = "Fertilizer 46-0-0",
        qrCodeId = "FARM-EB748684",
        status = AssetStatus.HEALTHY
    )
    private val northField = AssetEntity(
        id = seedId("seed-field-north"),
        type = AssetType.FIELD,
        name = "North Field",
        qrCodeId = "FARM-2062E873",
        status = AssetStatus.HEALTHY
    )

    companion object {
        /**
         * Older debug installs seeded rows with ids like "seed-field-north". The Hub only takes
         * UUID ids, so those rows (and every row pointing at them) are renamed once to the same
         * fixed UUIDs that new installs get. Sync calls this before every run, so a sync can
         * never send the old ids. Records the Hub already rejected for those ids go back to
         * waiting so they are sent again.
         */
        suspend fun renameLegacySeedIds(database: FarmDatabase) {
            val legacy = LEGACY_SEED_IDS.filter { database.assetDao().getByIdOnce(it) != null }
            database.withTransaction {
                val db = database.openHelper.writableDatabase
                db.execSQL("PRAGMA defer_foreign_keys = ON")
                for (old in legacy) {
                    val new = seedId(old)
                    val args = arrayOf<Any>(new, old)
                    db.execSQL("UPDATE assets SET id = ? WHERE id = ?", args)
                    db.execSQL("UPDATE assets SET parentAssetId = ? WHERE parentAssetId = ?", args)
                    for ((table, column) in ASSET_REF_COLUMNS) {
                        db.execSQL("UPDATE $table SET $column = ? WHERE $column = ?", args)
                    }
                    db.execSQL("UPDATE sync_outbox SET entityId = ? WHERE entityId = ?", args)
                    db.execSQL(
                        "UPDATE sync_outbox SET payloadJson = REPLACE(payloadJson, ?, ?) WHERE INSTR(payloadJson, ?) > 0",
                        arrayOf<Any>("\"$old\"", "\"$new\"", "\"$old\"")
                    )
                }
                for (old in LEGACY_SEED_IDS) {
                    val quoted = "\"${seedId(old)}\""
                    db.execSQL(
                        "UPDATE sync_outbox SET state = 'PENDING', lastError = NULL " +
                            "WHERE state = 'FAILED' AND (lastError LIKE 'invalid_op: invalid id%' " +
                            "OR lastError LIKE 'invalid_data: invalid %Id%') " +
                            "AND (entityId = ? OR INSTR(payloadJson, ?) > 0)",
                        arrayOf<Any>(seedId(old), quoted)
                    )
                    // An older Hub answered a retried rejection with "duplicate", so these were
                    // marked sent but never saved there (the row still has no Hub rev).
                    db.execSQL(
                        "UPDATE sync_outbox SET state = 'PENDING', lastError = NULL " +
                            "WHERE state = 'SENT' AND INSTR(payloadJson, ?) > 0 AND (" +
                            "(entity IN ('log', 'log_supersede') AND entityId IN (SELECT id FROM activities WHERE rev IS NULL)) " +
                            "OR (entity = 'task' AND entityId IN (SELECT id FROM tasks WHERE rev IS NULL)) " +
                            "OR (entity = 'asset' AND entityId IN (SELECT id FROM assets WHERE rev IS NULL)))",
                        arrayOf<Any>(quoted)
                    )
                }
            }
        }

        val LEGACY_SEED_IDS = listOf(
            "seed-plant-jasmine-rice",
            "seed-animal-moo-moo",
            "seed-equipment-tractor",
            "seed-inventory-fertilizer",
            "seed-field-north"
        )

        private val ASSET_REF_COLUMNS = listOf(
            "plant_details" to "assetId",
            "animal_details" to "assetId",
            "equipment_details" to "assetId",
            "inventory_details" to "assetId",
            "field_details" to "assetId",
            "activities" to "assetId",
            "activity_related_assets" to "assetId",
            "activity_inventory_usage" to "inventoryAssetId",
            "reminders" to "assetId",
            "documents" to "assetId",
            "photos" to "assetId",
            "tasks" to "assetId",
            "notifications" to "relatedAssetId",
            "treatment_holds" to "assetId"
        )

        /** Fixed UUID for a demo row, the same on every install. */
        fun seedId(name: String): String =
            UUID.nameUUIDFromBytes("farmeez-seed:$name".toByteArray()).toString()
    }
}
