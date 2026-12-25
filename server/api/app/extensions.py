"""Neutral extension loader and hook registry.

Core knows only that extensions may exist and which capabilities they contribute.
Extensions are discovered from entry points (group ``farmeez.hub.extensions``)
and from the optional package that is installed next to it. When no extension is present
the core runs on its own.
"""

from __future__ import annotations

import importlib
import inspect
import logging
from dataclasses import dataclass
from importlib.metadata import entry_points
from typing import Any, Callable, Protocol, runtime_checkable

from fastapi import FastAPI
from pydantic import BaseModel

log = logging.getLogger("farmeez.extensions")
ENTRY_POINT_GROUP = "farmeez.hub.extensions"

# Capabilities the core implements itself.
CORE_CAPABILITIES: set[str] = {
    "areas",
    "assets",
    "backups",
    "events",
    "helpers",
    "logs",
    "money",
    "photos",
    "schedules",
    "sensors",
    "settings",
    "sync",
    "tasks",
}


@dataclass(frozen=True)
class PullEntity:
    """A synced table contributed by an extension: pull-entity name, ORM
    model (must carry a rev column maintained like core synced tables),
    and a serializer turning a row into the phone-shaped payload dict."""

    entity: str
    model: Any
    serialize: Callable[[Any], dict]


@dataclass(frozen=True)
class Role:
    """An extra role beyond the owner. `manage` marks roles allowed to manage."""

    name: str
    manage: bool = False


@runtime_checkable
class Extension(Protocol):
    name: str
    capabilities: set[str]

    def register(self, app: FastAPI, hooks: "Hooks") -> None: ...


class Hooks:
    """Generic extension points. Names describe what the hook does."""

    def __init__(self) -> None:
        self.sync_entities: list[Any] = []
        self.pull_entities: list[PullEntity] = []
        self.pull_filter: list[Any] = []
        self.push_authorizer: list[Any] = []
        self.scheduler_jobs: list[tuple[str, Callable[..., Any]]] = []
        self.settings_sections: list[type[BaseModel]] = []
        self.board_panels: list[Any] = []
        self.nav_items: list[Any] = []
        self.login_methods: list[Any] = []
        # Core includes helper accounts (role "worker") with PIN sign-in;
        # extensions add more roles (for example a manager).
        self.user_roles: list[Role] = [Role("worker")]
        self.task_hooks: list[Any] = []
        # Each entry is called as policy(user, action) where action is "code" or "pair".
        self.pairing_policy: list[Any] = []
        self.migration_runners: list[Any] = []
        self.log_created: list[Any] = []
        # Audit writers (an extension may store the audit row).
        self.audit_writers: list[Any] = []
        self.record_changes: list[Any] = []
        # Called after an asset is created or changed by web, API or sync:
        # hook(session, asset, before_details_or_None, user_or_None).
        self.asset_changed: list[Any] = []
        # Photo visibility guards: hook(session, photo_id, user) -> True to deny (404).
        self.photo_denied: list[Any] = []
        # How many crop plans may run at once (None means no limit).
        self.crop_plan_limit: int | None = 1
        # Sales: units used by a sale, extra fields on a sale, and who books its money.
        # hook(session, sale, units) -> units
        self.sale_units: list[Any] = []
        # hook(session, sale, fields) -> dict of extra fields
        self.sale_fields: list[Any] = []
        # hook(session, sale, user) -> True when the hook takes care of the money entry
        self.sale_money: list[Any] = []
        # Extra (label, value) rows printed on the sale receipt PDF:
        # hook(session, sale, sale_fields, lang) -> list[tuple[str, str]]
        self.sale_receipt_rows: list[Any] = []
        # Called after a new sale is saved and before the commit:
        # hook(session, sale, user) -> None
        self.sale_created: list[Any] = []
        # Called before a removed cash entry is restored: hook(session, entry, user).
        # Raise HTTPException to refuse the restore.
        self.cash_entry_restore: list[Any] = []

    def allowed_roles(self) -> set[str]:
        return {"owner"} | {role.name for role in self.user_roles}

    def manage_roles(self) -> set[str]:
        return {"owner"} | {role.name for role in self.user_roles if role.manage}

    def can_manage(self, role: str) -> bool:
        return role in self.manage_roles()


hooks = Hooks()
loaded_extensions: list[Extension] = []
extension_load_failed: bool = False
extension_upgrade_failed: bool = False


async def run_extension_migrations() -> None:
    """Run migrations contributed by extensions, after core migrations.

    Core startup calls this; with no extension registered it does nothing.
    Each runner may be a plain callable or a coroutine function. A failing
    runner is logged and does not stop the core from starting."""
    global extension_upgrade_failed
    failed = False
    for runner in hooks.migration_runners:
        try:
            result = runner()
            if inspect.isawaitable(result):
                await result
        except Exception:  # noqa: BLE001 - core must start even if an extension migration fails
            failed = True
            log.exception("extension migration runner failed")
    extension_upgrade_failed = failed or extension_load_failed


def pairing_allowed(user: Any, action: str) -> bool:
    """Core allows the owner and helpers pairing a phone with their PIN;
    extensions may widen the policy per action (for example manager codes)."""
    role = getattr(user, "role", None)
    if role == "owner":
        return True
    if role == "worker" and action == "pair":
        return True
    return any(policy(user, action) for policy in hooks.pairing_policy)


def capabilities() -> list[str]:
    caps = set(CORE_CAPABILITIES)
    for ext in loaded_extensions:
        caps.update(ext.capabilities)
    return sorted(caps)


def _entry_point_extensions():
    for ep in entry_points(group=ENTRY_POINT_GROUP):
        try:
            yield ep.load()
        except Exception:  # noqa: BLE001 - one broken entry point must not stop startup
            log.exception("could not load extension entry point %s", ep.name)



def load_extensions(app: FastAPI) -> list[Extension]:
    """Discover and register extensions. Missing extensions leave core alone."""
    global extension_load_failed
    if loaded_extensions:
        return list(loaded_extensions)
    for ext in _entry_point_extensions():
        name = getattr(ext, "name", type(ext).__name__)
        try:
            ext.register(app, hooks)
        except Exception:  # noqa: BLE001 - log and keep core running
            log.exception("extension %s failed to register", name)
            extension_load_failed = True
            continue
        loaded_extensions.append(ext)
        log.info("loaded extension %s (capabilities: %s)", name, ",".join(sorted(ext.capabilities)))
    return list(loaded_extensions)
