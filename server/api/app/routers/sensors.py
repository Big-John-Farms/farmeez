from datetime import UTC, datetime, timedelta
from typing import Annotated

from fastapi import APIRouter, Body, Header, HTTPException, Query, status
from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert

from ..auth import CurrentUser, Manager
from ..config import get_settings
from ..db import SessionLocal
from ..models import Alert, Device, Reading, SensorLogin, Threshold
from ..schemas import (
    AlertHandleIn,
    AlertOut,
    DeviceOut,
    DeviceUpdate,
    SensorLoginOut,
    ThresholdIn,
    ThresholdOut,
)
from ..services import alarms, events, sensor_logins, sensors

router = APIRouter(prefix="/api", tags=["sensors"])


@router.post("/sensors", status_code=201)
async def ingest_http(
    data: Annotated[dict, Body()],
    x_ingest_key: Annotated[str | None, Header()] = None,
    serial: str | None = None,
) -> dict:
    """HTTP ingest for devices that cannot speak MQTT. Needs the X-Ingest-Key
    header to match INGEST_KEY. The serial comes from ?serial= or the body."""
    key = get_settings().ingest_key
    if not key or x_ingest_key != key:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "bad ingest key")
    serial = serial or data.get("serial") or data.get("kit_serial") or ""
    backdated = None
    if isinstance(data.get("recorded_at"), str) and data["recorded_at"]:
        from datetime import datetime as _dt
        try:
            backdated = _dt.fromisoformat(data["recorded_at"].replace("Z", "+00:00"))
            if backdated.tzinfo is None:
                backdated = backdated.replace(tzinfo=UTC)
        except ValueError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid recorded_at") from exc
        if backdated > datetime.now(UTC) + timedelta(minutes=5):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "recorded_at is too far in the future")
    try:
        async with SessionLocal() as session:
            points = await sensors.ingest(session, str(serial), data, recorded_at=backdated)
    except ValueError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
    return {"stored": len(points)}


@router.get("/sensors/latest")
async def latest(_: CurrentUser) -> list[dict]:
    """Latest value of every point on every device."""
    async with SessionLocal() as session:
        rows = await sensors.latest_with_previous(session)
        out = []
        for r, prev in rows:
            out.append({
                "serial": r.device_serial,
                "point": r.point,
                "value": r.value,
                "recorded_at": r.recorded_at,
                "previous_at": prev,
                "interval_s": (r.recorded_at - prev).total_seconds() if prev else None,
                "unit": sensors.POINTS.get(r.point, {}).get("unit"),
                "label": sensors.POINTS.get(r.point, {}).get("label", r.point),
            })
    return out


@router.get("/sensors/history")
async def history(
    _: CurrentUser,
    serial: str,
    point: str,
    hours: int = Query(24, ge=1, le=24 * 90),
) -> list[dict]:
    """Readings for one point. Longer ranges are averaged into buckets so a
    chart never gets more than about 500 points."""
    since = datetime.now(UTC) - timedelta(hours=hours)
    bucket_s = max(60, hours * 3600 // 500)
    bucket = func.to_timestamp(func.floor(func.extract("epoch", Reading.recorded_at) / bucket_s) * bucket_s)
    stmt = (
        select(bucket.label("t"), func.avg(Reading.value).label("v"))
        .where(Reading.device_serial == serial, Reading.point == point, Reading.recorded_at >= since)
        .group_by("t")
        .order_by("t")
    )
    async with SessionLocal() as session:
        rows = (await session.execute(stmt)).all()
    return [{"t": t, "v": round(v, 3)} for t, v in rows]


def _device_out(device: Device, login: SensorLogin | None = None) -> DeviceOut:
    out = DeviceOut.model_validate(device)
    if login is not None:
        out = out.model_copy(
            update={"login_username": login.username, "login_created_at": login.created_at}
        )
    return out


@router.get("/devices", response_model=list[DeviceOut])
async def list_devices(_: CurrentUser) -> list[DeviceOut]:
    async with SessionLocal() as session:
        devices = list((await session.execute(select(Device).order_by(Device.serial))).scalars())
        logins = {
            row.device_serial: row
            for row in (await session.execute(select(SensorLogin))).scalars()
        }
    return [_device_out(device, logins.get(device.serial)) for device in devices]


@router.post("/devices/{serial}/login", response_model=SensorLoginOut)
async def make_device_login(serial: str, actor: Manager) -> SensorLoginOut:
    """Make (or replace) one sensor's MQTT login; the password is shown only now."""
    async with SessionLocal() as session:
        if await session.get(Device, serial) is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such device")
        try:
            row, password = await sensor_logins.create_login(session, serial, actor)
        except LookupError as exc:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such device") from exc
        except ValueError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
        except sensor_logins.AuthFilesError as exc:
            raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, str(exc)) from exc
    return SensorLoginOut(
        serial=serial,
        username=row.username,
        password=password,
        topic=sensor_logins.topic_for(serial, row.topic_root),
    )


@router.patch("/devices/{serial}", response_model=DeviceOut)
async def update_device(serial: str, body: DeviceUpdate, _: Manager) -> DeviceOut:
    async with SessionLocal() as session:
        device = await session.get(Device, serial)
        if not device:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such device")
        for k, v in body.model_dump(exclude_unset=True).items():
            setattr(device, k, v)
        await session.commit()
        login = await session.get(SensorLogin, serial)
        return _device_out(device, login)


@router.get("/thresholds", response_model=list[ThresholdOut])
async def list_thresholds(_: CurrentUser, serial: str | None = None) -> list[Threshold]:
    stmt = select(Threshold).order_by(Threshold.device_serial, Threshold.point)
    if serial:
        stmt = stmt.where(Threshold.device_serial == serial)
    async with SessionLocal() as session:
        return list((await session.execute(stmt)).scalars())


@router.put("/thresholds", response_model=ThresholdOut)
async def set_threshold(body: ThresholdIn, _: Manager) -> Threshold:
    if body.min_value is not None and body.max_value is not None and body.min_value > body.max_value:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "min is above max")
    values = body.model_dump()
    stmt = (
        insert(Threshold)
        .values(**values)
        .on_conflict_do_update(constraint="uq_threshold_dev_point", set_=values)
        .returning(Threshold)
    )
    async with SessionLocal() as session:
        row = (await session.execute(stmt)).scalar_one()
        closed: list[int] = []
        # F1/A3: a limit that is off (disabled, or no bounds left) closes its alerts.
        if not row.enabled or (row.min_value is None and row.max_value is None):
            closed = await sensors.close_alerts_limit_off(
                session, row.device_serial, row.point, datetime.now(UTC))
        await session.commit()
        for alert_id in closed:
            events.broadcast("alert", {"id": alert_id, "resolved": True, "reason": "limit turned off"})
        return row


@router.get("/alerts", response_model=list[AlertOut])
async def list_alerts(_: CurrentUser, open_only: bool = True, limit: int = Query(100, le=500)) -> list[Alert]:
    stmt = select(Alert).order_by(Alert.triggered_at.desc()).limit(limit)
    if open_only:
        stmt = stmt.where(Alert.resolved_at.is_(None))
    async with SessionLocal() as session:
        return list((await session.execute(stmt)).scalars())


@router.post("/alerts/{alert_id}/acknowledge", response_model=AlertOut)
async def acknowledge(alert_id: int, user: CurrentUser) -> Alert:
    async with SessionLocal() as session:
        alert = await session.get(Alert, alert_id, with_for_update=True)
        if not alert:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such alert")
        alarms.answer(alert, user.id)
        await session.commit()
    events.broadcast("alert", {"id": alert_id, "acknowledged": True})
    return alert


@router.post("/alerts/{alert_id}/resolve", response_model=AlertOut)
async def resolve(alert_id: int, _: Manager) -> Alert:
    """F1/A2: hand-closing needs a manager AND a reading back in range.
    Workers use "Finish" (handle) instead, which never closes a bad reading."""
    async with SessionLocal() as session:
        alert = await session.get(Alert, alert_id)
        if not alert:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such alert")
        if alert.resolved_at is None:
            latest = None
            if alert.point not in ("offline", "low_stock") and not alert.device_serial.startswith("stock:"):
                latest = await sensors.latest_value(session, alert.device_serial, alert.point)
            device = await session.get(Device, alert.device_serial)
            # Back in range means inside the CURRENT limit when one is set.
            threshold = (
                await session.execute(
                    select(Threshold).where(
                        Threshold.device_serial == alert.device_serial, Threshold.point == alert.point)
                )
            ).scalar_one_or_none()
            probe = alert
            if threshold is not None and threshold.enabled:
                probe = Alert(device_serial=alert.device_serial, point=alert.point, message="",
                              min_value=threshold.min_value, max_value=threshold.max_value)
            if sensors._still_bad(probe, latest, device):
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT,
                                    "reading is still outside its limit; use Finish to record the work")
            alert.resolved_at = datetime.now(UTC)
        await session.commit()
    events.broadcast("alert", {"id": alert_id, "resolved": True})
    return alert


@router.post("/alerts/{alert_id}/handle", response_model=AlertOut)
async def handle(alert_id: int, body: AlertHandleIn, user: CurrentUser) -> AlertOut:
    """Finish an alert like a task: what was done, notes, photos. Makes one done
    work record. The alert closes only when the reading is back in range."""
    async with SessionLocal() as session:
        try:
            alert, entry, created = await sensors.handle_alert(session, alert_id, user, body)
        except ValueError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
        if alert is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such alert")
        out = AlertOut.model_validate(alert)
    if created:
        events.broadcast("alert", {"id": alert_id, "handled": True, "resolved": out.resolved_at is not None})
        events.broadcast("log", {"id": entry.id})
    return out
