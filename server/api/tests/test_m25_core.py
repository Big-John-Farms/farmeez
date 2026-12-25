"""basics: helpers with PIN, repeats/reminders,
simple money and profit all work with no extension package installed."""

import asyncio
import base64
import uuid
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from sqlalchemy import func, select, update

from app.db import SessionLocal
from app.models import CashEntry, Log, Schedule
from app.services import money as money_svc
from app.services import tasks as task_svc
from app.services.scheduler import local_today


def _uniq(prefix: str) -> str:
    return f"{prefix}{uuid.uuid4().hex[:6]}"


async def _helper(client, owner, pin="246810"):
    username = _uniq("helper")
    r = await client.post(
        "/api/users",
        headers=owner,
        json={"username": username, "display_name": "Khun Helper", "role": "worker", "pin": pin},
    )
    assert r.status_code == 201, r.text
    user = r.json()
    login = await client.post("/api/auth/login", json={"username": username, "pin": pin})
    assert login.status_code == 200, login.text
    headers = {"Authorization": f"Bearer {login.json()['token']}"}
    return {"id": user["id"], "username": username, "pin": pin, "headers": headers}


async def test_helper_pin_login_users_and_pairing(client, owner):
    helper = await _helper(client, owner)
    names = (await client.get("/api/auth/users", headers=owner)).json()
    row = next(n for n in names if n["username"] == helper["username"])
    assert row["login_flags"] == {"has_pin": True, "uses_pin": True}
    me = (await client.get("/api/auth/me", headers=helper["headers"])).json()
    assert me["role"] == "worker" and me["login_flags"]["has_pin"] is True

    # Helpers cannot manage users, tasks or money.
    assert (await client.get("/api/users", headers=helper["headers"])).status_code == 200
    assert (await client.post(
        "/api/users", headers=helper["headers"], json={"username": _uniq("x"), "display_name": "X", "pin": "111111"}
    )).status_code == 403
    assert (await client.post(
        "/api/tasks", headers=helper["headers"], json={"title": "x", "due_date": str(local_today())}
    )).status_code == 403
    assert (await client.get("/api/money/overview", headers=helper["headers"])).status_code == 403

    # Own PIN can be changed with the current PIN; owner/manager PINs are refused.
    r = await client.patch(
        "/api/auth/me", headers=helper["headers"], json={"pin": "654321", "current_pin": helper["pin"]}
    )
    assert r.status_code == 200 and r.json()["login_flags"]["has_pin"] is True
    assert (await client.post("/api/auth/login", json={"username": helper["username"], "pin": helper["pin"]})).status_code == 401
    r = await client.post("/api/auth/login", json={"username": helper["username"], "pin": "654321"})
    assert r.status_code == 200
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": _uniq("owner2"), "display_name": "O", "role": "owner", "pin": "111111"},
    )
    assert r.status_code == 422  # owners need a password

    # Owner creates pair code; helper pairs a phone with their PIN (core policy).
    r = await client.post("/api/pair/codes", headers=owner)
    assert r.status_code == 201, r.text
    pair = await client.post("/api/pair/complete", json={
        "code": r.json()["code"], "username": helper["username"], "pin": "654321",
        "device_name": "Helper phone", "platform": "android", "app_version": "1.0.0", "app_capabilities": ["sync"],
    })
    assert pair.status_code == 200, pair.text
    assert pair.json()["user"]["role"] == "worker"


async def test_free_repeats_generate_once_and_helpers_only_see_their_jobs(client, owner):
    a = await _helper(client, owner)
    b = await _helper(client, owner)
    today = local_today()
    title = _uniq("Feed fish ")
    r = await client.post("/api/schedules", headers=owner, json={
        "title": title, "repeat": "daily", "interval": 1,
        "start_date": str(today - timedelta(days=2)), "due_time": "07:00", "assignee_id": a["id"],
    })
    assert r.status_code == 201, r.text
    async with SessionLocal() as session:
        assert await task_svc.generate_tasks(session, today) == 0  # already generated on create
    feed = [t for t in (await client.get("/api/tasks?due_to=2099-12-31", headers=a["headers"])).json() if t["title"] == title]
    assert len(feed) == 4  # 2 days back, today, tomorrow
    assert all(t["assignee_id"] == a["id"] for t in feed)
    task_today = next(t for t in feed if t["due_date"] == str(today))

    theirs = (await client.post("/api/tasks", headers=owner, json={
        "title": _uniq("B task "), "due_date": str(today), "assignee_id": b["id"],
    })).json()
    unassigned = (await client.post("/api/tasks", headers=owner, json={
        "title": _uniq("Any task "), "due_date": str(today),
    })).json()
    listed = {t["id"] for t in (await client.get("/api/tasks?due_to=2099-12-31", headers=a["headers"])).json()}
    assert task_today["id"] in listed and unassigned["id"] in listed and theirs["id"] not in listed
    assert (await client.post(f"/api/tasks/{theirs['id']}/complete", headers=a["headers"], json={})).status_code == 403
    assert (await client.post(f"/api/tasks/{theirs['id']}/start", headers=a["headers"])).status_code == 403
    r = await client.post(f"/api/tasks/{task_today['id']}/complete", headers=a["headers"], json={"notes": "fed"})
    assert r.status_code == 200 and r.json()["status"] == "done"

    # Monthly schedule clamps to the last day and weekly interval works.
    s = Schedule(title="t", repeat="monthly", interval=1, start_date=date(2027, 1, 31))
    assert task_svc.occurs_on(s, date(2027, 2, 28)) and task_svc.occurs_on(s, date(2027, 3, 31))
    assert not task_svc.occurs_on(s, date(2027, 3, 30))
    w = Schedule(title="w", repeat="weekly", interval=2, start_date=date(2027, 1, 4))
    assert task_svc.occurs_on(w, date(2027, 1, 18)) and not task_svc.occurs_on(w, date(2027, 1, 11))


async def test_free_reminders_settings_and_morning_summary(client, owner, monkeypatch):
    helper = await _helper(client, owner)
    now = datetime.now(UTC)
    async with SessionLocal() as session:
        await session.execute(update(Log).where(Log.reminded_at.is_(None)).values(reminded_at=now))
        await session.commit()
    calls = []

    async def fake_notify(session, user_ids, title, body, url="/"):
        calls.append({"user_ids": [str(u) for u in user_ids], "title": title, "body": body, "url": url})
        return len(user_ids or [])

    monkeypatch.setattr(task_svc.push, "notify_users", fake_notify)
    r = await client.put("/api/settings", headers=owner, json={"reminder_minutes_before": 15})
    assert r.status_code == 200 and r.json()["reminder_minutes_before"] == 15
    assert (await client.put("/api/settings", headers=owner, json={"reminder_minutes_before": -1})).status_code == 422

    title = _uniq("Check pH ")
    task = (await client.post("/api/tasks", headers=owner, json={
        "title": title, "due_date": str(local_today()), "due_time": "00:00", "assignee_id": helper["id"],
    })).json()
    assert task["assignee_id"] == helper["id"]
    # New-task notification went to the helper.
    assert any(c["user_ids"] == [helper["id"]] and c["title"] == {"en": "New task", "th": "งานใหม่"} for c in calls)
    calls.clear()
    async with SessionLocal() as session:
        assert await task_svc.send_reminders(session, datetime.now(UTC)) >= 1
    reminder = next(c for c in calls if c["title"] == title)
    assert reminder["user_ids"] == [helper["id"]] and reminder["url"] == "/"
    assert reminder["body"] == {"en": "Due 00:00", "th": "ครบกำหนด 00:00"}
    async with SessionLocal() as session:
        assert (await session.get(Log, uuid.UUID(task["id"]))).reminded_at is not None
        assert await task_svc.send_reminders(session, datetime.now(UTC)) == 0

    tz = ZoneInfo("Asia/Bangkok")
    morning = datetime.combine(local_today(), datetime.min.time(), tz).replace(hour=7, minute=5).astimezone(UTC)
    # Ensure the once-per-day marker is clear.
    from app.services import settings_store
    async with SessionLocal() as session:
        await settings_store.put(session, "_morning_summary", {})
        await session.commit()
    calls.clear()
    async with SessionLocal() as session:
        assert await task_svc.send_morning_summary(session, morning) >= 1
        assert await task_svc.send_morning_summary(session, morning) == 0
    assert any(c["user_ids"] == [helper["id"]] and "tasks due" in c["body"]["en"] for c in calls)


async def test_free_money_profit_cash_count_undo_and_csv(client, owner):
    helper = await _helper(client, owner)
    cats = (await client.get("/api/cash-categories", headers=owner)).json()
    codes = {c["code"] for c in cats}
    assert {"seed", "feed", "wages", "crop_sales", "cash_count", "other"} <= codes
    assert len(cats) >= 11
    assert (await client.get("/api/cash-categories", headers=helper["headers"])).status_code == 403

    before = (await client.get("/api/settings", headers=owner)).json().get("cash_opening_balance", 0)
    try:
        assert (await client.put("/api/settings", headers=owner, json={"cash_opening_balance": 1000})).status_code == 200
        # Earlier tests share this database; measure changes from the book we inherit.
        base = Decimal(str((await client.get("/api/money/overview", headers=owner)).json()["cash_on_hand"]))
        today = str(local_today())
        pond = _uniq("Pond ")
        sale = (await client.post("/api/cash-entries", headers=owner, json={
            "day": today, "direction": "in", "amount": "500", "category": "crop_sales",
            "enterprise": pond, "note": "Fish sale",
        })).json()
        feed = (await client.post("/api/cash-entries", headers=owner, json={
            "day": today, "direction": "out", "amount": "100", "category": "feed", "enterprise": pond,
        })).json()
        ov = (await client.get("/api/money/overview", headers=owner)).json()
        expected_after = base + Decimal("400")
        assert Decimal(str(ov["cash_on_hand"])) == expected_after
        assert float(ov["this_week"]["in"]) >= 500 and float(ov["this_week"]["out"]) >= 100
        expected_prefix = "Cash on hand: " if expected_after >= 0 else "Cash on hand is low: "
        assert ov["insight"]["en"].startswith(expected_prefix)
        rows = (await client.get(f"/api/money/profit?group_by=enterprise", headers=owner)).json()
        mine = next(r for r in rows if r["key"] == pond)
        assert float(mine["in"]) == 500 and float(mine["out"]) == 100 and float(mine["net"]) == 400

        # Cash count adjusts once; same count again is refused. Earlier tests
        # share this database, so keep the target non-negative and derive the
        # expected difference from the inherited book.
        counted = expected_after + Decimal("50")
        if counted < 0:
            counted = Decimal("0")
        adjustment = counted - expected_after
        r = await client.post("/api/money/cash-count", headers=owner, json={"counted_amount": str(counted), "day": today})
        assert r.status_code == 201 and r.json()["category"] == "cash_count" and r.json()["direction"] == "in"
        assert Decimal(str(r.json()["amount"])) == adjustment
        assert (await client.post("/api/money/cash-count", headers=owner, json={"counted_amount": str(counted), "day": today})).status_code == 422
        assert Decimal(str((await client.get("/api/money/overview", headers=owner)).json()["cash_on_hand"])) == counted

        # Owner edit survives reconciles; delete is soft and undo restores it.
        r = await client.patch(f"/api/cash-entries/{sale['id']}", headers=owner, json={"amount": "550.50", "note": "Fixed"})
        assert r.status_code == 200 and r.json()["edited"] is True
        assert (await client.delete(f"/api/cash-entries/{sale['id']}", headers=helper["headers"])).status_code == 403
        assert (await client.delete(f"/api/cash-entries/{sale['id']}", headers=owner)).status_code == 204
        assert all(x["id"] != sale["id"] for x in (await client.get("/api/cash-entries", headers=owner)).json())
        r = await client.post(f"/api/cash-entries/{sale['id']}/restore", headers=owner)
        assert r.status_code == 200 and r.json()["amount"] == "550.50" and r.json()["edited"] is True
        async with SessionLocal() as session:
            await money_svc.reconcile_cash(session)
            row = await session.get(CashEntry, uuid.UUID(sale["id"]))
            assert float(row.amount) == 550.50 and row.note == "Fixed"

        csv = await client.get("/api/money/export.csv", headers=owner)
        assert csv.status_code == 200 and "crop_sales" in csv.content.decode("utf-8-sig")

        # A sale log creates exactly one cash entry even after repeated reconciles.
        log = (await client.post("/api/logs", headers=owner, json={
            "type": "sale", "title": _uniq("Sale log "), "timestamp": "2026-11-30T23:30:00Z",
            "details": {"amount_thb": "111", "buyer": "Buyer", "cash_category": "crop_sales", "enterprise": "Dawn"},
        })).json()
        r = await client.post(f"/api/cash/from-log/{log['id']}", headers=owner)
        assert r.status_code == 200 and r.json()["day"] == "2026-12-01"
        async with SessionLocal() as session:
            await money_svc.reconcile_cash(session)
            await money_svc.reconcile_cash(session)
            count = (await session.execute(
                select(func.count()).select_from(CashEntry).where(CashEntry.log_id == uuid.UUID(log["id"]))
            )).scalar_one()
            assert count == 1

        # Workers do not see money settings or receipt photos.
        wsets = (await client.get("/api/settings", headers=helper["headers"])).json()
        assert "cash_opening_balance" not in wsets
        png = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        photo = (await client.post("/api/photos", headers=owner, files={"file": ("receipt.png", png, "image/png")})).json()
        await client.post("/api/cash-entries", headers=owner, json={
            "day": today, "direction": "out", "amount": "12", "category": "other", "photo_id": photo["id"],
        })
        assert (await client.get(f"/api/photos/{photo['id']}", headers=helper["headers"])).status_code == 404
        assert (await client.get(f"/api/photos/{photo['id']}", headers=owner)).status_code == 200

        # Worker device sync pull omits cash entries and receipt photo metadata.
        code = (await client.post("/api/pair/codes", headers=owner)).json()["code"]
        dev = await client.post("/api/pair/complete", json={
            "code": code, "username": helper["username"], "pin": helper["pin"],
            "device_name": "M25 helper phone", "platform": "android", "app_version": "1.0.0",
            "app_capabilities": ["sync"],
        })
        assert dev.status_code == 200, dev.text
        dheaders = {"Authorization": f"Bearer {dev.json()['token']}"}
        raw, since = [], 0
        for _ in range(30):
            page = (await client.get(f"/api/sync/pull?since={since}&limit=1000", headers=dheaders)).json()
            raw.append(str(page))
            assert all(c["entity"] != "cash_entry" for c in page["changes"])
            assert all(c["id"] != photo["id"] for c in page["changes"])
            if not page["has_more"]:
                break
            since = page["next_since"]
        assert "550.5" not in "\n".join(raw)
    finally:
        await client.put("/api/settings", headers=owner, json={"cash_opening_balance": before})
        await client.put("/api/settings", headers=owner, json={"reminder_minutes_before": 30})

async def test_core_worker_pull_filters_hide_office_entities():
    from app.models import Photo, User
    from app.services.sync import _apply_pull_filters
    from sqlalchemy import select

    worker = User(username="m25filter", display_name="W", role="worker")
    stmt = await _apply_pull_filters("user", select(User), worker)
    assert "users.id" in str(stmt.compile(compile_kwargs={"literal_binds": True}))
    stmt = await _apply_pull_filters("task", select(Log), worker)
    assert "assignee_id" in str(stmt.compile(compile_kwargs={"literal_binds": True}))
    stmt = await _apply_pull_filters("cash_entry", select(CashEntry), worker)
    assert "false" in str(stmt.compile()).lower()
    stmt = await _apply_pull_filters("photo", select(Photo), worker)
    assert "cash_entries" in str(stmt.compile(compile_kwargs={"literal_binds": True}))
    owner = User(username="m25filterowner", display_name="O", role="owner")
    assert (await _apply_pull_filters("cash_entry", select(CashEntry), owner)).whereclause is None

async def test_free_money_forecast_and_noop_edit(client, owner):
    before = (await client.get("/api/settings", headers=owner)).json().get("cash_opening_balance", 0)
    try:
        assert (await client.put("/api/settings", headers=owner, json={"cash_opening_balance": 1000})).status_code == 200
        today = local_today()
        base = (await client.get("/api/money/overview", headers=owner)).json()
        tomorrow = today + timedelta(days=1)
        first_next = (today.replace(day=28) + timedelta(days=4)).replace(day=1)
        month_end = first_next - timedelta(days=1)
        async def add(day, amount, note):
            r = await client.post("/api/cash-entries", headers=owner, json={
                "day": str(day), "direction": "in", "amount": amount, "category": "other",
                "enterprise": "Forecast", "note": note,
            })
            assert r.status_code == 201, r.text
            return r.json()
        await add(today, "100", "booked today")
        await add(tomorrow, "200", "planned this month")
        await add(first_next, "500", "next month")
        ov = (await client.get("/api/money/overview", headers=owner)).json()
        # Today's 100 is booked cash; tomorrow's 200 is forecast only if it is still this month;
        # next month's 500 is outside the month-end forecast.
        assert float(ov["cash_on_hand"]) == float(base["cash_on_hand"]) + 100.0, ov
        expected_forecast = float(base["forecast_eom"]) + 100.0 + (200.0 if tomorrow <= month_end else 0.0)
        assert float(ov["forecast_eom"]) == expected_forecast, ov

        log = (await client.post("/api/logs", headers=owner, json={
            "type": "sale", "title": _uniq("Noop edit sale "), "details": {"amount_thb": "50"},
        })).json()
        entry = (await client.post(f"/api/cash/from-log/{log['id']}", headers=owner)).json()
        assert entry["edited"] is False
        # A no-op edit must not freeze the entry against later reconciles.
        r = await client.patch(f"/api/cash-entries/{entry['id']}", headers=owner, json={"amount": "50"})
        assert r.status_code == 200 and r.json()["edited"] is False
        # A real edit does set the owner flag.
        r = await client.patch(f"/api/cash-entries/{entry['id']}", headers=owner, json={"amount": "60"})
        assert r.status_code == 200 and r.json()["edited"] is True
    finally:
        await client.put("/api/settings", headers=owner, json={"cash_opening_balance": before})


def test_reminder_minutes_keeps_a_saved_zero():
    """0 means "at the due time"; only an unset value means 30."""
    assert task_svc.reminder_minutes(0) == 0
    assert task_svc.reminder_minutes(None) == 30
    assert task_svc.reminder_minutes(15) == 15
