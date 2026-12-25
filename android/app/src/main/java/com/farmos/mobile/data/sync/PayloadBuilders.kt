package com.farmos.mobile.data.sync

import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.feature.weigh.WeighRules
import com.farmos.mobile.feature.weigh.WeighSample
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId

/** Builds Go-shaped Hub payloads (build plan section 6) for outbox ops. */
object PayloadBuilders {
    private fun str(v: String?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull
    private fun num(v: Double?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull
    private fun num(v: Float?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull
    private fun long(v: Long?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull
    private fun bool(v: Boolean?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull
    private fun int(v: Int?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull

    suspend fun asset(asset: AssetEntity, database: FarmDatabase): JsonObject {
        val details: JsonObject = when (asset.type) {
            AssetType.PLANT -> database.plantDetailsDao().getById(asset.id)?.let { d ->
                buildJsonObject {
                    put("species", str(d.species))
                    put("variety", str(d.variety))
                    put("plantDate", long(d.plantDate))
                    put("expectedHarvestDate", long(d.expectedHarvestDate))
                    put("lastHarvestDate", long(d.lastHarvestDate))
                    put("health", str(d.health))
                    put("yieldTotal", num(d.yieldTotal))
                    put("yieldUnit", str(d.yieldUnit))
                    put("careScheduleEn", str(d.careScheduleEn))
                    put("careScheduleTh", str(d.careScheduleTh))
                }
            } ?: JsonObject(emptyMap())
            AssetType.ANIMAL -> database.animalDetailsDao().getById(asset.id)?.let { d ->
                buildJsonObject {
                    put("species", str(d.species))
                    put("breed", str(d.breed))
                    put("isGroup", bool(d.isGroup))
                    put("groupCount", int(d.groupCount))
                    put("birthDate", long(d.birthDate))
                    put("purchaseDate", long(d.purchaseDate))
                    put("weightKg", num(d.weightKg))
                    put("health", str(d.health))
                    put("expectedBirthDate", long(d.expectedBirthDate))
                    put("expectedButcherDate", long(d.expectedButcherDate))
                    put("careScheduleEn", str(d.careScheduleEn))
                    put("careScheduleTh", str(d.careScheduleTh))
                }
            } ?: JsonObject(emptyMap())
            AssetType.EQUIPMENT -> database.equipmentDetailsDao().getById(asset.id)?.let { d ->
                buildJsonObject {
                    put("equipmentType", str(d.equipmentType))
                    put("brand", str(d.brand))
                    put("model", str(d.model))
                    put("serial", str(d.serial))
                    put("purchaseDate", long(d.purchaseDate))
                    put("runningHours", num(d.runningHours))
                    put("fuelType", str(d.fuelType))
                    put("serviceIntervalDays", int(d.serviceIntervalDays))
                    put("serviceIntervalHours", int(d.serviceIntervalHours))
                    put("nextServiceDate", long(d.nextServiceDate))
                }
            } ?: JsonObject(emptyMap())
            AssetType.INVENTORY_ITEM -> database.inventoryDetailsDao().getById(asset.id)?.let { d ->
                buildJsonObject {
                    put("category", str(d.category))
                    put("quantity", num(d.quantity))
                    put("unit", str(d.unit))
                    put("minimumStock", num(d.minimumStock))
                    put("supplier", str(d.supplier))
                    put("unitCost", num(d.unitCost))
                    put("expiryDate", long(d.expiryDate))
                }
            } ?: JsonObject(emptyMap())
            AssetType.FIELD -> database.fieldDetailsDao().getById(asset.id)?.let { d ->
                buildJsonObject {
                    put("areaValue", num(d.areaValue))
                    put("areaUnit", str(d.areaUnit))
                    put("polygonJson", str(d.polygonJson))
                }
            } ?: JsonObject(emptyMap())
            else -> JsonObject(emptyMap())
        }
        return buildJsonObject {
            put("id", asset.id)
            put("type", asset.type.name)
            put("name", asset.name)
            put("nameTh", str(asset.nameTh))
            put("qrCodeId", str(asset.qrCodeId))
            put("status", asset.status.name)
            put("parentAssetId", str(asset.parentAssetId))
            put("latitude", num(asset.latitude))
            put("longitude", num(asset.longitude))
            put("gpsAccuracyMeters", num(asset.gpsAccuracyMeters))
            put("notes", str(asset.notes))
            put("isArchived", JsonPrimitive(asset.isArchived))
            put("createdAt", JsonPrimitive(asset.createdAt))
            put("hubAreaId", str(asset.hubAreaId))
            put("details", details)
        }
    }

    fun activity(
        activity: ActivityEntity,
        quantities: List<ActivityQuantityEntity>,
        inventoryUsed: List<ActivityInventoryUsageEntity>,
        relatedAssets: List<ActivityRelatedAssetEntity>
    ): JsonObject = buildJsonObject {
        put("id", activity.id)
        put("activityType", activity.activityType.name)
        put("assetId", activity.assetId)
        put("relatedAssetIds", JsonArray(relatedAssets.map { it.assetId }.filter { it != activity.assetId }.distinct().map { JsonPrimitive(it) }))
        put("startedAt", JsonPrimitive(activity.startedAt))
        put("finishedAt", long(activity.finishedAt))
        put("latitude", num(activity.latitude))
        put("longitude", num(activity.longitude))
        put("notes", str(activity.notes))
        put("workerId", str(activity.workerId))
        put("supersedesActivityId", str(activity.supersedesActivityId))
        put("isSuperseded", JsonPrimitive(activity.isSuperseded))
        put("quantities", buildJsonArray {
            quantities.forEach { q ->
                add(buildJsonObject {
                    put("measure", q.measure)
                    put("value", JsonPrimitive(q.value))
                    put("unit", q.unit)
                })
            }
        })
        put("inventoryUsage", buildJsonArray {
            inventoryUsed.forEach { u ->
                add(buildJsonObject {
                    put("id", u.id)
                    put("inventoryAssetId", u.inventoryAssetId)
                    put("quantityUsed", JsonPrimitive(u.quantityUsed))
                    put("unit", u.unit)
                })
            }
        })
    }

    fun localTodayStartMillis(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun task(task: TaskEntity): JsonObject = buildJsonObject {
        put("id", task.id)
        put("title", task.title)
        put("description", str(task.description))
        put("notes", str(task.notes))
        put("assetId", str(task.assetId))
        put("priority", task.priority.name)
        put("status", task.status.name)
        put("assignedWorkerId", str(task.assignedWorkerId))
        put("assigneeUserId", str(task.assigneeUserId))
        // Hub tasks require a date: a local task without one sends the local date of the op;
        // G5 applies the Hub's returned record (record.dueDate) back to the local row.
        put("dueDate", JsonPrimitive(task.dueDate ?: localTodayStartMillis()))
        put("reminderDate", long(task.reminderDate))
        put("completedAt", long(task.completedAt))
        put("completedByWorkerId", str(task.completedByWorkerId))
    }

    fun photoLink(photo: PhotoEntity): JsonObject = buildJsonObject {
        put("photo_id", photo.id)
        put("asset_id", str(photo.assetId))
        put("log_id", str(photo.activityId))
    }

    /** H15/G22 treatment_hold payload (camelCase wire fields; never rev/releasedAt). */
    fun treatmentHold(hold: TreatmentHoldEntity): JsonObject = buildJsonObject {
        put("id", hold.id)
        put("assetId", hold.assetId)
        put("productName", hold.productName)
        put("reason", hold.reason)
        put("treatedOn", hold.treatedOn)
        put("outputType", hold.outputType)
        put("releaseDate", str(hold.releaseDate))
        put("releaseSource", hold.releaseSource)
        put("note", str(hold.note))
    }

    /** H15/G23 weigh_sample payload (camelCase wire fields; 3-decimal weights; never rev). */
    fun weighSample(sample: WeighSample): JsonObject = buildJsonObject {
        put("id", sample.id)
        put("assetId", sample.assetId)
        put("day", sample.day)
        put("sampleCount", sample.sampleCount)
        put("totalWeight", WeighRules.formatWire(sample.totalWeight))
        put("avgWeight", WeighRules.formatWire(sample.avgWeight))
        put("unit", sample.unit)
        put("note", str(sample.note))
    }

    /**
     * Diff two Go-shaped payloads into changed field paths; `details.*` fields are
     * flattened (e.g. `details.variety`). A null [before] (insert) lists all leaf fields.
     */
    fun diffPayload(before: JsonObject?, after: JsonObject): List<String> {
        if (before == null) return flatten(null, after)
        val out = mutableListOf<String>()
        diffObjects(null, before, after, out)
        return out
    }

    private fun flatten(prefix: String?, obj: JsonObject): List<String> {
        val out = mutableListOf<String>()
        for ((key, value) in obj) {
            val path = if (prefix == null) key else "$prefix.$key"
            if (value is JsonObject) {
                if (value.isEmpty()) {
                    if (prefix == "details") out.add(path)
                } else {
                    out.addAll(flatten(path, value))
                }
            } else if (value != JsonNull || prefix != "details") {
                out.add(path)
            }
        }
        return out
    }

    private fun diffObjects(prefix: String?, before: JsonObject, after: JsonObject, out: MutableList<String>) {
        val keys = LinkedHashSet<String>().apply {
            addAll(before.keys)
            addAll(after.keys)
        }
        for (key in keys) {
            val path = if (prefix == null) key else "$prefix.$key"
            val b = before[key]
            val a = after[key]
            if (a is JsonObject || b is JsonObject) {
                val bObj = b as? JsonObject ?: JsonObject(emptyMap())
                val aObj = a as? JsonObject ?: JsonObject(emptyMap())
                if (bObj.isEmpty() && aObj.isEmpty()) continue
                diffObjects(path, bObj, aObj, out)
            } else if (a != b) {
                out.add(path)
            }
        }
    }

}
