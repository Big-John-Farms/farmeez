"""H15 core sync: holds and weighing samples work on a Hub with no extension.

Covers the Hub rules shared with the Hub API: validation, indefinite holds,
asset/day conflicts, weigh corrections and locks, audit hooks, worker
visibility/push, revoked phones and old phones.
"""

import asyncio
import uuid
from datetime import UTC, date, datetime

import pytest
from sqlalchemy import delete, func, select

from app.db import SessionLocal
from app.extensions import hooks
from app.models import Asset, TreatmentHold, WeighSample
from tests.test_sync_api import _asset_payload, _device, _op, _pull, _push

DAY = date(2034, 5, 1)


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(TreatmentHold))
        await session.execute(delete(WeighSample))
        await session.execute(delete(Asset).where(Asset.name.like("H15C %")))
        await session.commit()


async def _cow(client, owner) -> str:
    r = await client.post(
        "/api/assets",
        headers=owner,
        json={"type": "animal", "name": f"H15C Cow {uuid.uuid4().hex[:6]}"},
    )
    assert r.status_code == 201, r.text
    return r.json()["id"]


def _hold(hid, asset, release="2034-05-10", **extra):
    data = {
        "id": hid,
        "assetId": asset,
        "productName": "Oxytetracycline",
        "reason": "Wound",
        "treatedOn": "2034-05-01",
        "outputType": "meat",
        "releaseDate": release,
        "releaseSource": "Product label",
        "note": None,
    }
    data.update(extra)
    return data


def _weigh(wid, asset, **extra):
    data = {
        "id": wid,
        "assetId": asset,
        "day": str(DAY),
        "sampleCount": 3,
        "totalWeight": "105.5",
        "avgWeight": "35.167",
        "unit": "kg",
        "note": None,
    }
    data.update(extra)
    return data


async def _send(client, device, entity, record_id, data, changed=None):
    op = _op(
        entity=entity,
        record_id=record_id,
        data=data,
        changed=list(data) if changed is None else changed,
    )
    return (await _push(client, device, [op]))["results"][0]


async def _pairs(client, owner, username, password=None, pin=None) -> dict:
    r = await client.post("/api/pair/codes", headers=owner)
    assert r.status_code == 201, r.text
    body = {
        "code": r.json()["code"],
        "username": username,
        "device_name": "H15 phone",
        "platform": "android",
        "app_version": "1.0.0",
        "app_capabilities": ["sync"],
    }
    if password is not None:
        body["password"] = password
    if pin is not None:
        body["pin"] = pin
    r = await client.post("/api/pair/complete", json=body)
    assert r.status_code == 200, r.text
    out = r.json()
    return {"headers": {"Authorization": f"Bearer {out['token']}"}, "device_id": out["device_id"]}


async def _worker_device(client, owner) -> dict:
    username = f"h15w{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users",
        headers=owner,
        json={"username": username, "display_name": "H15 Worker", "role": "worker", "pin": "246810"},
    )
    assert r.status_code == 201, r.text
    return await _pairs(client, owner, username, pin="246810")


async def test_holds_weighs_and_retries_work_without_extensions(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    hold = _hold(hid, cow)
    for _ in range(10):
        result = await _send(client, phone, "treatment_hold", hid, hold)
        assert result["status"] in ("applied", "duplicate"), result
    wid = str(uuid.uuid4())
    weigh = _weigh(wid, cow)
    for _ in range(10):
        result = await _send(client, phone, "weigh_sample", wid, weigh)
        assert result["status"] in ("applied", "duplicate"), result
    async with SessionLocal() as session:
        hold_count = await session.scalar(
            select(func.count()).select_from(TreatmentHold).where(TreatmentHold.id == uuid.UUID(hid))
        )
        weigh_count = await session.scalar(
            select(func.count()).select_from(WeighSample).where(WeighSample.id == uuid.UUID(wid))
        )
        assert hold_count == 1 and weigh_count == 1
    page = await _pull(client, phone, since=0, limit=1000)
    ids = {(c["entity"], c["id"]) for c in page["changes"]}
    assert ("treatment_hold", hid) in ids and ("weigh_sample", wid) in ids


async def test_indefinite_hold_cannot_be_shortened_by_a_finite_date(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    created = await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, None))
    assert created["status"] == "applied" and created["record"]["releaseDate"] is None, created

    short = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10"), changed=["releaseDate"]
    )
    assert short["status"] == "rejected" and short["error"]["code"] == "hold_shorter", short
    assert short["record"]["releaseDate"] is None

    partial = await _send(
        client, phone, "treatment_hold", hid, {"note": "partial note"}, changed=["note"]
    )
    assert partial["status"] == "applied" and partial["record"]["note"] == "partial note", partial
    assert partial["record"]["releaseDate"] is None
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.release_date is None and row.note == "partial note"


async def test_hold_creation_validates_fields_dates_and_length(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    cases = []
    empty_product = str(uuid.uuid4())
    cases.append((empty_product, _hold(empty_product, cow, productName="")))
    bad_dates = str(uuid.uuid4())
    cases.append((bad_dates, _hold(bad_dates, cow, "2034-05-05", treatedOn="2034-05-10")))
    too_long = str(uuid.uuid4())
    cases.append((too_long, _hold(too_long, cow, productName="x" * 129)))
    missing_treated = str(uuid.uuid4())
    no_treated = _hold(missing_treated, cow)
    no_treated.pop("treatedOn")
    cases.append((missing_treated, no_treated))
    missing_product = str(uuid.uuid4())
    no_product = _hold(missing_product, cow)
    no_product.pop("productName")
    cases.append((missing_product, no_product))

    results = []
    for record_id, data in cases:
        result = await _send(client, phone, "treatment_hold", record_id, data)
        assert result["status"] == "rejected" and result["error"]["code"] == "invalid_data", result
        results.append(result)
        async with SessionLocal() as session:
            assert await session.get(TreatmentHold, uuid.UUID(record_id)) is None
    assert "release_date is before treated_on" in results[1]["error"]["detail"]
    assert "128" in results[2]["error"]["detail"]
    assert "treated" in results[3]["error"]["detail"].lower() or "treated_on" in results[3]["error"]["detail"]
    assert "product" in results[4]["error"]["detail"].lower() or "product_name" in results[4]["error"]["detail"]


async def test_hold_edits_apply_and_asset_mismatch_and_deleted_are_rejected(client, owner):
    phone = await _device(client, owner)
    one = await _cow(client, owner)
    two = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, one)))["status"] == "applied"

    edited = await _send(
        client, phone, "treatment_hold", hid,
        _hold(hid, one, productName="Amoxicillin", treatedOn="2034-04-30", note="vet said"),
        changed=["productName", "treatedOn", "note"],
    )
    assert edited["status"] == "applied", edited
    assert edited["record"]["productName"] == "Amoxicillin"
    assert edited["record"]["treatedOn"] == "2034-04-30"
    assert edited["record"]["note"] == "vet said"

    mismatch = await _send(
        client, phone, "treatment_hold", hid,
        {"assetId": two, "note": "wrong animal"}, changed=["note"],
    )
    assert mismatch["status"] == "rejected" and mismatch["error"]["code"] == "asset_mismatch", mismatch
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.asset_id == uuid.UUID(one) and row.note == "vet said"
        row.deleted_at = datetime.now(UTC)
        await session.commit()
    deleted = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, one, "2034-06-10"), changed=["releaseDate"]
    )
    assert deleted["status"] == "rejected" and deleted["error"]["code"] == "deleted", deleted


async def test_hold_treated_on_forward_rejected_and_release_range_checked(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10")))["status"] == "applied"

    forward = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10", treatedOn="2034-05-05"),
        changed=["treatedOn"],
    )
    assert forward["status"] == "rejected" and forward["error"]["code"] == "hold_shorter", forward
    assert forward["record"]["treatedOn"] == "2034-05-01"

    after_release = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10", treatedOn="2034-05-20"),
        changed=["treatedOn"],
    )
    assert after_release["status"] == "rejected" and after_release["error"]["code"] == "invalid_data", after_release
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.treated_on == date(2034, 5, 1) and row.release_date == date(2034, 5, 10)

    earlier = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10", treatedOn="2034-04-25"),
        changed=["treatedOn"],
    )
    assert earlier["status"] == "applied" and earlier["record"]["treatedOn"] == "2034-04-25", earlier


async def test_hold_create_retry_and_race_returns_one_applied_row(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    data = _hold(hid, cow)
    one = await _send(client, phone, "treatment_hold", hid, data)
    two = await _send(client, phone, "treatment_hold", hid, data)
    assert one["status"] == "applied" and two["status"] == "applied", (one, two)
    assert one["record"]["id"] == hid and two["record"]["id"] == hid

    race_id = str(uuid.uuid4())
    race_data = _hold(race_id, cow)
    first, second = await asyncio.gather(
        _push(client, phone, [_op(entity="treatment_hold", record_id=race_id, data=race_data, changed=list(race_data))]),
        _push(client, phone, [_op(entity="treatment_hold", record_id=race_id, data=race_data, changed=list(race_data))]),
    )
    assert first["results"][0]["status"] == "applied", first
    assert second["results"][0]["status"] == "applied", second
    async with SessionLocal() as session:
        rows = (await session.execute(select(TreatmentHold).where(TreatmentHold.id == uuid.UUID(race_id)))).scalars().all()
        assert len(rows) == 1 and str(rows[0].id) == race_id


async def test_concurrent_hold_updates_are_locked(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10")))["status"] == "applied"
    one_data = _hold(hid, cow, "2034-06-01")
    two_data = _hold(hid, cow, "2034-07-01")
    first, second = await asyncio.gather(
        _push(client, phone, [_op(entity="treatment_hold", record_id=hid, data=one_data, changed=["releaseDate"])]),
        _push(client, phone, [_op(entity="treatment_hold", record_id=hid, data=two_data, changed=["releaseDate"])]),
    )
    statuses = [first["results"][0]["status"], second["results"][0]["status"]]
    assert "applied" in statuses, (first, second)
    assert all(status in ("applied", "rejected") for status in statuses)
    for result in (first["results"][0], second["results"][0]):
        if result["status"] == "rejected":
            assert result["error"]["code"] == "hold_shorter", result
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.release_date == date(2034, 7, 1)


async def test_concurrent_partial_hold_updates_do_not_shorten(client, owner, monkeypatch):
    from app.services import treatment_holds as holds_svc

    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10")))["status"] == "applied"

    original_lock = holds_svc.lock_assets
    at_lock = asyncio.Event()
    release_first = asyncio.Event()
    calls = 0

    async def coordinated_lock(session, asset_ids):
        nonlocal calls
        calls += 1
        if calls == 1:
            at_lock.set()
            await release_first.wait()
        return await original_lock(session, asset_ids)

    monkeypatch.setattr(holds_svc, "lock_assets", coordinated_lock)
    short_op = _op(
        entity="treatment_hold", record_id=hid,
        data={"releaseDate": "2034-06-01"}, changed=["releaseDate"],
    )
    long_op = _op(
        entity="treatment_hold", record_id=hid,
        data={"releaseDate": "2034-07-01"}, changed=["releaseDate"],
    )
    short_task = asyncio.create_task(_push(client, phone, [short_op]))
    await asyncio.wait_for(at_lock.wait(), timeout=5)
    long_result = await _push(client, phone, [long_op])
    assert long_result["results"][0]["status"] == "applied", long_result
    release_first.set()
    short_result = await short_task
    assert short_result["results"][0]["status"] == "rejected", short_result
    assert short_result["results"][0]["error"]["code"] == "hold_shorter", short_result
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.release_date == date(2034, 7, 1)


async def test_concurrent_partial_weigh_corrections_stay_consistent(client, owner, monkeypatch):
    from app.services import treatment_holds as holds_svc

    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    wid = str(uuid.uuid4())
    assert (await _send(client, phone, "weigh_sample", wid, _weigh(wid, cow)))["status"] == "applied"

    original_lock = holds_svc.lock_assets
    at_lock = asyncio.Event()
    release_first = asyncio.Event()
    calls = 0

    async def coordinated_lock(session, asset_ids):
        nonlocal calls
        calls += 1
        if calls == 1:
            at_lock.set()
            await release_first.wait()
        return await original_lock(session, asset_ids)

    monkeypatch.setattr(holds_svc, "lock_assets", coordinated_lock)
    count_op = _op(
        entity="weigh_sample", record_id=wid,
        data={"sampleCount": 4}, changed=["sampleCount"],
    )
    total_op = _op(
        entity="weigh_sample", record_id=wid,
        data={"totalWeight": "140"}, changed=["totalWeight"],
    )
    count_task = asyncio.create_task(_push(client, phone, [count_op]))
    await asyncio.wait_for(at_lock.wait(), timeout=5)
    total_result = await _push(client, phone, [total_op])
    assert total_result["results"][0]["status"] == "applied", total_result
    release_first.set()
    count_result = await count_task
    assert count_result["results"][0]["status"] == "applied", count_result
    async with SessionLocal() as session:
        row = await session.get(WeighSample, uuid.UUID(wid))
        assert row.sample_count == 4
        assert str(row.total_weight) == "140.000"
        assert str(row.avg_weight) == "35.000"


async def test_hold_extension_and_released_hold(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-10")))["status"] == "applied"
    shorter = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-01"), changed=["releaseDate"]
    )
    assert shorter["status"] == "rejected" and shorter["error"]["code"] == "hold_shorter", shorter
    longer = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-06-01"), changed=["releaseDate"]
    )
    assert longer["status"] == "applied" and longer["record"]["releaseDate"] == "2034-06-01", longer
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        row.released_at = datetime.now(UTC)
        await session.commit()
    released = await _send(
        client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-07-01"), changed=["releaseDate"]
    )
    assert released["status"] == "rejected" and released["error"]["code"] == "hold_released", released


async def test_weigh_correction_applies_and_mismatches_conflict(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    other = await _cow(client, owner)
    wid = str(uuid.uuid4())
    data = _weigh(wid, cow)
    assert (await _send(client, phone, "weigh_sample", wid, data))["status"] == "applied"

    corrected = await _send(
        client, phone, "weigh_sample", wid,
        _weigh(wid, cow, sampleCount=4, totalWeight="140", avgWeight="35", note="corrected"),
        changed=["sampleCount", "totalWeight", "avgWeight", "note"],
    )
    assert corrected["status"] == "applied", corrected
    assert corrected["record"]["sampleCount"] == 4
    assert corrected["record"]["totalWeight"] == "140.000"
    assert corrected["record"]["avgWeight"] == "35.000"
    assert corrected["record"]["note"] == "corrected"

    partial = await _send(client, phone, "weigh_sample", wid, {"note": "partial look"}, changed=["note"])
    assert partial["status"] == "applied" and partial["record"]["note"] == "partial look", partial

    bad_avg = await _send(
        client, phone, "weigh_sample", wid,
        _weigh(wid, cow, totalWeight="150", avgWeight="10"), changed=["totalWeight", "avgWeight"],
    )
    assert bad_avg["status"] == "rejected" and bad_avg["error"]["code"] == "invalid_data", bad_avg
    assert "avgWeight" in bad_avg["error"]["detail"]

    too_big = await _send(
        client, phone, "weigh_sample", wid,
        _weigh(wid, cow, totalWeight="99999999999999.999"), changed=["totalWeight"],
    )
    assert too_big["status"] == "rejected" and too_big["error"]["code"] == "invalid_data", too_big

    wrong_asset = await _send(
        client, phone, "weigh_sample", wid, {"assetId": other, "note": "x"}, changed=["note"]
    )
    assert wrong_asset["status"] == "rejected" and wrong_asset["error"]["code"] == "asset_mismatch", wrong_asset
    wrong_day = await _send(
        client, phone, "weigh_sample", wid, {"assetId": cow, "day": "2034-05-09"}, changed=["day"]
    )
    assert wrong_day["status"] == "rejected" and wrong_day["error"]["code"] == "day_mismatch", wrong_day
    async with SessionLocal() as session:
        row = await session.get(WeighSample, uuid.UUID(wid))
        assert row.sample_count == 4 and str(row.total_weight) == "140.000" and row.day == DAY


async def test_concurrent_weigh_push_same_id_creates_one_row(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    wid = str(uuid.uuid4())
    data = _weigh(wid, cow)
    op1 = _op(entity="weigh_sample", record_id=wid, data=data, changed=list(data))
    op2 = _op(entity="weigh_sample", record_id=wid, data=data, changed=list(data))
    first, second = await asyncio.gather(
        _push(client, phone, [op1]), _push(client, phone, [op2])
    )
    assert first["results"][0]["status"] in ("applied", "duplicate"), first
    assert second["results"][0]["status"] in ("applied", "duplicate"), second
    async with SessionLocal() as session:
        count = await session.scalar(
            select(func.count()).select_from(WeighSample).where(WeighSample.id == uuid.UUID(wid))
        )
        assert count == 1


async def test_concurrent_weigh_same_id_two_assets_leaves_one_record(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    other = await _cow(client, owner)
    wid = str(uuid.uuid4())
    data_a = _weigh(wid, cow)
    data_b = _weigh(wid, other)
    first, second = await asyncio.gather(
        _push(client, phone, [_op(entity="weigh_sample", record_id=wid, data=data_a, changed=list(data_a))]),
        _push(client, phone, [_op(entity="weigh_sample", record_id=wid, data=data_b, changed=list(data_b))]),
    )
    statuses = sorted([first["results"][0]["status"], second["results"][0]["status"]])
    assert statuses == ["applied", "rejected"], (first, second)
    rejected = first["results"][0] if first["results"][0]["status"] == "rejected" else second["results"][0]
    assert rejected["error"]["code"] == "asset_mismatch", rejected
    async with SessionLocal() as session:
        rows = (await session.execute(select(WeighSample).where(WeighSample.id == uuid.UUID(wid)))).scalars().all()
        assert len(rows) == 1 and str(rows[0].asset_id) in (cow, other)


async def test_hold_short_release_source_and_client_owned_fields_rejected(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow)))["status"] == "applied"

    short_source = await _send(
        client, phone, "treatment_hold", hid, {"assetId": cow, "releaseSource": "x"},
        changed=["releaseSource"],
    )
    assert short_source["status"] == "rejected" and short_source["error"]["code"] == "invalid_data", short_source
    for key, value in (
        ("releasedAt", "2034-05-01T00:00:00Z"),
        ("rev", 5),
        ("updatedAt", "2034-05-01T00:00:00Z"),
    ):
        got = await _send(
            client, phone, "treatment_hold", hid, {"assetId": cow, key: value}, changed=[key]
        )
        assert got["status"] == "rejected" and got["error"]["code"] == "invalid_data", got
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.release_source == "Product label" and row.released_at is None

    wid = str(uuid.uuid4())
    assert (await _send(client, phone, "weigh_sample", wid, _weigh(wid, cow)))["status"] == "applied"
    bad_rev = await _send(
        client, phone, "weigh_sample", wid, {"assetId": cow, "rev": 9}, changed=["rev"]
    )
    assert bad_rev["status"] == "rejected" and bad_rev["error"]["code"] == "invalid_data", bad_rev


async def test_weigh_avg_zero_allowed_only_when_computed_is_zero(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    for supplied in (None, "0.000"):
        wid = str(uuid.uuid4())
        data = _weigh(wid, cow, totalWeight="0.001", sampleCount=3)
        if supplied is None:
            data.pop("avgWeight")
        else:
            data["avgWeight"] = supplied
        result = await _send(client, phone, "weigh_sample", wid, data)
        assert result["status"] == "applied", result
        assert result["record"]["avgWeight"] == "0.000", result
    wid = str(uuid.uuid4())
    wrong = await _send(
        client, phone, "weigh_sample", wid,
        _weigh(wid, cow, totalWeight="100", sampleCount=3, avgWeight="0.000"),
    )
    assert wrong["status"] == "rejected" and wrong["error"]["code"] == "invalid_data", wrong


async def test_invalid_weigh_values_are_rejected_not_coerced(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    base = {
        "assetId": cow, "day": str(DAY), "sampleCount": 3,
        "totalWeight": "105.5", "unit": "kg", "note": None,
    }
    cases = [
        {k: v for k, v in base.items() if k != "totalWeight"},
        {**base, "totalWeight": "0"},
        {**base, "totalWeight": "-5"},
        {**base, "totalWeight": "abc"},
        {k: v for k, v in base.items() if k != "sampleCount"},
        {**base, "sampleCount": 0},
        {**base, "sampleCount": "abc"},
        {k: v for k, v in base.items() if k != "day"},
        {k: v for k, v in base.items() if k != "unit"},
        {**base, "unit": ""},
        {**base, "totalWeight": "99999999999999.999"},
        {**base, "totalWeight": "1e20"},
        {**base, "totalWeight": "0.0001"},
        {**base, "sampleCount": 2147483648},
        {**base, "sampleCount": "99999999999999999999"},
        {**base, "avgWeight": "10"},
    ]
    for extra in cases:
        wid = str(uuid.uuid4())
        result = await _send(client, phone, "weigh_sample", wid, {"id": wid, **extra})
        assert result["status"] == "rejected" and result["error"]["code"] == "invalid_data", result
        async with SessionLocal() as session:
            assert await session.get(WeighSample, uuid.UUID(wid)) is None

    wid = str(uuid.uuid4())
    computed = await _send(client, phone, "weigh_sample", wid, _weigh(wid, cow, totalWeight="100", avgWeight=None))
    assert computed["status"] == "applied", computed
    assert computed["record"]["avgWeight"] == "33.333", computed


async def test_hold_and_weigh_sync_writes_audit_entries(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    entries = []

    async def writer(session, actor, entity, record_id, action, before, after):
        entries.append((entity, record_id, action, before, after))

    hooks.audit_writers.append(writer)
    try:
        hid = str(uuid.uuid4())
        assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow)))["status"] == "applied"
        assert (await _send(
            client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-06-01"), changed=["releaseDate"]
        ))["status"] == "applied"
        wid = str(uuid.uuid4())
        assert (await _send(client, phone, "weigh_sample", wid, _weigh(wid, cow)))["status"] == "applied"
        assert (await _send(
            client, phone, "weigh_sample", wid, _weigh(wid, cow, note="second look"), changed=["note"]
        ))["status"] == "applied"
        repeat = await _send(
            client, phone, "weigh_sample", wid, _weigh(wid, cow, note="second look"), changed=["note"]
        )
        assert repeat["status"] == "applied"
    finally:
        hooks.audit_writers.remove(writer)
    hold_entries = [e for e in entries if e[0] == "treatment_hold" and e[1] == hid]
    weigh_entries = [e for e in entries if e[0] == "weigh_sample" and e[1] == wid]
    assert len(hold_entries) == 2 and all(e[2] == "upsert" for e in hold_entries)
    assert len(weigh_entries) == 2 and all(e[2] == "upsert" for e in weigh_entries)
    assert any((e[4] or {}).get("release_date") == "2034-06-01" for e in hold_entries)
    assert any((e[4] or {}).get("note") == "second look" for e in weigh_entries)


async def test_worker_visibility_and_hold_weigh_push(client, owner, worker):
    worker_phone = await _worker_device(client, owner)
    cow = await _cow(client, owner)

    owner_phone = await _device(client, owner)
    owner_hold_id = str(uuid.uuid4())
    assert (await _send(client, owner_phone, "treatment_hold", owner_hold_id, _hold(owner_hold_id, cow)))["status"] == "applied"
    owner_weigh_id = str(uuid.uuid4())
    assert (await _send(client, owner_phone, "weigh_sample", owner_weigh_id, _weigh(owner_weigh_id, cow)))["status"] == "applied"

    # Workers pull all holds and weigh rows, matching the Hub list routes.
    page = await _pull(client, worker_phone, since=0, limit=1000)
    ids = {(c["entity"], c["id"]) for c in page["changes"]}
    assert ("treatment_hold", owner_hold_id) in ids
    assert ("weigh_sample", owner_weigh_id) in ids

    hid = str(uuid.uuid4())
    created = await _send(client, worker_phone, "treatment_hold", hid, _hold(hid, cow))
    assert created["status"] == "applied", created
    wid = str(uuid.uuid4())
    created_weigh = await _send(client, worker_phone, "weigh_sample", wid, _weigh(wid, cow))
    assert created_weigh["status"] == "applied", created_weigh

    shorter = await _send(
        client, worker_phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-01"), changed=["releaseDate"]
    )
    assert shorter["status"] == "rejected" and shorter["error"]["code"] == "hold_shorter", shorter
    async with SessionLocal() as session:
        row = await session.get(TreatmentHold, uuid.UUID(hid))
        assert row.release_date == date(2034, 5, 10)

    unknown = str(uuid.uuid4())
    forbidden = await _send(client, worker_phone, "treatment_hold", str(uuid.uuid4()), _hold(str(uuid.uuid4()), unknown))
    assert forbidden["status"] == "rejected" and forbidden["error"]["code"] == "forbidden", forbidden

    release_op = _op(
        entity="treatment_hold", record_id=hid, action="release",
        data=_hold(hid, cow), changed=["releaseDate"],
    )
    release_try = (await _push(client, worker_phone, [release_op]))["results"][0]
    assert release_try["status"] == "rejected" and release_try["error"]["code"] == "forbidden", release_try


async def test_revoked_phone_is_refused_on_hold_sync(client, owner):
    phone = await _device(client, owner)
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow)))["status"] == "applied"
    r = await client.post(f"/api/pair/devices/{phone['device_id']}/revoke", headers=owner)
    assert r.status_code == 200, r.text
    second_id = str(uuid.uuid4())
    op = _op(
        entity="treatment_hold", record_id=second_id,
        data=_hold(second_id, cow), changed=list(_hold(second_id, cow)),
    )
    r = await client.post(
        "/api/sync/push", headers=phone["headers"],
        json={"device_id": phone["device_id"], "ops": [op]},
    )
    assert r.status_code == 401 and r.json()["detail"] == "device_revoked", r.text
    r = await client.get("/api/sync/pull?since=0&limit=100", headers=phone["headers"])
    assert r.status_code == 401 and r.json()["detail"] == "device_revoked", r.text


async def test_old_phone_keeps_syncing(client, owner):
    old_phone = await _device(client, owner)
    cow = await _cow(client, owner)
    # New holds exist on the Hub while an old phone only speaks the old entities.
    new_phone = await _device(client, owner)
    hid = str(uuid.uuid4())
    assert (await _send(client, new_phone, "treatment_hold", hid, _hold(hid, cow)))["status"] == "applied"
    asset = _asset_payload()
    pushed = await _push(
        client, old_phone,
        [_op(entity="asset", record_id=asset["id"], data=asset)],
    )
    assert pushed["results"][0]["status"] == "applied", pushed
    page = await _pull(client, old_phone, since=0, limit=1000)
    assert any(c["entity"] == "treatment_hold" and c["id"] == hid for c in page["changes"])
    assert any(c["entity"] == "asset" and c["id"] == asset["id"] for c in page["changes"])

async def test_weigh_push_missing_unit_rejected_not_defaulted(client, owner):
    device = await _device(client, owner, "h15 weigh unit")
    cow = await _cow(client, owner)
    wid = str(uuid.uuid4())
    bad = _weigh(wid, cow)
    bad.pop("unit")
    res = await _send(client, device, "weigh_sample", wid, bad, changed=["assetId", "day", "sampleCount", "totalWeight", "avgWeight"])
    assert res["status"] == "rejected"
    assert res["error"]["code"] == "invalid_data"
    assert "unit" in (res["error"].get("detail") or "").lower()
    async with SessionLocal() as session:
        assert await session.get(WeighSample, uuid.UUID(wid)) is None


async def test_hold_update_rejects_short_release_source_and_readonly_meta(client, owner):
    device = await _device(client, owner, "h15 hold p2")
    cow = await _cow(client, owner)
    hid = str(uuid.uuid4())
    created = await _send(client, device, "treatment_hold", hid, _hold(hid, cow))
    assert created["status"] == "applied"

    # (b) 1-char releaseSource must be refused.
    bad_source = await _send(
        client, device, "treatment_hold", hid,
        {"id": hid, "assetId": cow, "releaseSource": "x"},
        changed=["releaseSource"],
    )
    assert bad_source["status"] == "rejected"
    assert bad_source["error"]["code"] == "invalid_data"
    assert "release_source" in (bad_source["error"].get("detail") or "")

    # (c) readonly meta key (releasedAt) must not be silently applied-as-ignored.
    bad_meta = await _send(
        client, device, "treatment_hold", hid,
        {"id": hid, "assetId": cow, "releasedAt": None},
        changed=["releasedAt"],
    )
    assert bad_meta["status"] == "rejected"
    assert bad_meta["error"]["code"] == "invalid_data"
    assert "releasedAt" in (bad_meta["error"].get("detail") or "")
