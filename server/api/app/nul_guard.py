"""Refuse NUL bytes before they reach the database (H47e).

Postgres text cannot hold a NUL byte, so a name, note or search word with one
used to end as a DBAPIError and a 500. This answers 422 with a plain sentence
instead. JSON escapes a NUL as \\u0000, so the escaped form is refused too.
"""

from __future__ import annotations

from starlette.types import ASGIApp, Message, Receive, Scope, Send

REFUSED = b'{"detail":"text cannot contain a NUL byte"}'


async def _refuse(send: Send) -> None:
    # A plain ASGI answer: there is no request scope worth building a response on.
    await send(
        {
            "type": "http.response.start",
            "status": 422,
            "headers": [
                (b"content-type", b"application/json"),
                (b"content-length", str(len(REFUSED)).encode()),
            ],
        }
    )
    await send({"type": "http.response.body", "body": REFUSED})


def _has_nul(raw: bytes) -> bool:
    # A raw NUL, its JSON escape (\u0000), or its percent-encoded form in a URL.
    return b"\x00" in raw or b"\\u0000" in raw.lower() or b"%00" in raw.lower()


class RefuseNulBytes:
    """A pure ASGI middleware: buffers a JSON body, checks it, then replays it."""

    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        if _has_nul(scope.get("query_string") or b""):
            await _refuse(send)
            return
        headers = dict(scope.get("headers") or [])
        ctype = headers.get(b"content-type", b"").decode("latin-1")
        if scope["method"] not in ("POST", "PUT", "PATCH") or not ctype.startswith("application/json"):
            await self.app(scope, receive, send)
            return
        body = b""
        more = True
        while more:
            message = await receive()
            body += message.get("body", b"")
            more = message.get("more_body", False)
        if _has_nul(body):
            await _refuse(send)
            return
        replayed = False

        async def replay() -> Message:
            nonlocal replayed
            if not replayed:
                replayed = True
                return {"type": "http.request", "body": body, "more_body": False}
            return await receive()

        await self.app(scope, replay, send)
