"""R1: freeze the phone-Hub contract version 1 from the code.

Written from the 2026-12-23 code.
This test fails on any change to a wire field, entity, action, endpoint, limit,
or refusal code in the Hub. See the Hub contract notes.
"""

from __future__ import annotations

import ast
import uuid
from datetime import date
from decimal import Decimal
from pathlib import Path
from types import SimpleNamespace

from app import extensions
from app.schemas import (
    AlertOut,
    CategoryOut,
    ConflictResolveIn,
    MoneyOverviewOut,
    PairCodeIn,
    PairCodeOut,
    PairCompleteIn,
    PairCompleteOut,
    SyncDeviceOut,
    SyncOpIn,
    SyncPushIn,
    TokenOut,
    UserOut,
    WeekTotal,
)
from app.services import login_throttle
from app.services import pairing as pairing_service
from app.services import sync as sync_service
from app.services import sync_core, sync_holds_weigh, sync_map

API_DIR = Path(__file__).resolve().parents[1]
SERVICES = API_DIR / "app" / "services"
ROUTERS = API_DIR / "app" / "routers"

SYNC_OP_FIELDS = ["op_id", "entity", "action", "id", "base_rev", "changed", "data", "client_ts"]
SYNC_PUSH_IN_FIELDS = ["device_id", "ops"]
PUSH_RESULT_FIELDS = ["op_id", "status", "rev", "record", "error"]
PUSH_RESPONSE_FIELDS = ["results"]
PULL_RESPONSE_FIELDS = ["changes", "next_since", "has_more", "server_time", "sync_epoch"]
PULL_CHANGE_FIELDS = ["entity", "id", "rev", "deleted", "data"]
PAIR_COMPLETE_IN_FIELDS = [
    "code", "username", "password", "device_name", "platform", "app_version", "app_capabilities"
]
PAIR_COMPLETE_OUT_FIELDS = ["token", "device_id", "user", "hub_id"]
PAIR_CODE_IN_FIELDS = ["for_user_id"]
PAIR_CODE_OUT_FIELDS = ["code", "expires_at", "qr", "qr_svg", "for_user_id", "for_user_name"]
USER_OUT_FIELDS = [
    "id", "username", "display_name", "nickname", "short_name", "role", "lang", "theme",
    "ui_mode", "active", "login_flags", "has_password",
]
SYNC_DEVICE_OUT_FIELDS = [
    "id", "user_id", "name", "platform", "app_version", "app_capabilities",
    "paired_at", "last_seen_at", "last_pull_rev", "revoked_at",
]
HUB_INFO_FIELDS = ["hub_id", "name", "version", "api", "capabilities", "ca_sha256", "sync_epoch", "time"]
QR_REQUIRED_FIELDS = ["v", "hub", "hid", "ca", "pc"]
QR_PERSONAL_FIELDS = QR_REQUIRED_FIELDS + ["p", "u"]

# Serializer fields of every sync entity (Go wire shape).
ENTITY_FIELDS = {
    "area": ["id", "name", "nameTh", "kind", "active"],
    "user": ["id", "displayName", "nickname", "role"],
    "asset": [
        "id", "type", "name", "nameTh", "qrCodeId", "status", "parentAssetId", "latitude",
        "longitude", "gpsAccuracyMeters", "notes", "isArchived", "createdAt", "hubAreaId", "details",
    ],
    "log": [
        "id", "activityType", "assetId", "relatedAssetIds", "startedAt", "finishedAt",
        "latitude", "longitude", "notes", "workerId", "supersedesActivityId", "isSuperseded",
        "quantities", "inventoryUsage",
    ],
    "task": [
        "id", "title", "description", "notes", "assetId", "priority", "status",
        "assignedWorkerId", "assigneeUserId", "dueDate", "reminderDate", "completedAt",
        "completedByWorkerId",
    ],
    "photo": ["id", "sha256", "width", "height", "latitude", "longitude", "takenAt", "contentType"],
    "cash_entry": [
        "id", "day", "direction", "amount", "category", "note", "photoId", "logId",
        "enterprise", "assetId", "createdBy",
    ],
    "treatment_hold": [
        "id", "assetId", "productName", "reason", "treatedOn", "outputType", "releaseDate",
        "releaseSource", "note", "releasedAt", "rev",
    ],
    "weigh_sample": [
        "id", "assetId", "day", "sampleCount", "totalWeight", "avgWeight", "unit", "note", "rev",
    ],
}
QUANTITY_FIELDS = ["measure", "value", "unit"]
INVENTORY_USAGE_FIELDS = ["id", "inventoryAssetId", "quantityUsed", "unit"]

ASSET_DETAIL_KEYS = {
    "plant": [
        "species", "variety", "plantDate", "expectedHarvestDate", "lastHarvestDate", "health",
        "yieldTotal", "yieldUnit", "careScheduleEn", "careScheduleTh",
    ],
    "animal": [
        "species", "breed", "isGroup", "groupCount", "birthDate", "purchaseDate", "weightKg",
        "health", "expectedBirthDate", "expectedButcherDate", "careScheduleEn", "careScheduleTh",
    ],
    "equipment": [
        "equipmentType", "brand", "model", "serial", "purchaseDate", "runningHours", "fuelType",
        "serviceIntervalDays", "serviceIntervalHours", "nextServiceDate",
    ],
    "inventory": [
        "category", "quantity", "unit", "minimumStock", "supplier", "unitCost", "expiryDate",
    ],
    "field": ["areaValue", "areaUnit", "polygonJson"],
}

ASSET_TYPE_TO_HUB = {
    "FIELD": "land", "PLANT": "plant", "ANIMAL": "animal", "EQUIPMENT": "equipment",
    "BUILDING": "structure", "INFRASTRUCTURE": "structure", "INVENTORY_ITEM": "inventory",
    "LOCATION": "location",
}
ASSET_TYPE_FROM_HUB = {
    "land": "FIELD", "plant": "PLANT", "animal": "ANIMAL", "group": "ANIMAL",
    "equipment": "EQUIPMENT", "structure": "BUILDING", "water": "INFRASTRUCTURE",
    "inventory": "INVENTORY_ITEM", "location": "LOCATION",
}
GO_ASSET_TYPES = (
    "FIELD", "PLANT", "ANIMAL", "EQUIPMENT", "BUILDING", "INFRASTRUCTURE",
    "INVENTORY_ITEM", "LOCATION",
)
ACTIVITY_TYPE_TO_HUB = {
    "PLANT": "activity", "HARVEST": "harvest", "WATER": "activity", "FERTILIZE": "input",
    "SPRAY": "input", "PRUNE": "activity", "FEED": "feeding", "VACCINATE": "treatment",
    "HEALTH_CHECK": "observation", "WEIGHT": "observation", "BREEDING": "activity",
    "BIRTH": "birth", "HATCH": "birth", "BUTCHER": "slaughter", "SALE": "sale",
    "WATER_CHANGE": "maintenance", "CLEAN": "maintenance", "MAINTENANCE": "maintenance",
    "FUEL": "input", "PURCHASE": "input", "INVENTORY_ADJUSTMENT": "activity",
    "SPOILAGE": "activity", "NOTE": "observation", "INSPECTION": "observation",
    "DEATH": "death", "MOVEMENT": "movement",
}
ACTIVITY_TYPE_FROM_HUB = {
    "activity": "NOTE", "observation": "INSPECTION", "feeding": "FEED", "input": "FERTILIZE",
    "treatment": "HEALTH_CHECK", "harvest": "HARVEST", "birth": "BIRTH", "death": "DEATH",
    "slaughter": "BUTCHER", "sale": "SALE", "maintenance": "MAINTENANCE", "movement": "MOVEMENT",
}

CORE_ENTITIES = {
    "asset", "log", "task", "log_supersede", "photo_link", "treatment_hold", "weigh_sample",
}
CORE_MAPPER_ENTITIES = {"task", "cash_entry", "treatment_hold", "weigh_sample"}
PULL_ENTITIES = [
    "area", "user", "asset", "log", "task", "photo", "cash_entry", "treatment_hold", "weigh_sample",
]
ENTITY_ACTIONS = {
    "asset": {"archive", "upsert"},
    "log": {"upsert"},
    "task": {"complete", "cancel", "start", "upsert"},
    "log_supersede": {"upsert"},
    "photo_link": {"upsert"},
    "cash_entry": {"upsert"},
    "treatment_hold": {"upsert"},
    "weigh_sample": {"upsert"},
}

REFUSAL_CODES = sorted([
    "already_done", "already_resolved", "asset_mismatch", "cancelled", "code_reassigned",
    "conflict", "day_mismatch", "deleted", "error", "forbidden", "hold_released",
    "hold_shorter", "invalid_data", "invalid_op", "not_found", "unknown_action",
    "unknown_entity", "unknown_ref",
])

CORE_CAPABILITIES = [
    "areas", "assets", "backups", "events", "helpers", "logs", "money", "photos",
    "schedules", "sensors", "settings", "sync", "tasks",
]

ALERT_OUT_FIELDS = [
    "id", "device_serial", "point", "value", "min_value", "max_value", "severity", "message",
    "triggered_at", "acknowledged_at", "acknowledged_by", "resolved_at", "handled_at",
    "handled_by", "handled_log_id", "state", "rings", "first_step", "unit",
]
MONEY_OVERVIEW_FIELDS = [
    "cash_on_hand", "opening_balance", "this_week", "next_week", "forecast_eom", "insight",
]
WEEK_TOTAL_FIELDS = ["in", "out", "net"]
CATEGORY_FIELDS = ["code", "name_en", "name_th"]
SENSOR_LATEST_FIELDS = [
    "serial", "point", "value", "recorded_at", "previous_at", "interval_s", "unit", "label",
]


def _sorted(values) -> list[str]:
    return sorted(str(v) for v in values)


def _function_node(path: Path, name: str, class_name: str | None = None):
    tree = ast.parse(path.read_text(encoding="utf-8"))
    if class_name is not None:
        cls = next(node for node in tree.body if isinstance(node, ast.ClassDef) and node.name == class_name)
        return next(
            node for node in cls.body
            if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name == name
        )
    return next(
        node for node in tree.body
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name == name
    )


def _pull_entities_from_source() -> list[str]:
    func = _function_node(SERVICES / "sync.py", "pull")
    for node in ast.walk(func):
        if isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id == "sources" for t in node.targets):
            return [pair.elts[0].value for pair in node.value.elts]
    raise AssertionError("pull() sources list not found")


def _actions_from_source(node) -> set[str]:
    equals: set[str] = set()
    not_equals: set[str] = set()

    def is_action(expr) -> bool:
        if isinstance(expr, ast.Name) and expr.id == "action":
            return True
        return (
            isinstance(expr, ast.Subscript)
            and isinstance(expr.slice, ast.Constant)
            and expr.slice.value == "action"
        )

    for cur in ast.walk(node):
        if not (isinstance(cur, ast.Compare) and len(cur.ops) == 1 and is_action(cur.left)):
            continue
        comp = cur.comparators[0]
        values: set[str] = set()
        if isinstance(comp, ast.Constant) and isinstance(comp.value, str):
            values.add(comp.value)
        elif isinstance(comp, (ast.Tuple, ast.List, ast.Set)):
            values = {
                elt.value for elt in comp.elts
                if isinstance(elt, ast.Constant) and isinstance(elt.value, str)
            }
        if isinstance(cur.ops[0], ast.Eq):
            equals |= values
        elif isinstance(cur.ops[0], ast.NotEq):
            not_equals |= values
    return equals | not_equals if equals else not_equals


def _refusal_codes_from_source() -> set[str]:
    codes: set[str] = set()
    for name in ("sync.py", "sync_core.py", "sync_holds_weigh.py"):
        tree = ast.parse((SERVICES / name).read_text(encoding="utf-8"))
        for node in ast.walk(tree):
            if isinstance(node, ast.Call) and isinstance(node.func, ast.Name):
                arg_index = {"SyncReject": 0, "_rejected": 1}.get(node.func.id)
                if arg_index is not None and len(node.args) > arg_index:
                    arg = node.args[arg_index]
                    if isinstance(arg, ast.Constant) and isinstance(arg.value, str):
                        codes.add(arg.value)
            if isinstance(node, ast.Dict):
                for key, value in zip(node.keys, node.values):
                    if (
                        isinstance(key, ast.Constant)
                        and key.value == "code"
                        and isinstance(value, ast.Constant)
                        and isinstance(value.value, str)
                    ):
                        codes.add(value.value)
    return codes


def _sensor_latest_fields() -> list[str]:
    func = _function_node(ROUTERS / "sensors.py", "latest")
    dicts = [
        node for node in ast.walk(func)
        if isinstance(node, ast.Dict) and node.keys
        and all(isinstance(key, ast.Constant) and isinstance(key.value, str) for key in node.keys)
    ]
    widest = max(dicts, key=lambda node: len(node.keys))
    return [key.value for key in widest.keys]


def _assert_fields(actual, expected, label: str) -> None:
    assert _sorted(actual) == _sorted(expected), f"{label} fields changed: {_sorted(actual)}"


def test_sync_dto_wire_fields_frozen():
    assert _sorted(SyncOpIn.model_fields) == _sorted(SYNC_OP_FIELDS)
    assert _sorted(SyncPushIn.model_fields) == _sorted(SYNC_PUSH_IN_FIELDS)
    assert _sorted(PairCompleteIn.model_fields) == _sorted(PAIR_COMPLETE_IN_FIELDS)
    assert _sorted(PairCompleteOut.model_fields) == _sorted(PAIR_COMPLETE_OUT_FIELDS)
    assert _sorted(PairCodeIn.model_fields) == _sorted(PAIR_CODE_IN_FIELDS)
    assert _sorted(PairCodeOut.model_fields) == _sorted(PAIR_CODE_OUT_FIELDS)
    assert _sorted(SyncDeviceOut.model_fields) == _sorted(SYNC_DEVICE_OUT_FIELDS)
    assert _sorted(TokenOut.model_fields) == _sorted(["token", "user"])
    assert _sorted(UserOut.model_fields) == _sorted(USER_OUT_FIELDS)
    assert _sorted(ConflictResolveIn.model_fields) == ["resolution"]


def test_other_phone_read_models_frozen():
    def wire(model):
        return model.model_json_schema(mode="serialization", by_alias=True)["properties"]

    assert _sorted(wire(AlertOut)) == _sorted(ALERT_OUT_FIELDS)
    assert _sorted(wire(MoneyOverviewOut)) == _sorted(MONEY_OVERVIEW_FIELDS)
    assert _sorted(wire(WeekTotal)) == _sorted(WEEK_TOTAL_FIELDS)
    assert _sorted(CategoryOut.model_fields) == _sorted(CATEGORY_FIELDS)


def test_sync_entity_payload_fields_frozen():
    asset = sync_map.hub_asset_to_go(
        {"id": "00000000-0000-0000-0000-000000000001", "type": "plant", "status": "active", "details": {}}
    )
    _assert_fields(asset, ENTITY_FIELDS["asset"], "asset")

    area = sync_map.hub_area_to_go({"id": "a"})
    _assert_fields(area, ENTITY_FIELDS["area"], "area")

    user = sync_map.hub_user_to_go({"id": "u"})
    _assert_fields(user, ENTITY_FIELDS["user"], "user")

    activity = sync_map.hub_activity_to_go(
        {
            "id": "l",
            "type": "feeding",
            "subtype": "FEED",
            "quantities": [{"label": "kg", "value": 1.5, "unit": "kg"}],
            "inventory_usage": [{"id": "u1", "asset_id": "a1", "quantity": 2.0, "unit": "kg"}],
        }
    )
    _assert_fields(activity, ENTITY_FIELDS["log"], "log")
    _assert_fields(activity["quantities"][0], QUANTITY_FIELDS, "quantity")
    _assert_fields(activity["inventoryUsage"][0], INVENTORY_USAGE_FIELDS, "inventoryUsage")

    task = sync_map.hub_task_to_go({"id": "t"})
    _assert_fields(task, ENTITY_FIELDS["task"], "task")

    photo = sync_map.hub_photo_to_go({"id": "p"})
    _assert_fields(photo, ENTITY_FIELDS["photo"], "photo")

    cash = sync_core.cash_entry_to_go(
        SimpleNamespace(
            id=uuid.uuid4(), day=date(2026, 12, 23), direction="in", amount=Decimal("12.50"),
            category="other", note=None, photo_id=None, log_id=None, enterprise=None,
            asset_id=None, created_by=None,
        )
    )
    _assert_fields(cash, ENTITY_FIELDS["cash_entry"], "cash_entry")

    hold = sync_holds_weigh.hold_to_go(
        SimpleNamespace(
            id=uuid.uuid4(), asset_id=uuid.uuid4(), product_name="Oxytetracycline",
            reason="Wound", treated_on=date(2026, 12, 20), output_type="meat",
            release_date=date(2026, 12, 30), release_source="Product label", note=None,
            released_at=None, rev=7,
        )
    )
    _assert_fields(hold, ENTITY_FIELDS["treatment_hold"], "treatment_hold")

    weigh = sync_holds_weigh.weigh_to_go(
        SimpleNamespace(
            id=uuid.uuid4(), asset_id=uuid.uuid4(), day=date(2026, 12, 20), sample_count=3,
            total_weight=Decimal("105.500"), avg_weight=Decimal("35.167"), unit="kg",
            note=None, rev=4,
        )
    )
    _assert_fields(weigh, ENTITY_FIELDS["weigh_sample"], "weigh_sample")


def test_asset_detail_and_mapping_tables_frozen():
    actual_details = {
        key: _sorted(specs.keys()) for key, specs in sync_map._DETAIL_FIELDS.items()
    }
    expected_details = {key: _sorted(value) for key, value in ASSET_DETAIL_KEYS.items()}
    assert actual_details == expected_details

    for hub_type, detail_key in (
        ("plant", "plant"), ("animal", "animal"), ("equipment", "equipment"),
        ("inventory", "inventory"), ("land", "field"),
    ):
        _assert_fields(sync_map.hub_details_to_go(hub_type, {}), ASSET_DETAIL_KEYS[detail_key], detail_key)
    assert sync_map.hub_details_to_go("structure", {"go_type": "BUILDING"}) == {}
    assert sync_map.hub_details_to_go("structure", {"go_type": "INFRASTRUCTURE"}) == {}
    assert sync_map.hub_details_to_go("location", {"go_type": "LOCATION"}) == {}

    assert sync_map.ASSET_TYPE_TO_HUB == ASSET_TYPE_TO_HUB
    assert sync_map.ASSET_TYPE_FROM_HUB == ASSET_TYPE_FROM_HUB
    assert sync_map.GO_ASSET_TYPES == GO_ASSET_TYPES
    assert sync_map.ACTIVITY_TYPE_TO_HUB == ACTIVITY_TYPE_TO_HUB
    assert sync_map.ACTIVITY_TYPE_FROM_HUB == ACTIVITY_TYPE_FROM_HUB
    assert sync_map.ACTIVE_STATUSES == ("HEALTHY", "ATTENTION", "MAINTENANCE_DUE")
    assert sync_map.ARCHIVED_STATUSES == ("ARCHIVED", "SOLD", "RETIRED")
    assert sync_map.TASK_PRIORITIES == ("LOW", "NORMAL", "HIGH", "URGENT")


def test_sync_entities_and_actions_frozen():
    assert sync_service.CORE_ENTITIES == CORE_ENTITIES
    mapper_entities: list[str] = []
    for mapper in sync_core.CORE_MAPPERS:
        mapper_entities.extend(getattr(mapper, "entities", []))
    assert set(mapper_entities) == CORE_MAPPER_ENTITIES
    assert _pull_entities_from_source() == PULL_ENTITIES

    actual_actions = {
        "asset": _actions_from_source(_function_node(SERVICES / "sync.py", "_op_asset")),
        "log": _actions_from_source(_function_node(SERVICES / "sync.py", "_op_log")),
        "task": _actions_from_source(_function_node(SERVICES / "sync.py", "_op_task")),
        "photo_link": _actions_from_source(_function_node(SERVICES / "sync.py", "_op_photo_link")),
        "log_supersede": _actions_from_source(_function_node(SERVICES / "sync.py", "_process_op")),
        "cash_entry": _actions_from_source(
            _function_node(SERVICES / "sync_core.py", "apply_custom", "CashEntrySyncMapper")
        ),
        "treatment_hold": _actions_from_source(
            _function_node(SERVICES / "sync_holds_weigh.py", "apply_custom", "TreatmentHoldSyncMapper")
        ),
        "weigh_sample": _actions_from_source(
            _function_node(SERVICES / "sync_holds_weigh.py", "apply_custom", "WeighSampleSyncMapper")
        ),
    }
    assert actual_actions == ENTITY_ACTIONS


def test_refusal_codes_frozen():
    assert _sorted(_refusal_codes_from_source()) == REFUSAL_CODES
    assert sync_service.NON_FINAL_REJECT_CODES == {"unknown_ref", "error"}


def test_pairing_qr_payload_frozen():
    ca = "a" * 64
    uri = pairing_service.qr_payload("https://farm.test", "hub-1", ca, "ABCD2345")
    assert uri.startswith(pairing_service.PAIR_URI_PREFIX)
    assert pairing_service.PAIR_URI_PREFIX == "farmeez://pair?d="
    decoded = pairing_service.decode_qr_payload(uri)
    assert decoded == {"v": 1, "hub": "https://farm.test", "hid": "hub-1", "ca": ca, "pc": "ABCD2345"}
    assert _sorted(decoded) == _sorted(QR_REQUIRED_FIELDS)

    personal = pairing_service.decode_qr_payload(
        pairing_service.qr_payload("https://farm.test", "hub-1", ca, "ABCD2345", target_name="Somchai")
    )
    assert personal == {
        "v": 1, "hub": "https://farm.test", "hid": "hub-1", "ca": ca, "pc": "ABCD2345",
        "p": 1, "u": "Somchai",
    }
    assert _sorted(personal) == _sorted(QR_PERSONAL_FIELDS)
    assert pairing_service.CODE_LENGTH == 8
    assert pairing_service.CODE_ALPHABET == "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    assert pairing_service.CODE_TTL.total_seconds() == 600


def test_core_capabilities_and_sensor_fields_frozen():
    assert extensions.CORE_CAPABILITIES == set(CORE_CAPABILITIES)
    assert extensions.capabilities() == sorted(CORE_CAPABILITIES)
    assert _sorted(_sensor_latest_fields()) == _sorted(SENSOR_LATEST_FIELDS)


async def test_http_wire_envelopes_and_headers(client, owner):
    await login_throttle.reset_all()

    info_res = await client.get("/api/hub/info")
    assert info_res.status_code == 200, info_res.text
    info = info_res.json()
    _assert_fields(info, HUB_INFO_FIELDS, "hub/info")
    assert info["api"] == 1
    assert info["capabilities"] == sorted(CORE_CAPABILITIES)
    assert info["hub_id"]
    assert isinstance(info["sync_epoch"], str) and info["sync_epoch"]

    code_res = await client.post("/api/pair/codes", headers=owner)
    assert code_res.status_code == 201, code_res.text
    code_body = code_res.json()
    _assert_fields(code_body, PAIR_CODE_OUT_FIELDS, "pair/codes")
    decoded = pairing_service.decode_qr_payload(code_body["qr"])
    _assert_fields(decoded, QR_PERSONAL_FIELDS, "pair QR")
    assert decoded["v"] == 1
    assert decoded["hid"] == info["hub_id"]
    assert decoded["pc"] == code_body["code"]

    pair_res = await client.post(
        "/api/pair/complete",
        json={
            "code": code_body["code"],
            "username": "farmowner",
            "password": "longpassword",
            "device_name": "Contract test",
            "platform": "android",
            "app_version": "1.0.0",
            "app_capabilities": ["sync", "sensors"],
        },
    )
    assert pair_res.status_code == 200, pair_res.text
    paired = pair_res.json()
    _assert_fields(paired, PAIR_COMPLETE_OUT_FIELDS, "pair/complete")
    _assert_fields(paired["user"], USER_OUT_FIELDS, "pair/complete user")
    assert paired["hub_id"] == info["hub_id"]
    device_id = paired["device_id"]
    headers = {"Authorization": f"Bearer {paired['token']}"}

    wrong_device = await client.post(
        "/api/sync/push", headers=headers, json={"device_id": str(uuid.uuid4()), "ops": []}
    )
    assert wrong_device.status_code == 403
    assert wrong_device.json() == {"detail": "device_id does not match token"}

    many_ops = [
        {
            "op_id": str(uuid.uuid4()), "entity": "asset", "action": "upsert",
            "id": str(uuid.uuid4()), "base_rev": None, "changed": [], "data": {},
            "client_ts": None,
        }
        for _ in range(101)
    ]
    too_many = await client.post(
        "/api/sync/push", headers=headers, json={"device_id": device_id, "ops": many_ops}
    )
    assert too_many.status_code == 413
    assert too_many.json() == {"detail": "too many ops in one push (max 100)"}

    bad_op = {
        "op_id": "not-a-uuid", "entity": "asset", "action": "upsert",
        "id": str(uuid.uuid4()), "base_rev": None, "changed": [], "data": {},
        "client_ts": None,
    }
    bad_res = await client.post(
        "/api/sync/push", headers=headers, json={"device_id": device_id, "ops": [bad_op]}
    )
    assert bad_res.status_code == 200, bad_res.text
    assert bad_res.headers.get("x-farmeez-api") == "1"
    bad_body = bad_res.json()
    _assert_fields(bad_body, PUSH_RESPONSE_FIELDS, "push response")
    bad_result = bad_body["results"][0]
    _assert_fields(bad_result, PUSH_RESULT_FIELDS, "push result")
    assert bad_result["status"] == "rejected"
    _assert_fields(bad_result["error"], ["code", "detail"], "push error")
    assert bad_result["error"]["code"] == "invalid_op"

    asset_id = str(uuid.uuid4())
    asset_payload = {
        "id": asset_id,
        "type": "PLANT",
        "name": "Contract tree",
        "nameTh": None,
        "qrCodeId": "R1" + uuid.uuid4().hex[:8].upper(),
        "status": "HEALTHY",
        "parentAssetId": None,
        "latitude": None,
        "longitude": None,
        "gpsAccuracyMeters": None,
        "notes": None,
        "isArchived": False,
        "createdAt": 1767196800000,
        "hubAreaId": None,
        "details": {},
    }
    _assert_fields(asset_payload, ENTITY_FIELDS["asset"], "asset push payload")
    op_id = str(uuid.uuid4())
    push_res = await client.post(
        "/api/sync/push",
        headers=headers,
        json={
            "device_id": device_id,
            "ops": [{
                "op_id": op_id,
                "entity": "asset",
                "action": "upsert",
                "id": asset_id,
                "base_rev": None,
                "changed": sorted(asset_payload),
                "data": asset_payload,
                "client_ts": "2026-12-23T00:00:00Z",
            }],
        },
    )
    assert push_res.status_code == 200, push_res.text
    assert push_res.headers.get("x-farmeez-api") == "1"
    pushed = push_res.json()
    _assert_fields(pushed, PUSH_RESPONSE_FIELDS, "push response")
    result = pushed["results"][0]
    _assert_fields(result, PUSH_RESULT_FIELDS, "push result")
    assert result["op_id"] == op_id
    assert result["status"] == "applied"
    assert isinstance(result["rev"], int) and result["rev"] > 0
    _assert_fields(result["record"], ENTITY_FIELDS["asset"], "push record")
    assert result["error"] is None

    pull_res = await client.get("/api/sync/pull?since=0&limit=500", headers=headers)
    assert pull_res.status_code == 200, pull_res.text
    assert pull_res.headers.get("x-farmeez-api") == "1"
    page = pull_res.json()
    _assert_fields(page, PULL_RESPONSE_FIELDS, "pull response")
    change = next(item for item in page["changes"] if item["id"] == asset_id)
    _assert_fields(change, PULL_CHANGE_FIELDS, "pull change")
    assert change["entity"] == "asset"
    assert change["deleted"] is False
    _assert_fields(change["data"], ENTITY_FIELDS["asset"], "pull asset data")

    ahead = await client.get("/api/sync/pull?since=1000000000&limit=500", headers=headers)
    assert ahead.status_code == 409
    assert ahead.json() == {"detail": "cursor_ahead"}
