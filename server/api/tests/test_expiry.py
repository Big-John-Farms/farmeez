"""H4: stock expiry warnings - one alert per item, warning only, resolved when they stop applying."""

import uuid
from datetime import UTC, date, datetime, time, timedelta
from zoneinfo import ZoneInfo

import pytest
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import Alert, Asset, Setting, StockMove
from app.services import expiry, stock as stock_svc
from app.services.farm_day import farm_today

TZ = ZoneInfo("Asia/Bangkok")
ITEMS: list[uuid.UUID] = []


@pytest.fixture(autouse=True)
async def _clean_expiry():
    yield
    async with SessionLocal() as session:
        if ITEMS:
            await session.execute(delete(Alert).where(Alert.device_serial.in_([f"stock:{i}" for i in ITEMS])))
            await session.execute(delete(StockMove).where(StockMove.item_asset_id.in_(ITEMS)))
            await session.execute(delete(Asset).where(Asset.id.in_(ITEMS)))
        await session.execute(delete(Setting).where(Setting.key == expiry._STATE_KEY))
        await session.commit()
    ITEMS.clear()


async def _item(details: dict, delta: float = 10.0) -> uuid.UUID:
    async with SessionLocal() as session:
        tag = uuid.uuid4().hex[:6]
        asset = Asset(type="inventory", name=f"Expiry test {tag}", code=f"EXP-{tag}", details=details)
        session.add(asset)
        await session.flush()
        session.add(StockMove(item_asset_id=asset.id, delta=delta, unit="kg", reason="adjustment", day=farm_today()))
        await session.flush()
        await session.commit()
        ITEMS.append(asset.id)
        return asset.id


def _noon() -> datetime:
    return datetime.combine(farm_today(), time(12), TZ).astimezone(UTC)


async def _run(now: datetime | None = None) -> None:
    async with SessionLocal() as session:
        await expiry.run_expiry_job(session, now or _noon())


async def _reset_day() -> None:
    async with SessionLocal() as session:
        await session.execute(delete(Setting).where(Setting.key == expiry._STATE_KEY))
        await session.commit()


async def _open(item_id: uuid.UUID) -> list[Alert]:
    async with SessionLocal() as session:
        return list(
            (
                await session.execute(
                    select(Alert).where(
                        Alert.device_serial == f"stock:{item_id}", Alert.resolved_at.is_(None)
                    )
                )
            ).scalars()
        )


async def _set_date(item_id: uuid.UUID, value: str | None) -> None:
    async with SessionLocal() as session:
        asset = await session.get(Asset, item_id)
        details = dict(asset.details or {})
        inventory = dict(details.get("inventory") or {})
        if value is None:
            inventory.pop("expiry_date", None)
        else:
            inventory["expiry_date"] = value
        details["inventory"] = inventory
        asset.details = details
        await session.commit()


async def test_8_7_0_and_minus_1_days():
    today = farm_today()
    far = await _item({"inventory": {"expiry_date": (today + timedelta(days=8)).isoformat()}})
    edge = await _item({"inventory": {"expiry_date": (today + timedelta(days=7)).isoformat()}})
    now = await _item({"inventory": {"expiry_date": today.isoformat()}})
    past = await _item({"inventory": {"expiry_date": (today - timedelta(days=1)).isoformat()}})
    await _run()
    assert await _open(far) == []
    assert (await _open(edge))[0].value == 7
    assert (await _open(now))[0].value == 0
    assert (await _open(past))[0].value == -1
    for item in (edge, now, past):
        assert all(a.severity == "warning" for a in await _open(item))


async def test_no_date_bad_date_and_both_storage_shapes():
    today = farm_today()
    none = await _item({"inventory": {"unit": "kg"}})
    bad = await _item({"inventory": {"expiry_date": "not-a-date"}})
    nested = await _item({"inventory": {"expiry_date": today.isoformat()}})
    flat = await _item({"expiry_date": today.isoformat()})
    await _run()  # the bad date must not stop the others
    assert await _open(none) == [] and await _open(bad) == []
    assert len(await _open(nested)) == 1 and len(await _open(flat)) == 1


async def test_twice_a_day_one_alert_then_a_changed_date_updates_it():
    item = await _item({"inventory": {"expiry_date": farm_today().isoformat()}})
    await _run()
    await _run()
    assert len(await _open(item)) == 1
    await _set_date(item, (farm_today() + timedelta(days=3)).isoformat())
    await _reset_day()
    await _run()
    rows = await _open(item)
    assert len(rows) == 1 and rows[0].value == 3


async def test_stock_zero_and_item_deleted_resolve_the_alert():
    item = await _item({"inventory": {"expiry_date": farm_today().isoformat()}}, delta=5)
    gone = await _item({"inventory": {"expiry_date": farm_today().isoformat()}})
    await _run()
    assert len(await _open(item)) == 1 and len(await _open(gone)) == 1
    async with SessionLocal() as session:
        await session.execute(delete(StockMove).where(StockMove.item_asset_id == item))
        asset = await session.get(Asset, gone)
        asset.deleted_at = datetime.now(UTC)
        await session.commit()
    await _reset_day()
    await _run()
    assert await _open(item) == [] and await _open(gone) == []


async def test_2359_then_0001_bangkok_runs_again():
    today = farm_today()
    item = await _item({"inventory": {"expiry_date": (today + timedelta(days=8)).isoformat()}})
    late = datetime.combine(today, time(23, 59), TZ).astimezone(UTC)
    await _run(late)
    assert await _open(item) == []
    early = datetime.combine(today + timedelta(days=1), time(0, 1), TZ).astimezone(UTC)
    await _run(early)  # a new farm day: seven days left now
    assert len(await _open(item)) == 1


async def test_low_stock_and_expiry_on_one_item_are_two_alerts():
    item = await _item(
        {"inventory": {"expiry_date": farm_today().isoformat(), "minimum_stock": 100}},
        delta=10,
    )
    async with SessionLocal() as session:
        await stock_svc.sync_low_stock_alert(session, item)
        await session.commit()
    await _run()
    async with SessionLocal() as session:
        rows = list(
            (
                await session.execute(
                    select(Alert.point).where(Alert.device_serial == f"stock:{item}", Alert.resolved_at.is_(None))
                )
            ).scalars()
        )
    assert sorted(rows) == ["low_stock", "stock_expiry"]
