"""C3/C4 core API: read-only basic care list and the two item-page switches."""


async def test_care_species_requires_sign_in(client):
    r = await client.get("/api/care/species")
    assert r.status_code == 401


async def test_setup_species_is_public_and_matches_the_signed_in_list(client, owner):
    r = await client.get("/api/setup/species")
    assert r.status_code == 200, r.text
    public = r.json()
    assert len(public) == 43
    assert {row["key"] for row in public} >= {"tomato", "rice", "goat", "tilapia"}
    signed = (await client.get("/api/care/species", headers=owner)).json()
    assert public == signed


async def test_what_you_farm_is_saved_as_a_hub_setting(client, owner):
    r = await client.put(
        "/api/settings", headers=owner, json={"species_kept": ["tomato", "goat", "tomato"]}
    )
    assert r.status_code == 200, r.text
    assert r.json()["species_kept"] == ["tomato", "goat"]
    r = await client.get("/api/settings", headers=owner)
    assert r.json()["species_kept"] == ["tomato", "goat"]
    for bad in ({"species_kept": ["not_a_species"]}, {"species_kept": "tomato"}, {"species_kept": [1]}):
        r = await client.put("/api/settings", headers=owner, json=bad)
        assert r.status_code == 422, (bad, r.text)
    r = await client.put("/api/settings", headers=owner, json={"species_kept": []})
    assert r.status_code == 200 and r.json()["species_kept"] == []


async def test_care_species_lists_core_read_only_catalogue(client, owner):
    r = await client.get("/api/care/species", headers=owner)
    assert r.status_code == 200, r.text
    rows = r.json()
    assert len(rows) == 43
    by_key = {row["key"]: row for row in rows}
    assert set(by_key) >= {"tomato", "rice", "layer", "broiler", "goat", "tilapia", "buffalo", "rabbit", "quail"}
    assert by_key["tomato"]["species_en"] == "Tomato"
    assert by_key["tomato"]["species_th"] == "มะเขือเทศ"
    assert by_key["tomato"]["type"] == "plant"
    assert by_key["tomato"]["growing_days"] == 60
    assert by_key["goat"]["type"] == "animal"
    assert by_key["goat"]["gestation_days"] == 150
    for row in rows:
        assert row["species_en"] and row["species_th"]
        assert row["care_en"] and row["care_th"]
        assert row["type"] in {"plant", "animal"}
        assert isinstance(row["aliases"], list)


async def test_item_page_switches_are_saved_settings(client, owner):
    r = await client.get("/api/settings", headers=owner)
    assert r.status_code == 200
    settings = r.json()
    assert settings["care_card_enabled"] is True
    assert settings["tree_finder_enabled"] is True

    r = await client.put(
        "/api/settings",
        headers=owner,
        json={"care_card_enabled": False, "tree_finder_enabled": False},
    )
    assert r.status_code == 200, r.text
    assert r.json()["care_card_enabled"] is False
    assert r.json()["tree_finder_enabled"] is False
    r = await client.get("/api/settings", headers=owner)
    assert r.json()["care_card_enabled"] is False
    assert r.json()["tree_finder_enabled"] is False

    r = await client.put(
        "/api/settings",
        headers=owner,
        json={"care_card_enabled": True, "tree_finder_enabled": True},
    )
    assert r.status_code == 200
    assert r.json()["care_card_enabled"] is True
    assert r.json()["tree_finder_enabled"] is True
