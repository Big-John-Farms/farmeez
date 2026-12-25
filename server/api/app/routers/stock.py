"""Stock moves and levels (B1.1/S3).

One stock number: the moves are the truth and the item's amount is rebuilt from
them. A count below zero is kept and flagged ("count this item"), never refused:
the farmer's record is real, the Hub's count is what is wrong.
"""

import uuid
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import select

from ..auth import Manager
from ..db import SessionLocal
from ..models import Asset, Log, StockMove
from ..schemas import StockLevelOut, StockMoveIn, StockMoveOut
from ..services import audit as audit_svc
from ..services import purchase_cash
from ..services import stock as stock_svc

router = APIRouter(prefix="/api", tags=["stock"])


@router.get("/stock/moves", response_model=list[StockMoveOut])
async def list_moves(_: Manager, item_asset_id: uuid.UUID | None = None) -> list[StockMoveOut]:
    async with SessionLocal() as session:
        stmt = select(StockMove).where(StockMove.deleted_at.is_(None)).order_by(StockMove.day.desc(), StockMove.id)
        if item_asset_id:
            stmt = stmt.where(StockMove.item_asset_id == item_asset_id)
        moves = list((await session.execute(stmt)).scalars().all())
        ids = {m.item_asset_id for m in moves}
        assets = {a.id: a for a in (await session.execute(select(Asset).where(Asset.id.in_(ids)))).scalars()} if ids else {}
        left = stock_svc.running_balances(moves, assets)
        out = []
        for m in moves:
            row = StockMoveOut.model_validate(m)
            if m.id in left:
                row.balance, row.balance_unit, row.seq = left[m.id]
            out.append(row)
        return out


@router.post("/stock/moves", response_model=StockMoveOut, status_code=201)
async def create_move(body: StockMoveIn, actor: Manager) -> StockMove:
    async with SessionLocal() as session:
        if body.log_id is not None:
            ref_log = await session.get(Log, body.log_id)
            if ref_log is None or ref_log.deleted_at is not None:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown log_id")
        try:
            move, alert = await stock_svc.create_move(
                session,
                item_asset_id=body.item_asset_id,
                delta=body.delta,
                unit=body.unit,
                reason=body.reason,
                day=body.day,
                log_id=body.log_id,
                actor=actor,
                bag_size=body.bag_size,
                unit_cost=body.unit_cost,
                total_cost=body.total_cost,
                receipt_photo_id=body.receipt_photo_id,
                move_id=body.id,
            )
        except stock_svc.StockError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
        if body.record_money:
            await purchase_cash.sync_purchase_cash(session, move, actor, body.cash_category)
        await session.commit()
        await session.refresh(move)
        if alert is not None:
            await stock_svc.notify_stock_alert(session, alert)
        return move


@router.get("/stock/levels", response_model=list[StockLevelOut])
async def levels(_: Manager) -> list[dict]:
    async with SessionLocal() as session:
        moves = list((await session.execute(select(StockMove))).scalars().all())
        assets = {
            a.id: a
            for a in (
                await session.execute(select(Asset).where(Asset.type == "inventory", Asset.deleted_at.is_(None)))
            ).scalars().all()
        }
        return stock_svc.stock_levels(moves, assets)


@router.delete("/stock/moves/{move_id}", status_code=204)
async def delete_move(move_id: uuid.UUID, actor: Manager) -> None:
    """Remove a move with Undo support: soft delete, then rebuild the item's amount."""
    async with SessionLocal() as session:
        move = await session.get(StockMove, move_id)
        if move is None or move.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such stock move")
        before = {"item_asset_id": str(move.item_asset_id), "delta": str(move.delta), "unit": move.unit, "reason": move.reason}
        move.deleted_at = datetime.now(UTC)
        await session.flush()
        await purchase_cash.follow_move_removal(session, move)
        _asset, alert = await stock_svc.recalculate_item(session, move.item_asset_id)
        await audit_svc.write(session, actor, "stock_move", str(move.id), "delete", before=before)
        await session.commit()
        if alert is not None:
            await stock_svc.notify_stock_alert(session, alert)


@router.post("/stock/moves/{move_id}/restore", response_model=StockMoveOut)
async def restore_move(move_id: uuid.UUID, actor: Manager) -> StockMove:
    async with SessionLocal() as session:
        move = await session.get(StockMove, move_id)
        if move is None or move.deleted_at is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such removed stock move")
        before = {"deleted_at": move.deleted_at.isoformat()}
        previous_deleted_at = move.deleted_at
        move.deleted_at = None
        await session.flush()
        await purchase_cash.follow_move_removal(session, move, previous_deleted_at=previous_deleted_at)
        _asset, alert = await stock_svc.recalculate_item(session, move.item_asset_id)
        await audit_svc.write(
            session, actor, "stock_move", str(move.id), "restore", before=before,
            after={"item_asset_id": str(move.item_asset_id), "delta": str(move.delta), "unit": move.unit, "reason": move.reason},
        )
        await session.commit()
        await session.refresh(move)
        if alert is not None:
            await stock_svc.notify_stock_alert(session, alert)
        return move
