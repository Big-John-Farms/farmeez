"""M4.1/B1: treatment holds, documented source/release dates, safe review."""

import uuid
from datetime import timedelta

import pytest
from sqlalchemy import delete

from app.db import SessionLocal
from app.models import Asset, Log, TreatmentHold
from app.services.scheduler import local_today


@pytest.fixture(autouse=True)
async def _clean_holds():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(TreatmentHold))
        await session.execute(delete(Log).where(Log.title.like("TH test %")))
        await session.execute(delete(Asset).where(Asset.name.like("TH test %")))
        await session.commit()


async def _animal(client, owner, name):
    r = await client.post(
        "/api/assets", headers=owner, json={"type": "animal", "name": f"TH test {name}"}
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _hold(client, owner, asset_id, **overrides):
    today = local_today()
    body = {
        "asset_id": asset_id,
        "product_name": "Oxytetracycline",
        "reason": "Mastitis treatment",
        "treated_on": str(today),
        "output_type": "milk",
        "release_date": str(today + timedelta(days=5)),
        "release_source": "Vet label batch 123",
        "note": "Dairy cow",
    }
    body.update(overrides)
    return await client.post("/api/treatment-holds", headers=owner, json=body)


async def test_treatment_hold_lifecycle_overlap_blocking_and_safe_review(client, owner, worker):
    today = local_today()
    cow = await _animal(client, owner, f"Cow {uuid.uuid4().hex[:6]}")
    other = await _animal(client, owner, f"Goat {uuid.uuid4().hex[:6]}")

    # Required documented source and valid date range are enforced.
    r = await _hold(client, owner, cow["id"], release_source="x")
    assert r.status_code == 422
    r = await _hold(client, owner, cow["id"], release_source="")
    assert r.status_code == 422
    r = await _hold(client, owner, cow["id"], treated_on=str(today), release_date=str(today - timedelta(days=1)))
    assert r.status_code == 422
    r = await _hold(client, owner, str(uuid.uuid4()))
    assert r.status_code == 404

    # Active hold with a future documented release date.
    r = await _hold(client, owner, cow["id"])
    assert r.status_code == 201, r.text
    first = r.json()
    assert first["status"] == "active" and first["blocking"] is True
    assert first["needs_review"] is False and first["days_left"] == 5
    assert first["release_source"] == "Vet label batch 123"
    assert first["asset_name"] == cow["name"] and first["asset_code"] == cow["code"]

    # Overlapping second hold with unknown release date is tracked separately.
    r = await _hold(
        client, owner, cow["id"],
        product_name="Dipyrone", output_type="meat", release_date=None, release_source="Label unknown",
    )
    assert r.status_code == 201, r.text
    second = r.json()
    assert second["status"] == "unknown" and second["blocking"] is True and second["needs_review"] is True

    active = (await client.get(f"/api/treatment-holds?asset_id={cow['id']}", headers=worker["headers"])).json()
    assert {h["id"] for h in active} == {first["id"], second["id"]}

    # Worker can read holds but cannot create or release them.
    r = await _hold(client, worker["headers"], cow["id"])
    assert r.status_code == 403
    r = await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=worker["headers"],
        json={"review_note": "worker trying to release"},
    )
    assert r.status_code == 403

    # C1/B2.1: a sale, slaughter or harvest record made during a hold is KEPT and
    # flagged (never rejected), and the sale form still refuses a sale. Unrelated
    # activity on the held animal is unchanged.
    for log_type in ("sale", "slaughter", "harvest"):
        r = await client.post(
            "/api/logs", headers=owner,
            json={"type": log_type, "title": f"TH test blocked {log_type}", "asset_ids": [cow["id"]]},
        )
        assert r.status_code == 201, (log_type, r.text)
        review = r.json()["details"]["hold_review"]
        assert review["recorded_during_hold"] is True
        assert "Oxytetracycline" in review["products"]
    r = await client.post(
        "/api/logs", headers=owner,
        json={"type": "feeding", "title": "TH test feeding", "asset_ids": [cow["id"]]},
    )
    assert r.status_code == 201, r.text
    r = await client.post(
        "/api/logs", headers=owner,
        json={"type": "sale", "title": "TH test other sale", "asset_ids": [other["id"]]},
    )
    assert r.status_code == 201, r.text

    # Updating an active hold validates dates and can set/clear release_date.
    r = await client.patch(
        f"/api/treatment-holds/{second['id']}", headers=owner, json={"note": "Updated label check"}
    )
    assert r.status_code == 200 and r.json()["note"] == "Updated label check"
    r = await client.patch(
        f"/api/treatment-holds/{second['id']}", headers=owner,
        json={"release_date": str(today - timedelta(days=2))},
    )
    assert r.status_code == 422
    r = await client.patch(
        f"/api/treatment-holds/{second['id']}", headers=owner,
        json={"release_date": str(today + timedelta(days=2))},
    )
    assert r.status_code == 200 and r.json()["status"] == "active" and r.json()["days_left"] == 2
    r = await client.patch(
        f"/api/treatment-holds/{second['id']}", headers=owner, json={"release_date": None}
    )
    assert r.status_code == 200 and r.json()["status"] == "unknown"

    # Early release needs explicit override_early and a review note.
    r = await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=owner,
        json={"review_note": "Trying early release"},
    )
    assert r.status_code == 422
    assert "has not been reached" in r.json()["detail"]
    r = await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=owner,
        json={"review_note": "ok"},
    )
    assert r.status_code == 422  # review note too short
    r = await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=owner,
        json={"review_note": "Owner checked milk discard plan with vet", "override_early": True},
    )
    assert r.status_code == 200, r.text
    released = r.json()
    assert released["status"] == "released" and released["blocking"] is False
    assert released["released_by"] is not None and released["release_review_note"]
    # The same release sent again (a retry) returns the released hold.
    retry = await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=owner,
        json={"review_note": "Owner checked milk discard plan with vet", "override_early": True},
    )
    assert retry.status_code == 200 and retry.json()["status"] == "released"
    # A different release note is refused.
    assert (await client.patch(f"/api/treatment-holds/{first['id']}", headers=owner, json={"note": "x"})).status_code == 422
    assert (await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=owner,
        json={"review_note": "again please"},
    )).status_code == 422

    # The unknown-date hold still blocks a sale and still flags a kept record
    # until explicit safe review releases it.
    r = await client.post(
        "/api/logs", headers=owner,
        json={"type": "sale", "title": "TH test still blocked", "asset_ids": [cow["id"]]},
    )
    assert r.status_code == 201, r.text
    assert r.json()["details"]["hold_review"]["recorded_during_hold"] is True
    r = await client.post(
        f"/api/treatment-holds/{second['id']}/release", headers=owner,
        json={"review_note": "Vet confirmed no withdrawal required"},
    )
    assert r.status_code == 200 and r.json()["status"] == "released"
    r = await client.post(
        "/api/logs", headers=owner,
        json={"type": "sale", "title": "TH test allowed sale", "asset_ids": [cow["id"]]},
    )
    assert r.status_code == 201, r.text

    # History includes released holds; active_only hides them.
    history = (await client.get(f"/api/treatment-holds?asset_id={cow['id']}&active_only=false", headers=owner)).json()
    assert {h["id"] for h in history} == {first["id"], second["id"]}
    assert (await client.get("/api/treatment-holds?active_only=true", headers=owner)).json() == []

    # A hold whose release date is today is still blocking until safe review.
    r = await _hold(client, owner, cow["id"], release_date=str(today), product_name="Third product")
    assert r.status_code == 201
    third = r.json()
    assert third["status"] == "due_review" and third["blocking"] is True and third["needs_review"] is True
    assert third["days_left"] == 0
    r = await client.post(
        f"/api/treatment-holds/{third['id']}/release", headers=owner,
        json={"review_note": "Release date reached; reviewed label"},
    )
    assert r.status_code == 200 and r.json()["status"] == "released"
