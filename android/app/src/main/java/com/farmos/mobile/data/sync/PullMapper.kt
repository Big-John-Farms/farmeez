package com.farmos.mobile.data.sync

import app.farmeez.model.activityTypeFromHubType
import app.farmeez.model.assetTypeFromHub
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.feature.holds.HoldRules
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.ExtRowEntity
import com.farmos.mobile.data.weigh.WeighWire
import kotlinx.serialization.json.Json
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.entity.HubAreaEntity
import com.farmos.mobile.data.local.entity.HubUserEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Maps Hub Go-shaped pull/push records into Room rows, honoring pending outbox fields. */
internal object PullMapper {
    private fun JsonObject.obj(key: String): JsonObject? = (this[key] as? JsonObject)
    private fun JsonObject.arr(key: String): JsonArray? = (this[key] as? JsonArray)
    private fun JsonElement?.str(): String? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> content
        else -> null
    }
    private fun JsonObject.str(key: String): String? = this[key].str()
    private fun JsonObject.lng(key: String): Long? = when (val e = this[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> e.longOrNull ?: e.doubleOrNull?.toLong() ?: e.content.toLongOrNull()
        else -> null
    }
    private fun JsonObject.dbl(key: String): Double? = when (val e = this[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> e.doubleOrNull ?: e.content.toDoubleOrNull()
        else -> null
    }
    private fun JsonObject.int(key: String): Int? = dbl(key)?.toInt()
    private fun JsonObject.bool(key: String): Boolean? = when (val e = this[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> e.booleanOrNull ?: e.content.toBooleanStrictOrNull()
        else -> null
    }

    private fun pendingField(pending: Set<String>, field: String): Boolean =
        pending.contains(field) || (field.startsWith("details.") && pending.contains("details"))

    suspend fun applyPushRecord(
        db: FarmDatabase,
        entity: String,
        entityId: String,
        action: String,
        record: JsonObject?,
        pending: Set<String>,
        rev: Long?,
        now: Long,
        authoritative: Boolean = false
    ) {
        if (record == null) return
        when (entity) {
            "asset" -> applyAsset(db, entityId, record, pending, rev, now)
            "log", "log_supersede" -> applyLog(db, entityId, record, pending, rev, now)
            "task" -> applyTask(db, entityId, record, pending, rev, now)
            "photo_link" -> Unit
            "treatment_hold" -> applyTreatmentHold(db, entityId, record, rev, now, mergeRelease = !authoritative)
            "weigh_sample" -> applyWeighSample(db, entityId, record, pending, rev, now, authoritative)
        }
    }

    suspend fun applyPullChange(
        db: FarmDatabase,
        entity: String,
        id: String,
        rev: Long,
        deleted: Boolean,
        data: JsonObject?,
        pending: Set<String>,
        now: Long
    ) {
        if (deleted) {
            applyTombstone(db, entity, id, rev, pending, now)
            return
        }
        val record = data ?: return
        when (entity) {
            "area" -> db.hubAreaDao().upsert(
                HubAreaEntity(
                    id = id,
                    name = record.str("name") ?: "",
                    nameTh = record.str("nameTh"),
                    kind = record.str("kind"),
                    active = record.bool("active") ?: true,
                    rev = rev
                )
            )
            "user" -> db.hubUserDao().upsert(
                HubUserEntity(
                    id = id,
                    displayName = record.str("displayName") ?: record.str("username") ?: "",
                    role = record.str("role") ?: "user",
                    rev = rev,
                    nickname = record.str("nickname")
                )
            )
            "asset" -> applyAsset(db, id, record, pending, rev, now)
            "log", "log_supersede" -> applyLog(db, id, record, pending, rev, now)
            "task" -> applyTask(db, id, record, pending, rev, now)
            "photo" -> applyPhoto(db, id, record, rev)
            "treatment_hold" -> applyTreatmentHold(db, id, record, rev, now, mergeRelease = true)
            "weigh_sample" -> applyWeighSample(db, id, record, pending, rev, now, authoritative = false)
        }
    }

    private suspend fun applyTombstone(
        db: FarmDatabase,
        entity: String,
        id: String,
        rev: Long,
        pending: Set<String>,
        now: Long
    ) {
        when (entity) {
            "asset" -> {
                val existing = db.assetDao().getByIdOnce(id) ?: return
                if (pending.isNotEmpty() && ("isArchived" in pending || "status" in pending)) {
                    db.assetDao().update(existing.copy(rev = rev))
                } else {
                    db.assetDao().update(
                        existing.copy(isArchived = true, status = AssetStatus.ARCHIVED, deletedAt = now, rev = rev)
                    )
                }
            }
            "log", "log_supersede" -> db.activityDao().setSuperseded(id, true)
            "task" -> {
                val existing = db.taskDao().getByIdOnce(id) ?: return
                if ("status" !in pending) {
                    db.taskDao().update(existing.copy(status = TaskStatus.CANCELLED, rev = rev, updatedAt = now))
                } else {
                    db.taskDao().update(existing.copy(rev = rev))
                }
            }
            "photo" -> db.photoDao().getById(id)?.let { db.photoDao().insert(it.copy(rev = rev)) }
            "treatment_hold" -> {
                val existing = db.treatmentHoldDao().getById(id) ?: return
                db.treatmentHoldDao().upsert(
                    existing.copy(
                        deletedAt = existing.deletedAt ?: now,
                        rev = rev ?: existing.rev,
                        updatedAt = now
                    )
                )
            }
            "weigh_sample" -> {
                val existing = db.extRowDao().get(WeighWire.ENTITY, id) ?: return
                db.extRowDao().upsert(
                    existing.copy(
                        state = "DELETED",
                        rev = rev ?: existing.rev,
                        updatedAt = now
                    )
                )
            }
        }
    }

    private suspend fun applyAsset(
        db: FarmDatabase,
        id: String,
        record: JsonObject,
        pending: Set<String>,
        rev: Long?,
        now: Long
    ) {
        val existing = db.assetDao().getByIdOnce(id)
        val rawType = record.str("type")
        val typeName = if (rawType == null) null else assetTypeFromHub(rawType, record.str("goType"))
        val type = typeName?.let { runCatching { AssetType.valueOf(it) }.getOrNull() }
            ?: existing?.type
            ?: runCatching { AssetType.valueOf(rawType ?: "PLANT") }.getOrElse { AssetType.PLANT }
        val status = record.str("status")?.let { runCatching { AssetStatus.valueOf(it) }.getOrNull() }
        val parent = record.str("parentAssetId")?.takeIf { db.assetDao().getByIdOnce(it) != null || it == id }
        val qr = record.str("qrCodeId")?.takeIf { it.isNotBlank() } ?: existing?.qrCodeId
            ?: "HUB-${id.take(8).uppercase()}"
        val base = existing?.copy(
            type = if (pendingField(pending, "type")) existing.type else type,
            name = if ("name" in pending) existing.name else record.str("name") ?: existing.name,
            nameTh = if ("nameTh" in pending) existing.nameTh else record.str("nameTh") ?: existing.nameTh,
            qrCodeId = if ("qrCodeId" in pending) existing.qrCodeId else qr,
            status = if ("status" in pending) existing.status else status ?: existing.status,
            parentAssetId = if ("parentAssetId" in pending) existing.parentAssetId else parent,
            latitude = if ("latitude" in pending) existing.latitude else record.dbl("latitude") ?: existing.latitude,
            longitude = if ("longitude" in pending) existing.longitude else record.dbl("longitude") ?: existing.longitude,
            gpsAccuracyMeters = if ("gpsAccuracyMeters" in pending) existing.gpsAccuracyMeters
                else record.dbl("gpsAccuracyMeters")?.toFloat() ?: existing.gpsAccuracyMeters,
            notes = if ("notes" in pending) existing.notes else record.str("notes") ?: existing.notes,
            isArchived = if ("isArchived" in pending) existing.isArchived else record.bool("isArchived") ?: existing.isArchived,
            createdAt = if ("createdAt" in pending) existing.createdAt else record.lng("createdAt") ?: existing.createdAt,
            updatedAt = now,
            rev = rev ?: existing.rev,
            hubAreaId = if ("hubAreaId" in pending) existing.hubAreaId else record.str("hubAreaId") ?: existing.hubAreaId
        ) ?: AssetEntity(
            id = id,
            type = type,
            name = record.str("name") ?: "Item",
            qrCodeId = qr,
            status = status ?: AssetStatus.HEALTHY,
            parentAssetId = parent,
            latitude = record.dbl("latitude"),
            longitude = record.dbl("longitude"),
            gpsAccuracyMeters = record.dbl("gpsAccuracyMeters")?.toFloat(),
            notes = record.str("notes"),
            isArchived = record.bool("isArchived") ?: false,
            createdAt = record.lng("createdAt") ?: now,
            updatedAt = now,
            rev = rev,
            nameTh = record.str("nameTh"),
            hubAreaId = record.str("hubAreaId")
        )
        if (existing == null) db.assetDao().insert(base) else db.assetDao().update(base)
        val details = record.obj("details") ?: return
        applyDetails(db, id, base.type, details, pending)
    }

    private suspend fun applyDetails(
        db: FarmDatabase,
        assetId: String,
        type: AssetType,
        d: JsonObject,
        pending: Set<String>
    ) {
        fun skip(key: String) = pendingField(pending, "details.$key")
        when (type) {
            AssetType.PLANT -> {
                val old = db.plantDetailsDao().getById(assetId)
                val row = old?.copy(
                    species = if (skip("species")) old.species else d.str("species") ?: old.species,
                    variety = if (skip("variety")) old.variety else d.str("variety") ?: old.variety,
                    plantDate = if (skip("plantDate")) old.plantDate else d.lng("plantDate") ?: old.plantDate,
                    expectedHarvestDate = if (skip("expectedHarvestDate")) old.expectedHarvestDate
                        else d.lng("expectedHarvestDate") ?: old.expectedHarvestDate,
                    lastHarvestDate = if (skip("lastHarvestDate")) old.lastHarvestDate
                        else d.lng("lastHarvestDate") ?: old.lastHarvestDate,
                    health = if (skip("health")) old.health else d.str("health") ?: old.health,
                    yieldTotal = if (skip("yieldTotal")) old.yieldTotal else d.dbl("yieldTotal") ?: old.yieldTotal,
                    yieldUnit = if (skip("yieldUnit")) old.yieldUnit else d.str("yieldUnit") ?: old.yieldUnit,
                    careScheduleEn = if (skip("careScheduleEn")) old.careScheduleEn
                        else d.str("careScheduleEn") ?: old.careScheduleEn,
                    careScheduleTh = if (skip("careScheduleTh")) old.careScheduleTh
                        else d.str("careScheduleTh") ?: old.careScheduleTh
                ) ?: PlantDetailsEntity(
                    assetId = assetId,
                    species = d.str("species") ?: "",
                    variety = d.str("variety"),
                    plantDate = d.lng("plantDate"),
                    expectedHarvestDate = d.lng("expectedHarvestDate"),
                    lastHarvestDate = d.lng("lastHarvestDate"),
                    health = d.str("health"),
                    yieldTotal = d.dbl("yieldTotal") ?: 0.0,
                    yieldUnit = d.str("yieldUnit"),
                    careScheduleEn = d.str("careScheduleEn"),
                    careScheduleTh = d.str("careScheduleTh")
                )
                if (old == null) db.plantDetailsDao().insert(row) else db.plantDetailsDao().update(row)
            }
            AssetType.ANIMAL -> {
                val old = db.animalDetailsDao().getById(assetId)
                val row = old?.copy(
                    species = if (skip("species")) old.species else d.str("species") ?: old.species,
                    breed = if (skip("breed")) old.breed else d.str("breed") ?: old.breed,
                    isGroup = if (skip("isGroup")) old.isGroup else d.bool("isGroup") ?: old.isGroup,
                    groupCount = if (skip("groupCount")) old.groupCount else d.int("groupCount") ?: old.groupCount,
                    birthDate = if (skip("birthDate")) old.birthDate else d.lng("birthDate") ?: old.birthDate,
                    purchaseDate = if (skip("purchaseDate")) old.purchaseDate else d.lng("purchaseDate") ?: old.purchaseDate,
                    weightKg = if (skip("weightKg")) old.weightKg else d.dbl("weightKg") ?: old.weightKg,
                    health = if (skip("health")) old.health else d.str("health") ?: old.health,
                    expectedBirthDate = if (skip("expectedBirthDate")) old.expectedBirthDate
                        else d.lng("expectedBirthDate") ?: old.expectedBirthDate,
                    expectedButcherDate = if (skip("expectedButcherDate")) old.expectedButcherDate
                        else d.lng("expectedButcherDate") ?: old.expectedButcherDate,
                    careScheduleEn = if (skip("careScheduleEn")) old.careScheduleEn
                        else d.str("careScheduleEn") ?: old.careScheduleEn,
                    careScheduleTh = if (skip("careScheduleTh")) old.careScheduleTh
                        else d.str("careScheduleTh") ?: old.careScheduleTh
                ) ?: AnimalDetailsEntity(
                    assetId = assetId,
                    species = d.str("species") ?: "",
                    breed = d.str("breed"),
                    isGroup = d.bool("isGroup") ?: false,
                    groupCount = d.int("groupCount") ?: 1,
                    birthDate = d.lng("birthDate"),
                    purchaseDate = d.lng("purchaseDate"),
                    weightKg = d.dbl("weightKg"),
                    health = d.str("health"),
                    expectedBirthDate = d.lng("expectedBirthDate"),
                    expectedButcherDate = d.lng("expectedButcherDate"),
                    careScheduleEn = d.str("careScheduleEn"),
                    careScheduleTh = d.str("careScheduleTh")
                )
                if (old == null) db.animalDetailsDao().insert(row) else db.animalDetailsDao().update(row)
            }
            AssetType.EQUIPMENT -> {
                val old = db.equipmentDetailsDao().getById(assetId)
                val row = old?.copy(
                    equipmentType = if (skip("equipmentType")) old.equipmentType
                        else d.str("equipmentType") ?: old.equipmentType,
                    brand = if (skip("brand")) old.brand else d.str("brand") ?: old.brand,
                    model = if (skip("model")) old.model else d.str("model") ?: old.model,
                    serial = if (skip("serial")) old.serial else d.str("serial") ?: old.serial,
                    purchaseDate = if (skip("purchaseDate")) old.purchaseDate else d.lng("purchaseDate") ?: old.purchaseDate,
                    runningHours = if (skip("runningHours")) old.runningHours
                        else d.dbl("runningHours") ?: old.runningHours,
                    fuelType = if (skip("fuelType")) old.fuelType else d.str("fuelType") ?: old.fuelType,
                    serviceIntervalDays = if (skip("serviceIntervalDays")) old.serviceIntervalDays
                        else d.int("serviceIntervalDays") ?: old.serviceIntervalDays,
                    serviceIntervalHours = if (skip("serviceIntervalHours")) old.serviceIntervalHours
                        else d.int("serviceIntervalHours") ?: old.serviceIntervalHours,
                    nextServiceDate = if (skip("nextServiceDate")) old.nextServiceDate
                        else d.lng("nextServiceDate") ?: old.nextServiceDate
                ) ?: EquipmentDetailsEntity(
                    assetId = assetId,
                    equipmentType = d.str("equipmentType") ?: "",
                    brand = d.str("brand"),
                    model = d.str("model"),
                    serial = d.str("serial"),
                    purchaseDate = d.lng("purchaseDate"),
                    runningHours = d.dbl("runningHours") ?: 0.0,
                    fuelType = d.str("fuelType"),
                    serviceIntervalDays = d.int("serviceIntervalDays"),
                    serviceIntervalHours = d.int("serviceIntervalHours"),
                    nextServiceDate = d.lng("nextServiceDate")
                )
                if (old == null) db.equipmentDetailsDao().insert(row) else db.equipmentDetailsDao().update(row)
            }
            AssetType.INVENTORY_ITEM -> {
                val old = db.inventoryDetailsDao().getById(assetId)
                val row = old?.copy(
                    category = if (skip("category")) old.category else d.str("category") ?: old.category,
                    quantity = if (skip("quantity")) old.quantity else d.dbl("quantity") ?: old.quantity,
                    unit = if (skip("unit")) old.unit else d.str("unit") ?: old.unit,
                    minimumStock = if (skip("minimumStock")) old.minimumStock
                        else d.dbl("minimumStock") ?: old.minimumStock,
                    supplier = if (skip("supplier")) old.supplier else d.str("supplier") ?: old.supplier,
                    unitCost = if (skip("unitCost")) old.unitCost else d.dbl("unitCost") ?: old.unitCost,
                    expiryDate = if (skip("expiryDate")) old.expiryDate else d.lng("expiryDate") ?: old.expiryDate
                ) ?: InventoryDetailsEntity(
                    assetId = assetId,
                    category = d.str("category") ?: "",
                    quantity = d.dbl("quantity") ?: 0.0,
                    unit = d.str("unit") ?: "",
                    minimumStock = d.dbl("minimumStock") ?: 0.0,
                    supplier = d.str("supplier"),
                    unitCost = d.dbl("unitCost"),
                    expiryDate = d.lng("expiryDate")
                )
                if (old == null) db.inventoryDetailsDao().insert(row) else db.inventoryDetailsDao().update(row)
            }
            AssetType.FIELD -> {
                val old = db.fieldDetailsDao().getById(assetId)
                val row = old?.copy(
                    areaValue = if (skip("areaValue")) old.areaValue else d.dbl("areaValue") ?: old.areaValue,
                    areaUnit = if (skip("areaUnit")) old.areaUnit else d.str("areaUnit") ?: old.areaUnit,
                    polygonJson = if (skip("polygonJson")) old.polygonJson else d.str("polygonJson") ?: old.polygonJson
                ) ?: FieldDetailsEntity(
                    assetId = assetId,
                    areaValue = d.dbl("areaValue") ?: 0.0,
                    areaUnit = d.str("areaUnit") ?: "rai",
                    polygonJson = d.str("polygonJson")
                )
                if (old == null) db.fieldDetailsDao().insert(row) else db.fieldDetailsDao().update(row)
            }
            else -> Unit
        }
    }

    private suspend fun applyLog(
        db: FarmDatabase,
        id: String,
        record: JsonObject,
        pending: Set<String>,
        rev: Long?,
        now: Long
    ) {
        val existing = db.activityDao().getByIdOnce(id)
        if (existing != null) {
            rev?.let { db.activityDao().updateRev(id, it) }
            record.bool("isSuperseded")?.let { if (it) db.activityDao().setSuperseded(id, true) }
            return
        }
        val assetId = record.str("assetId") ?: record.str("primaryAssetId") ?: return
        if (db.assetDao().getByIdOnce(assetId) == null) return
        val rawType = record.str("activityType") ?: record.str("subtype")
        val type = rawType?.let { runCatching { ActivityType.valueOf(it) }.getOrNull() }
            ?: activityTypeFromHubType(record.str("type") ?: "activity")
                .let { runCatching { ActivityType.valueOf(it) }.getOrElse { ActivityType.NOTE } }
        val started = record.lng("startedAt") ?: record.lng("timestamp") ?: now
        val activity = ActivityEntity(
            id = id,
            assetId = assetId,
            activityType = type,
            workerId = null,
            startedAt = started,
            finishedAt = record.lng("finishedAt"),
            latitude = record.dbl("latitude"),
            longitude = record.dbl("longitude"),
            notes = record.str("notes"),
            supersedesActivityId = record.str("supersedesActivityId"),
            isSuperseded = record.bool("isSuperseded") ?: false,
            createdAt = started,
            rev = rev
        )
        val quantities = record.arr("quantities")?.mapNotNull { el ->
            val q = el as? JsonObject ?: return@mapNotNull null
            ActivityQuantityEntity(
                id = UUID.randomUUID().toString(),
                activityId = id,
                measure = q.str("measure") ?: "COUNT",
                value = q.dbl("value") ?: 0.0,
                unit = q.str("unit") ?: ""
            )
        } ?: emptyList()
        val usage = record.arr("inventoryUsage")?.mapNotNull { el ->
            val u = el as? JsonObject ?: return@mapNotNull null
            val invId = u.str("inventoryAssetId") ?: return@mapNotNull null
            if (db.assetDao().getByIdOnce(invId) == null) return@mapNotNull null
            ActivityInventoryUsageEntity(
                id = u.str("id") ?: UUID.randomUUID().toString(),
                activityId = id,
                inventoryAssetId = invId,
                quantityUsed = u.dbl("quantityUsed") ?: 0.0,
                unit = u.str("unit") ?: ""
            )
        } ?: emptyList()
        val related = record.arr("relatedAssetIds")?.mapNotNull { el ->
            val asset = el.str() ?: return@mapNotNull null
            if (asset == assetId || db.assetDao().getByIdOnce(asset) == null) return@mapNotNull null
            ActivityRelatedAssetEntity(id, asset)
        } ?: emptyList()
        db.activityDao().insertFullActivity(activity, quantities, usage, related)
    }

    private suspend fun applyTask(
        db: FarmDatabase,
        id: String,
        record: JsonObject,
        pending: Set<String>,
        rev: Long?,
        now: Long
    ) {
        val existing = db.taskDao().getByIdOnce(id)
        val assetIdRaw = record.str("assetId")
        val assetId = when {
            "assetId" in pending -> existing?.assetId
            assetIdRaw == null -> null
            db.assetDao().getByIdOnce(assetIdRaw) != null -> assetIdRaw
            else -> existing?.assetId
        }
        val status = record.str("status")?.let { runCatching { TaskStatus.valueOf(it) }.getOrNull() }
        val priority = record.str("priority")?.let { runCatching { TaskPriority.valueOf(it) }.getOrNull() }
        val base = existing?.copy(
            title = if ("title" in pending) existing.title else record.str("title") ?: existing.title,
            description = if ("description" in pending) existing.description
                else record.str("description") ?: existing.description,
            notes = if ("notes" in pending) existing.notes else record.str("notes") ?: existing.notes,
            assetId = assetId,
            priority = if ("priority" in pending) existing.priority else priority ?: existing.priority,
            status = if ("status" in pending) existing.status else status ?: existing.status,
            assignedWorkerId = if ("assignedWorkerId" in pending) existing.assignedWorkerId
                else existing.assignedWorkerId,
            assigneeUserId = if ("assigneeUserId" in pending) existing.assigneeUserId
                else record.str("assigneeUserId") ?: existing.assigneeUserId,
            dueDate = if ("dueDate" in pending) existing.dueDate else record.lng("dueDate") ?: existing.dueDate,
            reminderDate = if ("reminderDate" in pending) existing.reminderDate
                else record.lng("reminderDate") ?: existing.reminderDate,
            completedAt = if ("completedAt" in pending) existing.completedAt
                else record.lng("completedAt") ?: existing.completedAt,
            completedByWorkerId = if ("completedByWorkerId" in pending) existing.completedByWorkerId
                else record.str("completedByWorkerId") ?: existing.completedByWorkerId,
            rev = rev ?: existing.rev,
            updatedAt = now
        ) ?: TaskEntity(
            id = id,
            title = record.str("title") ?: "",
            description = record.str("description"),
            assetId = assetId,
            priority = priority ?: TaskPriority.NORMAL,
            status = status ?: TaskStatus.OPEN,
            assignedWorkerId = null,
            dueDate = record.lng("dueDate"),
            reminderDate = record.lng("reminderDate"),
            completedAt = record.lng("completedAt"),
            completedByWorkerId = record.str("completedByWorkerId"),
            notes = record.str("notes"),
            rev = rev,
            updatedAt = now,
            startedAt = if (status == TaskStatus.IN_PROGRESS) now else null,
            assigneeUserId = record.str("assigneeUserId")
        )
        if (existing == null) db.taskDao().insert(base) else db.taskDao().update(base)
    }

    private suspend fun applyPhoto(db: FarmDatabase, id: String, record: JsonObject, rev: Long) {
        val existing = db.photoDao().getById(id)
        val row = existing?.copy(
            latitude = record.dbl("latitude") ?: existing.latitude,
            longitude = record.dbl("longitude") ?: existing.longitude,
            takenAt = record.lng("takenAt") ?: existing.takenAt,
            rev = rev,
            sha256 = record.str("sha256") ?: existing.sha256,
            remoteState = if (existing.localUri.isNotBlank()) "UPLOADED" else existing.remoteState
        ) ?: PhotoEntity(
            id = id,
            localUri = "",
            latitude = record.dbl("latitude"),
            longitude = record.dbl("longitude"),
            takenAt = record.lng("takenAt") ?: System.currentTimeMillis(),
            rev = rev,
            remoteState = "REMOTE_ONLY",
            sha256 = record.str("sha256")
        )
        db.photoDao().insert(row)
    }

    /**
     * G22/H15: maps a Hub treatment_hold row (pull or push result). The longer release
     * date wins; an unknown date is never replaced by a phone guess; releasedAt only
     * ever comes from the Hub (the phone cannot release or un-release a hold).
     */
    private suspend fun applyTreatmentHold(
        db: FarmDatabase,
        id: String,
        record: JsonObject,
        rev: Long?,
        now: Long,
        mergeRelease: Boolean
    ) {
        val existing = db.treatmentHoldDao().getById(id)
        val assetId = record.str("assetId")?.takeIf { it.isNotBlank() } ?: existing?.assetId ?: return
        val productName = record.str("productName")?.takeIf { it.isNotBlank() } ?: existing?.productName ?: return
        val reason = record.str("reason")?.takeIf { it.isNotBlank() } ?: existing?.reason ?: return
        val outputType = record.str("outputType")?.takeIf { it.isNotBlank() } ?: existing?.outputType ?: return
        val treatedOn = record.str("treatedOn")?.takeIf { it.isNotBlank() } ?: existing?.treatedOn ?: return
        val releaseSource = record.str("releaseSource")?.takeIf { it.isNotBlank() } ?: existing?.releaseSource ?: return
        val incomingRelease = if (record.containsKey("releaseDate")) record.str("releaseDate") else existing?.releaseDate
        val releaseDate = if (mergeRelease) {
            HoldRules.mergeReleaseDate(existing?.releaseDate, incomingRelease)
        } else {
            // A refused push: the Hub's stored row is the real state, even an unknown date.
            if (record.containsKey("releaseDate")) record.str("releaseDate") else existing?.releaseDate
        }
        val releasedAt = record.str("releasedAt")?.takeIf { it.isNotBlank() } ?: existing?.releasedAt
        val note = if (record.containsKey("note")) record.str("note") else existing?.note
        val row = existing?.copy(
            assetId = assetId,
            productName = productName,
            reason = reason,
            outputType = outputType,
            treatedOn = treatedOn,
            releaseDate = releaseDate,
            releaseSource = releaseSource,
            note = note,
            releasedAt = releasedAt,
            rev = rev ?: existing.rev,
            updatedAt = now
        ) ?: TreatmentHoldEntity(
            id = id,
            assetId = assetId,
            productName = productName,
            reason = reason,
            outputType = outputType,
            treatedOn = treatedOn,
            releaseDate = releaseDate,
            releaseSource = releaseSource,
            note = note,
            releasedAt = releasedAt,
            rev = rev,
            createdAt = now,
            updatedAt = now
        )
        db.treatmentHoldDao().upsert(row)
    }

    /**
     * G23/H15: maps a Hub weigh_sample row (pull or push result) into the shared row store.
     * Pending local fields stay until their own op is answered; a refused push replaces the
     * local row with the Hub's stored record so the phone shows the truth.
     */
    private suspend fun applyWeighSample(
        db: FarmDatabase,
        id: String,
        record: JsonObject,
        pending: Set<String>,
        rev: Long?,
        now: Long,
        authoritative: Boolean
    ) {
        val incoming = WeighWire.canonical(record, id) ?: return
        val existing = db.extRowDao().get(WeighWire.ENTITY, id)
        val merged = if (existing == null || authoritative || pending.isEmpty()) {
            incoming
        } else {
            val old = runCatching {
                Json.parseToJsonElement(existing.dataJson) as? JsonObject
            }.getOrNull()
            if (old == null) incoming else JsonObject(old + incoming.filterKeys { it !in pending })
        }
        db.extRowDao().upsert(
            ExtRowEntity(
                entity = WeighWire.ENTITY,
                id = id,
                dataJson = merged.toString(),
                rev = rev ?: existing?.rev,
                state = "SYNCED",
                updatedAt = now
            )
        )
    }
}
