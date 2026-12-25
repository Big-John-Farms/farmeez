import asyncio
import contextlib
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from sqlalchemy.exc import DBAPIError

from . import extensions
from .config import check_secret_key, get_settings
from .db import SessionLocal
from .nul_guard import RefuseNulBytes
from .routers import auth, board, crop_plans, export, hub, logs, money, overview, pairing, records, reviews, sales, schedules, search, sensors, stock, sync, system, treatment, weigh
from .services import money_gate, mqtt, scheduler, sensor_logins, stock as stock_service, treatment_holds
from .services.hub_identity import ensure_hub_id
from .storage_errors import HUB_GENERIC, storage_message

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
log = logging.getLogger("farmeez")


@asynccontextmanager
async def lifespan(app: FastAPI):
    s = get_settings()
    check_secret_key(s)
    if s.secret_key.strip() in ("", "change-me"):
        logging.getLogger("farmeez").warning(
            "INSECURE SECRET_KEY allowed for this test run: sign-ins will not survive a reinstall"
        )
    if s.test_no_login:
        logging.getLogger("farmeez").warning(
            "TEST MODE IS ON (FARMEEZ_TEST_NO_LOGIN): anyone who can reach this Hub "
            "opens the console as owner without signing in. Turn it off for a real farm."
        )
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
    try:
        async with SessionLocal() as session:
            await sensor_logins.refresh_auth_files(session)
    except Exception:  # noqa: BLE001 - a missing broker volume must not stop the Hub
        logging.getLogger("farmeez").warning("could not write MQTT sensor auth files at startup", exc_info=True)
    yield
    for t in tasks:
        t.cancel()
    for t in tasks:
        with contextlib.suppress(asyncio.CancelledError):
            await t


app = FastAPI(title="Farmeez Hub", version=get_settings().version, lifespan=lifespan)
app.add_middleware(RefuseNulBytes)


@app.exception_handler(DBAPIError)
@app.exception_handler(OSError)
async def storage_exception_handler(request: Request, exc: Exception) -> JSONResponse:
    """Answer a full or read-only disk with one clear sentence, never a raw 500."""
    message = storage_message(exc)
    if message is not None:
        log.warning("storage error on %s %s: %s", request.method, request.url.path, type(exc).__name__)
        return JSONResponse(status_code=507, content={"detail": message})
    log.exception("unhandled %s on %s %s", type(exc).__name__, request.method, request.url.path)
    return JSONResponse(status_code=500, content={"detail": HUB_GENERIC})


for r in (
    auth.router, records.router, logs.router, schedules.router, money.router,
    sensors.router, system.router, hub.router, pairing.router, sync.router,
    export.router, search.router, board.router, overview.router, treatment.router, weigh.router, stock.router, sales.router, crop_plans.router, reviews.router,
):
    app.include_router(r)
# Safety rule: a sale/slaughter/harvest record made during a hold is kept,
# flagged and reviewed, never rejected.
extensions.hooks.log_created.append(treatment_holds.guard_log)
# Decide once, for every route, whether a new record may add money by itself.
extensions.hooks.log_created.append(money_gate.on_log_created)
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
