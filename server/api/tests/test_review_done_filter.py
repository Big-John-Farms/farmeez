"""Review S-3: finished work can be filtered by the day it was finished."""

from datetime import timedelta

from app.services.scheduler import local_today


async def test_done_tasks_filter_by_completion_day(client, owner):
    today = local_today()
    yday = today - timedelta(days=1)
    r = await client.post("/api/tasks", headers=owner, json={
        "title": "Finished today but due yesterday", "type": "activity", "due_date": str(yday),
    })
    assert r.status_code == 201, r.text
    task = r.json()
    assert (await client.post(f"/api/tasks/{task['id']}/complete", headers=owner, json={})).status_code == 200
    rows = (await client.get(f"/api/tasks?status=done&done_from={today}&done_to={today}", headers=owner)).json()
    assert any(x["id"] == task["id"] for x in rows)
    rows = (await client.get(f"/api/tasks?status=done&done_from={yday}&done_to={yday}", headers=owner)).json()
    assert all(x["id"] != task["id"] for x in rows)
