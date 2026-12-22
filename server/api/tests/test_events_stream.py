"""Audit A1: open live-event streams must not hold database connections."""

import asyncio
import socket

import httpx
import uvicorn
from app.main import app


def _free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


async def _serve():
    port = _free_port()
    config = uvicorn.Config(app, host="127.0.0.1", port=port, log_level="warning", lifespan="off")
    server = uvicorn.Server(config)
    task = asyncio.create_task(server.serve())
    for _ in range(200):
        if server.started:
            break
        await asyncio.sleep(0.05)
    assert server.started, "test server did not start"
    return port, server, task


async def _stop(server, task):
    server.should_exit = True
    await asyncio.wait_for(task, timeout=10)


async def test_events_requires_signin(client):
    r = await client.get("/api/events")
    assert r.status_code == 401


async def test_twenty_open_event_streams_do_not_block_normal_requests(owner):
    """Each open console page / TV board keeps an SSE stream open. They must
    release their database session before streaming, so 20 open streams cannot
    exhaust the pool (5 + 10 overflow) and block ordinary API requests."""
    token = owner["Authorization"].split(" ", 1)[1]
    port, server, task = await _serve()
    streams = []
    try:
        async with httpx.AsyncClient(base_url=f"http://127.0.0.1:{port}", timeout=None) as c:
            async def open_stream():
                cm = c.stream("GET", f"/api/events?t={token}")
                resp = await asyncio.wait_for(cm.__aenter__(), timeout=8)
                assert resp.status_code == 200, resp.status_code
                lines = resp.aiter_lines()
                first = await asyncio.wait_for(lines.__anext__(), timeout=8)
                assert first.startswith("event: hello"), first
                return cm, resp

            try:
                for _ in range(20):
                    streams.append(await open_stream())
                # With a session pinned per stream the pool is full here and this
                # ordinary request never gets an answer.
                r = await asyncio.wait_for(c.get("/api/auth/me", headers=owner), timeout=5)
                assert r.status_code == 200, r.status_code
            finally:
                for cm, resp in streams:
                    try:
                        await resp.aclose()
                    finally:
                        await cm.__aexit__(None, None, None)
    finally:
        await _stop(server, task)
