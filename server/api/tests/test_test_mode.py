"""HC2: FARMEEZ_TEST_NO_LOGIN opens the console as owner; off keeps the sign-in."""

from app.config import get_settings


async def test_test_login_off_returns_404(client):
    settings = get_settings()
    assert settings.test_no_login is False
    r = await client.post("/api/auth/test-login")
    assert r.status_code == 404


async def test_test_login_on_returns_owner_token(client, owner, monkeypatch):
    assert owner  # the owner fixture already set the farm up
    monkeypatch.setattr(get_settings(), "test_no_login", True)
    r = await client.post("/api/auth/test-login")
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["user"]["role"] == "owner"
    assert body["token"]
    # The handed-out session is a normal owner session.
    me = await client.get("/api/auth/me", headers={"Authorization": f"Bearer {body['token']}"})
    assert me.status_code == 200 and me.json()["role"] == "owner"
    setup = await client.get("/api/setup")
    assert setup.json()["test_no_login"] is True
