"""H47h P3-4: pairing throttle trusts X-Forwarded-For only from TRUSTED_PROXIES."""

import httpx

from app.config import Settings, get_settings
from app.main import app
from app.services import login_throttle


def test_trusted_proxies_default_is_empty(monkeypatch):
    monkeypatch.delenv("TRUSTED_PROXIES", raising=False)
    monkeypatch.delenv("FARMEEZ_TRUSTED_PROXIES", raising=False)
    assert Settings().trusted_proxies == ""


async def test_direct_client_cannot_rotate_xff_to_skip_pairing_lockout(monkeypatch):
    monkeypatch.setattr(get_settings(), "trusted_proxies", "")
    await login_throttle.reset_all()
    transport = httpx.ASGITransport(app=app, client=("198.51.100.20", 41000))
    try:
        async with httpx.AsyncClient(transport=transport, base_url="https://farm.test") as client:
            codes = []
            for i in range(10):
                r = await client.post(
                    "/api/pair/complete",
                    headers={"X-Forwarded-For": f"203.0.113.{i + 1}"},
                    json={"code": "ZZZZZZZZ", "device_name": "probe", "platform": "android"},
                )
                codes.append(r.status_code)
        assert codes == [401] * 5 + [429] * 5, codes
        state = await login_throttle.state("pair-ip:198.51.100.20")
        assert state is not None and state[0] == 5 and state[1] is not None
        for i in range(10):
            assert await login_throttle.state(f"pair-ip:203.0.113.{i + 1}") is None
    finally:
        await login_throttle.reset_all()


async def test_xff_is_trusted_only_from_configured_proxy(monkeypatch):
    # A malformed entry is ignored and does not make the proxy list trust-all.
    monkeypatch.setattr(get_settings(), "trusted_proxies", "172.28.47.10, not-an-ip")
    await login_throttle.reset_all()
    proxy = httpx.ASGITransport(app=app, client=("172.28.47.10", 41001))
    direct = httpx.ASGITransport(app=app, client=("198.51.100.21", 41002))
    body = {"code": "ZZZZZZZZ", "device_name": "probe", "platform": "android"}
    try:
        async with httpx.AsyncClient(transport=proxy, base_url="https://farm.test") as client:
            # The rightmost untrusted hop is the client; a prepended hop is ignored.
            chain = {"X-Forwarded-For": "192.0.2.99, 203.0.113.50"}
            codes = []
            for _ in range(6):
                r = await client.post("/api/pair/complete", headers=chain, json=body)
                codes.append(r.status_code)
            assert codes == [401] * 5 + [429], codes
            state = await login_throttle.state("pair-ip:203.0.113.50")
            assert state is not None and state[0] == 5 and state[1] is not None
            assert await login_throttle.state("pair-ip:192.0.2.99") is None
            # Another client behind the same proxy keeps its own bucket.
            r = await client.post(
                "/api/pair/complete", headers={"X-Forwarded-For": "203.0.113.51"}, json=body
            )
            assert r.status_code == 401
        async with httpx.AsyncClient(transport=direct, base_url="https://farm.test") as client:
            # A direct peer cannot borrow the proxy allowlist.
            for i in range(5):
                r = await client.post(
                    "/api/pair/complete",
                    headers={"X-Forwarded-For": f"203.0.113.{52 + i}"},
                    json=body,
                )
                assert r.status_code == 401, (i, r.status_code, r.text)
            r = await client.post(
                "/api/pair/complete",
                headers={"X-Forwarded-For": "203.0.113.57"},
                json=body,
            )
            assert r.status_code == 429, r.text
        state = await login_throttle.state("pair-ip:198.51.100.21")
        assert state is not None and state[0] == 5 and state[1] is not None
        for i in range(6):
            assert await login_throttle.state(f"pair-ip:203.0.113.{52 + i}") is None
    finally:
        await login_throttle.reset_all()


async def test_trusted_proxy_cidr_walks_chain_from_the_right(monkeypatch):
    monkeypatch.setattr(get_settings(), "trusted_proxies", "172.28.47.0/24")
    await login_throttle.reset_all()
    proxy = httpx.ASGITransport(app=app, client=("172.28.47.10", 41003))
    body = {"code": "ZZZZZZZZ", "device_name": "probe", "platform": "android"}
    try:
        async with httpx.AsyncClient(transport=proxy, base_url="https://farm.test") as client:
            r = await client.post(
                "/api/pair/complete",
                headers={"X-Forwarded-For": "203.0.113.60, 172.28.47.11"},
                json=body,
            )
            assert r.status_code == 401
        state = await login_throttle.state("pair-ip:203.0.113.60")
        assert state is not None and state[0] == 1
        assert await login_throttle.state("pair-ip:172.28.47.11") is None
    finally:
        await login_throttle.reset_all()
