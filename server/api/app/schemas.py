import uuid
from datetime import date, datetime, time
from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, computed_field, field_validator

from .models import ASSET_TYPES, LOG_TYPES
from .services import alarms, species as species_service

AssetType = Literal[ASSET_TYPES]  # type: ignore[valid-type]
LogType = Literal[LOG_TYPES]  # type: ignore[valid-type]
Lang = Literal["en", "th"]
# Ten themes: Farmeez (farm green, default), five calm/utility themes and five fun themes.
# Names from the earlier theme sets stay valid (the phone app still sends them, and old
# profiles hold them): tuktuk becomes fun and lotus becomes orchid, the rest are stored as sent.
THEME_NAMES = ("farmeez", "pond", "mango", "orchid", "chalk", "fun", "songkran", "loykrathong", "nightmarket", "muaythai")
LEGACY_THEME_NAMES = ("rainforest", "banana", "bamboo", "lemongrass", "tea", "paddy", "durian", "teak", "soil", "buffalo", "tuktuk", "lotus")
ThemeName = Literal["farmeez", "pond", "mango", "orchid", "chalk", "fun", "songkran", "loykrathong", "nightmarket", "muaythai", "rainforest", "banana", "bamboo", "lemongrass", "tea", "paddy", "durian", "teak", "soil", "buffalo", "tuktuk", "lotus"]  # tuktuk -> fun, lotus -> orchid


def normalize_theme(value: str) -> str:
    """Nearest current theme for old saved names (tuktuk -> fun, lotus -> orchid)."""
    return {"tuktuk": "fun", "lotus": "orchid"}.get(value, value)
UiMode = Literal["dark", "light", "system"]


class ORM(BaseModel):
    model_config = ConfigDict(from_attributes=True)


# ── Auth / users ───────────────────────────────────────────────────────────


class SetupIn(BaseModel):
    farm_name: str = Field(min_length=1, max_length=128)
    username: str = Field(min_length=2, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    display_name: str = Field(min_length=1, max_length=128)
    password: str = Field(min_length=1, max_length=128)  # any non-empty password; no length rule
    lang: Lang = "en"


class SettingsUpdate(BaseModel):
    """Farm settings the owner may change. Types and ranges are checked here so a
    bad value can never reach the scheduler."""

    model_config = ConfigDict(extra="forbid")

    farm_name: str | None = Field(default=None, min_length=1, max_length=128)
    species_kept: list[str] | None = Field(default=None, max_length=64)
    farm_lat: float | None = Field(default=None, ge=-90, le=90)
    farm_lng: float | None = Field(default=None, ge=-180, le=180)
    default_lang: Lang | None = None
    default_theme: ThemeName | None = None
    default_ui_mode: UiMode | None = None
    units: Literal["metric", "imperial"] | None = None
    backup_enabled: bool | None = None
    backup_subdir: str | None = Field(default=None, min_length=1, max_length=255)
    backup_hour: int | None = Field(default=None, ge=0, le=23)
    backup_keep: int | None = Field(default=None, ge=1, le=365)
    device_offline_minutes: int | None = Field(default=None, ge=1, le=1440)
    frigate_enabled: bool | None = None
    care_card_enabled: bool | None = None
    tree_finder_enabled: bool | None = None
    frigate_topic_prefix: str | None = Field(default=None, min_length=1, max_length=64)
    frigate_url: str | None = Field(default=None, max_length=255)
    work_by_person: bool | None = None
    board_screens: list[Literal["farm", "power", "animals", "cameras", "map", "work", "crops"]] | None = Field(default=None, min_length=1, max_length=7)
    board_seconds: int | None = Field(default=None, ge=5, le=120)
    board_hide_names: bool | None = None
    board_night_dim: bool | None = None
    board_sound: bool | None = None
    # reminders and simple cash book.
    reminder_minutes_before: int | None = Field(default=None, ge=0, le=1440)
    cash_opening_balance: float | None = None

    @field_validator("species_kept")
    @classmethod
    def _clean_species_kept(cls, v):
        if v is None:
            return v
        known = species_service.species_keys()
        out: list[str] = []
        for key in v:
            key = key.strip().lower()
            if key not in known:
                raise ValueError("unknown species")
            if key not in out:
                out.append(key)
        return out

    @field_validator("default_theme", mode="before")
    @classmethod
    def _norm_default_theme(cls, v):
        return normalize_theme(v) if isinstance(v, str) else v

    @field_validator("frigate_topic_prefix", mode="before")
    @classmethod
    def _clean_topic_prefix(cls, v):
        if isinstance(v, str):
            v = v.strip().strip("/")
            if not v or "+" in v or "#" in v or "//" in v or not all(
                ch.isalnum() or ch in "/_-" for ch in v
            ):
                raise ValueError("invalid MQTT topic prefix")
        return v

    @field_validator("frigate_url")
    @classmethod
    def _check_frigate_url(cls, v: str | None):
        if v:
            v = v.strip()
            if not v.startswith(("http://", "https://")):
                raise ValueError("Frigate URL must start with http:// or https://")
            return v.rstrip("/")
        return v


class LoginIn(BaseModel):
    """Username plus password; extensions may accept extra credential fields."""

    model_config = ConfigDict(extra="allow")

    username: str
    password: str | None = None


class UserOut(ORM):
    id: uuid.UUID
    username: str
    display_name: str
    nickname: str | None = None
    short_name: str = ""  # nickname or first name: what screens show (records keep display_name)
    role: str
    lang: str
    theme: str | None = None
    ui_mode: str | None = None
    active: bool
    login_flags: dict = Field(default_factory=dict)
    has_password: bool = False


class TokenOut(BaseModel):
    token: str
    user: UserOut


class UserUpdate(BaseModel):
    """Fields a user may change on their own profile; extensions may add more."""

    model_config = ConfigDict(extra="allow")

    display_name: str | None = None
    nickname: str | None = Field(default=None, max_length=64)
    password: str | None = Field(default=None, min_length=1, max_length=128)  # any non-empty password; no length rule
    current_password: str | None = Field(default=None, max_length=128)  # required to change own password
    current_pin: str | None = Field(default=None, max_length=16)  # required to change or clear own PIN
    lang: Lang | None = None
    theme: ThemeName | None = None

    @field_validator("theme", mode="before")
    @classmethod
    def _norm_theme(cls, v):
        return normalize_theme(v) if isinstance(v, str) else v
    ui_mode: UiMode | None = None


class LogoutAllIn(BaseModel):
    confirm: bool = False


class LoginUserOut(BaseModel):
    """What the login screen shows: who can sign in, and how."""

    username: str
    display_name: str
    nickname: str | None = None
    short_name: str = ""
    login_flags: dict = Field(default_factory=dict)


RoleName = Literal["owner", "manager", "worker"]


class UserCreate(BaseModel):
    username: str = Field(min_length=2, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    display_name: str = Field(min_length=1, max_length=128)
    nickname: str | None = Field(default=None, max_length=64)
    role: RoleName = "worker"
    password: str | None = Field(default=None, min_length=1, max_length=128)  # any non-empty password; no length rule
    pin: str | None = Field(default=None, pattern=r"^\d{6}$")
    lang: Lang = "th"


class UserAdminUpdate(BaseModel):
    display_name: str | None = None
    nickname: str | None = Field(default=None, max_length=64)
    role: RoleName | None = None
    password: str | None = Field(default=None, min_length=1, max_length=128)  # any non-empty password; no length rule
    pin: str | None = Field(default=None, pattern=r"^\d{6}$")
    lang: Lang | None = None
    active: bool | None = None


class PairCompleteIn(BaseModel):
    """Phone pairing request; extensions may accept extra login fields."""

    model_config = ConfigDict(extra="allow")

    code: str = Field(min_length=1, max_length=64)
    username: str | None = None  # omitted for a personal one-scan code
    password: str | None = None
    device_name: str | None = Field(default=None, max_length=64)
    platform: str | None = Field(default=None, max_length=16)
    app_version: str | None = Field(default=None, max_length=32)
    app_capabilities: list[str] = Field(default_factory=list, max_length=64)


class PairCodeIn(BaseModel):
    """Optional target person for a personal one-scan QR (manager/owner only)."""

    for_user_id: uuid.UUID | None = None


class PairCodeOut(BaseModel):
    code: str
    expires_at: datetime
    qr: str
    qr_svg: str
    for_user_id: uuid.UUID | None = None
    for_user_name: str | None = None


class PairCompleteOut(BaseModel):
    token: str
    device_id: uuid.UUID
    user: UserOut
    hub_id: str


class BoardTokenOut(BaseModel):
    token: str
    device_id: uuid.UUID


class SyncDeviceOut(ORM):
    id: uuid.UUID
    user_id: uuid.UUID
    name: str | None
    platform: str | None
    app_version: str | None
    app_capabilities: list
    paired_at: datetime
    last_seen_at: datetime | None
    last_pull_rev: int
    revoked_at: datetime | None


# sync push/pull and conflict review payloads.
class SyncOpIn(BaseModel):
    model_config = ConfigDict(extra="ignore")

    # Ids are checked per op in services.sync.push, so one bad record comes back as
    # "rejected" instead of failing the whole batch with a 422.
    op_id: str = Field(min_length=1, max_length=64)
    entity: str = Field(min_length=1, max_length=32)
    action: str = Field(min_length=1, max_length=32)
    id: str = Field(min_length=1, max_length=64)
    base_rev: int | None = None
    changed: list[str] = Field(default_factory=list, max_length=64)
    data: dict | None = None
    client_ts: str | None = None


class SyncPushIn(BaseModel):
    device_id: uuid.UUID
    ops: list[SyncOpIn]


class ConflictResolveIn(BaseModel):
    resolution: Literal["keep_server", "use_client"]


class BackupRunIn(BaseModel):
    password: str | None = Field(default=None, max_length=256)


class RestoreCheckIn(BaseModel):
    file: str | None = Field(default=None, max_length=255)
    username: str | None = Field(default=None, max_length=64)
    secret: str | None = Field(default=None, max_length=256)
    backup_password: str | None = Field(default=None, max_length=256)


class RestorePrepareIn(RestoreCheckIn):
    username: str = Field(min_length=1, max_length=64)
    secret: str = Field(min_length=1, max_length=256)


class RestoreConfirmIn(BaseModel):
    job_id: str = Field(min_length=8, max_length=32)
    confirm: str = Field(min_length=1, max_length=32)
    username: str = Field(min_length=1, max_length=64)
    secret: str = Field(min_length=1, max_length=256)


class RestoreJobConfirmIn(BaseModel):
    job_id: str = Field(min_length=8, max_length=32)
    confirm: str = Field(min_length=1, max_length=32)


# ── Areas ──────────────────────────────────────────────────────────────────


class AreaIn(BaseModel):
    name: str = Field(min_length=1, max_length=128)
    name_th: str | None = None
    kind: str | None = None
    notes: str | None = None
    active: bool = True


class AreaOut(ORM, AreaIn):
    id: uuid.UUID


# ── Assets ─────────────────────────────────────────────────────────────────


class AssetIn(BaseModel):
    type: AssetType
    name: str = Field(min_length=1, max_length=128)
    name_th: str | None = None
    area_id: uuid.UUID | None = None
    parent_id: uuid.UUID | None = None
    photo_id: uuid.UUID | None = None
    details: dict = Field(default_factory=dict)
    notes: str | None = None
    condition: str | None = Field(default=None, max_length=24)
    end_reason: str | None = Field(default=None, max_length=16)
    lat: float | None = None
    lon: float | None = None
    gps_accuracy_m: float | None = None
    client_created_at: datetime | None = None


class AssetUpdate(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=128)
    name_th: str | None = None
    area_id: uuid.UUID | None = None
    parent_id: uuid.UUID | None = None
    photo_id: uuid.UUID | None = None
    details: dict | None = None
    notes: str | None = None
    status: Literal["active", "archived"] | None = None
    condition: str | None = Field(default=None, max_length=24)
    end_reason: str | None = Field(default=None, max_length=16)
    lat: float | None = None
    lon: float | None = None
    gps_accuracy_m: float | None = None
    client_created_at: datetime | None = None


class AssetOut(ORM):
    id: uuid.UUID
    code: str
    type: str
    name: str
    name_th: str | None
    area_id: uuid.UUID | None
    parent_id: uuid.UUID | None
    photo_id: uuid.UUID | None
    details: dict
    notes: str | None
    status: str
    condition: str | None = None
    end_reason: str | None = None
    lat: float | None = None
    lon: float | None = None
    gps_accuracy_m: float | None = None
    client_created_at: datetime | None = None
    created_at: datetime
    updated_at: datetime
    rev: int | None = None
    deleted_at: datetime | None = None


class AssetBrief(ORM):
    id: uuid.UUID
    code: str
    type: str
    name: str
    name_th: str | None


# ── Logs and tasks ─────────────────────────────────────────────────────────


class Quantity(BaseModel):
    value: float
    unit: str = Field(max_length=32)
    label: str | None = Field(default=None, max_length=64)


class LogIn(BaseModel):
    type: LogType = "activity"
    title: str = Field(min_length=1, max_length=255)
    notes: str | None = None
    quantities: list[Quantity] = Field(default_factory=list)
    timestamp: datetime | None = None
    asset_ids: list[uuid.UUID] = Field(default_factory=list)
    photo_ids: list[uuid.UUID] = Field(default_factory=list)
    area_id: uuid.UUID | None = None
    details: dict = Field(default_factory=dict)


class TaskIn(BaseModel):
    model_config = ConfigDict(extra="allow")

    type: LogType = "activity"
    title: str = Field(min_length=1, max_length=255)
    notes: str | None = None
    due_date: date
    due_time: time | None = None
    area_id: uuid.UUID | None = None
    asset_ids: list[uuid.UUID] = Field(default_factory=list)
    assignee_id: uuid.UUID | None = None


class TaskUpdate(BaseModel):
    model_config = ConfigDict(extra="allow")

    title: str | None = Field(default=None, min_length=1, max_length=255)
    notes: str | None = None
    due_date: date | None = None
    due_time: time | None = None
    type: LogType | None = None
    area_id: uuid.UUID | None = None  # null clears the place
    asset_ids: list[uuid.UUID] | None = None  # replaces the linked items
    assignee_id: uuid.UUID | None = None  # the helper, when assigned


class TaskComplete(BaseModel):
    notes: str | None = None
    quantities: list[Quantity] = Field(default_factory=list)
    photo_ids: list[uuid.UUID] = Field(default_factory=list)


class ReviewOut(BaseModel):
    """A kept record whose money waits for the owner or a manager."""

    log_id: uuid.UUID
    reason: str  # held | helper | already_sold | second_correction | owner_edited
    state: str  # waiting | approved | rejected
    type: str
    title: str
    notes: str | None = None
    timestamp: datetime
    amount: Decimal
    direction: str
    asset_id: uuid.UUID | None = None
    asset_name: str | None = None
    asset_name_th: str | None = None
    recorded_by: str | None = None
    other_amount: Decimal | None = None  # what counts now instead, when there is one


class LogOut(ORM):
    id: uuid.UUID
    type: str
    status: str
    title: str
    notes: str | None
    quantities: list
    timestamp: datetime
    due_date: date | None
    due_time: time | None
    assignee_id: uuid.UUID | None
    area_id: uuid.UUID | None
    schedule_id: uuid.UUID | None
    created_by: uuid.UUID | None
    completed_by: uuid.UUID | None
    completed_at: datetime | None
    subtype: str | None = None
    primary_asset_id: uuid.UUID | None = None
    finished_at: datetime | None = None
    lat: float | None = None
    lon: float | None = None
    supersedes_id: uuid.UUID | None = None
    superseded: bool = False
    priority: str | None = None
    started_at: datetime | None = None
    remind_at: datetime | None = None
    details: dict = Field(default_factory=dict)
    updated_at: datetime | None = None
    rev: int | None = None
    deleted_at: datetime | None = None
    assets: list[AssetBrief]
    photo_ids: list[uuid.UUID] = Field(default_factory=list)


# ── Schedules, repeats and reminders ─────────────────────────────────


class ScheduleIn(BaseModel):
    title: str = Field(min_length=1, max_length=255)
    notes: str | None = None
    log_type: LogType = "activity"
    repeat: Literal["daily", "weekly", "monthly"] = "daily"
    interval: int = Field(default=1, ge=1, le=365)
    start_date: date
    end_date: date | None = None
    due_time: time | None = None
    assignee_id: uuid.UUID | None = None
    area_id: uuid.UUID | None = None
    asset_ids: list[uuid.UUID] = Field(default_factory=list)
    active: bool = True


class ScheduleOut(ORM):
    id: uuid.UUID
    title: str
    notes: str | None
    log_type: str
    repeat: str
    interval: int
    start_date: date
    end_date: date | None
    due_time: time | None
    assignee_id: uuid.UUID | None
    area_id: uuid.UUID | None
    asset_ids: list
    active: bool


# ── Money: simple cash book ──────────────────────────────────────────

Direction = Literal["in", "out"]


class CategoryOut(ORM):
    code: str
    name_en: str
    name_th: str


class CashEntryIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id: a retry or double tap returns the first record
    day: date
    direction: Direction
    amount: Decimal = Field(gt=0)
    category: str = Field(default="other", max_length=32)
    note: str | None = None
    photo_id: uuid.UUID | None = None
    log_id: uuid.UUID | None = None
    enterprise: str | None = Field(default=None, max_length=64)
    asset_id: uuid.UUID | None = None


class CashEntryUpdate(BaseModel):
    day: date | None = None
    direction: Direction | None = None
    amount: Decimal | None = Field(default=None, gt=0)
    category: str | None = Field(default=None, max_length=32)
    note: str | None = None
    enterprise: str | None = Field(default=None, max_length=64)
    asset_id: uuid.UUID | None = None
    photo_id: uuid.UUID | None = None


class CashEntryOut(ORM):
    id: uuid.UUID
    day: date
    direction: str
    amount: Decimal
    category: str
    note: str | None = None
    photo_id: uuid.UUID | None = None
    log_id: uuid.UUID | None = None
    enterprise: str | None = None
    asset_id: uuid.UUID | None = None
    created_by: uuid.UUID | None = None
    rev: int | None = None
    edited: bool = False


class CashCountIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id, one for each counted amount
    counted_amount: Decimal = Field(ge=0)
    day: date | None = None
    note: str | None = None


class WeekTotal(BaseModel):
    in_: Decimal = Field(default=Decimal("0"), alias="in")
    out: Decimal = Field(default=Decimal("0"))
    net: Decimal = Field(default=Decimal("0"))


class MoneyOverviewOut(BaseModel):
    cash_on_hand: Decimal
    opening_balance: Decimal
    this_week: WeekTotal
    next_week: WeekTotal
    forecast_eom: Decimal
    insight: dict[str, str]


class ProfitRow(BaseModel):
    key: str
    label: str
    in_: Decimal = Field(default=Decimal("0"), alias="in")
    out: Decimal = Field(default=Decimal("0"))
    net: Decimal = Field(default=Decimal("0"))


# ── Sensors ────────────────────────────────────────────────────────────────


class DeviceOut(ORM):
    serial: str
    name: str | None
    area_id: uuid.UUID | None
    profile: str | None
    firmware: str | None
    points: list
    last_seen: datetime | None
    online: bool
    login_username: str | None = None
    login_created_at: datetime | None = None


class SensorLoginOut(BaseModel):
    """The one-time password response; the password is never stored or shown again."""

    serial: str
    username: str
    password: str
    topic: str


class DeviceUpdate(BaseModel):
    name: str | None = None
    area_id: uuid.UUID | None = None
    profile: str | None = None


class ThresholdIn(BaseModel):
    device_serial: str
    point: str
    min_value: float | None = None
    max_value: float | None = None
    severity: Literal["warning", "critical"] = "warning"
    enabled: bool = True


class ThresholdOut(ORM, ThresholdIn):
    id: int


class AlertOut(ORM):
    id: int
    device_serial: str
    point: str
    value: float | None
    min_value: float | None
    max_value: float | None
    severity: str
    message: str
    triggered_at: datetime
    acknowledged_at: datetime | None
    acknowledged_by: uuid.UUID | None = None
    resolved_at: datetime | None
    handled_at: datetime | None = None
    handled_by: uuid.UUID | None = None
    handled_log_id: uuid.UUID | None = None

    @computed_field  # type: ignore[prop-decorator]
    @property
    def state(self) -> str:
        """resolved | handled_waiting (someone dealt with it, the reading is
        still bad, we wait 60 minutes, or 10 for a critical one) | open (needs you now)."""
        if self.resolved_at is not None:
            return "resolved"
        if alarms.is_waiting(self):
            return "handled_waiting"
        return "open"

    @computed_field  # type: ignore[prop-decorator]
    @property
    def rings(self) -> bool:
        """Critical and nobody is on the way: take over the screen."""
        return alarms.rings(self)

    @computed_field  # type: ignore[prop-decorator]
    @property
    def first_step(self) -> dict[str, str]:
        """What to do first, in each language."""
        from app.services import texts

        return texts.both(lambda lang: texts.first_step(self.point, lang))

    @computed_field  # type: ignore[prop-decorator]
    @property
    def unit(self) -> str | None:
        from .services.sensors import POINTS

        return POINTS.get(self.point, {}).get("unit")


ALERT_ACTIONS = ("checked", "fixed", "changed_water", "cleaned_sensor", "ordered", "false_alarm", "not_in_use", "other")


class AlertHandleIn(BaseModel):
    action: Literal["checked", "fixed", "changed_water", "cleaned_sensor", "ordered", "false_alarm", "not_in_use", "other"]
    notes: str | None = Field(default=None, max_length=4000)
    photo_ids: list[uuid.UUID] = Field(default_factory=list, max_length=10)
    request_id: uuid.UUID | None = None  # the work record id; the same id sent twice makes one record


class PushSubIn(BaseModel):
    endpoint: str
    keys: dict


# ── Treatment holds ──────────────────
class TreatmentHoldIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id: a retry with the same id returns the first record
    asset_id: uuid.UUID
    product_name: str = Field(min_length=1, max_length=128)
    reason: str = Field(min_length=1, max_length=1000)
    treated_on: date
    output_type: str = Field(min_length=1, max_length=64)
    release_date: date | None = None
    release_source: str = Field(min_length=2, max_length=1000)
    note: str | None = Field(default=None, max_length=1000)


class TreatmentHoldUpdate(BaseModel):
    product_name: str | None = Field(default=None, min_length=1, max_length=128)
    reason: str | None = Field(default=None, min_length=1, max_length=1000)
    treated_on: date | None = None
    output_type: str | None = Field(default=None, min_length=1, max_length=64)
    release_date: date | None = None
    release_source: str | None = Field(default=None, min_length=2, max_length=1000)
    note: str | None = Field(default=None, max_length=1000)
    # needed only when release_date becomes earlier or is cleared.
    release_change_reason: str | None = Field(default=None, max_length=1000)


class TreatmentHoldReleaseIn(BaseModel):
    review_note: str = Field(min_length=3, max_length=1000)
    override_early: bool = False
    # Needed when the release is early or the hold has no documented date.
    reason: str | None = Field(default=None, max_length=64)
    said_by: str | None = Field(default=None, max_length=200)


class TreatmentHoldOut(BaseModel):
    id: uuid.UUID
    asset_id: uuid.UUID
    asset_name: str = ""
    asset_code: str = ""
    asset_removed: bool = False
    product_name: str
    reason: str
    treated_on: date
    output_type: str
    release_date: date | None = None
    release_source: str
    note: str | None = None
    released_at: datetime | None = None
    released_by: uuid.UUID | None = None
    release_review_note: str | None = None
    status: str
    blocking: bool
    needs_review: bool
    days_left: int | None = None
    days_over: int | None = None
    created_at: datetime | None = None


# ── Weighing samples ─────────────────
class WeighSampleIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id: a retry with the same id returns the first record
    asset_id: uuid.UUID
    day: date
    sample_count: int = Field(ge=1)
    total_weight: Decimal = Field(gt=0)
    unit: str = Field(min_length=1, max_length=32)
    note: str | None = Field(default=None, max_length=1000)


class WeighSampleOut(ORM):
    id: uuid.UUID
    asset_id: uuid.UUID
    day: date
    sample_count: int
    total_weight: Decimal
    avg_weight: Decimal
    unit: str
    note: str | None = None


# ── Season plans ─────────────────────────────────────────────────


# ── Stock moves and levels ──────────
class StockMoveIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id: a retry with the same id returns the first record
    item_asset_id: uuid.UUID
    delta: Decimal
    unit: str = Field(default="", max_length=32)
    reason: str = Field(default="adjustment", max_length=64)
    log_id: uuid.UUID | None = None
    day: date | None = None
    bag_size: Decimal | None = None  # size of one bag in the item's unit (e.g. 25 kg)
    unit_cost: Decimal | None = Field(default=None, ge=0)  # per item base unit
    total_cost: Decimal | None = Field(default=None, ge=0)  # total amount paid
    receipt_photo_id: uuid.UUID | None = None  # receipt photo attached to a purchase
    # Buy once: a priced purchase also records the money paid, once.
    record_money: bool = True
    cash_category: str | None = Field(default=None, max_length=32)


class StockMoveOut(ORM):
    id: uuid.UUID
    item_asset_id: uuid.UUID
    delta: Decimal
    unit: str
    reason: str
    log_id: uuid.UUID | None = None
    day: date
    unit_cost: Decimal | None = None
    total_cost: Decimal | None = None
    receipt_photo_id: uuid.UUID | None = None
    rev: int | None = None
    # In the list only: what was left after this move, in the item's unit, and its place in the item's history.
    balance: Decimal | None = None
    balance_unit: str | None = None
    seq: int | None = None


class StockLevelOut(BaseModel):
    item_asset_id: uuid.UUID
    unit: str
    quantity: Decimal  # computed from the stock moves
    field_quantity: Decimal | None = None  # what the phone's item record says
    field_unit: str | None = None
    minimum_stock: Decimal | None = None
    low: bool
    needs_count: bool = False  # stock below zero: the count is wrong, cost/value unknown
    excluded_moves: int = 0  # legacy unit moves left out of the total
    avg_unit_cost: Decimal | None = None  # weighted average of costed purchases
    stock_value: Decimal | None = None
    uncosted_moves: int = 0  # positive moves with no cost basis (legacy/unknown)


# ── Harvest and sales ───────────────
class HarvestIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id: required for a new credit; a retry with the same id returns the first record
    asset_id: uuid.UUID | None = None
    log_id: uuid.UUID | None = None
    product_name: str = Field(min_length=1, max_length=128)
    unit: str = Field(min_length=1, max_length=32)
    quantity: Decimal = Field(gt=0)
    day: date
    note: str | None = Field(default=None, max_length=1000)


class HarvestOut(BaseModel):
    id: uuid.UUID
    held: bool = False  # a treatment hold covered the collection day: not sellable
    hold_ids: list[str] = Field(default_factory=list)
    hold_ack_at: datetime | None = None
    hold_ack_by: uuid.UUID | None = None
    hold_ack_note: str | None = None
    sellable: bool = True
    sellable_quantity: Decimal = Decimal("0")
    disposition: str | None = None
    disposition_note: str | None = None
    disposition_at: datetime | None = None
    source_asset_ids: list[uuid.UUID] = Field(default_factory=list)
    asset_id: uuid.UUID | None = None
    log_id: uuid.UUID | None = None
    product_name: str
    unit: str
    quantity: Decimal
    sold_quantity: Decimal = Decimal("0")
    remaining_quantity: Decimal = Decimal("0")
    amount_known: bool = True  # False when the harvest record has no recorded amount for this unit
    day: date
    note: str | None = None
    created_at: datetime | None = None


class HarvestDispositionIn(BaseModel):
    disposition: Literal["discarded", "kept_apart"]
    note: str | None = Field(default=None, max_length=1000)


class HarvestHoldAckIn(BaseModel):
    note: str = Field(min_length=3, max_length=1000)


class SaleIn(BaseModel):
    id: uuid.UUID | None = None  # sender-made id: a retry with the same id returns the first record
    harvest_id: uuid.UUID | None = None
    asset_id: uuid.UUID | None = None  # a stock item or a live animal
    customer: str = Field(min_length=1, max_length=128)
    day: date
    quantity: Decimal = Field(gt=0)
    unit_price: Decimal = Field(ge=0)
    cash_category: str = Field(default="crop_sales", max_length=32)
    note: str | None = Field(default=None, max_length=1000)
    receipt: str | None = Field(default=None, max_length=1000)
    receipt_photo_id: uuid.UUID | None = None


class SaleOut(BaseModel):
    # Extensions may add their own fields to a sale through hooks.sale_fields.
    model_config = ConfigDict(extra="allow")

    id: uuid.UUID
    harvest_id: uuid.UUID | None = None
    asset_id: uuid.UUID | None = None
    log_id: uuid.UUID | None = None
    cash_entry_id: uuid.UUID | None = None
    product_name: str = ""
    unit: str = ""
    customer: str
    day: date
    quantity: Decimal
    unit_price: Decimal
    total: Decimal = Decimal("0")
    cash_category: str = "crop_sales"
    note: str | None = None
    receipt: str | None = None
    receipt_photo_id: uuid.UUID | None = None
    created_at: datetime | None = None
