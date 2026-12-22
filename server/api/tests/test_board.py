"""TV board (M3.3 / W2b): one read-only payload, no money or private notes, screens skip empty."""

from datetime import date, timedelta

import pytest
from sqlalchemy import func, update

from app.db import SessionLocal
from app.models import Alert, Area, Asset
from app.services.scheduler import local_today

INGEST = {"X-Ingest-Key": "test-ingest"}


@pytest.fixture(autouse=True)
async def _clean_board():
    """The board shows only the first few low-stock items: leftovers from an
    earlier run must not push this run's item out of the list."""
    async def remove():
        async with SessionLocal() as session:
            # Soft delete keeps old logs/tasks valid and takes the item off the board.
            await session.execute(
                update(Asset).where(Asset.name.like("Board %")).values(deleted_at=func.now())
            )
            await session.execute(
                update(Area).where(Area.name.like("Board %")).values(deleted_at=func.now())
            )
            # An old open stock alert for a board item would suppress its needs row.
            await session.execute(
                update(Alert)
                .where(Alert.point.in_(("low_stock", "needs_count")), Alert.resolved_at.is_(None),
                       Alert.message.like("Board %"))
                .values(resolved_at=func.now())
            )
            await session.commit()

    await remove()
    yield
    await remove()


async def test_board_payload_for_a_tv_token(client, owner):
    today = local_today()
    me = (await client.get("/api/auth/me", headers=owner)).json()
    owner_id = me["id"]
    area = (await client.post("/api/areas", headers=owner, json={"name": "Board Pond", "name_th": "บ่อจอทีวี"})).json()
    hens = (await client.post("/api/assets", headers=owner, json={
        "type": "group", "name": "Board Hens", "name_th": "ไก่จอทีวี", "area_id": area["id"],
        "details": {"animal": {"species": "chicken", "breed": "native", "weight_kg": 2.1,
                               "group_count": 12, "health": "healthy",
                               "note": "private note", "phone": "0812345678", "price": 98765432123}},
    })).json()
    mango = (await client.post("/api/assets", headers=owner, json={
        "type": "plant", "name": "Board Mango", "name_th": "มะม่วงจอทีวี", "area_id": area["id"],
        "details": {"plant": {"species": "mango", "plant_date": str(today - timedelta(days=100)),
                              "expected_harvest_date": str(today + timedelta(days=5))}},
    })).json()
    (await client.post("/api/assets", headers=owner, json={
        "type": "inventory", "name": "Board Feed", "details": {"inventory": {"quantity": 2, "unit": "kg", "minimum_stock": 10}},
    })).json()

    late = (await client.post("/api/tasks", headers=owner, json={
        "title": "Board late job", "type": "feeding", "due_date": str(today - timedelta(days=1)),
        "due_time": "07:00:00", "area_id": area["id"],
    })).json()
    (await client.post("/api/tasks", headers=owner, json={
        "title": "Board today job", "type": "harvest", "due_date": str(today), "area_id": area["id"],
    })).json()
    done = (await client.post("/api/tasks", headers=owner, json={
        "title": "Board done job", "type": "observation", "due_date": str(today),
    })).json()
    assert (await client.post(f"/api/tasks/{done['id']}/complete", headers=owner, json={})).status_code == 200

    await client.post("/api/sensors", headers=INGEST, json={
        "serial": "BOARD_KIT", "ph": 7.0, "solar_battery_pct": 55, "pump_on": 1, "tank_level_pct": 40,
    })
    await client.patch("/api/devices/BOARD_KIT", headers=owner, json={"name": "Board sensor", "area_id": area["id"]})
    await client.put("/api/thresholds", headers=owner, json={
        "device_serial": "BOARD_KIT", "point": "ph", "min_value": 6.5, "max_value": 7.5,
    })
    await client.post("/api/sensors", headers=INGEST, json={"serial": "BOARD_KIT", "ph": 5.2})

    # A TV link is a read-only device token: GET works, writes do not.
    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    board_headers = {"Authorization": f"Bearer {token}"}
    r = await client.get("/api/board", headers=board_headers)
    assert r.status_code == 200, r.text
    board = r.json()
    assert (await client.post("/api/tasks", headers=board_headers, json={"title": "x", "due_date": str(today)})).status_code == 403
    for path in ("/api/auth/me", "/api/export.zip", "/api/logs", "/api/assets", "/api/pair/devices", "/api/settings"):
        assert (await client.get(path, headers=board_headers)).status_code == 403, path

    # Shared-room safety: no money, pay, phone numbers or private notes anywhere in the payload.
    import json
    raw = json.dumps(board, ensure_ascii=False)
    for secret in ("password", "phone", "pay_rate", "salary", "cash_on_hand", "฿",
                   "private note", "0812345678", "98765432123", "farm_lat", "farm_lng"):
        assert secret not in raw.lower()
    hen_card = next(c for c in board["cards"] if c["id"] == hens["id"])
    assert hen_card["details"]["animal"]["breed"] == "native"
    assert hen_card["details"]["animal"]["weight_kg"] == 2.1
    assert "note" not in hen_card["details"]["animal"] and "phone" not in hen_card["details"]["animal"]
    assert "price" not in hen_card["details"]["animal"]

    assert board["farm_name"] and board["today"] == str(today) and board["now"]
    assert board["board"]["screens"] == ["farm", "power", "animals", "cameras"]
    assert board["board"]["seconds"] == 20
    assert board["board"]["hide_names"] is False

    needs = board["needs"]
    alert = next(n for n in needs if n["kind"] == "alert" and n["serial"] == "BOARD_KIT")
    assert alert["point"] == "ph" and alert["severity"] == "warning" and alert["device"] == "Board sensor"
    assert alert["place"] == "Board Pond" and alert["state"] == "open"
    assert any(n["kind"] == "task" and n["title"] == "Board late job" for n in needs)
    assert any(n["kind"] == "stock" and n["name"] == "Board Feed" and n["minimum"] == 10 for n in needs)

    jobs = board["jobs"]
    assert jobs["late"] >= 1 and jobs["done"] >= 1
    late_row = next(j for j in jobs["rows"] if j["id"] == late["id"])
    assert late_row["late"] is True and late_row["person"] is None
    done_row = next(j for j in jobs["rows"] if j["done"] and j["title"] == "Board done job")
    assert done_row["person"]["name"] == "Somchai" and done_row["done_at"]

    power = {p["point"]: p for p in board["power"]}
    assert {"solar_battery_pct", "pump_on", "tank_level_pct"} <= set(power)
    assert power["pump_on"]["unit"] == ""
    ph = next(x for x in board["sensors"] if x["serial"] == "BOARD_KIT" and x["point"] == "ph")
    assert ph["status"] == "watch" and ph["min"] == 6.5 and ph["limits_on"] is True

    harvest = next(h for h in board["harvest"] if h["id"] == mango["id"])
    assert harvest["days"] == 5 and harvest["name"] == "Board Mango"
    card_ids = {c["id"] for c in board["cards"]}
    assert hens["id"] in card_ids and mango["id"] in card_ids
    assert board["counts"]["animals"] >= 1 and board["counts"]["plants"] >= 1
    assert board["cameras"] == []

    # Thai board reads Thai place and item names.
    th = (await client.get("/api/board?lang=th", headers=board_headers)).json()
    th_alert = next(n for n in th["needs"] if n["kind"] == "alert" and n["serial"] == "BOARD_KIT")
    assert th_alert["place"] == "บ่อจอทีวี"
    th_card = next(c for c in th["cards"] if c["id"] == hens["id"])
    assert th_card["name"] == "ไก่จอทีวี"

    # A signed-in console user reads the same payload.
    assert (await client.get("/api/board", headers=owner)).status_code == 200

    # hide_names is enforced on the server: no display names in the raw payload.
    await client.put("/api/settings", headers=owner, json={"board_hide_names": True})
    hidden = (await client.get("/api/board", headers=board_headers)).json()
    hidden_done = next(j for j in hidden["jobs"]["rows"] if j["done"] and j["title"] == "Board done job")
    assert hidden_done["person"]["name"] == ""
    for j in hidden["jobs"]["rows"]:
        assert not j["person"] or j["person"]["name"] == ""
    for n in hidden["needs"]:
        assert not n.get("person") or n["person"].get("name", "") == ""
    await client.put("/api/settings", headers=owner, json={"board_hide_names": False})


async def test_board_settings_control_screens_and_rotation(client, owner):
    r = await client.put("/api/settings", headers=owner, json={
        "board_screens": ["farm", "power"], "board_seconds": 45, "board_hide_names": True,
        "board_night_dim": False, "board_sound": True,
    })
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["board_screens"] == ["farm", "power"] and body["board_seconds"] == 45
    assert body["board_hide_names"] is True and body["board_night_dim"] is False and body["board_sound"] is True
    board = (await client.get("/api/board", headers=owner)).json()
    assert board["board"] == {
        "screens": ["farm", "power"], "seconds": 45, "hide_names": True, "night_dim": False, "sound": True,
    }
    assert (await client.put("/api/settings", headers=owner, json={"board_seconds": 2})).status_code == 422
    assert (await client.put("/api/settings", headers=owner, json={"board_screens": []})).status_code == 422
    assert (await client.put("/api/settings", headers=owner, json={"board_screens": ["nope"]})).status_code == 422
    # Put the defaults back so the shared test database stays tidy.
    r = await client.put("/api/settings", headers=owner, json={
        "board_screens": ["farm", "power", "animals", "cameras"], "board_seconds": 20,
        "board_hide_names": False, "board_night_dim": True, "board_sound": False,
    })
    assert r.status_code == 200
