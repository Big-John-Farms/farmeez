"""Acceptance tests for the 25 Dec gate review.

Each test states one farm rule and fails until the rule holds on every route.
"""

import uuid
from datetime import UTC, datetime, timedelta
from decimal import Decimal

import pytest
from sqlalchemy import select

from app.db import SessionLocal
from app.models import Asset, CashEntry, Log
from app.services.farm_day import farm_today
from app.services.money import reconcile_cash

from .test_h15_hold_weigh_sync import _worker_device
from .test_sync_api import _activity_payload, _asset_payload, _device, _op, _push


async def _animal(client, owner) -> str:
    r = await client.post(
        "/api/assets", headers=owner, json={"type": "animal", "name": f"Zgate cow {uuid.uuid4().hex[:6]}"}
    )
    assert r.status_code == 201, r.text
    return r.json()["id"]


async def _hold(client, owner, asset_id: str, treated_days_ago: int, release_days_ago: int) -> str:
    today = farm_today()
    r = await client.post(
        "/api/treatment-holds",
        headers=owner,
        json={
            "asset_id": asset_id,
            "product_name": "Label product",
            "reason": "Wound",
            "treated_on": str(today - timedelta(days=treated_days_ago)),
            "release_date": str(today - timedelta(days=release_days_ago)),
            "output_type": "meat",
            "release_source": "Label",
        },
    )
    assert r.status_code == 201, r.text
    return r.json()["id"]


async def _release(client, owner, hold_id: str) -> None:
    r = await client.post(
        f"/api/treatment-holds/{hold_id}/release", headers=owner, json={"review_note": "Label days are over"}
    )
    assert r.status_code == 200, r.text


async def _hub_sale(client, headers, asset_id: str, price: str = "100", day=None):
    return await client.post(
        "/api/sales",
        headers=headers,
        json={
            "id": str(uuid.uuid4()),
            "asset_id": asset_id,
            "customer": "Walk-in",
            "day": str(day or farm_today()),
            "quantity": "1",
            "unit_price": price,
        },
    )


def _phone_log(asset_id: str, kind: str, amount: str | None, **extra) -> dict:
    data = _activity_payload(asset_id, activityType=kind, **extra)
    details = {}
    if amount is not None:
        details = {"amount_thb": amount, "cash_direction": "in" if kind != "PURCHASE" else "out"}
    data["details"] = details
    data["startedAt"] = data["finishedAt"] = int((datetime.now(UTC) - timedelta(minutes=1)).timestamp() * 1000)
    return data


async def _phone_record(client, phone, data: dict) -> dict:
    out = await _push(client, phone, [_op(entity="log", record_id=data["id"], data=data)])
    return out["results"][0]


async def _live_cash(*log_ids, asset_id=None) -> list[Decimal]:
    async with SessionLocal() as session:
        await reconcile_cash(session)
    async with SessionLocal() as session:
        stmt = select(CashEntry).where(CashEntry.deleted_at.is_(None))
        if asset_id is not None:
            stmt = stmt.where(CashEntry.asset_id == uuid.UUID(asset_id))
        else:
            stmt = stmt.where(CashEntry.log_id.in_([uuid.UUID(i) for i in log_ids]))
        return [Decimal(str(e.amount)) for e in (await session.execute(stmt)).scalars()]


# a released animal can be sold the same day.
@pytest.mark.parametrize("release_days_ago", [0, 10])
async def test_released_today_can_be_sold_today(client, owner, release_days_ago):
    cow = await _animal(client, owner)
    hold = await _hold(client, owner, cow, 20, release_days_ago)
    assert (await _hub_sale(client, owner, cow)).status_code == 409
    await _release(client, owner, hold)
    yesterday = await _hub_sale(client, owner, cow, day=farm_today() - timedelta(days=1))
    assert yesterday.status_code == 409, yesterday.text
    today = await _hub_sale(client, owner, cow)
    assert today.status_code == 201, today.text


# one animal, one sale, one cash entry, whatever the order.
async def test_phone_sale_then_hub_sale_counts_once(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    data = _phone_log(cow, "SALE", "125")
    assert (await _phone_record(client, phone, data))["status"] == "applied"
    sold = _asset_payload(cow, status="SOLD", isArchived=True)
    await _push(client, phone, [_op(record_id=cow, data=sold, changed=["status", "isArchived"])])
    await _hub_sale(client, owner, cow)
    assert await _live_cash(asset_id=cow) == [Decimal("125.00")]


async def test_hub_sale_then_late_phone_sale_counts_once(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    assert (await _hub_sale(client, owner, cow)).status_code == 201
    late = await _phone_record(client, phone, _phone_log(cow, "SALE", "125"))
    assert late["status"] == "applied", late  # the record is kept, only its money waits
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]


async def test_two_phones_sell_the_same_animal_once(client, owner):
    one, two = await _device(client, owner), await _device(client, owner)
    cow = await _animal(client, owner)
    for phone in (one, two):
        assert (await _phone_record(client, phone, _phone_log(cow, "SALE", "125")))["status"] == "applied"
    assert await _live_cash(asset_id=cow) == [Decimal("125.00")]


async def test_status_sync_does_not_undo_a_sale(client, owner):
    phone = await _worker_device(client, owner)
    cow = await _animal(client, owner)
    assert (await _hub_sale(client, owner, cow)).status_code == 201
    healthy = _asset_payload(cow, status="HEALTHY", isArchived=False)
    await _push(client, phone, [_op(record_id=cow, data=healthy, changed=["status"])])
    async with SessionLocal() as session:
        asset = await session.get(Asset, uuid.UUID(cow))
        assert asset.status == "sold"


# held slaughter and harvest money waits like held sale money does.
@pytest.mark.parametrize("kind", ["SALE", "BUTCHER", "HARVEST"])
async def test_held_record_posts_no_money(client, owner, kind):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    await _hold(client, owner, cow, 1, -10)
    data = _phone_log(cow, kind, "300")
    result = await _phone_record(client, phone, data)
    assert result["status"] == "applied", result
    assert await _live_cash(data["id"]) == []


# a helper's record is kept but does not change the farm's cash by itself.
async def test_worker_phone_sale_waits_for_the_owner(client, owner):
    phone = await _worker_device(client, owner)
    cow = await _animal(client, owner)
    data = _phone_log(cow, "SALE", "4321")
    assert (await _phone_record(client, phone, data))["status"] == "applied"
    assert await _live_cash(data["id"]) == []


async def test_worker_web_record_waits_for_the_owner(client, owner, worker):
    r = await client.post(
        "/api/logs",
        headers=worker["headers"],
        json={"type": "sale", "title": "Sold eggs", "details": {"amount_thb": 5000, "cash_direction": "in"}},
    )
    assert r.status_code == 201, r.text
    assert await _live_cash(r.json()["id"]) == []


# and: corrections never leave two amounts.
async def test_two_phones_correct_one_purchase(client, owner):
    one, two = await _device(client, owner), await _device(client, owner)
    item = await _animal(client, owner)
    first = _phone_log(item, "PURCHASE", "900")
    await _phone_record(client, one, first)
    ids = [first["id"]]
    for phone, amount in ((one, "950"), (two, "970")):
        fix = _phone_log(item, "PURCHASE", amount, supersedesActivityId=first["id"])
        assert (await _phone_record(client, phone, fix))["status"] == "applied"
        ids.append(fix["id"])
    async with SessionLocal() as session:
        linked = await session.scalar(select(Log.supersedes_id).where(Log.id == uuid.UUID(ids[1])))
        assert str(linked) == first["id"]
    assert len(await _live_cash(*ids)) == 1


async def test_owner_edited_cash_and_a_phone_correction_do_not_add_up(client, owner):
    phone = await _device(client, owner)
    item = await _animal(client, owner)
    first = _phone_log(item, "PURCHASE", "100")
    await _phone_record(client, phone, first)
    assert await _live_cash(first["id"]) == [Decimal("100.00")]
    async with SessionLocal() as session:
        entry = (
            await session.execute(select(CashEntry).where(CashEntry.log_id == uuid.UUID(first["id"])))
        ).scalar_one()
        entry.amount, entry.edited = Decimal("110"), True
        await session.commit()
    fix = _phone_log(item, "PURCHASE", "120", supersedesActivityId=first["id"])
    assert (await _phone_record(client, phone, fix))["status"] == "applied"
    assert await _live_cash(first["id"], fix["id"]) == [Decimal("110.00")]


# The owner's decision.
async def _decide(client, owner, log_id: str, action: str):
    return await client.post(f"/api/reviews/{log_id}/{action}", headers=owner)


async def _waiting(client, owner) -> dict[str, dict]:
    r = await client.get("/api/reviews", headers=owner)
    assert r.status_code == 200, r.text
    return {row["log_id"]: row for row in r.json()}


async def _status(asset_id: str) -> str:
    async with SessionLocal() as session:
        return (await session.get(Asset, uuid.UUID(asset_id))).status


async def test_approving_a_helper_sale_books_it_once_and_ends_the_animal(client, owner, worker):
    phone = await _worker_device(client, owner)
    cow = await _animal(client, owner)
    data = _phone_log(cow, "SALE", "4321")
    await _phone_record(client, phone, data)
    row = (await _waiting(client, owner))[data["id"]]
    assert (row["reason"], row["amount"], row["direction"]) == ("helper", "4321", "in")
    assert (await client.get("/api/reviews", headers=worker["headers"])).status_code == 403
    assert (await _decide(client, worker["headers"], data["id"], "approve")).status_code == 403
    for _ in range(2):
        r = await _decide(client, owner, data["id"], "approve")
        assert r.status_code == 200, r.text
    assert await _live_cash(asset_id=cow) == [Decimal("4321.00")]
    assert await _status(cow) == "sold"
    assert data["id"] not in await _waiting(client, owner)
    assert (await _decide(client, owner, data["id"], "reject")).status_code == 409


async def test_a_rejected_sale_stays_without_money_after_a_retry(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    await _hold(client, owner, cow, 1, -10)
    data = _phone_log(cow, "SALE", "300")
    await _phone_record(client, phone, data)
    # An older phone marks the animal sold by itself.
    sold = _asset_payload(cow, status="SOLD", isArchived=True)
    await _push(client, phone, [_op(record_id=cow, data=sold, changed=["status", "isArchived"])])
    assert (await _decide(client, owner, data["id"], "reject")).status_code == 200
    assert await _status(cow) == "active"
    assert (await _phone_record(client, phone, data))["status"] == "duplicate"
    assert await _live_cash(data["id"]) == []
    assert (await client.post(f"/api/cash/from-log/{data['id']}", headers=owner)).status_code == 409


async def test_a_held_sale_can_be_approved(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    await _hold(client, owner, cow, 1, -10)
    data = _phone_log(cow, "SALE", "300")
    await _phone_record(client, phone, data)
    assert (await _decide(client, owner, data["id"], "approve")).status_code == 200
    assert await _live_cash(data["id"]) == [Decimal("300.00")]
    assert await _status(cow) == "sold"


async def test_the_owner_picks_one_of_two_phone_sales(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    first, second = _phone_log(cow, "SALE", "125"), _phone_log(cow, "SALE", "150")
    await _phone_record(client, phone, first)
    await _phone_record(client, phone, second)
    row = (await _waiting(client, owner))[second["id"]]
    assert (row["reason"], row["other_amount"]) == ("already_sold", "125")
    assert (await _decide(client, owner, second["id"], "approve")).status_code == 200
    assert await _live_cash(asset_id=cow) == [Decimal("150.00")]


async def test_a_hub_sale_must_be_returned_before_a_phone_sale_replaces_it(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    assert (await _hub_sale(client, owner, cow)).status_code == 201
    late = _phone_log(cow, "SALE", "125")
    await _phone_record(client, phone, late)
    assert (await _decide(client, owner, late["id"], "approve")).status_code == 409
    assert (await _decide(client, owner, late["id"], "reject")).status_code == 200
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]
    assert await _status(cow) == "sold"


async def test_two_helper_sales_of_one_animal_warn_before_replacing(client, owner):
    phone = await _worker_device(client, owner)
    cow = await _animal(client, owner)
    first, second = _phone_log(cow, "SALE", "125"), _phone_log(cow, "SALE", "150")
    await _phone_record(client, phone, first)
    await _phone_record(client, phone, second)
    assert (await _decide(client, owner, first["id"], "reject")).status_code == 200
    assert (await _decide(client, owner, second["id"], "approve")).status_code == 200
    assert await _live_cash(asset_id=cow) == [Decimal("150.00")]


async def test_approving_a_correction_replaces_the_other_amount(client, owner):
    phone = await _device(client, owner)
    item = await _animal(client, owner)
    first = _phone_log(item, "PURCHASE", "900")
    await _phone_record(client, phone, first)
    assert await _live_cash(first["id"]) == [Decimal("900.00")]
    fixes = [_phone_log(item, "PURCHASE", a, supersedesActivityId=first["id"]) for a in ("950", "970")]
    for fix in fixes:
        await _phone_record(client, phone, fix)
    ids = [first["id"], *(f["id"] for f in fixes)]
    assert await _live_cash(*ids) == [Decimal("950.00")]
    assert (await _decide(client, owner, fixes[1]["id"], "approve")).status_code == 200
    assert await _live_cash(*ids) == [Decimal("970.00")]


async def test_rejecting_a_helper_correction_keeps_the_first_amount(client, owner):
    phone, helper = await _device(client, owner), await _worker_device(client, owner)
    item = await _animal(client, owner)
    first = _phone_log(item, "PURCHASE", "900")
    await _phone_record(client, phone, first)
    fix = _phone_log(item, "PURCHASE", "9", supersedesActivityId=first["id"])
    await _phone_record(client, helper, fix)  # before the first amount was ever booked
    assert await _live_cash(first["id"], fix["id"]) == []
    assert (await _decide(client, owner, fix["id"], "reject")).status_code == 200
    assert await _live_cash(first["id"], fix["id"]) == [Decimal("900.00")]


async def test_a_phone_cannot_approve_its_own_record(client, owner, worker):
    phone = await _worker_device(client, owner)
    cow = await _animal(client, owner)
    data = _phone_log(cow, "SALE", "50")
    data["details"]["money_review"] = {"state": "approved"}
    await _phone_record(client, phone, data)
    r = await client.post(
        "/api/logs",
        headers=worker["headers"],
        json={"type": "sale", "title": "Eggs", "details": {"amount_thb": 60, "money_review": {"state": "approved"}}},
    )
    assert await _live_cash(data["id"], r.json()["id"]) == []


async def test_a_sold_animal_is_sold_on_the_phone_too(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    assert (await _hub_sale(client, owner, cow)).status_code == 201
    note = _asset_payload(cow, status="HEALTHY", isArchived=False, notes="Old note")
    out = await _push(client, phone, [_op(record_id=cow, data=note, changed=["status", "notes"])])
    record = out["results"][0]["record"]
    assert (record["status"], record["isArchived"], record["notes"]) == ("SOLD", True, "Old note")


async def test_an_archived_item_cannot_be_sold(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    gone = _asset_payload(cow, status="DECEASED", isArchived=True)
    await _push(client, phone, [_op(record_id=cow, data=gone, changed=["status", "isArchived"])])
    assert await _status(cow) == "archived"
    assert (await _hub_sale(client, owner, cow)).status_code == 409


async def test_a_held_record_does_not_stop_the_real_sale_later(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    hold = await _hold(client, owner, cow, 1, 0)
    held = _phone_log(cow, "SALE", "300")
    await _phone_record(client, phone, held)
    await _release(client, owner, hold)
    assert (await _hub_sale(client, owner, cow)).status_code == 201
    assert (await _decide(client, owner, held["id"], "approve")).status_code == 409
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]


# Second review, 25 Dec: ways around the rule that the first tests missed.
async def _ended(asset_id: str) -> tuple[str, str | None]:
    async with SessionLocal() as session:
        asset = await session.get(Asset, uuid.UUID(asset_id))
        return asset.status, asset.end_reason


async def _entry_id(log_id: str) -> str:
    async with SessionLocal() as session:
        return str(await session.scalar(select(CashEntry.id).where(CashEntry.log_id == uuid.UUID(log_id))))


@pytest.mark.parametrize("booked_first", [True, False])
async def test_a_rejected_correction_does_not_open_a_second_sale(client, owner, booked_first):
    phone, helper = await _device(client, owner), await _worker_device(client, owner)
    cow = await _animal(client, owner)
    first = _phone_log(cow, "SALE", "100")
    await _phone_record(client, phone, first)
    sold = _asset_payload(cow, status="SOLD", isArchived=True)
    await _push(client, phone, [_op(record_id=cow, data=sold, changed=["status", "isArchived"])])
    if booked_first:
        assert await _live_cash(asset_id=cow) == [Decimal("100.00")]
    fix = _phone_log(cow, "SALE", "1", supersedesActivityId=first["id"])
    await _phone_record(client, helper, fix)
    assert (await _decide(client, owner, fix["id"], "reject")).status_code == 200
    assert await _ended(cow) == ("archived", "SOLD")
    await _phone_record(client, phone, _phone_log(cow, "SALE", "200"))
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]


async def test_restoring_replaced_money_does_not_add_it_again(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    first = _phone_log(cow, "SALE", "100")
    await _phone_record(client, phone, first)
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]
    old = await _entry_id(first["id"])
    await _phone_record(client, phone, _phone_log(cow, "SALE", "120", supersedesActivityId=first["id"]))
    assert await _live_cash(asset_id=cow) == [Decimal("120.00")]
    assert (await client.post(f"/api/cash-entries/{old}/restore", headers=owner)).status_code == 409
    assert await _live_cash(asset_id=cow) == [Decimal("120.00")]


async def test_restoring_removed_money_after_a_new_sale_is_refused(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    first = _phone_log(cow, "SALE", "100")
    await _phone_record(client, phone, first)
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]
    old = await _entry_id(first["id"])
    assert (await client.delete(f"/api/cash-entries/{old}", headers=owner)).status_code < 300
    # With no other sale the owner may change their mind.
    assert (await client.post(f"/api/cash-entries/{old}/restore", headers=owner)).status_code == 200
    assert (await client.delete(f"/api/cash-entries/{old}", headers=owner)).status_code < 300
    assert (await _hub_sale(client, owner, cow, "150")).status_code == 201
    assert (await client.post(f"/api/cash-entries/{old}/restore", headers=owner)).status_code == 409
    assert await _live_cash(asset_id=cow) == [Decimal("150.00")]


@pytest.mark.parametrize("status", ["HEALTHY", "ARCHIVED"])
async def test_a_phone_archive_does_not_hide_a_sale(client, owner, status):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    assert (await _hub_sale(client, owner, cow)).status_code == 201
    before = await _ended(cow)
    await _push(client, phone, [_op(record_id=cow, action="archive", data={"status": status})])
    assert await _ended(cow) == before
    back = _asset_payload(cow, status="HEALTHY", isArchived=False)
    await _push(client, phone, [_op(record_id=cow, data=back, changed=["status", "isArchived"])])
    assert (await _hub_sale(client, owner, cow)).status_code == 409
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]


async def test_a_converted_old_sale_blocks_a_second_sale(client, owner):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    await _phone_record(client, phone, _phone_log(cow, "SALE", "100"))
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]
    r = await client.post("/api/sales/convert-old?dry_run=false", headers=owner)
    assert r.status_code == 200 and r.json()["linked"] >= 1, r.text
    assert (await _hub_sale(client, owner, cow)).status_code == 409
    assert await _live_cash(asset_id=cow) == [Decimal("100.00")]


async def test_approving_a_later_sale_ends_the_animal(client, owner):
    helper, phone = await _worker_device(client, owner), await _device(client, owner)
    cow = await _animal(client, owner)
    await _phone_record(client, helper, _phone_log(cow, "SALE", "100"))
    later = _phone_log(cow, "SALE", "120")
    await _phone_record(client, phone, later)
    assert (await _decide(client, owner, later["id"], "approve")).status_code == 200
    assert (await _ended(cow))[0] != "active"
    assert await _live_cash(asset_id=cow) == [Decimal("120.00")]


async def test_approving_a_corrected_helper_sale_ends_the_animal(client, owner):
    helper = await _worker_device(client, owner)
    cow = await _animal(client, owner)
    first = _phone_log(cow, "SALE", "100")
    await _phone_record(client, helper, first)
    fix = _phone_log(cow, "SALE", "110", supersedesActivityId=first["id"])
    await _phone_record(client, helper, fix)
    assert (await _decide(client, owner, fix["id"], "approve")).status_code == 200
    assert (await _ended(cow))[0] != "active"
    assert await _live_cash(asset_id=cow) == [Decimal("110.00")]


@pytest.mark.parametrize("action", ["upsert", "archive"])
async def test_a_phone_cannot_mark_sold_while_the_sale_waits(client, owner, action):
    phone = await _device(client, owner)
    cow = await _animal(client, owner)
    await _hold(client, owner, cow, 1, -10)
    await _phone_record(client, phone, _phone_log(cow, "SALE", "300"))
    sold = _asset_payload(cow, status="SOLD", isArchived=True)
    await _push(client, phone, [_op(record_id=cow, action=action, data=sold, changed=["status", "isArchived"])])
    assert (await _ended(cow))[0] == "active"
