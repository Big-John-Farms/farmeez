"""Crop plan API (H21): preview the dates, confirm once, finish or stop.

Every route is for the owner and a role that may manage. Workers meet the
plan's jobs as ordinary tasks on their phones.
"""

import uuid

from fastapi import APIRouter

from ..auth import Manager
from ..db import SessionLocal
from ..services import crop_plans as svc

router = APIRouter(prefix="/api", tags=["crop_plans"])


@router.get("/crop-plans")
async def list_crop_plans(_: Manager) -> list[dict]:
    async with SessionLocal() as session:
        return [svc.plan_out(plan) for plan in await svc.list_plans(session)]


@router.post("/crop-plans/preview")
async def preview_crop_plan(body: svc.CropPlanIn, _: Manager) -> dict:
    return svc.preview(body)


@router.post("/crop-plans", status_code=201)
async def create_crop_plan(body: svc.CropPlanIn, actor: Manager) -> dict:
    async with SessionLocal() as session:
        plan, created = await svc.create_plan(session, body, actor)
        out = svc.plan_out(plan)
    if created:
        svc.broadcast_created(len(out["jobs"]))
    return out


@router.post("/crop-plans/{plan_id}/finish")
async def finish_crop_plan(plan_id: uuid.UUID, actor: Manager) -> dict:
    async with SessionLocal() as session:
        plan, open_jobs = await svc.finish_plan(session, plan_id, actor)
        return svc.plan_out(plan, open_jobs=open_jobs)


@router.post("/crop-plans/{plan_id}/stop")
async def stop_crop_plan(plan_id: uuid.UUID, actor: Manager) -> dict:
    async with SessionLocal() as session:
        plan, removed = await svc.stop_plan(session, plan_id, actor)
        out = svc.plan_out(plan)
    svc.broadcast_removed(removed)
    return out
