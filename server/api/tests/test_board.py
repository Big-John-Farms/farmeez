"""TV board (M3.3 / W2b): one read-only payload, no money or private notes, screens skip empty.

The TV token is read-only and shared-room: the map object carries field outlines only,
never farm or per-asset GPS. The console map page reads those from its own routes.
"""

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
    """The TV token reads the full board payload without money, notes or GPS.

    The default screen list is the six screens a farm expects on a new board
    (farm, power, animals, cameras, work, crops). The map screen is allowed but
    stays off until chosen, because a farm without field outlines has nothing to
    draw. Changing the default must update this test with it.
    """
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
                              "expected_harvest_date": str(today + timedelta(days=5)),
                              "yield_total": 12.5, "yield_unit": "kg"}},
    })).json()
    feed = (await client.post("/api/assets", headers=owner, json={
        "type": "inventory", "name": "Board Feed", "details": {"inventory": {"quantity": 2, "unit": "kg", "minimum_stock": 10}},
    })).json()
    # The stock service opens this alert when an item is low; it must not show
    # the same item twice on the wall (alert row plus stock row).
    async with SessionLocal() as session:
        session.add(Alert(
            device_serial=f"stock:{feed['id']}", point="low_stock", value=2, min_value=10,
            severity="warning", message="Board Feed low",
        ))
        await session.commit()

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

    # Set farm location so the map screen has a center point
    await client.put("/api/settings", headers=owner, json={"farm_lat": 13.7563, "farm_lng": 100.5018})

    # A TV link is a read-only device token: GET works, writes do not.
    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    board_headers = {"Authorization": f"Bearer {token}"}
    r = await client.get("/api/board", headers=board_headers)
    assert r.status_code == 200, r.text
    board = r.json()
    assert (await client.post("/api/tasks", headers=board_headers, json={"title": "x", "due_date": str(today)})).status_code == 403
    for path in ("/api/auth/me", "/api/export.zip", "/api/logs", "/api/assets", "/api/pair/devices", "/api/settings"):
        assert (await client.get(path, headers=board_headers)).status_code == 403, path

    # Shared-room safety: no money, pay, phone numbers or private notes anywhere in the payload,
    # and no farm or asset GPS either (the TV token must never read coordinates).
    import json
    raw = json.dumps(board, ensure_ascii=False)
    for secret in ("password", "phone", "pay_rate", "salary", "cash_on_hand", "฿",
                   "private note", "0812345678", "98765432123"):
        assert secret not in raw.lower()
    assert "farm_lat" not in raw
    assert "farm_lng" not in raw
    assert "pins" not in board["map"]
    hen_card = next(c for c in board["cards"] if c["id"] == hens["id"])
    assert hen_card["details"]["animal"]["breed"] == "native"
    assert hen_card["details"]["animal"]["weight_kg"] == 2.1
    assert "note" not in hen_card["details"]["animal"] and "phone" not in hen_card["details"]["animal"]
    assert "price" not in hen_card["details"]["animal"]

    assert board["farm_name"] and board["today"] == str(today) and board["now"]
    assert board["board"]["screens"] == ["farm", "power", "animals", "cameras", "work", "crops"]
    assert board["board"]["seconds"] == 20
    assert board["board"]["hide_names"] is False

    needs = board["needs"]
    alert = next(n for n in needs if n["kind"] == "alert" and n["serial"] == "BOARD_KIT")
    assert alert["point"] == "ph" and alert["severity"] == "warning" and alert["device"] == "Board sensor"
    assert alert["place"] == "Board Pond" and alert["state"] == "open"
    assert any(n["kind"] == "task" and n["title"] == "Board late job" for n in needs)
    assert any(n["kind"] == "stock" and n["name"] == "Board Feed" and n["minimum"] == 10 for n in needs)
    assert sum(1 for n in needs if n.get("name") == "Board Feed" or n.get("device") == "Board Feed") == 1, \
        "a low-stock item is on the wall once, not as both alert and stock"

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
    mango_card = next(c for c in board["cards"] if c["id"] == mango["id"])
    # The crops screen shows the plant's yield; these keys must survive the safe list.
    assert mango_card["details"]["yield_total"] == 12.5
    assert mango_card["details"]["yield_unit"] == "kg"
    assert harvest["type"] == "plant"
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
    # The order chosen in Settings is the order the board rotates, not the code's fixed list.
    r = await client.put("/api/settings", headers=owner, json={
        "board_screens": ["crops", "work", "farm", "map"],
    })
    assert r.status_code == 200, r.text
    ordered = (await client.get("/api/board", headers=owner)).json()
    assert ordered["board"]["screens"] == ["crops", "work", "farm", "map"]
    # Put the defaults back so the shared test database stays tidy.
    r = await client.put("/api/settings", headers=owner, json={
        "board_screens": ["farm", "power", "animals", "cameras", "work", "crops"], "board_seconds": 20,
        "board_hide_names": False, "board_night_dim": True, "board_sound": False,
    })
    assert r.status_code == 200


async def test_board_map_field_area_thai_units(client, owner):
    """Field area in the board payload is in square metres.
    1 rai = 1600 sqm, 1 ngan = 400 sqm, 1 sqwa (tarang wa) = 4 sqm.
    """
    area = (await client.post("/api/areas", headers=owner, json={"name": "Rai Test", "name_th": "ไร่เทสต์"})).json()
    polygon = {"type": "Polygon", "coordinates": [[
        [100.0, 13.0], [100.001, 13.0], [100.001, 13.001], [100.0, 13.001], [100.0, 13.0]
    ]]}
    fields = {}
    for name, value, unit in (("One Rai", 1, "rai"), ("Two Ngan", 2, "ngan"), ("Fifty Sqwa", 50, "sqwa")):
        fields[unit] = (await client.post("/api/assets", headers=owner, json={
            "type": "land", "name": name, "area_id": area["id"],
            "details": {"field": {"polygon": polygon, "area_value": value, "area_unit": unit}},
        })).json()

    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    board = (await client.get("/api/board", headers={"Authorization": f"Bearer {token}"})).json()

    by_id = {f["id"]: f for f in board["map"]["fields"]}
    assert by_id[fields["rai"]["id"]]["area_sqm"] == 1600.0  # 1 rai
    assert by_id[fields["ngan"]["id"]]["area_sqm"] == 800.0  # 2 ngan
    assert by_id[fields["sqwa"]["id"]]["area_sqm"] == 200.0  # 50 sqwa


async def test_board_malformed_field_polygon_does_not_crash(client, owner):
    """A field with a malformed polygon (e.g., null coordinates, too few points)
    must not crash the board payload or the map screen.
    """
    area = (await client.post("/api/areas", headers=owner, json={"name": "Bad Poly", "name_th": "โพลีเสีย"})).json()

    # Field with null polygon
    bad1 = (await client.post("/api/assets", headers=owner, json={
        "type": "land", "name": "Null Polygon", "area_id": area["id"],
        "details": {"field": {"polygon": None, "area_value": 2, "area_unit": "rai"}},
    })).json()

    # Field with empty coordinates array
    bad2 = (await client.post("/api/assets", headers=owner, json={
        "type": "land", "name": "Empty Coords", "area_id": area["id"],
        "details": {"field": {"polygon": {"type": "Polygon", "coordinates": []}, "area_value": 3, "area_unit": "rai"}},
    })).json()

    # Field with too few points (not a valid polygon)
    bad3 = (await client.post("/api/assets", headers=owner, json={
        "type": "land", "name": "Two Points", "area_id": area["id"],
        "details": {"field": {"polygon": {"type": "Polygon", "coordinates": [[[100.0, 13.0], [100.001, 13.0]]]}, "area_value": 4, "area_unit": "rai"}},
    })).json()

    # A field block that is not an object at all
    bad4 = (await client.post("/api/assets", headers=owner, json={
        "type": "land", "name": "String Field", "area_id": area["id"],
        "details": {"field": "oops"},
    })).json()

    # A numeric-looking area value that is not a number
    bad5 = (await client.post("/api/assets", headers=owner, json={
        "type": "land", "name": "Text Area", "area_id": area["id"],
        "details": {"field": {"area_value": "abc", "area_unit": "rai"}},
    })).json()

    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    r = await client.get("/api/board", headers={"Authorization": f"Bearer {token}"})
    assert r.status_code == 200, r.text
    board = r.json()

    # Fields with an object field block appear; their polygons are null or handled gracefully.
    by_id = {f["id"]: f for f in board["map"]["fields"]}
    assert by_id[bad1["id"]]["polygon"] is None
    assert by_id[bad2["id"]]["polygon"] is not None
    assert by_id[bad3["id"]]["polygon"] is not None
    # A non-object field block is treated as no field, and a bad area value as unknown.
    assert bad4["id"] not in by_id
    assert by_id[bad5["id"]]["area_sqm"] is None

    # The payload must be valid JSON and not crash
    assert isinstance(board["map"]["fields"], list)


async def test_board_map_works_without_tiles(client, owner):
    """The board map payload must contain all data needed to draw the farm's own
    drawing (fields, pins, farm location) without any external tile provider.
    This test verifies the map object has the required structure when internet is off.
    """
    area = (await client.post("/api/areas", headers=owner, json={"name": "Offline Map", "name_th": "ออฟไลน์"})).json()

    # Farm coordinates in settings
    await client.put("/api/settings", headers=owner, json={
        "farm_lat": 13.7563, "farm_lng": 100.5018, "farm_name": "Offline Farm",
    })

    # Add a field with polygon
    field = (await client.post("/api/assets", headers=owner, json={
        "type": "land", "name": "Home Field", "name_th": "ทุ่งบ้าน", "area_id": area["id"],
        "details": {"field": {"polygon": {"type": "Polygon", "coordinates": [[
            [100.5018, 13.7563], [100.5028, 13.7563], [100.5028, 13.7573], [100.5018, 13.7573], [100.5018, 13.7563]
        ]]}, "area_value": 2, "area_unit": "rai"}},
    })).json()

    # Add a pinned asset (animal with GPS)
    pin = (await client.post("/api/assets", headers=owner, json={
        "type": "animal", "name": "GPS Cow", "name_th": "วัวจีพีเอส", "area_id": area["id"],
        "lat": 13.7568, "lon": 100.5023,
        "details": {"animal": {"species": "cattle", "breed": "native", "weight_kg": 400, "health": "healthy"}},
    })).json()

    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    board = (await client.get("/api/board", headers={"Authorization": f"Bearer {token}"})).json()

    # Map object must have the field with polygon and area_sqm
    map_field = next(f for f in board["map"]["fields"] if f["id"] == field["id"])
    assert map_field["name"] == "Home Field"
    assert map_field["polygon"] is not None
    assert map_field["polygon"]["type"] == "Polygon"
    assert map_field["area_sqm"] == 3200.0  # 2 rai = 3200 sqm

    # The TV token must never read farm or asset GPS, even when both are stored.
    assert "farm_lat" not in board["map"]
    assert "farm_lng" not in board["map"]
    assert "pins" not in board["map"]
    assert pin["id"] not in {p.get("id") for p in board["map"].get("pins", [])}
    raw = str(board)
    assert "13.7568" not in raw and "100.5023" not in raw

    # The board payload must be complete and not require any external tile URL
    assert "map" in board
    assert isinstance(board["map"]["fields"], list)
