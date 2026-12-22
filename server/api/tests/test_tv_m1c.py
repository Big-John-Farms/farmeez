"""Gate 1C F2 TV board (A5, A6, B2): sensor status is worked out once, after the
reading interval is known; jobs are counted as jobs (tasks), not every record;
the TV code can load only the pictures that are on the board."""

from datetime import UTC, datetime, timedelta

from app.services.scheduler import local_today

from .conftest import jpeg_bytes

INGEST = {"X-Ingest-Key": "test-ingest"}


async def _ingest(client, serial, point, value, at):
    return await client.post("/api/sensors", headers=INGEST, json={
        "serial": serial, point: value, "recorded_at": at.isoformat()})


async def test_hourly_sensor_is_not_no_signal_and_silent_10s_is(client, owner):
    now = datetime.now(UTC)
    # Hourly sensor: latest reading 20 min ago is normal for a 1 h interval.
    await client.put("/api/thresholds", headers=owner, json={
        "device_serial": "M1CH1", "point": "temp2_c", "min_value": 5.0, "max_value": 40.0})
    await _ingest(client, "M1CH1", "temp2_c", 28.0, now - timedelta(minutes=80))
    await _ingest(client, "M1CH1", "temp2_c", 29.0, now - timedelta(minutes=20))
    # Silent 10 s sensor: last reading 110 s ago is many intervals late.
    await client.put("/api/thresholds", headers=owner, json={
        "device_serial": "M1CS1", "point": "do_mg_l", "min_value": 4.0})
    await _ingest(client, "M1CS1", "do_mg_l", 6.0, now - timedelta(seconds=120))
    await _ingest(client, "M1CS1", "do_mg_l", 6.1, now - timedelta(seconds=110))
    board = (await client.get("/api/board", headers=owner)).json()
    hourly = next(s for s in board["sensors"] if s["serial"] == "M1CH1")
    assert hourly["interval_s"] == 3600.0 and hourly["stale"] is False and hourly["status"] == "good", hourly
    silent = next(s for s in board["sensors"] if s["serial"] == "M1CS1")
    assert silent["interval_s"] == 10.0 and silent["stale"] is True and silent["status"] == "nosignal", silent


async def test_board_jobs_count_tasks_not_records(client, owner):
    today = local_today()
    due = (await client.post("/api/tasks", headers=owner, json={
        "title": "M1C due task", "type": "feeding", "due_date": str(today)})).json()
    done_task = (await client.post("/api/tasks", headers=owner, json={
        "title": "M1C done task", "type": "feeding", "due_date": str(today)})).json()
    assert (await client.post(f"/api/tasks/{done_task['id']}/complete", headers=owner, json={})).status_code == 200
    # A plain done record today is work logged, not a job.
    assert (await client.post("/api/logs", headers=owner, json={
        "type": "feeding", "title": "M1C plain feeding record",
        "timestamp": datetime.now(UTC).isoformat()})).status_code == 201
    board = (await client.get("/api/board", headers=owner)).json()
    titles = {r["title"] for r in board["jobs"]["rows"]}
    assert "M1C plain feeding record" not in titles
    assert board["jobs"]["done"] >= 1
    done_today = [r for r in board["jobs"]["rows"] if r["done"]]
    pending_today = [r for r in board["jobs"]["rows"] if not r["done"] and r["due_date"] == str(today)]
    assert any(r["title"] == "M1C done task" for r in done_today)
    assert any(r["title"] == "M1C due task" for r in pending_today)
    assert due["id"]  # created above


async def test_board_token_loads_only_board_pictures(client, owner):
    photo = (await client.post("/api/photos", headers=owner,
                               files={"file": ("cow.jpg", jpeg_bytes(), "image/jpeg")})).json()
    other = (await client.post("/api/photos", headers=owner,
                               files={"file": ("other.jpg", jpeg_bytes(), "image/jpeg")})).json()
    await client.post("/api/assets", headers=owner, json={
        "type": "animal", "name": "M1C Board Cow xyz",
        "details": {"animal": {"species": "cattle", "health": "healthy"}},
        "photo_id": photo["id"],
    })
    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    tv = {"Authorization": f"Bearer {token}"}
    # The board picture loads through the board-only address...
    r = await client.get(f"/api/board/photos/{photo['id']}", headers=tv)
    assert r.status_code == 200 and r.headers["content-type"].startswith("image/"), r.status_code
    # ...the general photo route stays closed to the TV code...
    assert (await client.get(f"/api/photos/{photo['id']}", headers=tv)).status_code == 403
    # ...and a picture that is not on the board is not served to it.
    assert (await client.get(f"/api/board/photos/{other['id']}", headers=tv)).status_code == 404
