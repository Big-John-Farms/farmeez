"""H47h P3-2: image digest pins + Mosquitto hardening (runnable check).

Every pulled container image in the compose files and Dockerfiles must be
pinned by digest (locally built images with a `build:` key are exempt), and
the Mosquitto broker config must carry the hardening settings.
"""

from __future__ import annotations

import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
COMPOSE_FILES = [REPO / "docker-compose.yml"]
DOCKERFILES = [REPO / "api" / "Dockerfile", REPO / "web" / "Dockerfile"]
MOSQUITTO_CONF = REPO / "deploy" / "mosquitto" / "mosquitto.conf"

DIGEST_RE = re.compile(r"^[\w./:-]+@sha256:[0-9a-f]{64}$")


def _services(path: Path) -> dict[str, dict[str, list[str]]]:
    """Minimal compose parse: service name -> keys -> raw key lines (no yaml dep)."""
    services: dict[str, dict[str, list[str]]] = {}
    current: str | None = None
    in_services = False
    for line in path.read_text(encoding="utf-8").splitlines():
        if re.match(r"^services:\s*$", line):
            in_services = True
            continue
        if not in_services or not line.strip() or line.lstrip().startswith("#"):
            continue
        if re.match(r"^[A-Za-z][\w-]*:\s*$", line):  # top-level key after services
            in_services = line.startswith("services")
            continue
        m = re.match(r"^  ([\w-]+):\s*$", line)
        if m:
            current = m.group(1)
            services.setdefault(current, {})
            continue
        if current is not None:
            km = re.match(r"^    ([\w-]+):(.*)$", line)
            if km:
                services[current].setdefault(km.group(1), []).append(km.group(2).strip())
    assert services, f"no services parsed from {path}"
    return services


def _image_refs(path: Path) -> dict[str, str]:
    """service name -> image reference; only for services that pull an image."""
    out: dict[str, str] = {}
    for name, keys in _services(path).items():
        if "build" in keys:
            continue
        for value in keys.get("image", []):
            out[name] = value.strip("'\"")
    assert out, f"no pulled images parsed from {path}"
    return out


def test_every_pulled_compose_image_is_digest_pinned():
    for path in COMPOSE_FILES:
        refs = _image_refs(path)
        for service, ref in refs.items():
            assert DIGEST_RE.fullmatch(ref), f"{path.name}: {service} image not digest-pinned: {ref!r}"


def test_locally_built_images_are_the_only_unpinned_refs():
    for path in COMPOSE_FILES:
        for name, keys in _services(path).items():
            for value in keys.get("image", []):
                ref = value.strip("'\"")
                if not DIGEST_RE.fullmatch(ref):
                    assert "build" in keys, (
                        f"{path.name}: service {name} pulls unpinned image {ref!r} without a build key"
                    )


def test_dockerfile_from_lines_are_digest_pinned():
    for path in DOCKERFILES:
        froms = [
            line[len("FROM "):].split(" AS ", 1)[0].strip()
            for line in path.read_text(encoding="utf-8").splitlines()
            if line.startswith("FROM ")
        ]
        assert froms, f"no FROM lines parsed from {path}"
        for ref in froms:
            assert DIGEST_RE.fullmatch(ref), f"{path}: FROM not digest-pinned: {ref!r}"


def test_same_image_means_same_digest_across_files():
    by_name: dict[str, set[str]] = {}
    for path in COMPOSE_FILES:
        for service, ref in _image_refs(path).items():
            name = ref.split("@sha256:", 1)[0]
            by_name.setdefault(name, set()).add(ref)
    for name, refs in by_name.items():
        assert len(refs) == 1, f"image {name} pinned to different digests: {sorted(refs)}"
    # The pinned broker tag stays the one the entrypoint/conf were tested with.
    assert any(name.startswith("eclipse-mosquitto:2.0.23") for name in by_name), by_name


def test_mosquitto_conf_has_the_hardening_settings():
    conf = {}
    for line in MOSQUITTO_CONF.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and " " in line:
            key, value = line.split(None, 1)
            conf[key] = value.strip()
    expected = {
        "max_packet_size": "262144",
        "max_connections": "200",
        "persistent_client_expiration": "7d",
        "sys_interval": "0",
        "allow_anonymous": "false",
    }
    # max_keepalive must NOT be set: mosquitto 2.0.23 rejects (not clamps)
    # clients requesting a higher keepalive, refusing sleepy sensors.
    assert "max_keepalive" not in conf, "max_keepalive refuses long-keepalive sensors"
    for key, value in expected.items():
        assert conf.get(key) == value, f"mosquitto.conf missing {key} {value}; has {conf.get(key)!r}"
