import asyncio
import contextlib
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from .config import get_settings
from .routers import auth, logs, records, sensors, system
from .services import mqtt, scheduler

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    s = get_settings()
    if s.secret_key in ("", "change-me"):
        logging.getLogger("farmeez").warning("SECRET_KEY is not set; sign-ins will not survive a reinstall")
    tasks = []
    if s.mqtt_enabled:
        tasks.append(asyncio.create_task(mqtt.run(), name="mqtt"))
    if s.scheduler_enabled:
        tasks.append(asyncio.create_task(scheduler.run(), name="scheduler"))
    yield
    for t in tasks:
        t.cancel()
    for t in tasks:
        with contextlib.suppress(asyncio.CancelledError):
            await t


app = FastAPI(title="Farmeez", version=get_settings().version, lifespan=lifespan)
for r in (auth.router, records.router, logs.router, sensors.router, system.router):
    app.include_router(r)
