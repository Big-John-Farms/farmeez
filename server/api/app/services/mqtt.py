"""MQTT bridge. Runs on the API's own event loop (aiomqtt), so readings are never
handed across threads. Devices publish JSON to <root>/<serial>/sensors."""

import asyncio
import json
import logging

import aiomqtt

from ..config import get_settings
from ..db import SessionLocal
from . import frigate, sensors, settings_store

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
                identifier=s.mqtt_client_id,
            ) as client:

                async def publish(subtopic: str, payload: dict, retain: bool = False) -> None:
                    if subtopic.startswith("__ha__/"):
                        topic = "homeassistant/" + subtopic.removeprefix("__ha__/")
                    else:
                        topic = f"{root}/{subtopic}"
                    await client.publish(topic, json.dumps(payload), qos=1, retain=retain)

                sensors.publisher = publish
                await client.subscribe(f"{root}/+/sensors", qos=1)
                # Frigate shares this broker. Subscribe to its events topic at
                # the prefix set in Settings (read once per connection); the
                # handler still checks frigate_enabled per message, so turning
                # the feature off in Settings stops storage without a restart.
                prefix = "frigate"
                try:
                    async with SessionLocal() as session:
                        prefix = str(
                            await settings_store.get(session, "frigate_topic_prefix") or "frigate"
                        ).strip("/") or "frigate"
                except Exception:  # noqa: BLE001 - a settings read must not stop the bridge
                    log.warning("could not read frigate_topic_prefix; using 'frigate'")
                await client.subscribe(f"{prefix}/events", qos=1)
                log.info("MQTT connected to %s:%s", s.mqtt_host, s.mqtt_port)
                backoff = 2
                async for message in client.messages:
                    await _handle(message, root, prefix)
        except aiomqtt.MqttError as exc:
            sensors.publisher = None
            log.warning("MQTT disconnected (%s); retrying in %ss", exc, backoff)
            await asyncio.sleep(backoff)
            backoff = min(backoff * 2, 60)


async def _handle(message: aiomqtt.Message, root: str, frigate_prefix: str = "frigate") -> None:
    topic = str(message.topic)
    if topic == f"{frigate_prefix.strip('/')}/events":
        await _handle_frigate(message)
        return
    parts = topic.split("/")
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


async def _handle_frigate(message: aiomqtt.Message) -> None:
    try:
        data = json.loads(message.payload)
        if not isinstance(data, dict):
            raise ValueError("payload must be a JSON object")
        async with SessionLocal() as session:
            if not await settings_store.get(session, "frigate_enabled"):
                return
            await frigate.handle_event(session, data)
    except (ValueError, json.JSONDecodeError) as exc:
        log.warning("bad frigate event: %s", exc)
    except Exception:  # noqa: BLE001 - one bad message must not stop the bridge
        log.exception("failed to store frigate event")
