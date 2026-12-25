package com.farmos.mobile.data.sync

import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.PairQrPayload
import app.farmeez.model.PairUser
import app.farmeez.model.SyncOp
import app.farmeez.model.SyncOpError
import app.farmeez.model.SyncOpResult
import app.farmeez.model.SyncPullChange
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import app.farmeez.sync.HubJson
import app.farmeez.sync.parsePairingUri
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.data.weigh.WeighWire
import com.farmos.mobile.feature.weigh.WeighSample
import java.math.BigDecimal
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R1: freeze the phone side of the phone-Hub contract version 1.
 *
 * Written from the 2026-12-23 code.
 * Any field, entity, action, limit, or refusal-code change below changes the
 * contract and must fail here. See the Hub contract notes.
 */
class ContractV1Test {

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun descriptorFields(descriptor: SerialDescriptor): List<String> =
        (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }

    private fun keys(obj: JsonObject): List<String> = obj.keys.sorted()

    @Test
    fun wireDtoFieldsMatchContract() {
        assertEquals(
            listOf("action", "base_rev", "changed", "client_ts", "data", "entity", "id", "op_id"),
            descriptorFields(SyncOp.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("device_id", "ops"),
            descriptorFields(SyncPushRequest.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("code", "detail"),
            descriptorFields(SyncOpError.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("error", "op_id", "record", "rev", "status"),
            descriptorFields(SyncOpResult.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("results"),
            descriptorFields(SyncPushResponse.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("data", "deleted", "entity", "id", "rev"),
            descriptorFields(SyncPullChange.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("changes", "has_more", "next_since", "server_time", "sync_epoch"),
            descriptorFields(SyncPullResponse.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("api", "ca_sha256", "capabilities", "hub_id", "name", "sync_epoch", "time", "version"),
            descriptorFields(HubInfo.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("ca", "hid", "hub", "p", "pc", "u", "v"),
            descriptorFields(PairQrPayload.serializer().descriptor).sorted()
        )
        // `extra` is a local map flattened into top-level JSON by KtorHubApi; the
        // wire fields are the seven below (same as Hub PairCompleteIn).
        assertEquals(
            listOf("app_capabilities", "app_version", "code", "device_name", "password", "platform", "username"),
            descriptorFields(app.farmeez.model.PairCompleteRequest.serializer().descriptor)
                .filter { it != "extra" }.sorted()
        )
        assertEquals(
            listOf("device_id", "hub_id", "token", "user"),
            descriptorFields(PairCompleteResponse.serializer().descriptor).sorted()
        )
        assertEquals(
            listOf("display_name", "id", "role", "username"),
            descriptorFields(PairUser.serializer().descriptor).sorted()
        )
    }

    @Test
    fun jsonSerializationShapeMatchesContract() {
        val minimalOp = SyncOp(
            opId = "11111111-1111-1111-1111-111111111111",
            entity = "asset",
            action = "upsert",
            id = "22222222-2222-2222-2222-222222222222"
        )
        val minimalJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(SyncOp.serializer(), minimalOp)
        ).jsonObject
        // explicitNulls=false omits null base_rev/data/client_ts; encodeDefaults=true keeps changed.
        assertEquals(listOf("action", "changed", "entity", "id", "op_id"), keys(minimalJson))
        assertTrue((minimalJson["changed"] as kotlinx.serialization.json.JsonArray).isEmpty())

        val fullOp = minimalOp.copy(
            baseRev = 7L,
            changed = listOf("name"),
            data = JsonObject(mapOf("name" to kotlinx.serialization.json.JsonPrimitive("Mango"))),
            clientTs = "2026-12-23T00:00:00Z"
        )
        val fullJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(SyncOp.serializer(), fullOp)
        ).jsonObject
        assertEquals(
            listOf("action", "base_rev", "changed", "client_ts", "data", "entity", "id", "op_id"),
            keys(fullJson)
        )
        assertEquals(7L, fullJson["base_rev"]!!.jsonPrimitive.long)

        val pushRequest = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                SyncPushRequest.serializer(),
                SyncPushRequest(deviceId = "dev-1", ops = listOf(minimalOp))
            )
        ).jsonObject
        assertEquals(listOf("device_id", "ops"), keys(pushRequest))
        assertEquals("dev-1", pushRequest["device_id"]!!.jsonPrimitive.content)

        val resultJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                SyncOpResult.serializer(),
                SyncOpResult(
                    opId = minimalOp.opId,
                    status = "applied",
                    rev = 8L,
                    record = JsonObject(mapOf("id" to kotlinx.serialization.json.JsonPrimitive(minimalOp.id))),
                    error = SyncOpError(code = "code_reassigned", detail = "label code was reassigned")
                )
            )
        ).jsonObject
        assertEquals(listOf("error", "op_id", "record", "rev", "status"), keys(resultJson))
        assertEquals(listOf("code", "detail"), keys(resultJson["error"]!!.jsonObject))
        assertEquals("applied", resultJson["status"]!!.jsonPrimitive.content)
        assertEquals(8L, resultJson["rev"]!!.jsonPrimitive.long)

        val pushResponse = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                SyncPushResponse.serializer(),
                SyncPushResponse(results = listOf(SyncOpResult(opId = minimalOp.opId, status = "applied", rev = 8L)))
            )
        ).jsonObject
        assertEquals(listOf("results"), keys(pushResponse))

        val tombstone = HubJson.decodeFromString(
            SyncPullChange.serializer(),
            """{"entity":"asset","id":"a1","rev":3,"deleted":true,"data":null}"""
        )
        assertTrue(tombstone.deleted)
        assertEquals(3L, tombstone.rev)
        assertNull(tombstone.data)
        val changeJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                SyncPullChange.serializer(),
                SyncPullChange(entity = "asset", id = "a1", rev = 3L)
            )
        ).jsonObject
        assertEquals(listOf("deleted", "entity", "id", "rev"), keys(changeJson))

        val pullPage = HubJson.decodeFromString(
            SyncPullResponse.serializer(),
            """{"changes":[{"entity":"asset","id":"a1","rev":3,"deleted":false,"data":{"id":"a1"}}],"next_since":3,"has_more":false,"server_time":"t","sync_epoch":"e1"}"""
        )
        assertEquals(3L, pullPage.nextSince)
        assertFalse(pullPage.hasMore)
        assertEquals("e1", pullPage.syncEpoch)
        assertEquals("a1", pullPage.changes.single().data!!["id"]!!.jsonPrimitive.content)
        val pullJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                SyncPullResponse.serializer(),
                SyncPullResponse(
                    changes = emptyList(),
                    nextSince = 3L,
                    hasMore = false,
                    serverTime = "t",
                    syncEpoch = "e1"
                )
            )
        ).jsonObject
        assertEquals(listOf("changes", "has_more", "next_since", "server_time", "sync_epoch"), keys(pullJson))

        val info = HubJson.decodeFromString(
            HubInfo.serializer(),
            """{"hub_id":"h1","name":"Farm","version":"1.0.0","api":1,"capabilities":["sync","sensors"],"ca_sha256":null,"sync_epoch":"e1","time":"2026-12-23T00:00:00Z"}"""
        )
        assertEquals("h1", info.hubId)
        assertEquals(1, info.api)
        assertEquals("e1", info.syncEpoch)
        val infoJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                HubInfo.serializer(),
                HubInfo(
                    hubId = "h1", name = "Farm", version = "1.0.0", api = 1,
                    capabilities = listOf("sync", "sensors"), caSha256 = null,
                    syncEpoch = "e1", time = "2026-12-23T00:00:00Z"
                )
            )
        ).jsonObject
        assertEquals(
            listOf("api", "capabilities", "hub_id", "name", "sync_epoch", "time", "version"),
            keys(infoJson)
        )
        assertEquals(1, infoJson["api"]!!.jsonPrimitive.int)

        val complete = HubJson.decodeFromString(
            PairCompleteResponse.serializer(),
            """{"token":"tok","device_id":"d1","user":{"id":"u1","username":"farmowner","display_name":"Somchai","role":"owner"},"hub_id":"h1"}"""
        )
        assertEquals("tok", complete.token)
        assertEquals("u1", complete.user.id)
        val completeJson = HubJson.parseToJsonElement(
            HubJson.encodeToString(
                PairCompleteResponse.serializer(),
                PairCompleteResponse(
                    token = "tok", deviceId = "d1",
                    user = PairUser(id = "u1", username = "farmowner", displayName = "Somchai", role = "owner"),
                    hubId = "h1"
                )
            )
        ).jsonObject
        assertEquals(listOf("device_id", "hub_id", "token", "user"), keys(completeJson))
        assertEquals(listOf("display_name", "id", "role", "username"), keys(completeJson["user"]!!.jsonObject))
    }

    @Test
    fun pairingQrPayloadMatchesContract() {
        assertEquals(
            listOf("ca", "hid", "hub", "p", "pc", "u", "v"),
            descriptorFields(PairQrPayload.serializer().descriptor).sorted()
        )
        val json = """{"v":1,"hub":"https://farm.test","hid":"h1","ca":"${"a".repeat(64)}","pc":"ABCD2345","u":"Somchai","p":1}"""
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        val parsed = parsePairingUri("farmeez://pair?d=$encoded")
        assertEquals(1, parsed.v)
        assertEquals("https://farm.test", parsed.hub)
        assertEquals("h1", parsed.hid)
        assertEquals("a".repeat(64), parsed.ca)
        assertEquals("ABCD2345", parsed.pc)
        assertEquals("Somchai", parsed.u)
        assertEquals(1, parsed.p)
    }

    @Test
    fun refusalCatalogMatchesContract() {
        val coreCodes = listOf(
            "already_done", "already_resolved", "asset_mismatch", "cancelled", "code_reassigned",
            "conflict", "day_mismatch", "deleted", "error", "forbidden", "hold_released",
            "hold_shorter", "invalid_data", "invalid_op", "not_found", "unknown_action",
            "unknown_entity", "unknown_ref"
        )
        // The phone catalog also keeps one reserved code for optional Hub work; it is
        // not emitted by the Hub and is outside the Hub contract freeze.
        assertEquals((coreCodes + "period_closed").toSet(), HubRefusal.CODES.toSet())
        coreCodes.forEach { code ->
            assertEquals(code, HubRefusal.parseCode("$code: some detail"))
            assertTrue("${code} needs a sentence", HubRefusal.sentenceRes(code) != HubRefusal.sentenceRes(null))
        }
        assertEquals(HubRefusal.sentenceRes(null), HubRefusal.sentenceRes("future_unknown_code"))
        assertNull(HubRefusal.parseCode("future_unknown_code: detail"))
    }

    @Test
    fun payloadBuildersMatchContract() {
        val task = TaskEntity(
            id = "task-1",
            title = "Feed fish",
            description = "Morning feed",
            assetId = "asset-1",
            priority = TaskPriority.HIGH,
            status = TaskStatus.OPEN,
            dueDate = 1767196800000L
        )
        val taskJson = PayloadBuilders.task(task)
        assertEquals(
            listOf(
                "assetId", "assignedWorkerId", "assigneeUserId", "completedAt",
                "completedByWorkerId", "description", "dueDate", "id", "notes",
                "priority", "reminderDate", "status", "title"
            ),
            keys(taskJson)
        )
        assertEquals("OPEN", taskJson["status"]!!.jsonPrimitive.content)
        assertEquals("HIGH", taskJson["priority"]!!.jsonPrimitive.content)

        val related = listOf(
            ActivityRelatedAssetEntity("activity-1", "asset-2"),
            ActivityRelatedAssetEntity("activity-1", "asset-1")
        )
        val activity = ActivityEntity(
            id = "activity-1",
            assetId = "asset-1",
            activityType = ActivityType.FEED,
            startedAt = 1767196800000L
        )
        val activityJson = PayloadBuilders.activity(
            activity = activity,
            quantities = listOf(
                ActivityQuantityEntity(
                    id = "q1", activityId = activity.id, measure = "WEIGHT", value = 25.0, unit = "kg"
                )
            ),
            inventoryUsed = listOf(
                ActivityInventoryUsageEntity(
                    id = "u1", activityId = activity.id, inventoryAssetId = "feed-1",
                    quantityUsed = 2.0, unit = "kg"
                )
            ),
            relatedAssets = related
        )
        assertEquals(
            listOf(
                "activityType", "assetId", "finishedAt", "id", "inventoryUsage",
                "isSuperseded", "latitude", "longitude", "notes", "quantities",
                "relatedAssetIds", "startedAt", "supersedesActivityId", "workerId"
            ),
            keys(activityJson)
        )
        assertEquals(
            listOf("measure", "unit", "value"),
            keys(activityJson["quantities"]!!.jsonArray.single().jsonObject)
        )
        assertEquals(
            listOf("id", "inventoryAssetId", "quantityUsed", "unit"),
            keys(activityJson["inventoryUsage"]!!.jsonArray.single().jsonObject)
        )
        assertEquals(
            listOf("asset-2"),
            activityJson["relatedAssetIds"]!!.jsonArray.map { it.jsonPrimitive.content }
        )

        val photo = PhotoEntity(id = "photo-1", assetId = "asset-1", localUri = "file:///tmp/x.jpg")
        val linkJson = PayloadBuilders.photoLink(photo)
        assertEquals(listOf("asset_id", "log_id", "photo_id"), keys(linkJson))
        assertEquals("photo-1", linkJson["photo_id"]!!.jsonPrimitive.content)
        assertEquals("asset-1", linkJson["asset_id"]!!.jsonPrimitive.content)

        val hold = TreatmentHoldEntity(
            id = "hold-1",
            assetId = "asset-1",
            productName = "Oxytetracycline",
            reason = "Wound",
            outputType = "meat",
            treatedOn = "2026-12-20",
            releaseDate = "2026-12-30",
            releaseSource = "Product label"
        )
        val holdJson = PayloadBuilders.treatmentHold(hold)
        assertEquals(
            listOf(
                "assetId", "id", "note", "outputType", "productName", "reason",
                "releaseDate", "releaseSource", "treatedOn"
            ),
            keys(holdJson)
        )
        assertFalse(holdJson.containsKey("rev"))
        assertFalse(holdJson.containsKey("releasedAt"))
        assertFalse(holdJson.containsKey("createdAt"))

        val weigh = WeighSample(
            id = "weigh-1",
            assetId = "asset-1",
            day = "2026-12-20",
            sampleCount = 3,
            totalWeight = BigDecimal("105.500"),
            avgWeight = BigDecimal("35.167"),
            unit = "kg"
        )
        val weighJson = PayloadBuilders.weighSample(weigh)
        assertEquals(
            listOf(
                "assetId", "avgWeight", "day", "id", "note", "sampleCount",
                "totalWeight", "unit"
            ),
            keys(weighJson)
        )
        assertEquals("105.500", weighJson["totalWeight"]!!.jsonPrimitive.content)
        assertEquals("35.167", weighJson["avgWeight"]!!.jsonPrimitive.content)
        assertFalse(weighJson.containsKey("rev"))
        val parsed = WeighWire.parse(weighJson)
        assertEquals(weigh, parsed)
        assertEquals(weighJson, WeighWire.canonical(weighJson, weigh.id))

        assertEquals("weigh_sample", WeighWire.ENTITY)
        assertEquals("cash_entry", CashRowStore.ENTITY_CASH)
    }
}
