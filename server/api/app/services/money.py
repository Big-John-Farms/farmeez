"""Cash book maths and the link from sale/purchase logs to cash entries.

A log carrying ``details.amount_thb`` gets exactly one cash entry (created by
``sync_log_cash`` and by the reconcile job). ``details.cash_direction``
(in/out), ``details.cash_category``, ``details.buyer`` and
``details.enterprise`` tune the entry; a sale defaults to money in /
crop_sales, anything else defaults to money out / other.
"""

import calendar
import uuid
from datetime import UTC, date, datetime, timedelta
from decimal import ROUND_HALF_UP, Decimal

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.models import Asset, CashEntry, Category, Log, Sale
from app.services import settings_store, texts
from app.services import treatment_holds as holds
from app.services.farm_day import farm_day, farm_today
from app.services.money_format import format_money

ZERO = Decimal("0")


def dec(value) -> Decimal:
    return Decimal(str(value or 0))


async def _category_exists(session: AsyncSession, code: str) -> bool:
    return (await session.get(Category, code)) is not None


async def opening_balance(session: AsyncSession) -> Decimal:
    return dec(await settings_store.get(session, "cash_opening_balance"))


async def _entries(session: AsyncSession, start: date | None = None, end: date | None = None):
    stmt = select(CashEntry).where(CashEntry.deleted_at.is_(None))
    if start:
        stmt = stmt.where(CashEntry.day >= start)
    if end:
        stmt = stmt.where(CashEntry.day <= end)
    return list((await session.execute(stmt)).scalars().all())


def _signed(rows) -> tuple[Decimal, Decimal, Decimal]:
    total_in = sum((dec(r.amount) for r in rows if r.direction == "in"), ZERO)
    total_out = sum((dec(r.amount) for r in rows if r.direction == "out"), ZERO)
    return total_in, total_out, total_in - total_out


async def cash_on_hand(session: AsyncSession, upto: date | None = None) -> Decimal:
    rows = await _entries(session, end=upto)
    return await opening_balance(session) + _signed(rows)[2]


def _week_total(rows, monday: date) -> dict:
    week = [r for r in rows if monday <= r.day <= monday + timedelta(days=6)]
    total_in, total_out, net = _signed(week)
    return {"in": total_in, "out": total_out, "net": net}


async def overview(session: AsyncSession, today: date) -> dict:
    rows = await _entries(session)
    opening = await opening_balance(session)
    # Cash on hand is the book up to today; future-dated entries are the plan.
    # (Counting every row in on_hand and adding planned rows again double-counted
    # the rest of this month and included next month in today's cash.)
    booked = [r for r in rows if r.day <= today]
    on_hand = opening + _signed(booked)[2]
    monday = today - timedelta(days=today.weekday())
    eom = date(today.year, today.month, calendar.monthrange(today.year, today.month)[1])
    planned = [r for r in rows if today < r.day <= eom]
    forecast = on_hand + _signed(planned)[2]
    key = "money_low" if on_hand < 0 else "money_ok"
    insight = texts.both(lambda lang: texts.t(key, lang, amount=format_money(on_hand)))
    return {
        "cash_on_hand": on_hand,
        "opening_balance": opening,
        # Week to date is booked cash only; future rows stay in the plan forecast.
        "this_week": _week_total(booked, monday),
        "next_week": _week_total(rows, monday + timedelta(days=7)),
        "forecast_eom": forecast,
        "insight": insight,
    }


def r_id(key: str):
    import uuid

    try:
        return uuid.UUID(key)
    except ValueError:
        return None


async def profit_rows(session: AsyncSession, group_by: str) -> list[dict]:
    rows = await _entries(session)
    assets = {}
    if group_by == "asset":
        assets = {
            a.id: a for a in (await session.execute(select(Asset))).scalars().all()
        }
    grouped: dict[str, dict] = {}
    for r in rows:
        if group_by == "category":
            key = r.category
        elif group_by == "asset":
            key = str(r.asset_id) if r.asset_id else "unassigned"
        else:  # enterprise
            key = r.enterprise or "unassigned"
        bucket = grouped.setdefault(key, {"key": key, "in": ZERO, "out": ZERO})
        bucket[r.direction] += dec(r.amount)
    out = []
    for key, bucket in grouped.items():
        label = key
        if group_by == "asset" and key != "unassigned":
            asset = assets.get(r_id(key))
            if asset:
                label = f"{asset.code} {asset.name}"
        out.append(
            {
                "key": key,
                "label": label,
                "in": bucket["in"],
                "out": bucket["out"],
                "net": bucket["in"] - bucket["out"],
            }
        )
    return sorted(out, key=lambda b: b["net"], reverse=True)


# ── Owner money dashboard: forecast windows, monthly trend, groups, insights ──
#
# Dates are farm-local. Future-dated entries (day > today) are the plan;
# entries up to today are booked cash. Forecast windows include days
# today+1 .. today+N inclusive. This month in the trend and by-group views
# counts booked entries only (today and earlier), while closed months are full.

CENT = Decimal("0.01")
PCT_STEP = Decimal("0.1")
FORECAST_WINDOWS = (("1d", 1), ("7d", 7), ("30d", 30), ("90d", 90))
TREND_MONTHS = 6
AVG_MONTHS = 6
INSIGHT_MIN_PCT = Decimal("20")
INSIGHT_MIN_BAHT = Decimal("500")
_WINDOW_WORDS_TH = {
    "1d": "1 วันข้างหน้า",
    "7d": "1 สัปดาห์ข้างหน้า",
    "30d": "1 เดือนข้างหน้า",
    "90d": "3 เดือนข้างหน้า",
}
_WINDOW_WORDS_EN = {
    "1d": "next day",
    "7d": "next week",
    "30d": "next month",
    "90d": "next 3 months",
}


def _month_start(d: date) -> date:
    return d.replace(day=1)


def _shift_month(d: date, months: int) -> date:
    index = d.year * 12 + (d.month - 1) + months
    return date(index // 12, index % 12 + 1, 1)


def _month_end(d: date) -> date:
    return _shift_month(d, 1) - timedelta(days=1)


def _month_key(d: date) -> str:
    return f"{d.year:04d}-{d.month:02d}"


def _amounts(total_in: Decimal, total_out: Decimal) -> dict:
    return {"in": total_in, "out": total_out, "net": total_in - total_out}


def _sum_range(rows, start: date, end: date) -> dict:
    chosen = [r for r in rows if start <= r.day <= end]
    total_in, total_out, _ = _signed(chosen)
    return _amounts(total_in, total_out)


def _pct(current: Decimal, base: Decimal) -> Decimal | None:
    if base == 0:
        return None
    return ((current - base) / base * 100).quantize(PCT_STEP, rounding=ROUND_HALF_UP)


def _change(current: Decimal, base: Decimal) -> dict:
    return {"diff": current - base, "pct": _pct(current, base)}


def _fmt_pct(value: Decimal) -> str:
    return f"{abs(value):.1f}".rstrip("0").rstrip(".") + "%"


def _summary(rows, today: date, opening: Decimal, on_hand: Decimal) -> dict:
    month_start = _month_start(today)
    last_start = _shift_month(month_start, -1)
    last_end = month_start - timedelta(days=1)
    monday = today - timedelta(days=today.weekday())
    eom = _month_end(today)
    forecast = on_hand + _signed([r for r in rows if today < r.day <= eom])[2]
    return {
        "today": today,
        "cash_on_hand": on_hand,
        "opening_balance": opening,
        "this_week": _sum_range(rows, monday, today),
        "this_month": _sum_range(rows, month_start, today),
        "last_month": _sum_range(rows, last_start, last_end),
        "forecast_eom": forecast,
        "month_key": _month_key(month_start),
        "last_month_key": _month_key(last_start),
    }


def _forecast_windows(rows, today: date, on_hand: Decimal) -> list[dict]:
    windows = []
    for key, days in FORECAST_WINDOWS:
        start = today + timedelta(days=1)
        end = today + timedelta(days=days)
        planned = sorted((r for r in rows if today < r.day <= end), key=lambda r: (r.day, str(r.id)))
        total_in, total_out, _ = _signed(planned)
        projected = on_hand + total_in - total_out
        shortfall = max(ZERO, total_out - on_hand - total_in)
        # Daily running balance: an end-of-window total can hide a mid-week
        # deficit (e.g. ฿1,000 -> -฿200 on Wednesday -> ฿1,000 on Saturday).
        by_day: dict[date, list] = {}
        for r in planned:
            by_day.setdefault(r.day, []).append(r)
        balance = on_hand
        lowest = on_hand
        first_short = start if balance < ZERO else None
        for day in sorted(by_day):
            for r in by_day[day]:
                amount = dec(r.amount)
                balance += amount if r.direction == "in" else -amount
            if balance < lowest:
                lowest = balance
            if balance < ZERO and first_short is None:
                first_short = day
        max_shortfall = max(ZERO, -lowest).quantize(CENT, rounding=ROUND_HALF_UP)
        windows.append(
            {
                "key": key,
                "days": days,
                "start": start,
                "end": end,
                "opening_cash": on_hand,
                "planned_in": total_in,
                "planned_out": total_out,
                "needed": total_out,
                "projected_balance": projected,
                "shortfall": shortfall,
                "first_short_date": first_short,
                "max_shortfall": max_shortfall,
                "items": [
                    {
                        "id": r.id,
                        "day": r.day,
                        "direction": r.direction,
                        "amount": dec(r.amount),
                        "category": r.category,
                        "note": r.note,
                        "enterprise": r.enterprise,
                    }
                    for r in planned
                ],
            }
        )
    return windows


def _monthly_trend(rows, today: date) -> list[dict]:
    current = _month_start(today)
    out = []
    for offset in range(-(TREND_MONTHS - 1), 1):
        start = _shift_month(current, offset)
        end = _month_end(start)
        if end > today:
            end = today
        totals = _sum_range(rows, start, end)
        out.append({"month": _month_key(start), **totals})
    return out


async def group_rows(session: AsyncSession, rows, today: date, group_by: str) -> list[dict]:
    """Per-group this month, last month and mean of the 6 closed months.

    The average always divides by 6 (a month without entries counts as zero).
    Groups active anywhere in the last 6 closed months or this month are shown,
    even when nothing happened this month. Current-month totals are booked only.
    """
    current = _month_start(today)
    last_start = _shift_month(current, -1)
    last_end = current - timedelta(days=1)
    avg_start = _shift_month(current, -AVG_MONTHS)
    assets: dict = {}
    if group_by == "asset":
        assets = {a.id: a for a in (await session.execute(select(Asset))).scalars().all()}
    buckets: dict[str, dict] = {}
    for r in rows:
        if r.day < avg_start or r.day > today:
            continue
        if group_by == "category":
            key = r.category
        elif group_by == "asset":
            key = str(r.asset_id) if r.asset_id else "unassigned"
        else:  # enterprise
            key = r.enterprise or "unassigned"
        bucket = buckets.setdefault(
            key, {"this": [ZERO, ZERO], "last": [ZERO, ZERO], "avg_sum": [ZERO, ZERO]}
        )
        amount = dec(r.amount)
        side = 0 if r.direction == "in" else 1
        if avg_start <= r.day <= last_end:
            bucket["avg_sum"][side] += amount
        if current <= r.day <= today:
            bucket["this"][side] += amount
        elif last_start <= r.day <= last_end:
            bucket["last"][side] += amount

    out = []
    for key, bucket in buckets.items():
        label = key
        if group_by == "asset" and key != "unassigned":
            asset = assets.get(r_id(key))
            if asset:
                label = f"{asset.code} {asset.name}"
        this_in, this_out = bucket["this"]
        last_in, last_out = bucket["last"]
        avg_in = (bucket["avg_sum"][0] / Decimal(AVG_MONTHS)).quantize(CENT, rounding=ROUND_HALF_UP)
        avg_out = (bucket["avg_sum"][1] / Decimal(AVG_MONTHS)).quantize(CENT, rounding=ROUND_HALF_UP)
        this_month = _amounts(this_in, this_out)
        last_month = _amounts(last_in, last_out)
        avg_month = _amounts(avg_in, avg_out)
        out.append(
            {
                "key": key,
                "label": label,
                "this_month": this_month,
                "last_month": last_month,
                "six_month_avg": avg_month,
                "out_vs_last": _change(this_out, last_out),
                "out_vs_avg": _change(this_out, avg_out),
                "in_vs_last": _change(this_in, last_in),
                "in_vs_avg": _change(this_in, avg_in),
            }
        )
    out.sort(
        key=lambda r: (
            -r["this_month"]["out"],
            -r["this_month"]["in"],
            -r["last_month"]["out"],
            r["key"],
        )
    )
    return out


def _meaningful(current: Decimal, base: Decimal, diff: Decimal, pct: Decimal | None) -> bool:
    """Only flag a change when it is big enough in baht and (when possible) percent."""
    if abs(diff) < INSIGHT_MIN_BAHT:
        return False
    if base == 0:
        return diff > 0
    return pct is not None and abs(pct) >= INSIGHT_MIN_PCT


def _shortfall_insight(forecast: list[dict]) -> dict | None:
    for window in forecast:
        amount = max(window.get("shortfall", ZERO), window.get("max_shortfall", ZERO))
        if amount > 0:
            key = window["key"]
            return {
                "kind": "shortfall",
                "en": f"You will be short {format_money(amount)} for the {_WINDOW_WORDS_EN[key]}.",
                "th": f"อีก {_WINDOW_WORDS_TH[key]} จะขาดเงิน {format_money(amount)}",
                "amount": amount,
                "diff": None,
                "pct": None,
                "group": None,
                "window": key,
            }
    return None


async def _spend_insight(session: AsyncSession, groups: list[dict], group_by: str) -> dict | None:
    best = None
    best_score = None
    for row in groups:
        key = row["key"]
        if not key or key == "unassigned":
            continue
        if group_by == "category" and key == "cash_count":
            continue
        this_out = row["this_month"]["out"]
        last_out = row["last_month"]["out"]
        avg_out = row["six_month_avg"]["out"]
        last_ok = _meaningful(this_out, last_out, row["out_vs_last"]["diff"], row["out_vs_last"]["pct"])
        avg_ok = avg_out > 0 and _meaningful(
            this_out, avg_out, row["out_vs_avg"]["diff"], row["out_vs_avg"]["pct"]
        )
        if not (last_ok or avg_ok):
            continue
        diff_ref = row["out_vs_last"]["diff"] if last_ok else row["out_vs_avg"]["diff"]
        score = (
            this_out,
            max(
                abs(row["out_vs_last"]["diff"]) if last_ok else ZERO,
                abs(row["out_vs_avg"]["diff"]) if avg_ok else ZERO,
            ),
        )
        if best is None or score > best_score:
            best = (row, last_ok, avg_ok, "spend_up" if diff_ref > 0 else "spend_down")
            best_score = score
    if best is None:
        return None
    row, last_ok, avg_ok, kind = best
    key = row["key"]

    if group_by == "category":
        cat = await session.get(Category, key)
        name_en = cat.name_en if cat else key
        name_th = cat.name_th if cat else name_en
    elif group_by == "asset":
        asset = await session.get(Asset, r_id(key)) if r_id(key) else None
        if asset:
            name_en = f"{asset.code} {asset.name}"
            name_th = f"{asset.code} {asset.name_th or asset.name}"
        else:
            name_en = name_th = row["label"]
    else:
        name_en = name_th = key

    last_piece_en = last_piece_th = None
    if last_ok:
        diff = row["out_vs_last"]["diff"]
        pct = row["out_vs_last"]["pct"]
        if pct is not None:
            word_en = "up" if diff > 0 else "down"
            word_th = "เพิ่มขึ้น" if diff > 0 else "ลดลง"
            last_piece_en = f"{word_en} {_fmt_pct(pct)} on the same days last month"
            last_piece_th = f"{word_th} {_fmt_pct(pct)} จากช่วงเดียวกันเดือนที่แล้ว"
        else:
            last_piece_en = "up from nothing on the same days last month"
            last_piece_th = "เพิ่มขึ้นจากช่วงเดียวกันเดือนที่แล้วที่ไม่มีรายจ่าย"

    avg_piece_en = avg_piece_th = None
    avg_out = row["six_month_avg"]["out"]
    if avg_ok:
        if row["out_vs_avg"]["diff"] > 0:
            avg_piece_en = f"above the 6-month average of {format_money(avg_out)} for these days"
            avg_piece_th = f"สูงกว่าค่าเฉลี่ย 6 เดือนของช่วงเดียวกันที่ {format_money(avg_out)}"
        else:
            avg_piece_en = f"below the 6-month average of {format_money(avg_out)} for these days"
            avg_piece_th = f"ต่ำกว่าค่าเฉลี่ย 6 เดือนของช่วงเดียวกันที่ {format_money(avg_out)}"

    pieces_en = [p for p in (last_piece_en, avg_piece_en) if p]
    pieces_th = [p for p in (last_piece_th, avg_piece_th) if p]
    this_out = row["this_month"]["out"]
    reference = row["out_vs_last"] if last_ok else row["out_vs_avg"]
    return {
        "kind": kind,
        "en": f"{name_en} spending is {format_money(this_out)} this month, {' and '.join(pieces_en)}.",
        "th": f"เดือนนี้ใช้จ่ายเรื่อง{name_th} {format_money(this_out)} {' และ'.join(pieces_th)}",
        "amount": this_out,
        "diff": reference["diff"],
        "pct": reference["pct"],
        "group": key,
        "window": None,
    }


def _income_insight(summary: dict) -> dict | None:
    this_in = summary["this_month"]["in"]
    last_in = summary["last_month"]["in"]
    diff = this_in - last_in
    pct = _pct(this_in, last_in)
    if not _meaningful(this_in, last_in, diff, pct):
        return None
    if pct is not None:
        if diff > 0:
            en = f"Money in this month is {format_money(this_in)}, up {_fmt_pct(pct)} on the same days last month."
            th = f"เดือนนี้มีเงินเข้า {format_money(this_in)} เพิ่มขึ้น {_fmt_pct(pct)} จากช่วงเดียวกันเดือนที่แล้ว"
        else:
            en = f"Money in this month is {format_money(this_in)}, down {_fmt_pct(pct)} on the same days last month."
            th = f"เดือนนี้มีเงินเข้า {format_money(this_in)} ลดลง {_fmt_pct(pct)} จากช่วงเดียวกันเดือนที่แล้ว"
    else:
        en = f"Money in this month is {format_money(this_in)}, up from nothing on the same days last month."
        th = f"เดือนนี้มีเงินเข้า {format_money(this_in)} เพิ่มขึ้นจากช่วงเดียวกันเดือนที่แล้วที่ไม่มีเงินเข้า"
    return {
        "kind": "income",
        "en": en,
        "th": th,
        "amount": this_in,
        "diff": diff,
        "pct": pct,
        "group": None,
        "window": None,
    }


def _same_days(rows, today: date) -> list:
    """Earlier months cut to the days this month has had so far, so the sentences compare like with like."""
    month_start = _month_start(today)
    if today == _month_end(today):
        return rows
    return [r for r in rows if r.day >= month_start or r.day.day <= today.day]


async def dashboard(session: AsyncSession, today: date, group_by: str = "category") -> dict:
    """One payload for the Money page: summary, forecast, trend, groups, insights."""
    rows = await _entries(session)
    opening = await opening_balance(session)
    booked = [r for r in rows if r.day <= today]
    on_hand = opening + _signed(booked)[2]
    summary = _summary(rows, today, opening, on_hand)
    forecast = _forecast_windows(rows, today, on_hand)
    monthly = _monthly_trend(rows, today)
    groups = await group_rows(session, rows, today, group_by)
    insights = []
    shortfall = _shortfall_insight(forecast)
    if shortfall is not None:
        insights.append(shortfall)
    fair = _same_days(rows, today)
    spend = await _spend_insight(session, await group_rows(session, fair, today, group_by), group_by)
    if spend is not None:
        insights.append(spend)
    if len(insights) < 2:
        income = _income_insight(_summary(fair, today, opening, on_hand))
        if income is not None:
            insights.append(income)
    return {
        "group_by": group_by,
        "summary": summary,
        "forecast": forecast,
        "monthly": monthly,
        "by_group": groups,
        "insights": insights[:2],
    }


async def sync_log_cash(session: AsyncSession, log: Log) -> CashEntry | None:
    existing_sale = (
        await session.execute(select(Sale.id).where(Sale.log_id == log.id))
    ).first()
    if existing_sale is not None:
        # The Sale owns this money now (B2.3): never post or rewrite cash from the
        # old log again. The sale's payment keeps the one linked cash entry.
        entry = (
            await session.execute(
                select(CashEntry).where(CashEntry.log_id == log.id).order_by(CashEntry.rev.desc())
            )
        ).scalars().first()
        return entry
    if await holds.sale_log_block_reason(session, log):
        # A sale record made during a treatment hold is kept as evidence, but
        # its money is quarantined until a person reviews the hold.
        return None
    details = log.details or {}
    amount = dec(details.get("amount_thb"))
    if amount <= 0:
        return None
    direction = details.get("cash_direction")
    if direction not in ("in", "out"):
        direction = "in" if log.type == "sale" else "out"
    category = str(details.get("cash_category") or ("crop_sales" if log.type == "sale" else "other"))
    if not await _category_exists(session, category):
        category = "other"
    note = f"Buyer: {details['buyer']}" if details.get("buyer") else (log.notes or None)
    day = farm_day(log.timestamp) or farm_today()
    entries = list(
        (
            await session.execute(
                select(CashEntry).where(CashEntry.log_id == log.id).order_by(CashEntry.rev.desc())
            )
        ).scalars()
    )
    existing = entries[0] if entries else None
    if existing is not None:
        if existing.deleted_at is not None:
            # Removed by the owner: reconcile must not bring it back.
            return None
        if existing.edited:
            # The owner fixed this entry; later reconciles leave every field alone.
            return existing
    if existing is None:
        entry = CashEntry(
            day=day,
            direction=direction,
            amount=amount,
            category=category,
            note=note,
            log_id=log.id,
            enterprise=details.get("enterprise") or None,
            asset_id=log.primary_asset_id,
            created_by=log.created_by,
        )
        session.add(entry)
    else:
        entry = existing
        entry.day = day
        entry.direction = direction
        entry.amount = amount
        entry.category = category
        entry.note = note
        entry.enterprise = details.get("enterprise") or entry.enterprise
        entry.asset_id = log.primary_asset_id or entry.asset_id
    await session.commit()
    await session.refresh(entry)
    return entry


async def _chain_has_live_cash(session: AsyncSession, log_id) -> bool:
    seen: set = set()
    frontier = [log_id]
    while frontier:
        current = frontier.pop(0)
        if current in seen:
            continue
        seen.add(current)
        replacement_ids = (
            await session.execute(
                select(Log.id).where(Log.supersedes_id == current)
            )
        ).scalars().all()
        for rid in replacement_ids:
            has_entry = (
                await session.execute(
                    select(CashEntry.id).where(
                        CashEntry.log_id == rid,
                        CashEntry.deleted_at.is_(None),
                    )
                )
            ).first()
            if has_entry is not None:
                return True
            frontier.append(rid)
    return False


async def reconcile_cash(session: AsyncSession) -> int:
    """Create/update cash entries for logs carrying an amount, once each."""
    logs = (
        await session.execute(
            select(Log).where(
                Log.status == "done",
                Log.deleted_at.is_(None),
                Log.superseded.is_(False),
                Log.details["amount_thb"].astext.is_not(None),
            )
        )
    ).scalars().all()
    created = 0
    for log in logs:
        before = (
            await session.execute(select(CashEntry.id).where(CashEntry.log_id == log.id))
        ).first()
        entry = await sync_log_cash(session, log)
        if entry is not None and before is None:
            created += 1
    # A superseded log was replaced by an edit; its cash entry must not post.
    stale = (await session.execute(
        select(CashEntry).join(Log, CashEntry.log_id == Log.id).where(
            Log.superseded.is_(True),
            CashEntry.deleted_at.is_(None),
            CashEntry.edited.is_(False),
        )
    )).scalars().all()
    now = datetime.now(UTC)
    for entry in stale:
        # Only remove the stale entry when a replacement log in its chain
        # actually has a live cash entry (H51b/D3): if the latest replacement
        # has no amount, the original entry stays (nothing superseded it in
        # money terms). Follow the whole chain: A->B->C where B never posted
        # must still remove A when C has a live entry.
        log = await session.get(Log, entry.log_id)
        if log is not None and await _chain_has_live_cash(session, log.id):
            entry.deleted_at = now
    if stale:
        await session.commit()
    return created


async def run_cash_job(session: AsyncSession, now) -> int:
    return await reconcile_cash(session)


async def cash_count(
    session: AsyncSession, counted: Decimal, day: date, note, actor_id, entry_id=None
) -> CashEntry | None:
    """One count at a time, so a double tap cannot book the same difference twice. The caller commits."""
    await session.execute(select(func.pg_advisory_xact_lock(func.hashtext("cash_count"))))
    expected = await cash_on_hand(session, upto=day)
    diff = counted - expected
    if diff == 0:
        return None
    entry = CashEntry(
        **({"id": entry_id} if entry_id else {}),
        day=day,
        direction="in" if diff > 0 else "out",
        amount=abs(diff),
        category="cash_count",
        note=note or "Cash count adjustment",
        created_by=actor_id,
    )
    session.add(entry)
    await session.flush()
    return entry


def _shift_year(d: date, years: int) -> date:
    """Same calendar day another year, 29 Feb -> 28 Feb on a non-leap year."""
    try:
        return d.replace(year=d.year + years)
    except ValueError:
        return d.replace(year=d.year + years, day=28)


def _series_buckets(unit: str, today: date) -> list[tuple[date, date]]:
    if unit == "day":
        return [(today - timedelta(days=i), today - timedelta(days=i)) for i in range(29, -1, -1)]
    if unit == "month":
        first = _month_start(today)
        return [(_shift_month(first, -i), _month_end(_shift_month(first, -i))) for i in range(11, -1, -1)]
    return [(date(y, 1, 1), date(y, 12, 31)) for y in (today.year - 2, today.year - 1, today.year)]


def _series_previous(unit: str, start: date, end: date) -> tuple[date, date]:
    if unit == "day":
        return _shift_year(start, -1), _shift_year(end, -1)
    if unit == "month":
        prev_start = _shift_month(start, -12)
        return prev_start, _month_end(prev_start)
    return date(start.year - 1, 1, 1), date(start.year - 1, 12, 31)


async def _day_sums(session: AsyncSession, start: date, end: date) -> list[tuple[date, str, Decimal]]:
    """Money per day and direction, added up by the database."""
    rows = await session.execute(
        select(CashEntry.day, CashEntry.direction, func.sum(CashEntry.amount))
        .where(CashEntry.deleted_at.is_(None), CashEntry.day >= start, CashEntry.day <= end)
        .group_by(CashEntry.day, CashEntry.direction)
    )
    return [(day, direction, dec(amount)) for day, direction, amount in rows]


async def series(session: AsyncSession, unit: str, today: date) -> dict:
    """Buckets for the money chart: happened amounts, and last year beside them.

    Planned (future) entries are never counted as happened. A period with no
    earlier records returns ``previous_year: null`` (the page says "no records"
    instead of drawing a zero). Sums are Decimal; days are farm days.
    """
    buckets = _series_buckets(unit, today)
    sums = await _day_sums(session, _series_previous(unit, *buckets[0])[0], today)

    def total(start: date, end: date) -> dict | None:
        mine = [(d, a) for day, d, a in sums if start <= day <= end]
        if not mine:
            return None
        money_in = sum((a for d, a in mine if d == "in"), ZERO)
        money_out = sum((a for d, a in mine if d == "out"), ZERO)
        return {"in": str(money_in), "out": str(money_out), "net": str(money_in - money_out)}

    periods = []
    for start, end in buckets:
        now = total(start, end)
        # A period still running is set against the same number of days last year.
        before = _series_previous(unit, start, end)
        if end > today:
            before = (before[0], min(before[1], before[0] + (today - start)))
        periods.append(
            {
                "start": start.isoformat(),
                "end": end.isoformat(),
                "so_far": end > today,
                "has_data": now is not None,
                **(now or {"in": "0", "out": "0", "net": "0"}),
                "previous_year": total(*before),
            }
        )
    return {"unit": unit, "today": today.isoformat(), "periods": periods}


def compare_ranges(unit: str, start: date, end: date, today: date) -> dict:
    """The shown period, the one before it, and the same one last year.

    A period that is still running is compared with the same number of days, so
    21 days of December are never set against a full November.
    """
    if unit == "all":
        return {"current": (start, min(end, today)), "previous": None, "last_year": None}
    if unit == "month":
        prev = (_shift_month(start, -1), _month_end(_shift_month(start, -1)))
    elif unit == "year":
        prev = (_shift_year(start, -1), _shift_year(end, -1))
    else:
        days = (end - start).days + 1
        prev = (start - timedelta(days=days), end - timedelta(days=days))
    if unit == "week":  # same weekdays
        last_year = (start - timedelta(days=364), end - timedelta(days=364))
    elif unit == "month":
        last_year = _series_previous("month", start, end)
    else:
        last_year = (_shift_year(start, -1), _shift_year(end, -1))
    if start <= today < end:
        done = (today - start).days
        prev = (prev[0], min(prev[1], prev[0] + timedelta(days=done)))
        last_year = (last_year[0], min(last_year[1], last_year[0] + timedelta(days=done)))
    return {
        "current": (start, min(end, today)),
        "previous": prev,
        "last_year": None if unit == "year" else last_year,  # for a year both are the same
    }


async def compare_groups(
    session: AsyncSession, unit: str, start: date, end: date, today: date, group_by: str
) -> dict:
    """Money per group for a period, with the period before and last year alongside."""
    column = {"category": CashEntry.category, "enterprise": CashEntry.enterprise, "asset": CashEntry.asset_id}[group_by]
    ranges = compare_ranges(unit, start, end, today)
    sums: dict[str, dict | None] = {}
    for name, span in ranges.items():
        if span is None:
            sums[name] = None
            continue
        rows = (
            await session.execute(
                select(column, CashEntry.direction, func.sum(CashEntry.amount))
                .where(CashEntry.deleted_at.is_(None), CashEntry.day >= span[0], CashEntry.day <= span[1])
                .group_by(column, CashEntry.direction)
            )
        ).all()
        found: dict[str, dict[str, Decimal]] = {}
        for key, direction, amount in rows:
            found.setdefault(str(key) if key else "unassigned", {"in": ZERO, "out": ZERO})[direction] += dec(amount)
        # No records at all in that period: unknown, not zero.
        sums[name] = found or None
    labels: dict[str, str] = {}
    if group_by == "asset":
        ids = {uuid.UUID(k) for part in sums.values() if part for k in part if k != "unassigned"}
        if ids:
            assets = (await session.execute(select(Asset).where(Asset.id.in_(ids)))).scalars()
            labels = {str(a.id): a.name for a in assets}

    def amounts(part: dict | None, key: str) -> dict | None:
        if part is None:
            return None
        row = part.get(key, {"in": ZERO, "out": ZERO})
        return {"in": str(row["in"]), "out": str(row["out"]), "net": str(row["in"] - row["out"])}

    keys = sorted({k for part in sums.values() if part for k in part})
    return {
        "unit": unit,
        "group_by": group_by,
        "so_far": start <= today < end,
        "ranges": {
            name: {"start": span[0].isoformat(), "end": span[1].isoformat()} if span else None
            for name, span in ranges.items()
        },
        "groups": [
            {
                "key": key,
                "label": labels.get(key, key),
                **{name: amounts(sums[name], key) for name in ("current", "previous", "last_year")},
            }
            for key in keys
        ],
    }
