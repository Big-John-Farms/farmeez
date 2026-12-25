"""a failed extension database upgrade is visible without exposing details."""

import logging
import uuid

import pytest

from app import extensions
from app.extensions import Role, hooks
from app.main import app


@pytest.fixture
async def restore_migrations():
    saved = list(hooks.migration_runners)
    try:
        yield hooks.migration_runners
    finally:
        hooks.migration_runners[:] = saved
        await extensions.run_extension_migrations()


@pytest.fixture
def manager_role():
    role = Role("manager", manage=True)
    policy = lambda user, action: getattr(user, "role", None) in {"owner", "manager"}
    hooks.user_roles.append(role)
    hooks.pairing_policy.append(policy)
    try:
        yield
    finally:
        hooks.user_roles.remove(role)
        hooks.pairing_policy.remove(policy)


async def _manager_headers(client, owner) -> dict:
    username = f"k9mgr{uuid.uuid4().hex[:8]}"
    password = "managerpass"
    r = await client.post(
        "/api/users",
        headers=owner,
        json={"username": username, "display_name": "Manager", "role": "manager", "password": password},
    )
    assert r.status_code == 201, r.text
    r = await client.post("/api/auth/login", json={"username": username, "password": password})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


async def test_failed_upgrade_shows_in_health_and_settings_and_core_starts(
    client, owner, manager_role, restore_migrations, caplog
):
    secret = "upgrade failed: relation secret_table at /srv/private/path does not exist"

    def failing_runner() -> None:
        raise RuntimeError(secret)

    hooks.migration_runners.append(failing_runner)
    with caplog.at_level(logging.ERROR, logger="farmeez.extensions"):
        async with app.router.lifespan_context(app):
            health_r = await client.get("/api/health")
            health = health_r.json()
            assert health_r.status_code == 200
            assert set(health) == {"status", "version", "db", "backup_age_hours", "extension_upgrade_failed"}
            assert health["status"] == "ok" and health["db"] is True
            assert health["extension_upgrade_failed"] is True
            assert secret not in health_r.text and "RuntimeError" not in health_r.text

            settings_r = await client.get("/api/settings", headers=owner)
            assert settings_r.status_code == 200
            assert settings_r.json()["extension_upgrade_failed"] is True
            assert secret not in settings_r.text and "RuntimeError" not in settings_r.text

            manager = await _manager_headers(client, owner)
            manager_r = await client.get("/api/settings", headers=manager)
            assert manager_r.status_code == 200
            assert manager_r.json()["extension_upgrade_failed"] is True

    assert secret in caplog.text


async def test_successful_upgrade_shows_nothing(client, owner, restore_migrations):
    def failing_runner() -> None:
        raise RuntimeError("temporary failure")

    hooks.migration_runners.append(failing_runner)
    await extensions.run_extension_migrations()
    health = (await client.get("/api/health")).json()
    assert health["extension_upgrade_failed"] is True
    settings = (await client.get("/api/settings", headers=owner)).json()
    assert settings["extension_upgrade_failed"] is True

    ran: list[str] = []

    async def successful_runner() -> None:
        ran.append("ok")

    hooks.migration_runners[:] = [successful_runner]
    await extensions.run_extension_migrations()
    assert ran == ["ok"]
    health = (await client.get("/api/health")).json()
    assert health["extension_upgrade_failed"] is False
    settings = (await client.get("/api/settings", headers=owner)).json()
    assert settings["extension_upgrade_failed"] is False


async def test_an_add_on_that_does_not_load_is_shown_too(client, owner, restore_migrations, monkeypatch):
    class Broken:
        name = "broken"
        capabilities = frozenset()

        def register(self, _app, _hooks):
            raise RuntimeError("cannot start")

    monkeypatch.setattr(extensions, "extension_load_failed", False)
    monkeypatch.setattr(extensions, "loaded_extensions", [])
    monkeypatch.setattr(extensions, "_entry_point_extensions", lambda: [Broken()])
    monkeypatch.setattr(extensions, "_package_extensions", lambda: [])
    assert extensions.load_extensions(app) == []
    await extensions.run_extension_migrations()
    assert (await client.get("/api/health")).json()["extension_upgrade_failed"] is True
