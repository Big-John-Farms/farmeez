"""H47e: a NUL byte in text or a search word is 422, not a database error."""

import pytest


@pytest.mark.parametrize("bad", ["Cow\x00", "Cow\u0000"])
async def test_an_item_name_with_a_nul_byte_is_refused(client, owner, bad):
    r = await client.post("/api/assets", headers=owner, json={"type": "animal", "name": bad})
    assert r.status_code == 422, r.text
    assert "NUL" in r.text


async def test_a_log_note_with_a_nul_byte_is_refused(client, owner):
    r = await client.post("/api/logs", headers=owner, json={"type": "observation", "notes": "seen\u0000here"})
    assert r.status_code == 422, r.text


async def test_a_search_word_with_a_nul_byte_is_refused(client, owner):
    r = await client.get("/api/search", headers=owner, params={"q": "a\x00b"})
    assert r.status_code == 422, r.text


async def test_normal_text_still_saves(client, owner):
    r = await client.post("/api/assets", headers=owner, json={"type": "animal", "name": "Plain Cow"})
    assert r.status_code == 201, r.text
