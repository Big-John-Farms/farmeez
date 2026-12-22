"""Hub identity and capabilities for clients."""

from datetime import UTC, datetime

from fastapi import APIRouter

from .. import extensions
from ..config import get_settings
from ..db import SessionLocal
from ..services import pairing, settings_store
from ..services.hub_identity import ensure_hub_id
from ..services.sync_epoch import get_sync_epoch

router = APIRouter(prefix="/api", tags=["hub"])


@router.get("/hub/info")
async def hub_info() -> dict:
    s = get_settings()
    async with SessionLocal() as session:
        hub_id = await ensure_hub_id(session)
        name = await settings_store.get(session, "farm_name")
    return {
        "hub_id": hub_id,
        "name": name,
        "version": s.version,
        "api": 1,
        "capabilities": extensions.capabilities(),
        "ca_sha256": pairing.ca_sha256(),
        "sync_epoch": get_sync_epoch(),
        "time": datetime.now(UTC).isoformat(),
    }
