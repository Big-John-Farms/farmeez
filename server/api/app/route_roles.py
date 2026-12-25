"""Declared role for every core API route.

The role-matrix test walks app.routes and fails when a route has no entry here.
Roles:
  owner, manager - farm owner and managers (Manager dependency)
  worker - any signed-in worker account
  device - a paired phone device token (sync push/pull)
  tv - a read-only TV board device code (scope board)
  ingest - sensor HTTP ingest with the shared X-Ingest-Key header
  public - no sign-in required
"""

ANY_USER = ("owner", "manager", "worker")
MANAGER = ("owner", "manager")
OWNER = ("owner",)
PUBLIC = ("public",)
INGEST = ("ingest",)
DEVICE = ("device",)
TV_BOARD = ("owner", "manager", "worker", "tv")

# (method, full path, roles, note)
CORE_ROUTE_ROLES: list[tuple[str, str, tuple[str, ...], str]] = [
    # auth
    ("GET", "/api/setup", PUBLIC, "first-run status"),
    ("GET", "/api/setup/species", PUBLIC, "core species list for the first-run wizard"),
    ("POST", "/api/setup", PUBLIC, "first-run owner creation"),
    ("POST", "/api/auth/test-login", PUBLIC, "test hubs only; 404 when disabled"),
    ("GET", "/api/auth/users", ANY_USER, "names of people who can sign in (signed-in only)"),
    ("POST", "/api/auth/login", PUBLIC, "username + password/PIN"),
    ("GET", "/api/auth/me", ANY_USER, "own profile"),
    ("PATCH", "/api/auth/me", ANY_USER, "own language/theme/name/password (current password for changes)"),
    ("POST", "/api/auth/logout-all", ANY_USER, "revoke all sessions and device tokens"),
    ("GET", "/api/users", ANY_USER, "display names and roles only"),
    ("POST", "/api/users", MANAGER, "create helper/user"),
    ("PATCH", "/api/users/{user_id}", MANAGER, "edit helper/user"),
    # board (also accepts a TV code)
    ("GET", "/api/board", TV_BOARD, "read-only TV payload"),
    ("GET", "/api/board/photos/{photo_id}", TV_BOARD, "board pictures only"),
    ("POST", "/api/board/alerts/{alert_id}/going", TV_BOARD, "the one TV write"),
    # harvest and sales
    ("GET", "/api/harvests", MANAGER, "harvest credits"),
    ("POST", "/api/harvests", MANAGER, "create harvest credit"),
    ("POST", "/api/harvests/{harvest_id}/disposition", MANAGER, "record thrown away or kept apart for a held harvest"),
    ("POST", "/api/harvests/{harvest_id}/hold-ack", MANAGER, "state that a harvest was collected after a hold release"),
    ("GET", "/api/sales", MANAGER, "sales list"),
    ("POST", "/api/sales", MANAGER, "create sale"),
    ("GET", "/api/sales/{sale_id}", MANAGER, "sale detail"),
    ("GET", "/api/sales/{sale_id}/receipt.pdf", MANAGER, "sale receipt PDF, not a tax invoice"),
    ("POST", "/api/sales/convert-old", MANAGER, "link old sale records to sales without posting money"),
    # stock
    ("GET", "/api/stock/moves", MANAGER, "stock moves"),
    ("POST", "/api/stock/moves", MANAGER, "add stock move"),
    ("GET", "/api/stock/levels", MANAGER, "stock levels"),
    ("DELETE", "/api/stock/moves/{move_id}", MANAGER, "remove stock move"),
    ("POST", "/api/stock/moves/{move_id}/restore", MANAGER, "undo stock move remove"),
    # treatment holds: visible to all signed-in users,
    # managed by owners/managers
    ("GET", "/api/treatment-holds", ANY_USER, "active/historical treatment holds"),
    ("GET", "/api/treatment-holds/{hold_id}", ANY_USER, "treatment hold detail"),
    ("POST", "/api/treatment-holds", MANAGER, "create treatment hold"),
    ("PATCH", "/api/treatment-holds/{hold_id}", MANAGER, "edit treatment hold"),
    ("POST", "/api/treatment-holds/{hold_id}/release", MANAGER, "release treatment hold after safe review"),
    ("DELETE", "/api/treatment-holds/{hold_id}", MANAGER, "soft-delete treatment hold"),
    # weighing samples
    ("POST", "/api/weigh-samples", MANAGER, "record weighing sample"),
    ("GET", "/api/weigh-samples", ANY_USER, "weighing trend history"),
    # crop plans: owner and any role that may manage; workers meet the jobs as tasks
    ("GET", "/api/crop-plans", MANAGER, "crop plans"),
    ("POST", "/api/crop-plans", MANAGER, "create a plan and its dated jobs"),
    ("POST", "/api/crop-plans/preview", MANAGER, "look at the dates; writes nothing"),
    ("POST", "/api/crop-plans/{plan_id}/finish", MANAGER, "close a plan and count open jobs"),
    ("POST", "/api/crop-plans/{plan_id}/stop", MANAGER, "stop a plan and cancel future jobs"),
    # overview counts independent of capped lists
    ("GET", "/api/overview/summary", ANY_USER, "overview database counts"),
    # exports (managers)
    ("GET", "/api/export.csv", MANAGER, "entity CSV export"),
    ("GET", "/api/export.zip", MANAGER, "all-entity ZIP export"),
    # hub info
    ("GET", "/api/hub/info", PUBLIC, "hub identity and capabilities"),
    # logs and tasks
    ("GET", "/api/logs", ANY_USER, "workers get redacted details"),
    ("POST", "/api/logs", ANY_USER, "workers get redacted details"),
    ("GET", "/api/logs/{log_id}", ANY_USER, "workers get redacted details"),
    ("GET", "/api/tasks", ANY_USER, "workers get their own/unassigned tasks"),
    ("POST", "/api/tasks", MANAGER, "create a task"),
    ("PATCH", "/api/tasks/{task_id}", MANAGER, "edit a task"),
    ("POST", "/api/tasks/{task_id}/start", ANY_USER, "worker may start own task"),
    ("POST", "/api/tasks/{task_id}/complete", ANY_USER, "worker may finish own task"),
    ("DELETE", "/api/tasks/{task_id}", MANAGER, "soft delete task"),
    ("POST", "/api/tasks/{task_id}/restore", MANAGER, "undo task delete"),
    ("GET", "/api/work-sheet.csv", ANY_USER, "workers see only own work"),
    # records whose money waits for the owner or a manager
    ("GET", "/api/reviews", MANAGER, "records that wait for a decision"),
    ("POST", "/api/reviews/{log_id}/approve", MANAGER, "count this record's money once"),
    ("POST", "/api/reviews/{log_id}/reject", MANAGER, "keep the record without money"),
    # schedules and simple money
    ("GET", "/api/schedules", ANY_USER, "repeating tasks"),
    ("GET", "/api/schedules/{schedule_id}", ANY_USER, "repeating task"),
    ("POST", "/api/schedules", MANAGER, "create schedule"),
    ("PUT", "/api/schedules/{schedule_id}", MANAGER, "edit schedule"),
    ("GET", "/api/cash-categories", MANAGER, "money categories"),
    ("GET", "/api/cash-entries", MANAGER, "money entries"),
    ("POST", "/api/cash-entries", MANAGER, "add money entry"),
    ("PATCH", "/api/cash-entries/{entry_id}", MANAGER, "edit money entry"),
    ("DELETE", "/api/cash-entries/{entry_id}", MANAGER, "remove money entry"),
    ("POST", "/api/cash-entries/{entry_id}/restore", MANAGER, "restore money entry"),
    ("POST", "/api/cash/from-log/{log_id}", MANAGER, "money entry from log"),
    ("GET", "/api/money/overview", MANAGER, "cash overview"),
    ("GET", "/api/money/profit", MANAGER, "simple profit by group"),
    ("GET", "/api/money/series", MANAGER, "money chart by day, month or year"),
    ("GET", "/api/money/groups", MANAGER, "money per group with earlier periods"),
    ("GET", "/api/money/enterprises", MANAGER, "enterprise names for the money filter"),
    ("GET", "/api/money/cash-totals", MANAGER, "money in/out/net for the shown filters"),
    ("GET", "/api/money/dashboard", MANAGER, "money dashboard: forecast, trend, groups, insights"),
    ("POST", "/api/money/cash-count", MANAGER, "cash count"),
    ("GET", "/api/money/export.csv", MANAGER, "money CSV"),
    # pairing
    ("POST", "/api/pair/codes", MANAGER, "session manager/owner only"),
    ("POST", "/api/pair/complete", PUBLIC, "one-time code + credentials"),
    ("POST", "/api/board/token", MANAGER, "session manager/owner only"),
    ("GET", "/api/pair/devices", MANAGER, "paired devices"),
    ("POST", "/api/pair/devices/{device_id}/revoke", ANY_USER, "own device only for workers"),
    # areas, photos, assets
    ("GET", "/api/care/species", ANY_USER, "basic species list"),
    ("GET", "/api/areas", ANY_USER, "areas"),
    ("POST", "/api/areas", MANAGER, "create area"),
    ("POST", "/api/example-farm", MANAGER, "labeled example farm data"),
    ("DELETE", "/api/example-farm", MANAGER, "remove only the labeled example rows"),
    ("PUT", "/api/areas/{area_id}", MANAGER, "update area"),
    ("POST", "/api/photos", ANY_USER, "upload a photo"),
    ("GET", "/api/photos/{photo_id}", ANY_USER, "receipt photos refused to workers"),
    ("GET", "/api/assets", ANY_USER, "workers get redacted details"),
    ("POST", "/api/assets", MANAGER, "create item; helpers may not create items"),
    ("GET", "/api/assets/by-code/{code}", ANY_USER, "workers get redacted details"),
    ("GET", "/api/assets/{asset_id}", ANY_USER, "workers get redacted details"),
    ("PATCH", "/api/assets/{asset_id}", ANY_USER, "workers may only update condition/notes"),
    ("GET", "/api/assets/{asset_id}/qr.svg", ANY_USER, "QR label"),
    ("GET", "/api/assets/{asset_id}/logs", ANY_USER, "workers get redacted details"),
    ("GET", "/api/labels.pdf", ANY_USER, "QR label sheets"),
    # search
    ("GET", "/api/search", ANY_USER, "names and titles only; people for managers"),
    # sensors and alerts
    ("POST", "/api/sensors", INGEST, "device ingest key, not a user session"),
    ("GET", "/api/sensors/latest", ANY_USER, "latest readings"),
    ("GET", "/api/sensors/history", ANY_USER, "readings history"),
    ("GET", "/api/devices", ANY_USER, "devices"),
    ("PATCH", "/api/devices/{serial}", MANAGER, "rename/assign device"),
    ("POST", "/api/devices/{serial}/login", MANAGER, "make a per-sensor MQTT login; password shown once"),
    ("GET", "/api/thresholds", ANY_USER, "sensor limits"),
    ("PUT", "/api/thresholds", MANAGER, "set sensor limit"),
    ("GET", "/api/alerts", ANY_USER, "alerts"),
    ("POST", "/api/alerts/{alert_id}/acknowledge", ANY_USER, "acknowledge alert"),
    ("POST", "/api/alerts/{alert_id}/resolve", MANAGER, "close alert by hand"),
    ("POST", "/api/alerts/{alert_id}/handle", ANY_USER, "worker Finish flow"),
    # sync
    ("POST", "/api/sync/push", DEVICE, "paired device token only"),
    ("GET", "/api/sync/pull", DEVICE, "paired device token only"),
    ("GET", "/api/sync/conflicts", MANAGER, "session manager/owner only"),
    ("POST", "/api/sync/conflicts/{conflict_id}/resolve", MANAGER, "session manager/owner only"),
    # system
    ("GET", "/api/health", PUBLIC, "health check"),
    ("GET", "/api/settings", ANY_USER, "workers get redacted settings"),
    ("POST", "/api/settings/logo", OWNER, "farm logo"),
    ("DELETE", "/api/settings/logo", OWNER, "remove farm logo"),
    ("PUT", "/api/settings", OWNER, "farm settings"),
    ("GET", "/api/backups", MANAGER, "backup list"),
    ("POST", "/api/backups/run", OWNER, "run backup now"),
    ("POST", "/api/backups/restore-check", OWNER, "restore check"),
    ("GET", "/api/backups/inventory", OWNER, "restore inventory"),
    ("GET", "/api/backups/restore-jobs", OWNER, "restore jobs"),
    ("POST", "/api/backups/restore-prepare", OWNER, "prepare restore into isolated target"),
    ("POST", "/api/backups/restore-activate", OWNER, "activate prepared restore"),
    ("POST", "/api/backups/restore-rollback", OWNER, "roll back activated restore"),
    ("POST", "/api/backups/restore-accept", OWNER, "accept activated restore"),
    ("GET", "/api/backups/recovery-sheet", OWNER, "printable backup recovery sheet without the password"),
    ("GET", "/api/push/key", ANY_USER, "web push public key"),
    ("POST", "/api/push/subscribe", ANY_USER, "own push subscription"),
    ("POST", "/api/push/test", ANY_USER, "test notification"),
    ("GET", "/api/events", TV_BOARD, "live server-sent events"),
]


def render_role_matrix(rows: list[tuple[str, str, tuple[str, ...], str]]) -> str:
    """The markdown table for docs/ROLE-MATRIX.md, from the declared rows.

    Sorted by path then method so the document has one stable order. The
    role-matrix test compares the document with this rendering: a new or
    changed route fails until the document is regenerated.
    """
    lines = ["| Method | Path | Allowed roles | Note |", "|---|---|---|---|"]
    for method, path, roles, note in sorted(rows, key=lambda r: (r[1], r[0])):
        lines.append(
            f"| {method} | `{path}` | {', '.join(roles)} | {str(note).replace('|', chr(92) + '|')} |"
        )
    return "\n".join(lines) + "\n"
