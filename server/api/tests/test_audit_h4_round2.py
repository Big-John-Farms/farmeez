from tests.test_sync_api import _device, _op, _pull, _push, _task_payload


async def test_f_task_upsert_cannot_change_status(client, owner):
    d = await _device(client, owner)
    t = _task_payload()
    await _push(client, d, [_op(entity="task", record_id=t["id"], data=t)])
    await _push(client, d, [_op(entity="task", action="complete", record_id=t["id"])])
    stale = {**t, "title": "Edited offline", "status": "OPEN"}
    r = (await _push(client, d, [_op(entity="task", record_id=t["id"], data=stale)]))["results"][0]
    assert r["record"]["status"] == "COMPLETED", r["record"]["status"]


async def test_g_free_text_web_detail_does_not_break_pull(client, owner):
    d = await _device(client, owner)
    for typ, det in (("land", {"field": {"area_value": "2 rai"}}), ("plant", {"plant": {"plant_date": "March 2024"}}), ("equipment", {"hours": "about 300"})):
        r = await client.post("/api/assets", headers=owner, json={"type": typ, "name": "Web", "details": det})
        assert r.status_code in (200, 201), r.text
    await _pull(client, d, since=0, limit=1000)
