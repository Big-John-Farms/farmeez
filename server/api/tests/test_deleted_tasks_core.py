import uuid
from datetime import date
import pytest

async def _deleted(client, owner):
    a = (await client.post("/api/assets", json={"type":"animal","name":"Rev cow"}, headers=owner)).json()["id"]
    r = await client.post("/api/tasks", json={"type":"activity","title":"GHOST","due_date":str(date.today()),"asset_ids":[a]}, headers=owner)
    assert r.status_code == 201, r.text
    t = r.json()["id"]
    assert (await client.delete(f"/api/tasks/{t}", headers=owner)).status_code == 204
    return a, t

async def test_asset_history(client, owner):
    a, t = await _deleted(client, owner)
    assert t not in [x["id"] for x in (await client.get(f"/api/assets/{a}/logs", headers=owner)).json()]

@pytest.mark.parametrize("entity", ["tasks","logs"])
async def test_export(client, owner, entity):
    a, t = await _deleted(client, owner)
    r = await client.get(f"/api/export.csv?entity={entity}", headers=owner)
    assert r.status_code == 200
    assert t not in r.text

@pytest.mark.parametrize("verb", ["get","patch","start","complete","delete"])
async def test_verbs_404(client, owner, verb):
    a, t = await _deleted(client, owner)
    if verb == "get": r = await client.get(f"/api/logs/{t}", headers=owner)
    elif verb == "patch": r = await client.patch(f"/api/tasks/{t}", json={"title":"x"}, headers=owner)
    elif verb == "delete": r = await client.delete(f"/api/tasks/{t}", headers=owner)
    else: r = await client.post(f"/api/tasks/{t}/{verb}", json={}, headers=owner)
    assert r.status_code == 404, r.status_code
