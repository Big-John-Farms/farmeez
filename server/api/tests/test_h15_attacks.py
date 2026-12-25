"""Holds and weighing sent by a phone: hard cases. All must pass with no extension installed."""

import uuid

from sqlalchemy import select

from app.db import SessionLocal
from app.models import TreatmentHold, WeighSample
from tests.test_sync_api import _device, _op, _pull, _push


async def _cow(client, owner) -> str:
    r = await client.post("/api/assets", headers=owner, json={"type": "animal", "name": f"H15A {uuid.uuid4().hex[:6]}"})
    assert r.status_code == 201, r.text
    return r.json()["id"]


def _hold(hid, asset, release="2034-05-10", **extra):
    return {"id": hid, "assetId": asset, "productName": "Oxytetracycline", "reason": "Wound", "treatedOn": "2034-05-01",
            "outputType": "meat", "releaseDate": release, "releaseSource": "Product label", "note": None, **extra}


async def _send(client, phone, entity, rid, data):
    return (await _push(client, phone, [_op(entity=entity, record_id=rid, data=data, changed=list(data))]))["results"][0]


async def test_a_phone_can_send_a_hold_to_a_hub_without_extensions(client, owner):
    phone, cow, hid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    assert (await _send(client, phone, "treatment_hold", hid, _hold(hid, cow)))["status"] == "applied"


async def test_a_phone_can_send_a_weighing_to_a_hub_without_extensions(client, owner):
    phone, cow, wid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    data = {"id": wid, "assetId": cow, "day": "2034-05-01", "sampleCount": 5, "totalWeight": "25", "unit": "kg"}
    assert (await _send(client, phone, "weigh_sample", wid, data))["status"] == "applied"
    async with SessionLocal() as s:
        row = await s.get(WeighSample, uuid.UUID(wid))
    assert float(row.avg_weight) == 5.0  # the Hub works the average out; it never trusts or zeroes it


async def test_a_phone_date_never_replaces_an_unknown_date(client, owner):
    """Unknown means blocked until a person decides. A phone date would end the block by itself."""
    phone, cow, hid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, None))
    await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-05-02"))
    async with SessionLocal() as s:
        row = await s.get(TreatmentHold, uuid.UUID(hid))
    assert row is not None and row.release_date is None


async def test_a_hold_id_cannot_move_to_another_animal(client, owner):
    phone, hid = await _device(client, owner), str(uuid.uuid4())
    one, two = await _cow(client, owner), await _cow(client, owner)
    await _send(client, phone, "treatment_hold", hid, _hold(hid, one))
    got = await _send(client, phone, "treatment_hold", hid, _hold(hid, two, "2034-06-10"))
    assert got["status"] == "rejected", "the other animal is silently left without a hold"


async def test_a_deleted_hold_is_not_changed_by_a_phone(client, owner):
    from datetime import UTC, datetime
    phone, cow, hid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    await _send(client, phone, "treatment_hold", hid, _hold(hid, cow))
    async with SessionLocal() as s:
        row = await s.get(TreatmentHold, uuid.UUID(hid))
        row.deleted_at = datetime.now(UTC)
        await s.commit()
    got = await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-06-10"))
    assert got["status"] == "rejected"


async def test_a_release_before_the_treatment_is_refused_like_on_the_hub(client, owner):
    phone, cow, hid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    got = await _send(client, phone, "treatment_hold", hid, _hold(hid, cow, "2034-04-01"))
    assert got["status"] == "rejected" and got["error"]["code"] == "invalid_data", got


async def test_a_weighing_without_a_count_or_weight_is_refused_not_invented(client, owner):
    phone, cow, wid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    got = await _send(client, phone, "weigh_sample", wid, {"id": wid, "assetId": cow, "day": "2034-05-01", "totalWeight": "25"})
    assert got["status"] == "rejected"
    async with SessionLocal() as s:
        assert (await s.execute(select(WeighSample).where(WeighSample.id == uuid.UUID(wid)))).first() is None


async def test_a_hold_reaches_the_other_phone(client, owner):
    phone, cow, hid = await _device(client, owner), await _cow(client, owner), str(uuid.uuid4())
    await _send(client, phone, "treatment_hold", hid, _hold(hid, cow))
    page = await _pull(client, phone, since=0, limit=1000)
    assert any(c["entity"] == "treatment_hold" and c["id"] == hid for c in page["changes"])
