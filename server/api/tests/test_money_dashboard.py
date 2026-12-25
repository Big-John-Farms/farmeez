"""Money dashboard endpoint.

Covers summary/opening cash, the 1d/7d/30d/90d forecast windows and date
boundaries, planned sums/shortfall, monthly trend, by-group this/last/6-month
average and change, and every insight rule (including the quiet case).
"""

import uuid
from datetime import date, timedelta
from decimal import ROUND_HALF_UP, Decimal

import pytest
from sqlalchemy import delete

from app.db import SessionLocal
from app.models import CashEntry
from app.services import settings_store
from app.services.scheduler import local_today

CENT = Decimal("0.01")


def _d(value) -> Decimal:
    return Decimal(str(value))


def _month_start(d: date) -> date:
    return d.replace(day=1)


def _shift_month(d: date, months: int) -> date:
    index = d.year * 12 + (d.month - 1) + months
    return date(index // 12, index % 12 + 1, 1)


def _month_end(d: date) -> date:
    return _shift_month(d, 1) - timedelta(days=1)


@pytest.fixture(autouse=True)
async def _clean_cash():
    """Start and end each test with no cash entries; restore the opening balance."""
    async with SessionLocal() as session:
        opening = await settings_store.get(session, "cash_opening_balance")
        await session.execute(delete(CashEntry))
        await session.commit()
    yield
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await settings_store.put(session, "cash_opening_balance", opening)
        await session.commit()


async def _set_opening(client, owner, amount) -> None:
    r = await client.put("/api/settings", headers=owner, json={"cash_opening_balance": amount})
    assert r.status_code == 200, r.text


async def _add(client, owner, day, direction, amount, category="other", enterprise=None, note=None, asset_id=None):
    body = {
        "day": str(day),
        "direction": direction,
        "amount": str(amount),
        "category": category,
    }
    if enterprise is not None:
        body["enterprise"] = enterprise
    if note is not None:
        body["note"] = note
    if asset_id is not None:
        body["asset_id"] = asset_id
    r = await client.post("/api/cash-entries", headers=owner, json=body)
    assert r.status_code == 201, r.text
    return r.json()


async def _dash(client, owner, group_by=None):
    path = "/api/money/dashboard" + (f"?group_by={group_by}" if group_by else "")
    r = await client.get(path, headers=owner)
    assert r.status_code == 200, r.text
    return r.json()


def _window(body, key: str):
    return next(w for w in body["forecast"] if w["key"] == key)


async def test_dashboard_is_manager_only_and_validates_group_by(client, owner):
    body = await _dash(client, owner)
    assert body["group_by"] == "category"
    assert [w["key"] for w in body["forecast"]] == ["1d", "7d", "30d", "90d"]
    for group_by in ("enterprise", "category", "asset"):
        r = await client.get(f"/api/money/dashboard?group_by={group_by}", headers=owner)
        assert r.status_code == 200, r.text
        assert r.json()["group_by"] == group_by
    assert (await client.get("/api/money/dashboard?group_by=bogus", headers=owner)).status_code == 422

    username = f"dash{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users",
        headers=owner,
        json={"username": username, "display_name": "Dash Worker", "role": "worker", "pin": "135790"},
    )
    assert r.status_code == 201, r.text
    login = await client.post("/api/auth/login", json={"username": username, "pin": "135790"})
    assert login.status_code == 200, login.text
    worker = {"Authorization": f"Bearer {login.json()['token']}"}
    assert (await client.get("/api/money/dashboard", headers=worker)).status_code == 403


async def test_summary_and_forecast_windows_with_date_boundaries(client, owner):
    await _set_opening(client, owner, "1000")
    today = local_today()
    planned = [
        (today + timedelta(days=1), "out", Decimal("300"), "seed", "plough"),
        (today + timedelta(days=1), "in", Decimal("50"), "crop_sales", None),
        (today + timedelta(days=7), "in", Decimal("200"), "crop_sales", None),
        (today + timedelta(days=8), "out", Decimal("400"), "wages", None),
        (today + timedelta(days=30), "in", Decimal("100"), "crop_sales", None),
        (today + timedelta(days=31), "out", Decimal("250"), "fuel", None),
        (today + timedelta(days=90), "out", Decimal("100"), "repairs", None),
        (today + timedelta(days=91), "out", Decimal("999"), "other", "too far"),
    ]
    await _add(client, owner, today, "in", "100", "crop_sales", note="today sale")
    await _add(client, owner, today, "out", "40", "feed", note="today feed")
    for day, direction, amount, category, note in planned:
        await _add(client, owner, day, direction, amount, category, enterprise="Plan", note=note)

    body = await _dash(client, owner)
    summary = body["summary"]
    assert summary["today"] == str(today)
    # Today's entries are booked cash; future-dated entries are the plan.
    assert _d(summary["cash_on_hand"]) == Decimal("1060")
    assert _d(summary["opening_balance"]) == Decimal("1000")
    assert _d(summary["this_week"]["in"]) == Decimal("100")
    assert _d(summary["this_week"]["out"]) == Decimal("40")
    assert _d(summary["this_week"]["net"]) == Decimal("60")
    assert _d(summary["this_month"]["in"]) == Decimal("100")
    assert _d(summary["this_month"]["out"]) == Decimal("40")
    assert _d(summary["this_month"]["net"]) == Decimal("60")
    assert summary["month_key"] == today.strftime("%Y-%m")
    assert summary["last_month_key"] == _shift_month(_month_start(today), -1).strftime("%Y-%m")

    eom = _month_end(today)
    eom_in = sum((a for day, direction, a, _, _ in planned if today < day <= eom and direction == "in"), Decimal("0"))
    eom_out = sum((a for day, direction, a, _, _ in planned if today < day <= eom and direction == "out"), Decimal("0"))
    expected_eom = Decimal("1060") + eom_in - eom_out
    assert _d(summary["forecast_eom"]) == expected_eom
    # Existing overview endpoint keeps the same cash-on-hand and month-end forecast.
    overview = (await client.get("/api/money/overview", headers=owner)).json()
    assert _d(overview["cash_on_hand"]) == Decimal("1060")
    assert _d(overview["forecast_eom"]) == expected_eom

    # Window boundaries: tomorrow through today+N inclusive; today+N+1 excluded.
    expected = {
        "1d": (1, Decimal("50"), Decimal("300"), 2),
        "7d": (7, Decimal("250"), Decimal("300"), 3),
        "30d": (30, Decimal("350"), Decimal("700"), 5),
        "90d": (90, Decimal("350"), Decimal("1050"), 7),
    }
    for key, (days, planned_in, planned_out, item_count) in expected.items():
        w = _window(body, key)
        assert w["days"] == days
        assert w["start"] == str(today + timedelta(days=1))
        assert w["end"] == str(today + timedelta(days=days))
        assert _d(w["opening_cash"]) == Decimal("1060")
        assert _d(w["planned_in"]) == planned_in
        assert _d(w["planned_out"]) == planned_out
        assert _d(w["needed"]) == planned_out
        assert _d(w["projected_balance"]) == Decimal("1060") + planned_in - planned_out
        assert _d(w["shortfall"]) == Decimal("0")
        assert len(w["items"]) == item_count
        assert all(today < date.fromisoformat(i["day"]) <= today + timedelta(days=days) for i in w["items"])
        assert all("too far" != i["note"] for i in w["items"])

    # Items show what the plan is: day, direction, amount, category, note.
    one_day = _window(body, "1d")
    plough = next(i for i in one_day["items"] if i["note"] == "plough")
    assert plough["day"] == str(today + timedelta(days=1))
    assert plough["direction"] == "out"
    assert _d(plough["amount"]) == Decimal("300")
    assert plough["category"] == "seed"
    assert plough["enterprise"] == "Plan"
    assert isinstance(plough["id"], str)


async def test_overview_and_dashboard_agree_on_week_to_date(client, owner, monkeypatch):
    """Monday opening 100 with a Tuesday expense 30: both endpoints show 100
    on hand and 0 out this week (week to date); Tuesday stays in the plan."""
    from app.routers import money as money_router

    monday = date(2026, 12, 21)
    assert monday.weekday() == 0
    tuesday = monday + timedelta(days=1)
    monkeypatch.setattr(money_router, "local_today", lambda: monday)
    await _set_opening(client, owner, "100")
    await _add(client, owner, tuesday, "out", "30", "feed", note="Tuesday plan")

    overview = (await client.get("/api/money/overview", headers=owner)).json()
    dash = await _dash(client, owner)
    for body in (overview, dash["summary"]):
        assert _d(body["cash_on_hand"]) == Decimal("100")
    for week in (overview["this_week"], dash["summary"]["this_week"]):
        assert _d(week["in"]) == Decimal("0")
        assert _d(week["out"]) == Decimal("0")
        assert _d(week["net"]) == Decimal("0")
    assert _d(overview["forecast_eom"]) == Decimal("70")
    assert _d(dash["summary"]["forecast_eom"]) == Decimal("70")
    week_forecast = next(w for w in dash["forecast"] if w["key"] == "7d")
    assert _d(week_forecast["planned_out"]) == Decimal("30")


async def test_forecast_windows_are_empty_without_plans_and_quiet(client, owner):
    await _set_opening(client, owner, "250")
    today = local_today()
    await _add(client, owner, today, "in", "50", "crop_sales")
    body = await _dash(client, owner)
    assert _d(body["summary"]["cash_on_hand"]) == Decimal("300")
    for w in body["forecast"]:
        assert _d(w["opening_cash"]) == Decimal("300")
        assert _d(w["planned_in"]) == Decimal("0")
        assert _d(w["planned_out"]) == Decimal("0")
        assert _d(w["needed"]) == Decimal("0")
        assert _d(w["projected_balance"]) == Decimal("300")
        assert _d(w["shortfall"]) == Decimal("0")
        assert w["first_short_date"] is None and _d(w["max_shortfall"]) == Decimal("0")
        assert w["items"] == []
    # +50 income is below the ฿500 floor, so there is no noisy insight.
    assert body["insights"] == []


async def test_forecast_shortfall_and_shortest_window(client, owner):
    await _set_opening(client, owner, "100")
    today = local_today()
    await _add(client, owner, today + timedelta(days=1), "out", "900", "wages", enterprise="Harvest", note="workers")
    await _add(client, owner, today + timedelta(days=1), "in", "100", "crop_sales", enterprise="Harvest", note="deposit")
    body = await _dash(client, owner)
    for w in body["forecast"]:
        assert _d(w["opening_cash"]) == Decimal("100")
        assert _d(w["planned_in"]) == Decimal("100")
        assert _d(w["planned_out"]) == Decimal("900")
        assert _d(w["needed"]) == Decimal("900")
        assert _d(w["projected_balance"]) == Decimal("-700")
        assert _d(w["shortfall"]) == Decimal("700")
    assert len(body["insights"]) == 1
    short = body["insights"][0]
    assert short["kind"] == "shortfall"
    assert short["window"] == "1d"
    assert _d(short["amount"]) == Decimal("700")
    assert "฿700" in short["en"] and "next day" in short["en"]
    assert "฿700" in short["th"] and "จะขาดเงิน" in short["th"]

    # A shortfall only later in the month is reported on the 30-day window.
    await _set_opening(client, owner, "0")
    # Clear entries by reusing a fresh state: remove the ones above directly.
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await session.commit()
    await _set_opening(client, owner, "100")
    await _add(client, owner, today + timedelta(days=20), "out", "900", "feed", enterprise="Pond")
    body = await _dash(client, owner)
    assert _d(_window(body, "1d")["shortfall"]) == Decimal("0")
    assert _d(_window(body, "7d")["shortfall"]) == Decimal("0")
    assert _d(_window(body, "30d")["shortfall"]) == Decimal("800")
    assert _d(_window(body, "90d")["shortfall"]) == Decimal("800")
    assert body["insights"][0]["kind"] == "shortfall"
    assert body["insights"][0]["window"] == "30d"
    assert _d(body["insights"][0]["amount"]) == Decimal("800")


async def test_monthly_trend_last_six_months(client, owner):
    await _set_opening(client, owner, "0")
    today = local_today()
    current = _month_start(today)
    for offset in range(-5, 0):
        start = _shift_month(current, offset)
        await _add(client, owner, start, "in", str(1000 + (-offset) * 10), "crop_sales")
        await _add(client, owner, start, "out", str(400 + (-offset) * 5), "feed")
    await _add(client, owner, today, "in", "777", "crop_sales")
    await _add(client, owner, today, "out", "222", "feed")
    if today + timedelta(days=1) <= _month_end(today):
        # Future-dated entry in the current month is plan, not booked trend data.
        await _add(client, owner, today + timedelta(days=1), "out", "999", "feed")

    body = await _dash(client, owner)
    months = body["monthly"]
    assert len(months) == 6
    assert [m["month"] for m in months] == [
        _shift_month(current, offset).strftime("%Y-%m") for offset in range(-5, 1)
    ]
    for row, offset in zip(months[:-1], range(-5, 0)):
        assert _d(row["in"]) == Decimal(1000 + (-offset) * 10)
        assert _d(row["out"]) == Decimal(400 + (-offset) * 5)
        assert _d(row["net"]) == _d(row["in"]) - _d(row["out"])
    last = months[-1]
    assert last["month"] == today.strftime("%Y-%m")
    assert _d(last["in"]) == Decimal("777")
    assert _d(last["out"]) == Decimal("222")
    assert _d(last["net"]) == Decimal("555")


async def test_by_group_this_last_avg_changes_and_sorting(client, owner):
    await _set_opening(client, owner, "0")
    today = local_today()
    current = _month_start(today)
    # Livestock: five older closed months at 500 out, last month 1000 out.
    for offset in range(-6, -1):
        await _add(client, owner, _shift_month(current, offset), "out", "500", "feed", enterprise="Livestock")
    await _add(client, owner, _shift_month(current, -1), "out", "1000", "feed", enterprise="Livestock")
    # Month -7 is outside the 6-month average window.
    await _add(client, owner, _shift_month(current, -7), "out", "9999", "feed", enterprise="Old")
    # This month (booked today): 1500 out and 300 in for Livestock.
    await _add(client, owner, today, "out", "1500", "feed", enterprise="Livestock")
    await _add(client, owner, today, "in", "300", "animal_sales", enterprise="Livestock")
    # Group active only last month is still shown.
    await _add(client, owner, _shift_month(current, -1), "out", "200", "feed", enterprise="Field")
    # Group active only in a closed month (avg data, nothing this or last month).
    await _add(client, owner, _shift_month(current, -3), "out", "600", "feed", enterprise="Pond")
    # Unassigned entries show up as their own group.
    await _add(client, owner, today, "out", "100", "feed")

    body = await _dash(client, owner, "enterprise")
    assert body["group_by"] == "enterprise"
    rows = body["by_group"]
    # Sorted by current-month spend first (largest first), zero-spend groups after.
    assert [r["key"] for r in rows] == ["Livestock", "unassigned", "Field", "Pond"]
    assert "Old" not in {r["key"] for r in rows}

    live = rows[0]
    assert live["label"] == "Livestock"
    assert _d(live["this_month"]["out"]) == Decimal("1500")
    assert _d(live["this_month"]["in"]) == Decimal("300")
    assert _d(live["this_month"]["net"]) == Decimal("-1200")
    assert _d(live["last_month"]["out"]) == Decimal("1000")
    assert _d(live["last_month"]["in"]) == Decimal("0")
    assert _d(live["last_month"]["net"]) == Decimal("-1000")
    expected_avg_out = (Decimal("3500") / Decimal("6")).quantize(CENT, rounding=ROUND_HALF_UP)
    assert expected_avg_out == Decimal("583.33")
    assert _d(live["six_month_avg"]["out"]) == expected_avg_out
    assert _d(live["six_month_avg"]["in"]) == Decimal("0")
    assert _d(live["six_month_avg"]["net"]) == -expected_avg_out
    assert _d(live["out_vs_last"]["diff"]) == Decimal("500")
    assert _d(live["out_vs_last"]["pct"]) == Decimal("50.0")
    assert _d(live["out_vs_avg"]["diff"]) == Decimal("1500") - expected_avg_out
    expected_pct = ((Decimal("1500") - expected_avg_out) / expected_avg_out * 100).quantize(
        Decimal("0.1"), rounding=ROUND_HALF_UP
    )
    assert _d(live["out_vs_avg"]["pct"]) == expected_pct
    assert _d(live["in_vs_last"]["diff"]) == Decimal("300")
    assert live["in_vs_last"]["pct"] is None
    assert _d(live["in_vs_avg"]["diff"]) == Decimal("300")
    assert live["in_vs_avg"]["pct"] is None

    field = next(r for r in rows if r["key"] == "Field")
    assert _d(field["this_month"]["out"]) == Decimal("0")
    assert _d(field["last_month"]["out"]) == Decimal("200")
    assert _d(field["six_month_avg"]["out"]) == Decimal("33.33")

    pond = next(r for r in rows if r["key"] == "Pond")
    assert _d(pond["this_month"]["out"]) == Decimal("0")
    assert _d(pond["last_month"]["out"]) == Decimal("0")
    assert _d(pond["six_month_avg"]["out"]) == Decimal("100")
    assert _d(pond["out_vs_last"]["diff"]) == Decimal("0")
    assert pond["out_vs_last"]["pct"] is None

    # Category grouping uses the category code as key, like /api/money/profit.
    await _add(client, owner, today, "out", "70", "seed")
    cat = await _dash(client, owner, "category")
    cat_rows = cat["by_group"]
    assert cat["group_by"] == "category"
    # Feed out this month = 1500 + 100 (unassigned) = 1600; seed = 70; animal_sales has no out.
    assert cat_rows[0]["key"] == "feed" and cat_rows[0]["label"] == "feed"
    assert _d(cat_rows[0]["this_month"]["out"]) == Decimal("1600")
    seed = next(r for r in cat_rows if r["key"] == "seed")
    assert _d(seed["this_month"]["out"]) == Decimal("70")

    # Asset grouping names rows by asset code + name, unassigned otherwise.
    r = await client.post(
        "/api/assets", headers=owner, json={"type": "equipment", "name": f"Dash Tractor {uuid.uuid4().hex[:5]}"}
    )
    assert r.status_code == 201, r.text
    asset = r.json()
    await _add(client, owner, today, "out", "250", "repairs", asset_id=asset["id"], note="repair")
    assets = await _dash(client, owner, "asset")
    asset_row = next(row for row in assets["by_group"] if row["key"] == asset["id"])
    assert _d(asset_row["this_month"]["out"]) == Decimal("250")
    assert asset_row["label"].startswith(asset["code"])


async def test_group_change_has_no_percent_when_baseline_is_zero(client, owner):
    await _set_opening(client, owner, "10000")
    today = local_today()
    await _add(client, owner, today, "out", "700", "feed", enterprise="NewPond")
    body = await _dash(client, owner, "enterprise")
    row = next(r for r in body["by_group"] if r["key"] == "NewPond")
    assert _d(row["out_vs_last"]["diff"]) == Decimal("700")
    assert row["out_vs_last"]["pct"] is None
    assert _d(row["out_vs_avg"]["diff"]) == Decimal("700")
    assert row["out_vs_avg"]["pct"] is None
    assert _d(row["six_month_avg"]["out"]) == Decimal("0")
    # Average 0 is not spelled out as "average of ฿0"; the last-month line carries the insight.
    assert body["insights"][0]["kind"] == "spend_up"
    assert "average of ฿0" not in body["insights"][0]["en"]


async def test_insight_quiet_when_changes_are_small(client, owner):
    await _set_opening(client, owner, "10000")
    today = local_today()
    current = _month_start(today)
    last = _shift_month(current, -1)
    # Six closed months at 1000 gives a 1000 average; +5% this month is quiet.
    for offset in range(-6, 0):
        await _add(client, owner, _shift_month(current, offset), "out", "1000", "feed", enterprise="Feed")
    await _add(client, owner, today, "out", "1050", "feed", enterprise="Feed")
    await _add(client, owner, last, "in", "1000", "crop_sales", enterprise="Feed")
    await _add(client, owner, today, "in", "1100", "crop_sales", enterprise="Feed")
    body = await _dash(client, owner)
    assert body["insights"] == []


async def test_insight_thresholds_percent_and_floor(client, owner):
    await _set_opening(client, owner, "100000")
    today = local_today()
    current = _month_start(today)
    last = _shift_month(current, -1)
    # 18% change: below the 20% threshold, even though the baht change is big.
    for offset in range(-6, 0):
        await _add(client, owner, _shift_month(current, offset), "out", "5000", "feed", enterprise="Feed")
    await _add(client, owner, today, "out", "5900", "feed", enterprise="Feed")
    body = await _dash(client, owner)
    assert body["insights"] == []
    # 200% change but only ฿300: below the ฿500 floor.
    await _set_opening(client, owner, "100000")
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await session.commit()
    await _add(client, owner, last, "out", "100", "other", enterprise="Feed")
    await _add(client, owner, today, "out", "400", "other", enterprise="Feed")
    body = await _dash(client, owner)
    assert body["insights"] == []


async def test_spend_up_and_down_insights(client, owner):
    await _set_opening(client, owner, "100000")
    today = local_today()
    current = _month_start(today)
    # this 16000, last 12800 (+25%), closed total 60000 => avg 10000 (+60%).
    await _add(client, owner, _shift_month(current, -6), "out", "47200", "feed", enterprise="Livestock")
    await _add(client, owner, _shift_month(current, -1), "out", "12800", "feed", enterprise="Livestock")
    await _add(client, owner, today, "out", "16000", "feed", enterprise="Livestock")
    body = await _dash(client, owner, "enterprise")
    assert len(body["insights"]) == 1
    up = body["insights"][0]
    assert up["kind"] == "spend_up"
    assert up["group"] == "Livestock"
    assert _d(up["amount"]) == Decimal("16000")
    assert _d(up["diff"]) == Decimal("3200")
    assert _d(up["pct"]) == Decimal("25.0")
    assert up["en"] == (
        "Livestock spending is ฿16,000 this month, up 25% on the same days last month "
        "and above the 6-month average of ฿10,000 for these days."
    )
    assert "เดือนนี้ใช้จ่ายเรื่องLivestock ฿16,000" in up["th"]
    assert "เพิ่มขึ้น 25% จากช่วงเดียวกันเดือนที่แล้ว" in up["th"]
    assert "สูงกว่าค่าเฉลี่ย 6 เดือนของช่วงเดียวกันที่ ฿10,000" in up["th"]

    # Down case: only the last-month piece is meaningful (average diff is 466.67 < 500).
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await session.commit()
    await _add(client, owner, _shift_month(current, -1), "out", "2000", "feed", enterprise="Livestock")
    await _add(client, owner, today, "out", "800", "feed", enterprise="Livestock")
    body = await _dash(client, owner, "enterprise")
    down = body["insights"][0]
    assert down["kind"] == "spend_down"
    assert down["en"] == "Livestock spending is ฿800 this month, down 60% on the same days last month."
    assert _d(down["diff"]) == Decimal("-1200")
    assert _d(down["pct"]) == Decimal("-60.0")
    assert "ลดลง 60% จากช่วงเดียวกันเดือนที่แล้ว" in down["th"]


async def test_income_insight_and_down_case(client, owner):
    await _set_opening(client, owner, "0")
    today = local_today()
    last = _shift_month(_month_start(today), -1)
    await _add(client, owner, last, "in", "1000", "crop_sales", enterprise="Field")
    await _add(client, owner, today, "in", "2000", "crop_sales", enterprise="Field")
    body = await _dash(client, owner)
    assert len(body["insights"]) == 1
    inc = body["insights"][0]
    assert inc["kind"] == "income"
    assert inc["en"] == "Money in this month is ฿2,000, up 100% on the same days last month."
    assert _d(inc["amount"]) == Decimal("2000")
    assert _d(inc["diff"]) == Decimal("1000")
    assert _d(inc["pct"]) == Decimal("100.0")
    assert "เพิ่มขึ้น 100% จากช่วงเดียวกันเดือนที่แล้ว" in inc["th"]

    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await session.commit()
    await _add(client, owner, last, "in", "2000", "crop_sales", enterprise="Field")
    await _add(client, owner, today, "in", "800", "crop_sales", enterprise="Field")
    body = await _dash(client, owner)
    down = body["insights"][0]
    assert down["kind"] == "income"
    assert down["en"] == "Money in this month is ฿800, down 60% on the same days last month."
    assert _d(down["diff"]) == Decimal("-1200")
    assert "ลดลง 60% จากช่วงเดียวกันเดือนที่แล้ว" in down["th"]


async def test_insight_skips_unassigned_and_cash_count_and_caps_at_two(client, owner):
    await _set_opening(client, owner, "10000")
    today = local_today()
    last = _shift_month(_month_start(today), -1)
    # Unassigned spending doubles, but an unassigned group is not a useful callout.
    await _add(client, owner, last, "out", "1000", "feed")
    await _add(client, owner, today, "out", "2000", "feed")
    body = await _dash(client, owner, "enterprise")
    assert body["insights"] == []

    # Category mode: cash_count adjustments never become spending insights.
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await session.commit()
    await _set_opening(client, owner, "100000")
    await _add(client, owner, last, "out", "5000", "cash_count", enterprise="Cash")
    await _add(client, owner, today, "out", "20000", "cash_count", enterprise="Cash")
    await _add(client, owner, last, "out", "1000", "feed", enterprise="Feed")
    await _add(client, owner, today, "out", "2000", "feed", enterprise="Feed")
    cat = await _dash(client, owner, "category")
    assert [i["kind"] for i in cat["insights"]] == ["spend_up"]
    assert cat["insights"][0]["group"] == "feed"
    assert "Feed spending is ฿2,000 this month" in cat["insights"][0]["en"]
    assert "อาหารสัตว์" in cat["insights"][0]["th"]

    # Priority and cap: shortfall, then the biggest spend change; income is third and dropped.
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry))
        await session.commit()
    await _set_opening(client, owner, "100")
    await _add(client, owner, today + timedelta(days=2), "out", "1500", "feed", enterprise="Feed")
    await _add(client, owner, last, "out", "1000", "feed", enterprise="Feed")
    await _add(client, owner, today, "out", "2000", "feed", enterprise="Feed")
    await _add(client, owner, last, "in", "1000", "crop_sales", enterprise="Feed")
    await _add(client, owner, today, "in", "3000", "crop_sales", enterprise="Feed")
    body = await _dash(client, owner, "enterprise")
    assert len(body["insights"]) == 2
    assert [i["kind"] for i in body["insights"]] == ["shortfall", "spend_up"]
    assert body["insights"][0]["window"] == "7d"
    assert _d(body["insights"][0]["amount"]) == Decimal("400")


async def test_forecast_shows_midweek_low_point(client, owner):
    """N2: end-of-window balance can be positive while a mid-week deficit needs cash."""
    await _set_opening(client, owner, "1000")
    today = local_today()
    # Monday opening 1000; Wednesday out 1200; Saturday in 1200 -> 7d ends +1000 but midweek -200.
    await _add(client, owner, today + timedelta(days=2), "out", "1200", "feed")
    await _add(client, owner, today + timedelta(days=5), "in", "1200", "crop_sales")
    body = await _dash(client, owner, "category")
    seven = _window(body, "7d")
    assert _d(seven["shortfall"]) == Decimal("0")
    assert _d(seven["projected_balance"]) == Decimal("1000")
    assert _d(seven["max_shortfall"]) == Decimal("200")
    assert seven["first_short_date"] == str(today + timedelta(days=2))
    # 1-day window misses Wednesday entirely.
    one = _window(body, "1d")
    assert one["first_short_date"] is None and _d(one["max_shortfall"]) == Decimal("0")
    # Shortfall insight surfaces the midweek gap on the earliest affected window.
    assert body["insights"][0]["kind"] == "shortfall"
    assert body["insights"][0]["window"] == "7d" and _d(body["insights"][0]["amount"]) == Decimal("200")
    # The empty-plans case reports no short day and zero gap (see below).


async def test_forecast_negative_opening_marks_first_day_short(client, owner):
    await _set_opening(client, owner, "-100")
    body = await _dash(client, owner, "category")
    today = local_today()
    for key in ("1d", "7d", "30d", "90d"):
        w = _window(body, key)
        assert _d(w["max_shortfall"]) == Decimal("100")
        assert w["first_short_date"] == str(today + timedelta(days=1))
        assert _d(w["shortfall"]) == Decimal("100")
