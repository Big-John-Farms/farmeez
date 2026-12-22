"""Money page server: series buckets (day/month/year, last year beside) and entry paging.

The database is shared with other tests, so every series assertion compares with the
baseline taken before this test adds its own rows (a delta), and entry queries filter
to this test's notes.
"""

import uuid
from datetime import date, timedelta
from decimal import Decimal

import pytest
from sqlalchemy import delete

from app.db import SessionLocal
from app.models import CashEntry
from app.services.scheduler import local_today

MARK = "MSERIES"


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry).where(CashEntry.note.like(f"{MARK}%")))
        await session.commit()


async def _entry(client, owner, day, direction, amount, note=""):
    r = await client.post(
        "/api/cash-entries", headers=owner,
        json={"day": str(day), "direction": direction, "amount": amount, "category": "other",
              "note": f"{MARK} {note} {uuid.uuid4().hex[:4]}"},
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _series(client, owner, unit):
    r = await client.get(f"/api/money/series?unit={unit}", headers=owner)
    assert r.status_code == 200, r.text
    return r.json()


def _period(series, start):
    return next(p for p in series["periods"] if p["start"] == str(start))


def _delta(before, after, start, field):
    old = _period(before, start)[field] if any(p["start"] == str(start) for p in before["periods"]) else "0"
    return Decimal(_period(after, start)[field]) - Decimal(old)


async def test_worker_cannot_read_money_series(client, worker):
    r = await client.get("/api/money/series", headers=worker["headers"])
    assert r.status_code == 403


async def test_series_day_month_year_edges_leap_day_and_future(client, owner):
    today = local_today()
    before = {unit: await _series(client, owner, unit) for unit in ("day", "month", "year")}
    await _entry(client, owner, date(2024, 2, 29), "in", "100", "leap")
    await _entry(client, owner, date(2025, 12, 10), "out", "20", "old year end")
    await _entry(client, owner, date(2026, 1, 1), "in", "10", "new year")
    await _entry(client, owner, today, "out", "5", "today")
    future = today + timedelta(days=5)
    if future.year == today.year:
        await _entry(client, owner, future, "in", "999", "planned")
    after = {unit: await _series(client, owner, unit) for unit in ("day", "month", "year")}

    year, prev_year = after["year"], before["year"]
    assert len(year["periods"]) == 3
    assert _delta(prev_year, year, date(today.year, 1, 1), "in") == Decimal("10")  # future 999 excluded
    assert _delta(prev_year, year, date(today.year, 1, 1), "out") == Decimal("5")
    assert _delta(prev_year, year, date(today.year, 1, 1), "net") == Decimal("5")
    assert _delta(prev_year, year, date(2024, 1, 1), "in") == Decimal("100")  # 29 Feb lands in its year
    assert _period(year, date(2024, 1, 1))["previous_year"] is None  # no records, not an invented zero

    month, prev_month = after["month"], before["month"]
    assert len(month["periods"]) == 12
    this_month = today.replace(day=1)
    assert _delta(prev_month, month, this_month, "out") == Decimal("5")
    dec_prev = _period(month, this_month)["previous_year"]
    dec_old = _period(prev_month, this_month)["previous_year"]
    assert Decimal(dec_prev["out"]) - Decimal(dec_old["out"] if dec_old else 0) == Decimal("20")
    assert _delta(prev_month, month, date(2026, 1, 1), "in") == Decimal("10")

    day, prev_day = after["day"], before["day"]
    assert len(day["periods"]) == 30 and day["periods"][-1]["start"] == str(today)
    assert _delta(prev_day, day, today, "out") == Decimal("5")


async def test_entries_filters_sort_and_paging_agree_with_totals(client, owner):
    today = local_today()
    await _entry(client, owner, today - timedelta(days=3), "out", "11")
    await _entry(client, owner, today - timedelta(days=2), "out", "7")
    await _entry(client, owner, today - timedelta(days=1), "out", "30")
    await _entry(client, owner, today, "in", "50")

    all_out = (await client.get(f"/api/cash-entries?q={MARK}&direction=out", headers=owner)).json()
    total = sum(Decimal(str(e["amount"])) for e in all_out)
    # Amount sorts by signed amount (money in positive, money out negative),
    # so ascending on "out" shows the biggest spending first.
    first = (await client.get(
        f"/api/cash-entries?q={MARK}&direction=out&sort=amount&order=asc&limit=2&offset=0", headers=owner
    )).json()
    second = (await client.get(
        f"/api/cash-entries?q={MARK}&direction=out&sort=amount&order=asc&limit=2&offset=2", headers=owner
    )).json()
    assert [Decimal(str(e["amount"])) for e in first] == [Decimal("30"), Decimal("11")]
    assert sum(Decimal(str(e["amount"])) for e in first + second) == total
    assert len((await client.get(f"/api/cash-entries?q={MARK}", headers=owner)).json()) == 4
    # Old clients without new parameters still get the whole list in today's shape.
    plain = (await client.get("/api/cash-entries", headers=owner)).json()
    assert isinstance(plain, list) and all("amount" in e and "day" in e for e in plain)

    csv = await client.get(f"/api/money/export.csv?q={MARK}&direction=out", headers=owner)
    assert csv.status_code == 200
    assert len([x for x in csv.text.splitlines() if x]) == 1 + len(all_out)  # header + rows


async def test_totals_match_the_same_filters_as_the_table(client, owner):
    today = local_today()
    await _entry(client, owner, today, "in", "40")
    await _entry(client, owner, today - timedelta(days=1), "out", "15")
    await _entry(client, owner, today - timedelta(days=2), "out", "5")
    out_totals = (await client.get(f"/api/money/cash-totals?q={MARK}&direction=out", headers=owner)).json()
    assert Decimal(out_totals["out"]) == Decimal("20") and Decimal(out_totals["in"]) == Decimal("0")
    assert Decimal(out_totals["net"]) == Decimal("-20") and out_totals["count"] == 2
    page = (await client.get(
        f"/api/cash-entries?q={MARK}&direction=out&sort=amount&order=desc&limit=1", headers=owner
    )).json()
    assert len(page) == 1
    all_totals = (await client.get(f"/api/money/cash-totals?q={MARK}", headers=owner)).json()
    assert Decimal(all_totals["in"]) == Decimal("40") and Decimal(all_totals["net"]) == Decimal("20")
