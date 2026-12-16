import uuid
from datetime import date, datetime, time
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from .models import ASSET_TYPES, LOG_TYPES, ROLES

Role = Literal[ROLES]  # type: ignore[valid-type]
AssetType = Literal[ASSET_TYPES]  # type: ignore[valid-type]
LogType = Literal[LOG_TYPES]  # type: ignore[valid-type]
Lang = Literal["en", "th"]


class ORM(BaseModel):
    model_config = ConfigDict(from_attributes=True)


# ── Auth / users ───────────────────────────────────────────────────────────


class SetupIn(BaseModel):
    farm_name: str = Field(min_length=1, max_length=128)
    username: str = Field(min_length=2, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    display_name: str = Field(min_length=1, max_length=128)
    password: str = Field(min_length=8, max_length=128)
    lang: Lang = "en"


class SettingsUpdate(BaseModel):
    """Farm settings the owner may change. Types and ranges are checked here so a
    bad value can never reach the scheduler."""

    model_config = ConfigDict(extra="forbid")

    farm_name: str | None = Field(default=None, min_length=1, max_length=128)
    default_lang: Lang | None = None
    units: Literal["metric", "imperial"] | None = None
    backup_enabled: bool | None = None
    backup_subdir: str | None = Field(default=None, min_length=1, max_length=255)
    backup_hour: int | None = Field(default=None, ge=0, le=23)
    backup_keep: int | None = Field(default=None, ge=1, le=365)
    device_offline_minutes: int | None = Field(default=None, ge=1, le=1440)
    reminder_minutes_before: int | None = Field(default=None, ge=0, le=1440)


class LoginIn(BaseModel):
    username: str
    password: str | None = None
    pin: str | None = None


class UserOut(ORM):
    id: uuid.UUID
    username: str
    display_name: str
    role: str
    lang: str
    active: bool
    has_pin: bool = False
    has_password: bool = False


class TokenOut(BaseModel):
    token: str
    user: UserOut


class UserCreate(BaseModel):
    username: str = Field(min_length=2, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    display_name: str = Field(min_length=1, max_length=128)
    role: Role = "worker"
    password: str | None = Field(default=None, min_length=8, max_length=128)
    pin: str | None = Field(default=None, pattern=r"^\d{6}$")
    lang: Lang = "th"


class UserUpdate(BaseModel):
    display_name: str | None = None
    role: Role | None = None
    password: str | None = Field(default=None, min_length=8, max_length=128)
    pin: str | None = Field(default=None, pattern=r"^\d{6}$")
    lang: Lang | None = None
    active: bool | None = None


class LoginUserOut(BaseModel):
    """What the login screen shows: who can sign in, and how."""

    username: str
    display_name: str
    uses_pin: bool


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


class AssetUpdate(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=128)
    name_th: str | None = None
    area_id: uuid.UUID | None = None
    parent_id: uuid.UUID | None = None
    photo_id: uuid.UUID | None = None
    details: dict | None = None
    notes: str | None = None
    status: Literal["active", "archived"] | None = None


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
    created_at: datetime
    updated_at: datetime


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


class TaskIn(BaseModel):
    type: LogType = "activity"
    title: str = Field(min_length=1, max_length=255)
    notes: str | None = None
    due_date: date
    due_time: time | None = None
    assignee_id: uuid.UUID | None = None
    area_id: uuid.UUID | None = None
    asset_ids: list[uuid.UUID] = Field(default_factory=list)


class TaskUpdate(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=255)
    notes: str | None = None
    due_date: date | None = None
    due_time: time | None = None
    assignee_id: uuid.UUID | None = None


class TaskComplete(BaseModel):
    notes: str | None = None
    quantities: list[Quantity] = Field(default_factory=list)
    photo_ids: list[uuid.UUID] = Field(default_factory=list)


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
    assets: list[AssetBrief]
    photo_ids: list[uuid.UUID] = Field(default_factory=list)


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
    resolved_at: datetime | None


class PushSubIn(BaseModel):
    endpoint: str
    keys: dict
