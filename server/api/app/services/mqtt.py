"""MQTT bridge. Runs on the API's own event loop (aiomqtt), so readings are never
handed across threads. Devices publish JSON to <root>/<serial>/sensors."""

import asyncio
import json
import logging

import aiomqtt

from ..config import get_settings
from ..db import SessionLocal
from . import sensors

log = logging.getLogger("farmeez.mqtt")


async def run() -> None:
    s = get_settings()
    root = s.mqtt_topic_root
    backoff = 2
    while True:
        try:
            async with aiomqtt.Client(
                hostname=s.mqtt_host,
                port=s.mqtt_port,
                username=s.mqtt_user or None,
                password=s.mqtt_password or None,
                identifier="farmeez-api",
            ) as client:

                async def publish(subtopic: str, payload: dict, retain: bool = False) -> None:
                    if subtopic.startswith("__ha__/"):
                        topic = "homeassistant/" + subtopic.removeprefix("__ha__/")
                    else:
                        topic = f"{root}/{subtopic}"
                    await client.publish(topic, json.dumps(payload), qos=1, retain=retain)

                sensors.publisher = publish
                await client.subscribe(f"{root}/+/sensors", qos=1)
                log.info("MQTT connected to %s:%s", s.mqtt_host, s.mqtt_port)
                backoff = 2
                async for message in client.messages:
                    await _handle(message, root)
        except aiomqtt.MqttError as exc:
            sensors.publisher = None
            log.warning("MQTT disconnected (%s); retrying in %ss", exc, backoff)
            await asyncio.sleep(backoff)
            backoff = min(backoff * 2, 60)


async def _handle(message: aiomqtt.Message, root: str) -> None:
    parts = str(message.topic).split("/")
    if len(parts) != 3 or parts[0] != root or parts[2] != "sensors":
        return
    serial = parts[1]
    try:
        data = json.loads(message.payload)
        if not isinstance(data, dict):
            raise ValueError("payload must be a JSON object")
        async with SessionLocal() as session:
            await sensors.ingest(session, serial, data)
    except (ValueError, json.JSONDecodeError) as exc:
        log.warning("bad reading from %s: %s", serial, exc)
    except Exception:  # noqa: BLE001 - one bad message must not stop the bridge
        log.exception("failed to store reading from %s", serial)
