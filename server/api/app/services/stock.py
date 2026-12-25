"""One stock service: stock moves are the only truth (M1C F3, A7-A9).

Every writer goes through ``create_move``: the web Stock page, feeds/inputs recorded
as logs, finished jobs, the phone's quantity changes and the phone's stock_move sync
entity. Each move is converted to the item's own unit (kg/g, L/ml, bags with a bag
size) before it is stored. After every change the item's ``details...quantity`` is
rebuilt from the moves, so the item card, Overview, TV board, phone and reports all
read the same number.
"""

from __future__ import annotations

import copy
import uuid
from datetime import UTC, date, datetime
from decimal import ROUND_HALF_UP, Decimal, InvalidOperation

from fastapi import HTTPException, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Alert, Asset, Log, LogInventoryUsage, Photo, User, log_assets
from . import events, push
from .farm_day import farm_day, farm_today
from .scheduler import local_today
from .sync import touch

from ..models import StockMove
from app.services import idempotency as idem

THREE = Decimal("0.001")
ZERO = Decimal("0")
CENT = Decimal("0.01")
FOUR = Decimal("0.0001")
_UNIT_ALIASES = {
    "bags": "bag",
    "kgs": "kg",
    "grams": "g",
    "gram": "g",
    "liters": "l",
    "litres": "l",
    "liter": "l",
    "litre": "l",
    "mls": "ml",
    "pieces": "pcs",
    "piece": "pcs",
}
_MASS = {"kg": Decimal("1"), "g": Decimal("0.001")}
_VOLUME = {"l": Decimal("1"), "ml": Decimal("0.001")}


class StockError(ValueError):
    """Invalid stock input; routes turn it into HTTP 422."""


def _dec(value) -> Decimal | None:
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, Decimal):
        return value
    try:
        text = str(value).strip()
    except Exception:  # noqa: BLE001
        return None
    if not text:
        return None
    try:
        return Decimal(text)
    except (InvalidOperation, ValueError):
        return None


def norm_unit(value) -> str:
    text = str(value or "").strip().lower()
    return _UNIT_ALIASES.get(text, text)


def inventory_block(details) -> tuple[dict, str | None]:
    """Return the inventory field block of an item's details and its key.

    Hub stores synced details nested ({"inventory": {...}}); older web entries are
    flat. Both shapes are supported without rewriting the item's style.
    """
    if isinstance(details, dict) and isinstance(details.get("inventory"), dict):
        return details["inventory"], "inventory"
    return (details if isinstance(details, dict) else {}), None


def stock_unit(asset: Asset) -> str:
    inv, _ = inventory_block(asset.details)
    return str(inv.get("unit") or "").strip()


def bag_size_of(asset: Asset) -> Decimal | None:
    inv, _ = inventory_block(asset.details)
    raw = inv.get("bag_size", inv.get("bagSize"))
    value = _dec(raw)
    return value if value is not None and value > 0 else None


def _quantity_from_details(details) -> Decimal | None:
    inv, _ = inventory_block(details)
    return _dec(inv.get("quantity"))


def field_quantity(asset: Asset) -> Decimal | None:
    return _quantity_from_details(asset.details)


def _set_inventory(asset: Asset, updates: dict) -> None:
    details = copy.deepcopy(asset.details or {})
    if isinstance(details.get("inventory"), dict):
        block = dict(details["inventory"])
        block.update(updates)
        details["inventory"] = block
    else:
        details.update(updates)
    asset.details = details


def _unit_factor(asset: Asset, inc: str, base: str, bag_size=None) -> Decimal | None:
    """How many ``base`` units one ``inc`` unit is, or None when they do not mix."""
    if inc == base:
        return Decimal("1")
    if inc in _MASS and base in _MASS:
        return _MASS[inc] / _MASS[base]
    if inc in _VOLUME and base in _VOLUME:
        return _VOLUME[inc] / _VOLUME[base]
    if inc == "bag":
        size = _dec(bag_size) if bag_size not in (None, "") else bag_size_of(asset)
        if size is None or size <= 0:
            raise StockError("A bag needs its size: set the bag size on the item (for example 25 kg) first")
        return size
    if base == "bag" and inc in _MASS:
        # A bag-unit item bought by weight (H5b): the bag size is the weight of
        # one bag (kg), so 50 kg of 25-kg bags is 2 bags. Without a bag weight
        # there is no honest number, so it stays refused.
        size = _dec(bag_size) if bag_size not in (None, "") else bag_size_of(asset)
        if size is None or size <= 0:
            raise StockError("A bag weight is needed to convert kg to bags: set the bag size on the item (for example 25 kg) first")
        return _MASS[inc] / size
    return None


def convert_to_base(asset: Asset, delta: Decimal, unit, bag_size=None) -> Decimal:
    """Convert an amount in ``unit`` to the item's own stock unit."""
    base_raw = stock_unit(asset)
    base = norm_unit(base_raw)
    inc_raw = str(unit or "").strip() or base_raw
    inc = norm_unit(inc_raw)
    if not base:
        # Callers that allow an unset item unit pass through unchanged.
        return delta
    if not inc or inc == base:
        return delta
    factor = _unit_factor(asset, inc, base, bag_size)
    if factor is None:
        raise StockError(f"Cannot convert {inc_raw or '?'} to {base_raw or '?'} for {asset.name}; set the item's unit or use a matching unit")
    return (delta * factor).quantize(THREE)


def _move_sort_key(m: StockMove):
    when = getattr(m, "created_at", None) or getattr(m, "updated_at", None)
    ts = when.timestamp() if hasattr(when, "timestamp") else 0.0
    return (m.day, ts, str(m.id))


def counted_moves(asset: Asset, moves: list[StockMove]) -> tuple[list[tuple[StockMove, Decimal]], int, str]:
    """The moves that count, oldest first, each in the item's own unit; how many could not be converted; the unit."""
    unit_label = stock_unit(asset)
    base = norm_unit(unit_label)
    included: list[tuple[StockMove, Decimal]] = []
    excluded = 0
    for m in moves:
        if m.deleted_at is not None:
            continue
        delta = _dec(m.delta)
        if delta is None:
            excluded += 1  # an unreadable amount is not a zero
            continue
        move_unit = str(m.unit or "").strip()
        move_norm = norm_unit(move_unit)
        if not base:
            # No unit on the item: the first move that has one sets the base for
            # the whole history, so 1000 g + 1 kg is 2000 g, never 1001.
            if move_norm:
                base = move_norm
                unit_label = move_unit
            included.append((m, delta))
        elif not move_norm or move_norm == base:
            included.append((m, delta))
        else:
            try:
                factor = _unit_factor(asset, move_norm, base)
            except StockError:
                # A legacy move whose unit cannot be sized (a bag with no bag size)
                # stays on record but is not added into a total; one bad old row
                # must never fail the whole stock list or the expiry job.
                excluded += 1
                continue
            if factor is None:
                # A legacy move that cannot be converted stays on record but is not
                # added into a different unit's total (it would be a wrong number).
                excluded += 1
                continue
            converted = (delta * factor).quantize(THREE)
            if converted == 0 and delta != 0:
                excluded += 1  # rounds away: counted as excluded, not as a zero
                continue
            included.append((m, converted))
    included.sort(key=lambda pair: _move_sort_key(pair[0]))
    return included, excluded, unit_label


def running_balances(moves: list[StockMove], assets: dict[uuid.UUID, Asset]) -> dict[uuid.UUID, tuple[Decimal, str, int]]:
    """Stock left after each move: (amount, unit, place in the item's history). A move that does not count has none."""
    grouped: dict[uuid.UUID, list[StockMove]] = {}
    for m in moves:
        grouped.setdefault(m.item_asset_id, []).append(m)
    out: dict[uuid.UUID, tuple[Decimal, str, int]] = {}
    for item_id, rows in grouped.items():
        asset = assets.get(item_id)
        if asset is None:
            continue
        included, _excluded, unit = counted_moves(asset, rows)
        left = ZERO
        for seq, (m, delta) in enumerate(included):
            left += delta
            out[m.id] = (left, unit, seq)
    return out


def stock_levels(moves: list[StockMove], assets: dict[uuid.UUID, Asset]) -> list[dict]:
    """Amount on hand per item plus weighted-average cost basis (M4.2).

    Moves are the only truth. Positive costed moves add their cost; un-costed
    positive moves fall back to the item's existing unit_cost when present and
    are counted in ``uncosted_moves`` when neither exists. Negative moves
    consume at the running weighted average. Deleted moves are ignored and
    legacy moves in a different unit stay on record but are excluded from both
    quantity and value, so stock stays explainable before any margin.
    """
    grouped: dict[uuid.UUID, list[StockMove]] = {}
    for m in moves:
        grouped.setdefault(m.item_asset_id, []).append(m)
    out = []
    for item_id, asset in assets.items():
        if asset is None:
            continue
        if asset.type != "inventory" and item_id not in grouped:
            continue
        inv, _ = inventory_block(asset.details)
        minimum = _dec(inv.get("minimum_stock"))
        field_qty = _dec(inv.get("quantity"))
        field_unit = inv.get("unit") or None
        fallback_cost = _dec(inv.get("unit_cost"))
        if fallback_cost is None or fallback_cost < 0:
            fallback_cost = ZERO
        included, excluded, unit_label = counted_moves(asset, grouped.get(item_id, []))
        quantity = ZERO
        value = ZERO
        uncosted = 0
        for m, delta in included:
            if delta > 0:
                unit_cost = _dec(m.unit_cost) if m.unit_cost is not None else None
                total_cost = _dec(m.total_cost) if m.total_cost is not None else None
                if total_cost is not None:
                    cost = total_cost
                elif unit_cost is not None:
                    # A legacy move keeps its price in the unit it was written in:
                    # 1000 g at 0.01/g is 10 baht on a kg item, not 0.01.
                    written = _dec(m.delta)
                    raw_unit = norm_unit(m.unit)
                    base_unit = norm_unit(unit_label)
                    amount = (
                        abs(written)
                        if written is not None and raw_unit and base_unit and raw_unit != base_unit
                        else delta
                    )
                    cost = unit_cost * amount
                else:
                    if fallback_cost > 0:
                        cost = fallback_cost * delta
                    else:
                        cost = ZERO
                        uncosted += 1
                quantity += delta
                value += cost
            else:
                if quantity > 0:
                    avg = value / quantity
                    if -delta >= quantity:
                        value = ZERO
                    else:
                        value -= avg * (-delta)
                quantity += delta
                if quantity <= 0:
                    value = ZERO
        # When stock exists only from uncosted moves its value is unknown, not
        # a real ฿0 average; keep avg None so later use stays visibly uncosted.
        avg_unit_cost = (
            (value / quantity).quantize(FOUR, rounding=ROUND_HALF_UP)
            if quantity > 0 and not (value == 0 and uncosted > 0)
            else None
        )
        # Below zero the count is wrong, not the cost: value and average are unknown.
        needs_count = quantity < 0
        stock_value = (
            value.quantize(CENT, rounding=ROUND_HALF_UP) if quantity > 0
            else (None if needs_count else ZERO)
        )
        out.append(
            {
                "item_asset_id": item_id,
                "unit": unit_label,
                "quantity": float(quantity),
                "field_quantity": float(field_qty) if field_qty is not None else None,
                "field_unit": field_unit,
                "minimum_stock": float(minimum) if minimum is not None else None,
                "low": minimum is not None and quantity < minimum,
                "needs_count": needs_count,
                "excluded_moves": excluded,
                "avg_unit_cost": avg_unit_cost,
                "stock_value": stock_value,
                "uncosted_moves": uncosted,
            }
        )
    return sorted(out, key=lambda r: str(r["item_asset_id"]))

async def _item_moves(session: AsyncSession, item_id: uuid.UUID) -> list[StockMove]:
    return list(
        (
            await session.execute(
                select(StockMove)
                .where(StockMove.item_asset_id == item_id)
                .order_by(StockMove.day, StockMove.created_at, StockMove.id)
            )
        ).scalars().all()
    )


async def current_level(session: AsyncSession, item_id: uuid.UUID) -> dict | None:
    asset = await session.get(Asset, item_id)
    if asset is None:
        return None
    rows = stock_levels(await _item_moves(session, item_id), {item_id: asset})
    return rows[0] if rows else None


async def sync_asset_projection(session: AsyncSession, asset: Asset) -> Decimal:
    """Write the sum of the item's live moves into its details and bump its sync rev."""
    rows = stock_levels(await _item_moves(session, asset.id), {asset.id: asset})
    new_qty = Decimal(str(rows[0]["quantity"])).quantize(THREE)
    old_qty = field_quantity(asset)
    inv, _ = inventory_block(asset.details)
    has_key = "quantity" in inv
    if has_key and old_qty is not None and abs(old_qty - new_qty) < Decimal("0.0005"):
        return new_qty
    _set_inventory(asset, {"quantity": float(new_qty)})
    await touch(session, Asset, asset.id)
    await session.flush()
    return new_qty


async def sync_low_stock_alert(session: AsyncSession, item_id: uuid.UUID):
    """Create/update an open low-stock alert (and resolve it when restocked)."""
    level = await current_level(session, item_id)
    if level is None or level["minimum_stock"] is None:
        return None
    serial = f"stock:{item_id}"
    open_alert = (
        await session.execute(
            select(Alert).where(Alert.device_serial == serial, Alert.point == "low_stock", Alert.resolved_at.is_(None))
        )
    ).scalar_one_or_none()
    from datetime import UTC, datetime

    now = datetime.now(UTC)
    if level["low"]:
        asset = await session.get(Asset, item_id)
        name = asset.name if asset else str(item_id)
        message = f"{name} stock {level['quantity']:g} {level['unit']} is below {level['minimum_stock']:g}"
        if open_alert is None:
            alert = Alert(
                device_serial=serial,
                point="low_stock",
                value=float(level["quantity"]),
                min_value=float(level["minimum_stock"]),
                severity="warning",
                message=message,
                triggered_at=now,
            )
            session.add(alert)
            await session.flush()
            return alert
        open_alert.value = float(level["quantity"])
        open_alert.message = message
        await session.flush()
        return None
    if open_alert is not None:
        open_alert.resolved_at = now
        await session.flush()
    return None


async def sync_count_alert(session: AsyncSession, item_id: uuid.UUID):
    """Open/resolve a "count this item" alert when stock is below zero."""
    level = await current_level(session, item_id)
    serial = f"stock:{item_id}"
    open_alert = (
        await session.execute(
            select(Alert).where(
                Alert.device_serial == serial, Alert.point == "needs_count", Alert.resolved_at.is_(None)
            )
        )
    ).scalar_one_or_none()
    now = datetime.now(UTC)
    if level is not None and Decimal(str(level["quantity"])) < 0:
        asset = await session.get(Asset, item_id)
        name = asset.name if asset else str(item_id)
        message = f"{name}: {level['quantity']:g} {level['unit']} on record is below zero; count this item"
        if open_alert is None:
            session.add(
                Alert(
                    device_serial=serial,
                    point="needs_count",
                    value=float(level["quantity"]),
                    severity="warning",
                    message=message,
                    triggered_at=now,
                )
            )
        else:
            open_alert.value = float(level["quantity"])
            open_alert.message = message
        await session.flush()
        return
    if open_alert is not None:
        open_alert.resolved_at = now
        await session.flush()


async def notify_stock_alert(session: AsyncSession, alert) -> None:
    if alert is None:
        return
    events.broadcast("alert", {"id": alert.id, "serial": alert.device_serial, "point": alert.point, "message": alert.message})
    roles = ("owner", "manager")
    managers = (await session.execute(select(User.id).where(User.role.in_(roles), User.active.is_(True)))).scalars().all()
    try:
        await push.notify_users(session, list(managers), {"en": "Stock alert", "th": "สต็อกต่ำ"}, alert.message, "/stock")
    except Exception:  # noqa: BLE001 - notifications must not block stock changes
        pass


async def create_move(
    session: AsyncSession,
    *,
    asset: Asset | None = None,
    item_asset_id: uuid.UUID | None = None,
    delta,
    unit,
    reason: str = "adjustment",
    day: date | None = None,
    log_id: uuid.UUID | None = None,
    actor=None,
    bag_size=None,
    move_id: uuid.UUID | None = None,
    allow_unitless: bool = False,
    audit: bool = True,
    unit_cost=None,
    total_cost=None,
    receipt_photo_id=None,
) -> tuple[StockMove, Alert | None]:
    """The one way stock moves are created, converted, projected and audited."""
    if asset is None:
        if item_asset_id is None:
            raise StockError("item_asset_id is required")
        asset = await session.get(Asset, item_asset_id)
    if asset is None or asset.type != "inventory":
        raise StockError("unknown inventory item")
    # One writer per item: quantity projection, weighted-average cost and the
    # low-stock alert are read-then-write, so concurrent moves must serialize.
    asset = (
        await session.execute(select(Asset).where(Asset.id == asset.id).with_for_update(of=Asset))
    ).scalar_one()
    if move_id is not None:
        await idem.lock_id(session, "stock_move", move_id)
        existing = await session.get(StockMove, move_id)
        if existing is not None:
            if existing.deleted_at is not None or existing.item_asset_id != asset.id:
                raise idem.conflict("stock move")
            base = stock_unit(asset)
            try:
                same_delta = convert_to_base(asset, _dec(delta) or ZERO, unit, bag_size) if base else _dec(delta)
            except StockError:
                same_delta = None
            if (
                same_delta is None
                or _dec(existing.delta) != same_delta.quantize(THREE)
                or (existing.unit or "") != (base or "")
                or existing.reason != str(reason or "adjustment")[:64]
                or existing.day != (day or local_today())
                or existing.log_id != log_id
                or existing.receipt_photo_id != receipt_photo_id
                or (unit_cost is not None and _dec(existing.unit_cost) != _dec(unit_cost))
                or (total_cost is not None and _dec(existing.total_cost) != _dec(total_cost))
            ):
                raise idem.conflict("stock move")
            return existing, None
    amount = _dec(delta)
    if amount is None:
        raise StockError("invalid delta")
    if amount == 0:
        raise StockError("delta must not be zero")
    raw_unit = str(unit or "").strip()
    base_raw = stock_unit(asset)
    if not base_raw:
        if raw_unit:
            norm_in = norm_unit(raw_unit)
            if norm_in == "bag":
                # unusable until a unit exists; keep bag only if it is the item's own unit
                _set_inventory(asset, {"unit": raw_unit})
                base_raw = raw_unit
            else:
                _set_inventory(asset, {"unit": raw_unit})
                base_raw = raw_unit
        elif not allow_unitless:
            raise StockError("unit is required")
    inc_raw = raw_unit or base_raw
    if norm_unit(inc_raw) == "bag" and norm_unit(base_raw) != "bag":
        given = _dec(bag_size) if bag_size not in (None, "") else None
        if given is not None and given <= 0:
            raise StockError("bag size must be more than zero")
        effective = given if given is not None else bag_size_of(asset)
        if effective is None or effective <= 0:
            raise StockError("A bag needs its size: set the bag size on the item (for example 25 kg) first")
        if bag_size_of(asset) is None:
            _set_inventory(asset, {"bag_size": float(effective)})
    converted = convert_to_base(asset, amount, inc_raw, bag_size) if base_raw else amount
    converted = converted.quantize(THREE)
    if converted == 0:
        raise StockError("amount is too small to record in the item's unit")
    given_unit = _dec(unit_cost) if unit_cost is not None else None
    given_total = _dec(total_cost) if total_cost is not None else None
    for label, value in (("unit_cost", given_unit), ("total_cost", given_total)):
        if value is not None and value < 0:
            raise StockError(f"{label} cannot be negative")
    stored_unit: Decimal | None = None
    stored_total: Decimal | None = None
    if converted > 0:
        if given_unit is not None and given_total is not None:
            expected = (given_unit * converted).quantize(CENT, rounding=ROUND_HALF_UP)
            if abs(given_total - expected) > CENT:
                raise StockError("unit_cost and total_cost disagree")
            stored_unit = given_unit.quantize(FOUR, rounding=ROUND_HALF_UP)
            stored_total = given_total.quantize(CENT, rounding=ROUND_HALF_UP)
        elif given_total is not None:
            stored_unit = (given_total / converted).quantize(FOUR, rounding=ROUND_HALF_UP)
            stored_total = given_total.quantize(CENT, rounding=ROUND_HALF_UP)
        elif given_unit is not None:
            stored_unit = given_unit.quantize(FOUR, rounding=ROUND_HALF_UP)
            stored_total = (stored_unit * converted).quantize(CENT, rounding=ROUND_HALF_UP)
    else:
        if given_unit is not None or given_total is not None:
            raise StockError("cost is only recorded on stock added (positive moves)")
        before_rows = stock_levels(await _item_moves(session, asset.id), {asset.id: asset})
        avg = before_rows[0].get("avg_unit_cost") if before_rows else None
        if avg is not None:
            stored_unit = Decimal(str(avg)).quantize(FOUR, rounding=ROUND_HALF_UP)
            stored_total = (stored_unit * abs(converted)).quantize(CENT, rounding=ROUND_HALF_UP)
    if receipt_photo_id is not None:
        photo = await session.get(Photo, receipt_photo_id)
        if photo is None or photo.deleted_at is not None:
            raise StockError("unknown receipt photo")
    base_unit = stock_unit(asset)
    move = StockMove(
        id=move_id or uuid.uuid4(),
        item_asset_id=asset.id,
        delta=converted,
        unit=base_unit,
        reason=str(reason or "adjustment")[:64],
        log_id=log_id,
        day=day or local_today(),
        unit_cost=stored_unit,
        total_cost=stored_total,
        receipt_photo_id=receipt_photo_id,
        created_at=datetime.now(UTC),
    )
    session.add(move)
    await session.flush()
    await sync_asset_projection(session, asset)
    await sync_count_alert(session, asset.id)
    alert = await sync_low_stock_alert(session, asset.id)
    if audit and actor is not None:
        from . import audit as audit_svc

        await audit_svc.write(
            session, actor, "stock_move", str(move.id), "create",
            after={
                "item_asset_id": str(asset.id),
                "delta": str(move.delta),
                "unit": move.unit,
                "reason": move.reason,
                "log_id": str(log_id) if log_id else None,
                "unit_cost": str(move.unit_cost) if move.unit_cost is not None else None,
                "total_cost": str(move.total_cost) if move.total_cost is not None else None,
                "receipt_photo_id": str(move.receipt_photo_id) if move.receipt_photo_id else None,
            },
        )
    return move, alert


async def recalculate_item(session: AsyncSession, item_id: uuid.UUID) -> tuple[Asset | None, Alert | None]:
    asset = await session.get(Asset, item_id)
    if asset is None:
        return None, None
    await sync_asset_projection(session, asset)
    alert = await sync_low_stock_alert(session, item_id)
    return asset, alert


async def after_asset_changed(session: AsyncSession, asset: Asset, before_details, user=None, base_details=None) -> None:
    """Ext hook: keep stock true when an inventory item is created or edited.

    On a phone push with a base revision, ``base_details`` is what that phone last
    saw; its absolute quantity is converted to a change against that base, not
    against a newer Hub purchase (G2)."""
    if asset is None or asset.type != "inventory":
        return
    try:
        if before_details is None:
            qty = _quantity_from_details(asset.details)
            if qty is None or qty == 0:
                inv, _ = inventory_block(asset.details)
                if "quantity" not in inv:
                    _set_inventory(asset, {"quantity": 0.0})
                else:
                    _set_inventory(asset, {"quantity": float(qty or ZERO)})
                await sync_low_stock_alert(session, asset.id)
                return
            raw_unit = stock_unit(asset)
            if raw_unit:
                move, _alert = await create_move(
                    session, asset=asset, delta=qty, unit=raw_unit, reason="opening",
                    actor=user, allow_unitless=True,
                )
            else:
                # No unit yet: an opening move in the item's own (empty) unit keeps the amount.
                move, _alert = await create_move(
                    session, asset=asset, delta=qty, unit="", reason="opening",
                    actor=user, allow_unitless=True,
                )
            return
        new_qty = _quantity_from_details(asset.details)
        if new_qty is None:
            return
        old_qty = _quantity_from_details(base_details) if base_details is not None else None
        if old_qty is None:
            old_qty = _quantity_from_details(before_details)
        old_val = old_qty if old_qty is not None else ZERO
        delta = new_qty - old_val
        if delta == 0:
            # A phone push can carry the same absolute amount from its old base
            # (no stock change) while writing that stale value into details;
            # rebuild the card from the moves so it cannot disagree with stock.
            await sync_asset_projection(session, asset)
            return
        await create_move(
            session, asset=asset, delta=delta, unit=stock_unit(asset), reason="adjustment",
            actor=user, allow_unitless=True,
        )
    except StockError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc


async def apply_log_stock(session: AsyncSession, log: Log, user=None):
    """Feeding/fertilising logs and finished jobs take stock once, through create_move."""
    if log is None or log.type not in ("feeding", "input") or log.id is None:
        return None
    # Phone logs carry inventoryUsage and also sync the changed item quantity; the
    # phone's quantity delta is turned into the move in after_asset_changed (once),
    # so do not also make a move here.
    has_usage = (
        await session.execute(
            select(LogInventoryUsage.id).where(LogInventoryUsage.log_id == log.id).limit(1)
        )
    ).first()
    if has_usage is not None:
        return None
    existing = (
        await session.execute(
            select(StockMove.id).where(StockMove.log_id == log.id, StockMove.reason == "log").limit(1)
        )
    ).first()
    if existing is not None:
        return None
    rows = (await session.execute(select(log_assets.c.asset_id).where(log_assets.c.log_id == log.id))).scalars().all()
    assets = []
    for aid in rows:
        item = await session.get(Asset, aid)
        if item is not None and item.type == "inventory":
            assets.append(item)
    if not assets:
        return None
    primary = next((a for a in assets if log.primary_asset_id and a.id == log.primary_asset_id), assets[0])
    quantities = log.quantities or []
    quantity = None
    for q in quantities:
        if not isinstance(q, dict):
            continue
        val = _dec(q.get("value"))
        if val is not None and val > 0:
            quantity = q
            break
    if quantity is None:
        return None
    # The check above ran before any lock: two concurrent completions of the same
    # log both see no move, then serialize inside create_move and each take stock.
    # Take the item's write lock first and check once more under it (Muse P0).
    await session.execute(select(Asset.id).where(Asset.id == primary.id).with_for_update())
    existing = (
        await session.execute(
            select(StockMove.id).where(StockMove.log_id == log.id, StockMove.reason == "log").limit(1)
        )
    ).first()
    if existing is not None:
        return None
    value = _dec(quantity.get("value"))
    unit = str(quantity.get("unit") or "").strip() or stock_unit(primary)
    try:
        move, alert = await create_move(
            session,
            asset=primary,
            delta=-value,
            unit=unit,
            reason="log",
            day=farm_day(getattr(log, "timestamp", None)) or farm_today(),
            log_id=log.id,
            actor=user,
            bag_size=quantity.get("bag_size") if isinstance(quantity, dict) else None,
        )
    except StockError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
    if alert is not None:
        await notify_stock_alert(session, alert)
    return move


async def stock_move_from_log(session: AsyncSession, log: Log, user=None):
    """Backwards-compatible name for the shared log/job stock hook."""
    return await apply_log_stock(session, log, user)


def stock_pdf_rows(levels, assets, lang: str = "en") -> list[list[str]]:
    rows = []
    for r in levels:
        a = assets.get(r["item_asset_id"])
        label = f"{a.code} {a.name}" if a is not None else str(r["item_asset_id"])[:8]
        rows.append([label, r["unit"], f"{r['quantity']:.2f}", "yes" if r["low"] else ""])
    return rows
