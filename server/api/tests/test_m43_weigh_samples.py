"""M4.3/I15: weighing samples with average, units and trend history."""

import uuid
from decimal import Decimal

import pytest
from sqlalchemy import delete

from app.db import SessionLocal
from app.models import Asset, WeighSample


@pytest.fixture(autouse=True)
async def _clean_weigh():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(WeighSample))
        await session.execute(delete(Asset).where(Asset.name.like("M4 Weigh %")))
        await session.commit()


async def test_weigh_sample_average_units_trend_and_errors(client, owner, worker):
    r = await client.post("/api/assets", headers=owner, json={"type": "animal", "name": f"M4 Weigh Goat {uuid.uuid4().hex[:5]}"})
    assert r.status_code == 201, r.text
    asset_id = r.json()["id"]

    r = await client.post("/api/weigh-samples", headers=owner, json={
        "asset_id": asset_id, "day": "2032-04-01", "sample_count": 5,
        "total_weight": "25", "unit": "kg", "note": "sample",
    })
    assert r.status_code == 201, r.text
    first = r.json()
    assert first["sample_count"] == 5
    assert Decimal(str(first["total_weight"])) == Decimal("25")
    assert Decimal(str(first["avg_weight"])) == Decimal("5")
    assert first["unit"] == "kg"

    r = await client.post("/api/weigh-samples", headers=owner, json={
        "asset_id": asset_id, "day": "2032-04-08", "sample_count": 4, "total_weight": "18", "unit": "kg",
    })
    assert r.status_code == 201 and Decimal(str(r.json()["avg_weight"])) == Decimal("4.5")
    r = await client.post("/api/weigh-samples", headers=owner, json={
        "asset_id": asset_id, "day": "2032-04-15", "sample_count": 2, "total_weight": "10", "unit": "lb",
    })
    assert r.status_code == 201 and r.json()["unit"] == "lb"
    r = await client.post("/api/weigh-samples", headers=owner, json={
        "asset_id": asset_id, "day": "2032-04-20", "sample_count": 3, "total_weight": "10", "unit": "kg",
    })
    assert r.status_code == 201 and Decimal(str(r.json()["avg_weight"])) == Decimal("3.333")

    trend = (await client.get(f"/api/weigh-samples?asset_id={asset_id}", headers=worker["headers"])).json()
    assert [x["day"] for x in trend] == ["2032-04-01", "2032-04-08", "2032-04-15", "2032-04-20"]
    assert [x["unit"] for x in trend] == ["kg", "kg", "lb", "kg"]
    filtered = (await client.get(
        f"/api/weigh-samples?asset_id={asset_id}&start=2032-04-05&end=2032-04-16", headers=owner
    )).json()
    assert [x["day"] for x in filtered] == ["2032-04-08", "2032-04-15"]
    limited = (await client.get(f"/api/weigh-samples?asset_id={asset_id}&limit=2", headers=owner)).json()
    assert [x["day"] for x in limited] == ["2032-04-15", "2032-04-20"]

    # Reject zero/negative counts and bad weights/units.
    for bad in (
        {"sample_count": 0},
        {"sample_count": -1},
        {"total_weight": "0"},
        {"total_weight": "-5"},
        {"unit": ""},
    ):
        body = {"asset_id": asset_id, "day": "2032-04-22", "sample_count": 5, "total_weight": "10", "unit": "kg", **bad}
        r = await client.post("/api/weigh-samples", headers=owner, json=body)
        assert r.status_code == 422, (bad, r.text)
    r = await client.post("/api/weigh-samples", headers=owner, json={
        "asset_id": str(uuid.uuid4()), "day": "2032-04-22", "sample_count": 5, "total_weight": "10", "unit": "kg",
    })
    assert r.status_code == 404
    r = await client.post("/api/weigh-samples", headers=worker["headers"], json={
        "asset_id": asset_id, "day": "2032-04-22", "sample_count": 5, "total_weight": "10", "unit": "kg",
    })
    assert r.status_code == 403
