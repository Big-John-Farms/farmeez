"""Edit, delete and undo tasks from the console (Hub feedback round 1, B2)."""

import uuid
from datetime import date, timedelta

from .test_sync_api import _device, _op, _pull, _push, _task_payload


async def _task(client, owner, **kw):
    body = {"type": "activity", "title": "Mend the gate", "due_date": str(date.today()), **kw}
    r = await client.post("/api/tasks", json=body, headers=owner)
    assert r.status_code == 201, r.text
    return r.json()


async def test_edit_every_field_and_clear_place(client, owner):
    area = (await client.post("/api/areas", json={"name": "Edit yard"}, headers=owner)).json()
    a1 = (await client.post("/api/assets", json={"type": "animal", "name": "Edit cow"}, headers=owner)).json()
    a2 = (await client.post("/api/assets", json={"type": "plant", "name": "Edit mango"}, headers=owner)).json()
    t = await _task(client, owner, asset_ids=[a1["id"]])
    new_day = str(date.today() + timedelta(days=3))
    r = await client.patch(
        f"/api/tasks/{t['id']}", headers=owner,
        json={"title": "Feed the cow", "type": "feeding", "due_date": new_day, "due_time": "06:30:00",
              "area_id": area["id"], "asset_ids": [a2["id"], a1["id"]], "notes": "two scoops"},
    )
    assert r.status_code == 200, r.text
    out = r.json()
    assert (out["title"], out["type"], out["due_date"], out["due_time"], out["area_id"], out["notes"]) == (
        "Feed the cow", "feeding", new_day, "06:30:00", area["id"], "two scoops")
    assert {x["id"] for x in out["assets"]} == {a2["id"], a1["id"]} and out["primary_asset_id"] == a2["id"]
    # clear the place and the items, and the time
    r = await client.patch(f"/api/tasks/{t['id']}", headers=owner, json={"area_id": None, "asset_ids": [], "due_time": None})
    out = r.json()
    assert out["area_id"] is None and out["assets"] == [] and out["due_time"] is None and out["title"] == "Feed the cow"
    # empty title, bad item
    assert (await client.patch(f"/api/tasks/{t['id']}", headers=owner, json={"title": None})).status_code == 422
    assert (await client.patch(f"/api/tasks/{t['id']}", headers=owner, json={"asset_ids": [str(uuid.uuid4())]})).status_code == 422


async def test_done_task_is_not_editable(client, owner):
    t = await _task(client, owner, title="Done already")
    assert (await client.post(f"/api/tasks/{t['id']}/complete", json={}, headers=owner)).status_code == 200
    r = await client.patch(f"/api/tasks/{t['id']}", headers=owner, json={"title": "changed"})
    assert r.status_code == 409


async def test_delete_and_undo_reaches_phone_through_rev(client, owner):
    device = await _device(client, owner, name="Undo phone")
    task_id = str(uuid.uuid4())
    payload = _task_payload(task_id)
    assert (await _push(client, device, [_op(entity="task", record_id=task_id, data=payload)]))["results"][0]["status"] == "applied"
    assert (await client.delete(f"/api/tasks/{task_id}", headers=owner)).status_code == 204
    page = await _pull(client, device, since=0)
    deleted_rev = [c for c in page["changes"] if c["id"] == task_id][-1]
    assert deleted_rev["deleted"] is True

    r = await client.post(f"/api/tasks/{task_id}/restore", headers=owner)
    assert r.status_code == 200 and r.json()["deleted_at"] is None
    assert any(x["id"] == task_id for x in (await client.get("/api/tasks", headers=owner)).json())
    page = await _pull(client, device, since=0)
    last = [c for c in page["changes"] if c["id"] == task_id][-1]
    assert last["deleted"] is False and last["rev"] > deleted_rev["rev"]


async def test_restore_only_undoes_a_soft_delete(client, owner):
    t = await _task(client, owner, title="Never deleted")
    assert (await client.post(f"/api/tasks/{t['id']}/restore", headers=owner)).status_code == 404
    assert (await client.post(f"/api/tasks/{uuid.uuid4()}/restore", headers=owner)).status_code == 404
    # a done record cannot be deleted, so it cannot be "restored" either
    d = await _task(client, owner, title="Finished")
    await client.post(f"/api/tasks/{d['id']}/complete", json={}, headers=owner)
    assert (await client.delete(f"/api/tasks/{d['id']}", headers=owner)).status_code == 404
    assert (await client.post(f"/api/tasks/{d['id']}/restore", headers=owner)).status_code == 404
    # a log without a due date is history, not a task
    log = (await client.post("/api/logs", json={"type": "activity", "title": "History"}, headers=owner)).json()
    assert (await client.post(f"/api/tasks/{log['id']}/restore", headers=owner)).status_code == 404
