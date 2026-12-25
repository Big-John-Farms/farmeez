"""treatment holds, documented source/release dates, safe review."""

import uuid
from datetime import UTC, date, datetime, time, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

import pytest
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import Asset, CashEntry, Log, Sale, TreatmentHold
from app.services.farm_day import farm_day
from app.services.scheduler import local_today
from app.services.treatment_holds import hold_state

TZ = ZoneInfo("Asia/Bangkok")


@pytest.fixture(autouse=True)
async def _clean_holds():
    yield
    async with SessionLocal() as session:
        log_ids = list((await session.execute(select(Log.id).where(Log.title.like("TH test %")))).scalars())
        asset_ids = list((await session.execute(select(Asset.id).where(Asset.name.like("TH test %")))).scalars())
        if log_ids:
            await session.execute(delete(Sale).where(Sale.log_id.in_(log_ids)))
            await session.execute(delete(CashEntry).where(CashEntry.log_id.in_(log_ids)))
        if asset_ids:
            await session.execute(delete(Sale).where(Sale.asset_id.in_(asset_ids)))
            await session.execute(delete(CashEntry).where(CashEntry.asset_id.in_(asset_ids)))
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

    # a sale, slaughter or harvest record made during a hold is KEPT and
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
        f"/api/treatment-holds/{second['id']}", headers=owner,
        json={"release_date": None, "release_change_reason": "Label date no longer readable"},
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
        json={
            "review_note": "Owner checked milk discard plan with vet", "override_early": True,
            "reason": "vet", "said_by": "Dr. Somchai, vet",
        },
    )
    assert r.status_code == 200, r.text
    released = r.json()
    assert released["status"] == "released" and released["blocking"] is False
    assert released["released_by"] is not None and released["release_review_note"]
    assert "Reason: vet said it is safe" in released["release_review_note"]
    assert "Said by: Dr. Somchai, vet" in released["release_review_note"]
    # The same release sent again (a retry) returns the released hold.
    retry = await client.post(
        f"/api/treatment-holds/{first['id']}/release", headers=owner,
        json={
            "review_note": "Owner checked milk discard plan with vet", "override_early": True,
            "reason": "vet", "said_by": "Dr. Somchai, vet",
        },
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
        json={
            "review_note": "Vet confirmed no withdrawal required",
            "reason": "vet", "said_by": "Dr. Somchai, vet",
        },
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
    active = (await client.get(f"/api/treatment-holds?asset_id={cow['id']}&active_only=true", headers=owner)).json()
    assert active == []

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


def _bangkok_day(day: date, hour: int, minute: int) -> date:
    """The farm day seen at a Bangkok wall-clock time (23:59 still today, 00:01 next)."""
    return farm_day(datetime.combine(day, time(hour, minute), TZ).astimezone(UTC))


def test_hold_state_four_states_at_2359_and_0001_bangkok():
    day = date(2026, 12, 22)
    late, early = _bangkok_day(day, 23, 59), _bangkok_day(day + timedelta(days=1), 0, 1)
    assert late == day and early == day + timedelta(days=1), "23:59 is today, 00:01 is the next farm day"

    released = TreatmentHold(release_date=day - timedelta(days=3), released_at=datetime.now(UTC))
    unknown = TreatmentHold(release_date=None)
    active = TreatmentHold(release_date=day + timedelta(days=2))
    due = TreatmentHold(release_date=day - timedelta(days=3))
    due_today = TreatmentHold(release_date=day)

    # All four states, both sides of midnight.
    for today in (late, early):
        r = hold_state(released, today)
        assert (r["status"], r["blocking"], r["days_left"], r["days_over"]) == ("released", False, None, None)
        u = hold_state(unknown, today)
        assert (u["status"], u["blocking"], u["days_left"], u["days_over"]) == ("unknown", True, None, None)

    a = hold_state(active, late)
    assert (a["status"], a["days_left"], a["days_over"]) == ("active", 2, 0)
    a = hold_state(active, early)  # one farm day later
    assert (a["status"], a["days_left"], a["days_over"]) == ("active", 1, 0)

    d = hold_state(due, late)
    assert (d["status"], d["days_left"], d["days_over"]) == ("due_review", 0, 3)
    d = hold_state(due, early)  # a day further past the date, never "0 days left" only
    assert (d["status"], d["days_left"], d["days_over"]) == ("due_review", 0, 4)

    assert hold_state(due_today, late)["days_over"] == 0
    assert hold_state(due_today, early)["days_over"] == 1


async def test_overdue_hold_reports_days_over_and_keeps_days_left(client, owner):
    today = local_today()
    cow = await _animal(client, owner, f"Overdue {uuid.uuid4().hex[:6]}")
    r = await _hold(
        client, owner, cow["id"],
        treated_on=str(today - timedelta(days=10)), release_date=str(today - timedelta(days=3)),
    )
    assert r.status_code == 201, r.text
    overdue = r.json()
    assert overdue["status"] == "due_review"
    assert overdue["days_over"] == 3 and overdue["days_left"] == 0
    r = await _hold(client, owner, cow["id"], release_date=str(today + timedelta(days=2)), product_name="Other")
    assert r.json()["days_over"] == 0 and r.json()["days_left"] == 2


async def test_missing_item_shows_item_removed_with_code(client, owner):
    cow = await _animal(client, owner, f"Gone {uuid.uuid4().hex[:6]}")
    r = await _hold(client, owner, cow["id"])
    assert r.status_code == 201
    async with SessionLocal() as session:
        asset = await session.get(Asset, uuid.UUID(cow["id"]))
        asset.deleted_at = datetime.now(UTC)
        await session.commit()
    rows = (await client.get("/api/treatment-holds?active_only=false", headers=owner)).json()
    row = next(h for h in rows if h["id"] == r.json()["id"])
    assert row["asset_removed"] is True
    assert row["asset_name"] == f"Item removed ({cow['code']})"
    assert row["asset_name"].strip() != ""


async def test_early_or_undated_release_needs_a_reason_and_who_said_so(client, owner):
    today = local_today()
    cow = await _animal(client, owner, f"Review {uuid.uuid4().hex[:6]}")
    early = (await _hold(client, owner, cow["id"], release_date=str(today + timedelta(days=5)))).json()
    url = f"/api/treatment-holds/{early['id']}/release"

    # Early: the override alone is not enough any more.
    r = await client.post(url, headers=owner, json={"review_note": "Checked the label twice", "override_early": True})
    assert r.status_code == 422 and "reason" in r.json()["detail"]
    r = await client.post(url, headers=owner, json={
        "review_note": "Checked the label twice", "override_early": True, "reason": "vet",
    })
    assert r.status_code == 422 and "who said so" in r.json()["detail"]
    r = await client.post(url, headers=owner, json={
        "review_note": "Checked the label twice", "override_early": True,
        "reason": "made-up", "said_by": "Somebody",
    })
    assert r.status_code == 422 and "reason must be one of" in r.json()["detail"]
    r = await client.post(url, headers=owner, json={
        "review_note": "Checked the label twice", "override_early": True,
        "reason": "vet", "said_by": "Dr. Somchai, vet",
    })
    assert r.status_code == 200, r.text

    # Unknown date: a reason and who said so are needed too.
    undated = (await _hold(client, owner, cow["id"], release_date=None, product_name="Dipyrone")).json()
    url = f"/api/treatment-holds/{undated['id']}/release"
    r = await client.post(url, headers=owner, json={"review_note": "Vet says no waiting time"})
    assert r.status_code == 422 and "unknown date" in r.json()["detail"]
    r = await client.post(url, headers=owner, json={
        "review_note": "Vet says no waiting time", "reason": "vet", "said_by": "Dr. Somchai, vet",
    })
    assert r.status_code == 200, r.text

    # A normal release (the date is here) stays one note, no reason needed.
    normal = (await _hold(client, owner, cow["id"], release_date=str(today), product_name="Third")).json()
    r = await client.post(
        f"/api/treatment-holds/{normal['id']}/release", headers=owner,
        json={"review_note": "Release date reached; reviewed label"},
    )
    assert r.status_code == 200, r.text
    assert "Reason:" not in r.json()["release_review_note"]


async def _sale_log(client, owner, asset_ids, amount="125"):
    r = await client.post(
        "/api/logs", headers=owner,
        json={
            "type": "sale", "title": f"TH test sale {uuid.uuid4().hex[:5]}",
            "asset_ids": asset_ids,
            "details": {"amount_thb": amount, "buyer": "Buyer", "cash_category": "crop_sales"},
        },
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _cash_for_log(log_id):
    async with SessionLocal() as session:
        return list(
            (await session.execute(select(CashEntry).where(CashEntry.log_id == uuid.UUID(log_id)))).scalars()
        )


async def _sale_for_log(log_id):
    async with SessionLocal() as session:
        return (
            await session.execute(select(Sale).where(Sale.log_id == uuid.UUID(log_id)))
        ).scalar_one_or_none()


async def test_held_sale_log_never_posts_cash_or_converts(client, owner):
    from app.services import money as money_svc

    today = local_today()
    cow = await _animal(client, owner, f"Held sale {uuid.uuid4().hex[:5]}")
    hold = (await _hold(client, owner, cow["id"], output_type="meat")).json()
    log = await _sale_log(client, owner, [cow["id"]])
    assert log["details"]["hold_review"]["recorded_during_hold"] is True

    # Direct posting is refused; the reconcile job and conversion skip it too.
    r = await client.post(f"/api/cash/from-log/{log['id']}", headers=owner)
    assert r.status_code == 409 and "treatment hold" in r.json()["detail"]
    async with SessionLocal() as session:
        await money_svc.reconcile_cash(session)
        await money_svc.reconcile_cash(session)
    assert await _cash_for_log(log["id"]) == []
    for dry in (True, False):
        path = "/api/sales/convert-old" + ("" if dry else "?dry_run=false")
        result = (await client.post(path, headers=owner)).json()
        row = next(x for x in result["rows"] if x["log_id"] == log["id"])
        assert row["action"] == "skipped: treatment hold", row
    assert await _sale_for_log(log["id"]) is None

    # Releasing the hold does not release the record made during it.
    r = await client.post(
        f"/api/treatment-holds/{hold['id']}/release", headers=owner,
        json={"review_note": "Vet confirmed the withdrawal is over", "override_early": True,
              "reason": "vet", "said_by": "Test vet"},
    )
    assert r.status_code == 200, r.text
    r = await client.post(f"/api/cash/from-log/{log['id']}", headers=owner)
    assert r.status_code == 409 and "hold" in r.json()["detail"]
    async with SessionLocal() as session:
        await money_svc.reconcile_cash(session)
    assert await _cash_for_log(log["id"]) == []
    result = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    row = next(x for x in result["rows"] if x["log_id"] == log["id"])
    assert row["action"] == "skipped: treatment hold", row
    assert await _sale_for_log(log["id"]) is None

    # A sale recorded after the release is normal: cash posts and conversion links.
    later = await _sale_log(client, owner, [cow["id"]], amount="50")
    assert "hold_review" not in (later["details"] or {})
    r = await client.post(f"/api/cash/from-log/{later['id']}", headers=owner)
    assert r.status_code == 200, r.text
    assert Decimal(str(r.json()["amount"])) == Decimal("50")
    result = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    row = next(x for x in result["rows"] if x["log_id"] == later["id"])
    assert row["action"] == "linked", row
    assert await _sale_for_log(later["id"]) is not None


async def test_hold_entered_later_blocks_an_old_sale_log_on_any_linked_item(client, owner):
    from app.services import money as money_svc

    today = local_today()
    first = await _animal(client, owner, f"Linked first {uuid.uuid4().hex[:5]}")
    second = await _animal(client, owner, f"Linked second {uuid.uuid4().hex[:5]}")
    log = await _sale_log(client, owner, [first["id"], second["id"]], amount="200")
    assert "hold_review" not in (log["details"] or {})
    r = await _hold(
        client, owner, second["id"], output_type="meat",
        treated_on=str(today - timedelta(days=1)), release_date=str(today + timedelta(days=5)),
    )
    assert r.status_code == 201, r.text
    r = await client.post(f"/api/cash/from-log/{log['id']}", headers=owner)
    assert r.status_code == 409 and "treatment hold" in r.json()["detail"]
    async with SessionLocal() as session:
        await money_svc.reconcile_cash(session)
    assert await _cash_for_log(log["id"]) == []
    result = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    row = next(x for x in result["rows"] if x["log_id"] == log["id"])
    assert row["action"] == "skipped: treatment hold", row
    assert await _sale_for_log(log["id"]) is None


async def test_released_hold_still_blocks_direct_sale_dated_inside_hold(client, owner):
    today = local_today()
    cow = await _animal(client, owner, f"Held direct {uuid.uuid4().hex[:5]}")
    r = await _hold(
        client, owner, cow["id"], output_type="meat",
        treated_on=str(today - timedelta(days=3)), release_date=str(today),
    )
    assert r.status_code == 201, r.text
    hold = r.json()
    r = await client.post(
        f"/api/treatment-holds/{hold['id']}/release", headers=owner,
        json={"review_note": "Vet says the meat withdrawal is over"},
    )
    assert r.status_code == 200, r.text
    inside = await client.post(
        "/api/sales", headers=owner,
        json={
            "asset_id": cow["id"], "customer": "Buyer", "day": str(today - timedelta(days=1)),
            "quantity": "1", "unit_price": "130", "cash_category": "animal_sales",
        },
    )
    assert inside.status_code == 409 and "treatment hold" in inside.json()["detail"], inside.text
    after = await client.post(
        "/api/sales", headers=owner,
        json={
            "asset_id": cow["id"], "customer": "Buyer", "day": str(today + timedelta(days=1)),
            "quantity": "1", "unit_price": "130", "cash_category": "animal_sales",
        },
    )
    assert after.status_code == 201, after.text
