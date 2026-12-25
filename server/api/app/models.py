"""Data model.

Records follow the asset/log pattern: every plant, animal, machine or building
is an Asset with a QR code; everything that happens to it is a Log. A task is a
Log with status "pending". Repeating task definitions are kept for existing data.
"""

import uuid
from datetime import date, datetime, time

from sqlalchemy import (
    REAL,
    BigInteger,
    Boolean,
    CheckConstraint,
    Column,
    Date,
    DateTime,
    Float,
    ForeignKey,
    Index,
    Integer,
    Numeric,
    String,
    Table,
    Text,
    Time,
    UniqueConstraint,
    func,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column, relationship

from .db import Base

ASSET_TYPES = (
    "plant",
    "animal",
    "equipment",
    "structure",
    "land",
    "water",
    "group",
    "inventory",
    "location",
)
LOG_TYPES = (
    "activity",
    "observation",
    "feeding",
    "input",
    "treatment",
    "harvest",
    "birth",
    "death",
    "slaughter",
    "sale",
    "maintenance",
    "movement",
)


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


def _rev_columns():
    """Sync columns shared by the tables below."""
    return (
        mapped_column(BigInteger, nullable=False),
        mapped_column(DateTime(timezone=True), server_default=func.now()),
        mapped_column(DateTime(timezone=True)),
    )


class User(Base):
    __tablename__ = "users"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    username: Mapped[str] = mapped_column(String(64), unique=True)
    display_name: Mapped[str] = mapped_column(String(128))
    nickname: Mapped[str | None] = mapped_column(String(64))  # shown on screens; display_name is the full name for records
    role: Mapped[str] = mapped_column(String(16))
    password_hash: Mapped[str | None] = mapped_column(String(255))
    pin_hash: Mapped[str | None] = mapped_column(String(255))
    lang: Mapped[str] = mapped_column(String(5), default="th")
    theme: Mapped[str | None] = mapped_column(String(16))  # six themes + legacy names accepted
    ui_mode: Mapped[str | None] = mapped_column(String(16))  # dark | light | system
    active: Mapped[bool] = mapped_column(Boolean, default=True)
    token_version: Mapped[int] = mapped_column(Integer, default=0, server_default="0", nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (Index("ix_users_rev", "rev"),)


class Area(Base):
    __tablename__ = "areas"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    name: Mapped[str] = mapped_column(String(128))
    name_th: Mapped[str | None] = mapped_column(String(128))
    kind: Mapped[str | None] = mapped_column(String(32))  # field, pond, tank, pen, building...
    notes: Mapped[str | None] = mapped_column(Text)
    active: Mapped[bool] = mapped_column(Boolean, default=True)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (Index("ix_areas_rev", "rev"),)


class Photo(Base):
    __tablename__ = "photos"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    path: Mapped[str] = mapped_column(String(255))
    thumb_path: Mapped[str] = mapped_column(String(255))
    content_type: Mapped[str] = mapped_column(String(64), default="image/jpeg")
    width: Mapped[int] = mapped_column(Integer, default=0)
    height: Mapped[int] = mapped_column(Integer, default=0)
    uploaded_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    lat: Mapped[float | None] = mapped_column(Float)
    lon: Mapped[float | None] = mapped_column(Float)
    taken_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    sha256: Mapped[str | None] = mapped_column(String(64))

    __table_args__ = (Index("ix_photos_rev", "rev"),)


class Asset(Base):
    __tablename__ = "assets"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    code: Mapped[str] = mapped_column(String(16), unique=True)  # printed on the QR label
    type: Mapped[str] = mapped_column(String(16))
    name: Mapped[str] = mapped_column(String(128))
    name_th: Mapped[str | None] = mapped_column(String(128))
    area_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("areas.id"))
    parent_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("assets.id"))  # e.g. mother, herd
    photo_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("photos.id"))
    details: Mapped[dict] = mapped_column(JSONB, default=dict)  # type-specific fields
    notes: Mapped[str | None] = mapped_column(Text)
    status: Mapped[str] = mapped_column(String(16), default="active")  # active | archived
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    archived_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    condition: Mapped[str | None] = mapped_column(String(24))
    end_reason: Mapped[str | None] = mapped_column(String(16))
    lat: Mapped[float | None] = mapped_column(Float)
    lon: Mapped[float | None] = mapped_column(Float)
    gps_accuracy_m: Mapped[float | None] = mapped_column(REAL)
    client_created_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    area: Mapped[Area | None] = relationship(lazy="joined")

    __table_args__ = (Index("ix_assets_type_status", "type", "status"), Index("ix_assets_rev", "rev"))


log_assets = Table(
    "log_assets",
    Base.metadata,
    Column("log_id", ForeignKey("logs.id", ondelete="CASCADE"), primary_key=True),
    Column("asset_id", ForeignKey("assets.id", ondelete="CASCADE"), primary_key=True),
)

log_photos = Table(
    "log_photos",
    Base.metadata,
    Column("log_id", ForeignKey("logs.id", ondelete="CASCADE"), primary_key=True),
    Column("photo_id", ForeignKey("photos.id", ondelete="CASCADE"), primary_key=True),
)


class Schedule(Base):
    """A repeating task definition. The table is kept for existing data."""

    __tablename__ = "schedules"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    title: Mapped[str] = mapped_column(String(255))
    notes: Mapped[str | None] = mapped_column(Text)
    log_type: Mapped[str] = mapped_column(String(16), default="activity")
    repeat: Mapped[str] = mapped_column(String(16), default="daily")  # daily | weekly | monthly
    interval: Mapped[int] = mapped_column(Integer, default=1)
    start_date: Mapped[date] = mapped_column(Date)
    end_date: Mapped[date | None] = mapped_column(Date)
    due_time: Mapped[time | None] = mapped_column(Time)
    assignee_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    area_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("areas.id"))
    asset_ids: Mapped[list] = mapped_column(JSONB, default=list)
    active: Mapped[bool] = mapped_column(Boolean, default=True)
    generated_until: Mapped[date | None] = mapped_column(Date)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    # H16/hidden from the lists, never physically removed.
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


# ── Money (M2.5) ─────────────────────────────────────────────────────────────


class Category(Base):
    __tablename__ = "categories"

    code: Mapped[str] = mapped_column(String(32), primary_key=True)
    name_en: Mapped[str] = mapped_column(String(64))
    name_th: Mapped[str] = mapped_column(String(64))


class CashEntry(Base):
    __tablename__ = "cash_entries"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    day: Mapped[date] = mapped_column(Date)
    direction: Mapped[str] = mapped_column(String(3))
    amount: Mapped[float] = mapped_column(Numeric(12, 2))
    category: Mapped[str] = mapped_column(ForeignKey("categories.code"), default="other")
    note: Mapped[str | None] = mapped_column(Text)
    photo_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("photos.id", ondelete="SET NULL"))
    log_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("logs.id", ondelete="SET NULL"))
    enterprise: Mapped[str | None] = mapped_column(String(64))
    asset_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("assets.id", ondelete="SET NULL"))
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    edited: Mapped[bool] = mapped_column(Boolean, default=False)  # owner edit wins over reconcile
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (
        CheckConstraint("direction IN ('in','out')", name="ck_cash_entries_direction"),
        CheckConstraint("amount > 0", name="ck_cash_entries_amount"),
        Index("ix_cash_entries_rev", "rev"),
        Index("ix_cash_entries_day", "day"),
    )


class Log(Base):
    __tablename__ = "logs"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    type: Mapped[str] = mapped_column(String(16), default="activity")
    status: Mapped[str] = mapped_column(String(16), default="done")  # pending | done | cancelled
    title: Mapped[str] = mapped_column(String(255))
    notes: Mapped[str | None] = mapped_column(Text)
    quantities: Mapped[list] = mapped_column(JSONB, default=list)  # [{value, unit, label}]
    timestamp: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    due_date: Mapped[date | None] = mapped_column(Date)
    due_time: Mapped[time | None] = mapped_column(Time)
    assignee_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    area_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("areas.id"))
    schedule_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("schedules.id", ondelete="SET NULL"))
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    completed_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    completed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    reminded_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    subtype: Mapped[str | None] = mapped_column(String(32))
    primary_asset_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("assets.id"))
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    lat: Mapped[float | None] = mapped_column(Float)
    lon: Mapped[float | None] = mapped_column(Float)
    supersedes_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("logs.id"))
    superseded: Mapped[bool] = mapped_column(Boolean, default=False)
    priority: Mapped[str | None] = mapped_column(String(8))
    started_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    remind_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    details: Mapped[dict] = mapped_column(JSONB, default=dict)

    assets: Mapped[list[Asset]] = relationship(secondary=log_assets, lazy="selectin")
    photos: Mapped[list[Photo]] = relationship(secondary=log_photos, lazy="selectin")

    __table_args__ = (
        UniqueConstraint("schedule_id", "due_date", name="uq_logs_schedule_due"),
        Index("ix_logs_status_due", "status", "due_date"),
        Index("ix_logs_assignee_status", "assignee_id", "status"),
        Index("ix_logs_rev", "rev"),
    )


# ── Sensors ────────────────────────────────────────────────────────────────


class Device(Base):
    """An ESP32 kit or any MQTT/HTTP device. Identified by its serial."""

    __tablename__ = "devices"
    serial: Mapped[str] = mapped_column(String(64), primary_key=True)
    name: Mapped[str | None] = mapped_column(String(128))
    area_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("areas.id"))
    profile: Mapped[str | None] = mapped_column(String(64))  # device profile name
    firmware: Mapped[str | None] = mapped_column(String(32))
    points: Mapped[list] = mapped_column(JSONB, default=list)  # point names seen so far
    last_seen: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    online: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())


class SensorLogin(Base):
    """One MQTT login per sensor (H41/T7).

    Stores only the mosquitto_passwd-compatible hash; the plain password is
    shown once when the login is made. The serial is the primary key, so a new
    login for the same sensor replaces the old password in place.
    """

    __tablename__ = "sensor_logins"
    device_serial: Mapped[str] = mapped_column(ForeignKey("devices.serial"), primary_key=True)
    username: Mapped[str] = mapped_column(String(96), unique=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    topic_root: Mapped[str] = mapped_column(String(128), nullable=False)
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )


class Reading(Base):
    __tablename__ = "readings"
    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    device_serial: Mapped[str] = mapped_column(String(64))
    point: Mapped[str] = mapped_column(String(64))
    value: Mapped[float] = mapped_column(Float)
    recorded_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())

    __table_args__ = (Index("ix_readings_dev_point_time", "device_serial", "point", "recorded_at"),)


class Threshold(Base):
    __tablename__ = "thresholds"
    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    device_serial: Mapped[str] = mapped_column(String(64))
    point: Mapped[str] = mapped_column(String(64))
    min_value: Mapped[float | None] = mapped_column(Float)
    max_value: Mapped[float | None] = mapped_column(Float)
    severity: Mapped[str] = mapped_column(String(16), default="warning")  # warning | critical
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)

    __table_args__ = (UniqueConstraint("device_serial", "point", name="uq_threshold_dev_point"),)


class Alert(Base):
    __tablename__ = "alerts"
    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    device_serial: Mapped[str] = mapped_column(String(64))
    point: Mapped[str] = mapped_column(String(64))  # point name, or "offline"
    value: Mapped[float | None] = mapped_column(Float)
    min_value: Mapped[float | None] = mapped_column(Float)
    max_value: Mapped[float | None] = mapped_column(Float)
    severity: Mapped[str] = mapped_column(String(16), default="warning")
    message: Mapped[str] = mapped_column(Text)
    triggered_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    acknowledged_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    acknowledged_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    resolved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    handled_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id"))
    handled_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    handled_log_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("logs.id", ondelete="SET NULL"))

    __table_args__ = (Index("ix_alerts_open", "device_serial", "point", "resolved_at"),)


# ── System ─────────────────────────────────────────────────────────────────


class Setting(Base):
    __tablename__ = "settings"
    key: Mapped[str] = mapped_column(String(64), primary_key=True)
    value: Mapped[dict | list | str | int | float | bool | None] = mapped_column(JSONB)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )


class PushSubscription(Base):
    __tablename__ = "push_subscriptions"
    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    endpoint: Mapped[str] = mapped_column(Text, unique=True)
    keys: Mapped[dict] = mapped_column(JSONB)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())


# ── Sync ───────────────────────────────────────────────────────────────────

asset_photos = Table(
    "asset_photos",
    Base.metadata,
    Column("asset_id", ForeignKey("assets.id", ondelete="CASCADE"), primary_key=True),
    Column("photo_id", ForeignKey("photos.id", ondelete="CASCADE"), primary_key=True),
)


class LogInventoryUsage(Base):
    __tablename__ = "log_inventory_usage"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    log_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("logs.id", ondelete="CASCADE"))
    asset_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("assets.id"))
    quantity: Mapped[float] = mapped_column(Float)
    unit: Mapped[str] = mapped_column(String(32), default="")


class SyncState(Base):
    __tablename__ = "sync_state"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)

    __table_args__ = (CheckConstraint("id = 1", name="ck_sync_state_single_row"),)


class SyncDevice(Base):
    __tablename__ = "sync_devices"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id"))
    name: Mapped[str | None] = mapped_column(String(64))
    platform: Mapped[str | None] = mapped_column(String(16))
    app_version: Mapped[str | None] = mapped_column(String(32))
    app_capabilities: Mapped[list] = mapped_column(JSONB, default=list)
    paired_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    last_seen_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    last_pull_rev: Mapped[int] = mapped_column(BigInteger, default=0)
    revoked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class PairCode(Base):
    __tablename__ = "pair_codes"
    code_hash: Mapped[str] = mapped_column(String(255), primary_key=True)
    created_by: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id"))
    # Set when the owner/manager makes a personal one-scan QR for a specific person.
    target_user_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    used_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    used_by_device: Mapped[uuid.UUID | None] = mapped_column()




class LoginThrottle(Base):
    """Persistent sign-in/pairing throttle row (T3)."""

    __tablename__ = "login_throttle"

    key: Mapped[str] = mapped_column(String(64), primary_key=True)
    failures: Mapped[int] = mapped_column(Integer, nullable=False, default=0, server_default="0")
    locked_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )


class SyncOp(Base):
    __tablename__ = "sync_ops"
    op_id: Mapped[uuid.UUID] = mapped_column(primary_key=True)
    device_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("sync_devices.id"))
    received_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    status: Mapped[str] = mapped_column(String(12))
    result: Mapped[dict] = mapped_column(JSONB)


class SyncConflict(Base):
    __tablename__ = "sync_conflicts"
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    entity: Mapped[str | None] = mapped_column(String(24))
    record_id: Mapped[uuid.UUID | None] = mapped_column()
    device_id: Mapped[uuid.UUID | None] = mapped_column()
    client_data: Mapped[dict | None] = mapped_column(JSONB)
    server_data: Mapped[dict | None] = mapped_column(JSONB)
    fields: Mapped[list | None] = mapped_column(JSONB)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    resolved_by: Mapped[uuid.UUID | None] = mapped_column()
    resolved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    resolution: Mapped[str | None] = mapped_column(String(16))


# ── Safety basics (B1.1/S1) ──────────

class StockMove(Base):
    __tablename__ = "stock_moves"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    item_asset_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("assets.id", ondelete="CASCADE"))
    delta: Mapped[float] = mapped_column(Numeric(14, 3))
    unit: Mapped[str] = mapped_column(String(32), default="")
    reason: Mapped[str] = mapped_column(String(64), default="adjustment")
    log_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("logs.id", ondelete="SET NULL"))
    day: Mapped[date] = mapped_column(Date)
    unit_cost: Mapped[float | None] = mapped_column(Numeric(12, 4))  # per item base unit (M4.2)
    total_cost: Mapped[float | None] = mapped_column(Numeric(14, 2))  # cost added/consumed on this move
    receipt_photo_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("photos.id", ondelete="SET NULL"))
    created_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    rev, updated_at, deleted_at = _rev_columns()

    __table_args__ = (Index("ix_stock_moves_rev", "rev"), Index("ix_stock_moves_item", "item_asset_id"))



class WeighSample(Base):
    """M4.3/I15: weighed sample (count + total -> average) with unit and trend."""

    __tablename__ = "weigh_samples"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    asset_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("assets.id", ondelete="CASCADE"))
    day: Mapped[date] = mapped_column(Date)
    sample_count: Mapped[int] = mapped_column(Integer)
    total_weight: Mapped[float] = mapped_column(Numeric(14, 3))
    avg_weight: Mapped[float] = mapped_column(Numeric(14, 3))
    unit: Mapped[str] = mapped_column(String(32), default="kg")
    note: Mapped[str | None] = mapped_column(Text)
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    # H15: the sync columns (core migration 0014), so a phone can pull and push these rows.
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (
        CheckConstraint("sample_count > 0", name="ck_weigh_samples_count"),
        CheckConstraint("total_weight > 0", name="ck_weigh_samples_total"),
        CheckConstraint("unit <> ''", name="ck_weigh_samples_unit"),
        Index("ix_weigh_samples_asset_day", "asset_id", "day"),
        Index("ix_weigh_samples_rev", "rev"),
    )



class HarvestCredit(Base):
    """M5.1/I16: harvest units with event provenance; partial sales draw down."""

    __tablename__ = "harvest_credits"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    asset_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("assets.id", ondelete="SET NULL"))
    log_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("logs.id", ondelete="SET NULL"))
    product_name: Mapped[str] = mapped_column(String(128))
    unit: Mapped[str] = mapped_column(String(32))
    quantity: Mapped[float] = mapped_column(Numeric(14, 3))
    day: Mapped[date] = mapped_column(Date)
    note: Mapped[str | None] = mapped_column(Text)
    # C1/B2.1: every item linked to the source record, kept so a hold on any of
    # them (now or added later with an earlier treated_on) can be checked.
    source_asset_ids: Mapped[list] = mapped_column(JSONB, default=list)
    disposition: Mapped[str | None] = mapped_column(String(16))
    disposition_note: Mapped[str | None] = mapped_column(Text)
    disposition_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    disposition_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    # A person's statement that this was collected after the hold release.
    hold_ack_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    hold_ack_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    hold_ack_note: Mapped[str | None] = mapped_column(Text)
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (
        CheckConstraint("quantity > 0", name="ck_harvest_credits_quantity"),
        CheckConstraint(
            "disposition IS NULL OR disposition IN ('discarded','kept_apart')",
            name="ck_harvest_credits_disposition",
        ),
        Index("ix_harvest_credits_day", "day"),
        Index("ix_harvest_credits_asset", "asset_id"),
    )



class Sale(Base):
    """M5.1/Job 6: a sale of units from one harvest credit (customer/receipt)."""

    __tablename__ = "sales"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    # Exactly one source: a harvest credit, a stock item or a live animal.
    harvest_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("harvest_credits.id", ondelete="CASCADE"))
    asset_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("assets.id", ondelete="SET NULL"))
    log_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("logs.id", ondelete="SET NULL"), unique=True)
    # The one money entry of this sale, so it is never counted twice.
    cash_entry_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("cash_entries.id", ondelete="SET NULL"), unique=True)
    customer: Mapped[str] = mapped_column(String(128))
    day: Mapped[date] = mapped_column(Date)
    quantity: Mapped[float] = mapped_column(Numeric(14, 3))
    unit_price: Mapped[float] = mapped_column(Numeric(12, 2))
    cash_category: Mapped[str] = mapped_column(String(32), default="crop_sales")
    note: Mapped[str | None] = mapped_column(Text)
    receipt: Mapped[str | None] = mapped_column(Text)
    receipt_photo_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("photos.id", ondelete="SET NULL"))
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (
        CheckConstraint("quantity > 0", name="ck_sales_quantity"),
        CheckConstraint("unit_price >= 0", name="ck_sales_unit_price"),
        CheckConstraint("num_nonnulls(harvest_id, asset_id) <= 1 AND num_nonnulls(harvest_id, asset_id, log_id) >= 1", name="ck_sales_one_source"),
        Index("ix_sales_harvest", "harvest_id"),
        Index("ix_sales_day", "day"),
    )



class TreatmentHold(Base):
    """M4.1/B1: a documented treatment withholding on an animal/batch.

    Multiple holds on the same asset stay separate. release_date and
    release_source must come from the product label / vet instruction; a hold
    with no documented release date stays blocking until an explicit safe
    review releases it.
    """

    __tablename__ = "treatment_holds"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    asset_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("assets.id", ondelete="CASCADE"))
    product_name: Mapped[str] = mapped_column(String(128))
    reason: Mapped[str] = mapped_column(Text)
    treated_on: Mapped[date] = mapped_column(Date)
    output_type: Mapped[str] = mapped_column(String(64))
    release_date: Mapped[date | None] = mapped_column(Date)
    release_source: Mapped[str] = mapped_column(Text)
    note: Mapped[str | None] = mapped_column(Text)
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    released_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    released_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    release_review_note: Mapped[str | None] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    # H15: the sync columns (core migration 0014).
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False)

    __table_args__ = (
        CheckConstraint("product_name <> ''", name="ck_treatment_holds_product"),
        CheckConstraint("reason <> ''", name="ck_treatment_holds_reason"),
        CheckConstraint("output_type <> ''", name="ck_treatment_holds_output"),
        CheckConstraint("release_source <> ''", name="ck_treatment_holds_source"),
        CheckConstraint(
            "release_date IS NULL OR release_date >= treated_on",
            name="ck_treatment_holds_release_range",
        ),
        Index("ix_treatment_holds_asset", "asset_id"),
        Index("ix_treatment_holds_asset_active", "asset_id", "released_at"),
        Index("ix_treatment_holds_rev", "rev"),
    )
class CropPlan(Base):
    """One simple crop plan: a crop, a start day and the dated jobs the farmer typed.

    The job lines are kept as a snapshot, and every dated job is an ordinary
    pending task, so phones receive it through normal sync. A retry with the
    same request id returns the first plan; the same id with other content is
    refused.
    """

    __tablename__ = "crop_plans"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    request_id: Mapped[uuid.UUID] = mapped_column(unique=True)
    crop_name: Mapped[str] = mapped_column(String(120))
    asset_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("assets.id", ondelete="SET NULL"))
    area_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("areas.id", ondelete="SET NULL"))
    start_date: Mapped[date] = mapped_column(Date)
    end_date: Mapped[date | None] = mapped_column(Date)
    status: Mapped[str] = mapped_column(String(16), default="active")
    jobs: Mapped[list] = mapped_column(JSONB, default=list)
    task_ids: Mapped[list] = mapped_column(JSONB, default=list)
    created_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())
    closed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    rev: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now()
    )
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))

    __table_args__ = (
        CheckConstraint("status IN ('active','finished','stopped')", name="ck_crop_plans_status"),
        CheckConstraint("crop_name <> ''", name="ck_crop_plans_name"),
        Index("ix_crop_plans_rev", "rev"),
        Index("ix_crop_plans_status", "status"),
    )
