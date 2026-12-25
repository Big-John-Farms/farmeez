"""shortening or clearing a treatment hold release date needs a reason.

The old date, the new date and the reason stay in the audit line. Making a hold
longer needs no reason. A phone sync push never shortens a hold; it is
refused without losing the other pushed items.
"""

import uuid
from datetime import date, timedelta

import pytest
from sqlalchemy import delete

from app.db import SessionLocal
from app.extensions import hooks
from app.models import Asset, TreatmentHold
from app.services.scheduler import local_today
from tests.test_sync_api import _device, _op, _push


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(TreatmentHold).where(TreatmentHold.product_name.like("K5 %")))
        await session.execute(delete(Asset).where(Asset.name.like("K5 %")))
        await session.commit()


async def _animal(client, owner):
    r = await client.post(
        "/api/assets", headers=owner,
        json={"type": "animal", "name": f"K5 Cow {uuid.uuid4().hex[:6]}"},
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _hold(client, owner, asset_id, **overrides):
    today = local_today()
    body = {
        "asset_id": asset_id,
        "product_name": "K5 Oxytetracycline",
        "reason": "Wound",
        "treated_on": str(today),
        "output_type": "meat",
        "release_date": str(today + timedelta(days=5)),
        "release_source": "Vet label batch 123",
        "note": "Dairy cow",
    }
    body.update(overrides)
    return await client.post("/api/treatment-holds", headers=owner, json=body)


async def test_shorter_without_reason_refused_and_with_reason_audited(client, owner):
    cow = await _animal(client, owner)
    today = local_today()
    old_date = str(today + timedelta(days=5))
    new_date = str(today + timedelta(days=3))
    created = await _hold(client, owner, cow["id"], release_date=old_date)
    assert created.status_code == 201, created.text
    hold = created.json()
    url = f"/api/treatment-holds/{hold['id']}"

    r = await client.patch(url, headers=owner, json={"release_date": new_date})
    assert r.status_code == 422 and "reason" in r.json()["detail"]
    r = await client.patch(url, headers=owner, json={"release_date": new_date, "release_change_reason": "   "})
    assert r.status_code == 422

    entries = []

    async def writer(session, actor, entity, record_id, action, before, after):
        entries.append((entity, record_id, action, before, after))

    hooks.audit_writers.append(writer)
    try:
        reason = "Vet label says 3 days"
        r = await client.patch(
            url, headers=owner,
            json={"release_date": new_date, "release_change_reason": reason},
        )
        assert r.status_code == 200, r.text
        assert r.json()["release_date"] == new_date
    finally:
        hooks.audit_writers.remove(writer)
    assert entries, "the shorter hold must write an audit line"
    entity, record_id, action, before, after = entries[-1]
    assert (entity, record_id, action) == ("treatment_hold", hold["id"], "update")
    assert before["release_date"] == old_date
    assert after["release_date"] == new_date
    assert after["release_change"] == {
        "old_release_date": old_date,
        "new_release_date": new_date,
        "reason": reason,
    }

    # Clearing the release date early also needs a reason.
    r = await client.patch(url, headers=owner, json={"release_date": None})
    assert r.status_code == 422 and "reason" in r.json()["detail"]
    r = await client.patch(
        url, headers=owner,
        json={"release_date": None, "release_change_reason": "Label date no longer readable"},
    )
    assert r.status_code == 200 and r.json()["status"] == "unknown"


async def test_longer_without_reason_ok(client, owner):
    cow = await _animal(client, owner)
    today = local_today()
    old_date = str(today + timedelta(days=5))
    new_date = str(today + timedelta(days=8))
    created = await _hold(client, owner, cow["id"], release_date=old_date)
    assert created.status_code == 201, created.text
    hold = created.json()

    r = await client.patch(
        f"/api/treatment-holds/{hold['id']}", headers=owner, json={"release_date": new_date}
    )
    assert r.status_code == 200, r.text
    assert r.json()["release_date"] == new_date
    assert r.json()["days_left"] == 8


async def test_a_phone_never_shortens_a_hold_and_other_items_still_apply(client, owner):
    cow = await _animal(client, owner)
    hid = str(uuid.uuid4())
    created = await _hold(
        client, owner, cow["id"],
        id=hid, product_name="K5 Sync Hold",
        treated_on="2034-05-01", release_date="2034-05-10",
    )
    assert created.status_code == 201, created.text
    phone = await _device(client, owner, "K5 phone")

    other_id = str(uuid.uuid4())
    other_data = {
        "id": other_id,
        "assetId": cow["id"],
        "productName": "K5 Sync Other",
        "reason": "Wound",
        "treatedOn": "2034-05-01",
        "outputType": "meat",
        "releaseDate": "2034-06-01",
        "releaseSource": "Product label",
        "note": None,
    }
    short_op = _op(
        entity="treatment_hold", record_id=hid,
        data={"id": hid, "assetId": cow["id"], "releaseDate": "2034-05-03"},
        changed=["releaseDate"],
    )
    other_op = _op(
        entity="treatment_hold", record_id=other_id,
        data=other_data, changed=list(other_data),
    )
    result = await _push(client, phone, [short_op, other_op])
    first, second = result["results"]
    assert first["status"] == "rejected" and first["error"]["code"] == "hold_shorter", first
    assert second["status"] == "applied", second

    async with SessionLocal() as session:
        original = await session.get(TreatmentHold, uuid.UUID(hid))
        assert original.release_date == date(2034, 5, 10)
        other = await session.get(TreatmentHold, uuid.UUID(other_id))
        assert other is not None and other.release_date == date(2034, 6, 1)

    # A note is not a reason: only the Hub can shorten a hold.
    with_reason = _op(
        entity="treatment_hold", record_id=hid,
        data={
            "id": hid, "assetId": cow["id"],
            "releaseDate": "2034-05-03", "note": "Vet label gives 3 days",
        },
        changed=["releaseDate", "note"],
    )
    applied = (await _push(client, phone, [with_reason]))["results"][0]
    assert applied["status"] == "rejected" and applied["error"]["code"] == "hold_shorter", applied
    async with SessionLocal() as session:
        original = await session.get(TreatmentHold, uuid.UUID(hid))
        assert original.release_date == date(2034, 5, 10)
