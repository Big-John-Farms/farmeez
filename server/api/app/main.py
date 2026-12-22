import asyncio
import contextlib
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from . import extensions
from .config import get_settings
from .db import SessionLocal
from .routers import auth, board, export, hub, logs, money, overview, pairing, records, sales, schedules, search, sensors, stock, sync, system, treatment, weigh
from .services import mqtt, scheduler, stock as stock_service, treatment_holds
from .services.hub_identity import ensure_hub_id

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    s = get_settings()
    if s.secret_key in ("", "change-me"):
        logging.getLogger("farmeez").warning("SECRET_KEY is not set; sign-ins will not survive a reinstall")
    await extensions.run_extension_migrations()
    tasks = []
    if s.mqtt_enabled:
        tasks.append(asyncio.create_task(mqtt.run(), name="mqtt"))
    if s.scheduler_enabled:
        tasks.append(asyncio.create_task(scheduler.run(), name="scheduler"))
    try:
        async with SessionLocal() as session:
            await ensure_hub_id(session)
    except Exception:  # noqa: BLE001 - hub_id can also be created lazily on first request
        logging.getLogger("farmeez").warning("could not initialize hub_id at startup", exc_info=True)
    yield
    for t in tasks:
        t.cancel()
    for t in tasks:
        with contextlib.suppress(asyncio.CancelledError):
            await t


app = FastAPI(title="Farmeez Hub", version=get_settings().version, lifespan=lifespan)
for r in (
    auth.router, records.router, logs.router, schedules.router, money.router,
    sensors.router, system.router, hub.router, pairing.router, sync.router,
    export.router, search.router, board.router, overview.router, treatment.router, weigh.router, stock.router, sales.router,
):
    app.include_router(r)
# Safety rule: a sale/slaughter/harvest record made during a hold is kept,
# flagged and reviewed, never rejected (C1/B2.1).
extensions.hooks.log_created.append(treatment_holds.guard_log)
# Keep the item amount true after a change or a log.
extensions.hooks.log_created.append(stock_service.apply_log_stock)
extensions.hooks.asset_changed.append(stock_service.after_asset_changed)
extensions.load_extensions(app)


@app.middleware("http")
async def sync_api_header(request, call_next):
    response = await call_next(request)
    if request.url.path.startswith("/api/sync"):
        response.headers["X-Farmeez-Api"] = "1"
    return response
