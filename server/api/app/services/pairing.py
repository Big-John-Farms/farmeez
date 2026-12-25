"""Pairing helpers: one-time codes, CA fingerprint and QR payloads."""

import base64
import hashlib
import hmac
import json
import secrets
import ssl
from datetime import timedelta
from pathlib import Path

import segno

from ..config import get_settings
from ..extensions import hooks, pairing_allowed

CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"  # Crockford base32, no I L O U
CODE_LENGTH = 8
CODE_TTL = timedelta(minutes=10)
PAIR_URI_PREFIX = "farmeez://pair?d="

_TRANSLATE = str.maketrans({"O": "0", "I": "1", "L": "1"})


def can_issue_code_for(issuer, target) -> bool:
    """Explicit role-pair rule for making and redeeming a pairing code.

    The owner may pair any allowed person. A non-owner manager may pair only
    themselves or a helper (non-managing) person; pairing the owner or another
    privileged role needs the owner. The rule is checked again at redemption.
    """
    if issuer is None or target is None:
        return False
    if not pairing_allowed(issuer, "code"):
        return False
    if not pairing_allowed(target, "pair"):
        return False
    if getattr(issuer, "role", None) == "owner":
        return True
    if not hooks.can_manage(getattr(issuer, "role", None)):
        return False
    issuer_id = getattr(issuer, "id", None)
    target_id = getattr(target, "id", None)
    if issuer_id is not None and target_id is not None and str(issuer_id) == str(target_id):
        return True
    if getattr(target, "role", None) == "owner" or hooks.can_manage(getattr(target, "role", None)):
        return False
    return True


def normalize_code(code: str) -> str:
    """Normalize typed codes: uppercase, Crockford lookalikes mapped, separators dropped."""
    return "".join(ch for ch in code.upper().translate(_TRANSLATE) if ch.isalnum())


def generate_code() -> str:
    return "".join(secrets.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))


def code_hash(code: str) -> str:
    """Deterministic lookup hash per steering S-4 (never stores the plain code)."""
    key = get_settings().secret_key.encode()
    return hmac.new(key, normalize_code(code).encode(), hashlib.sha256).hexdigest()


def ca_sha256(path: str | Path | None = None) -> str | None:
    """SHA-256 hex of the Caddy local root CA in DER form, or None if missing."""
    target = Path(path if path is not None else get_settings().caddy_root_ca)
    try:
        data = target.read_bytes()
    except OSError:
        return None
    if b"-----BEGIN CERTIFICATE-----" in data:
        try:
            der = ssl.PEM_cert_to_DER_cert(data.decode("ascii"))
        except (ValueError, ssl.SSLError, UnicodeDecodeError):
            return None
    else:
        der = data
    if not der:
        return None
    return hashlib.sha256(der).hexdigest()


def hub_host(request) -> str:
    """Pick the advertised host from FARMEEZ_HOSTS; never trust an unchecked Host header."""
    hosts = [h.strip() for h in get_settings().farmeez_hosts.split(",") if h.strip()]
    if not hosts:
        hosts = ["localhost"]
    forwarded = request.headers.get("x-forwarded-host", "")
    candidate = forwarded.split(",")[0].strip()
    allowed = {h.lower(): h for h in hosts}
    if candidate and candidate.lower() in allowed:
        return allowed[candidate.lower()]
    return hosts[0]


def hub_url(request) -> str:
    return f"https://{hub_host(request)}"


def qr_payload(hub: str, hub_id: str, ca: str | None, code: str, target_name: str | None = None) -> str:
    payload = {"v": 1, "hub": hub, "hid": hub_id, "ca": ca, "pc": code}
    if target_name:
        # Personal one-scan code: the app skips the sign-in screen and pairs as this person.
        payload["p"] = 1
        payload["u"] = target_name
    raw = json.dumps(payload, separators=(",", ":")).encode()
    token = base64.urlsafe_b64encode(raw).decode().rstrip("=")
    return f"{PAIR_URI_PREFIX}{token}"


def decode_qr_payload(uri: str) -> dict:
    if not uri.startswith(PAIR_URI_PREFIX):
        raise ValueError("not a pairing payload")
    token = uri[len(PAIR_URI_PREFIX):]
    padded = token + "=" * (-len(token) % 4)
    return json.loads(base64.urlsafe_b64decode(padded.encode()))


def qr_svg_data_uri(payload: str) -> str:
    return segno.make(payload, error="m").svg_data_uri(scale=4, border=1)
