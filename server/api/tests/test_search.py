import uuid
from datetime import date


async def _find(client, headers, q):
    r = await client.get("/api/search", params={"q": q}, headers=headers)
    assert r.status_code == 200, r.text
    return r.json()


async def test_search_needs_sign_in(client):
    assert (await client.get("/api/search?q=a")).status_code == 401


async def test_search_finds_items_and_work_in_both_languages(client, owner):
    tag = uuid.uuid4().hex[:8]
    a = await client.post(
        "/api/assets", json={"type": "animal", "name": f"Goat {tag}", "name_th": f"แพะ {tag}"}, headers=owner
    )
    assert a.status_code == 201, a.text
    item = a.json()["id"]
    t = await client.post(
        "/api/tasks",
        json={"type": "feeding", "title": f"Feed {tag}", "due_date": str(date.today()), "asset_ids": [item]},
        headers=owner,
    )
    assert t.status_code == 201, t.text
    log = await client.post("/api/logs", json={"type": "activity", "title": f"Washed {tag}"}, headers=owner)
    assert log.status_code == 201, log.text
    for q in (f"goat {tag}", f"แพะ {tag}", a.json()["code"]):
        assert item in [x["id"] for x in (await _find(client, owner, q))["items"]], q
    found = await _find(client, owner, tag)
    assert [x["title"] for x in found["tasks"]] == [f"Feed {tag}"]
    assert [x["title"] for x in found["history"]] == [f"Washed {tag}"]


async def test_search_hides_deleted_work_and_treats_wildcards_as_text(client, owner):
    tag = uuid.uuid4().hex[:8]
    t = await client.post(
        "/api/tasks", json={"type": "activity", "title": f"Gone {tag}", "due_date": str(date.today())}, headers=owner
    )
    assert (await client.delete(f"/api/tasks/{t.json()['id']}", headers=owner)).status_code == 204
    assert (await _find(client, owner, tag))["tasks"] == []
    for q in ("%", "_", "", "   "):
        found = await _find(client, owner, q)
        assert not any(found.values()), (q, found)


async def test_items_accept_several_types(client, owner):
    tag = uuid.uuid4().hex[:8]
    for kind in ("animal", "plant", "land"):
        r = await client.post("/api/assets", json={"type": kind, "name": f"{kind} {tag}"}, headers=owner)
        assert r.status_code == 201, r.text
    rows = (await client.get("/api/assets", params={"type": "animal,plant", "q": tag}, headers=owner)).json()
    assert sorted(x["type"] for x in rows) == ["animal", "plant"]
