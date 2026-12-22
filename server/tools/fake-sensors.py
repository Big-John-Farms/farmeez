#!/usr/bin/env python3
"""Farmeez demo sensor kit (M1B.7): believable readings for a TEST Hub only.

Posts readings over the Hub's HTTP ingest endpoint (X-Ingest-Key) so the Sensors
page, 24 h lines, limits and alerts show live data. Refuses the live Hub ports
8080 and 8081 on any host unless --allow-live-hub is passed explicitly.

Usage:
  FARMEEZ_HUB=http://127.0.0.1:8093 FARMEEZ_INGEST_KEY=m1 \
    tools/fake-sensors.py --mode normal --backfill-days 7 --interval 5

Modes: normal, pump-failure, low-oxygen, sensor-offline.
The kit publishes four devices: POND1 (pond), GREEN1 (greenhouse), TANK1
(water tank) and SOLAR1 (solar). Backfill always writes healthy history; the
chosen mode applies to live readings.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import ssl
import sys
import time
import urllib.parse
import urllib.request
from datetime import UTC, datetime, timedelta

DEFAULT_HUB = "http://127.0.0.1:8091"
LIVE_PORTS = {8080, 8081}
MODES = ("normal", "pump-failure", "low-oxygen", "sensor-offline")


def check_hub(url: str, allow_live: bool) -> None:
    parsed = urllib.parse.urlparse(url)
    port = parsed.port or (443 if parsed.scheme == "https" else 80)
    if port in LIVE_PORTS and not allow_live:
        print(
            f"REFUSED: {url} uses live Hub port {port}. This kit is for a TEST Hub only; "
            "pass --allow-live-hub if you really mean it.",
            file=sys.stderr,
        )
        raise SystemExit(2)


def post(hub: str, key: str, reading: dict) -> int:
    req = urllib.request.Request(
        f"{hub}/api/sensors",
        data=json.dumps(reading).encode(),
        headers={"Content-Type": "application/json", "X-Ingest-Key": key},
        method="POST",
    )
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE  # test Hub uses a local self-signed cert
    with urllib.request.urlopen(req, context=ctx, timeout=10) as res:
        return res.status


def readings_for(serial: str, when: datetime, i: int, mode: str) -> dict | None:
    """One reading per device at `when`. In sensor-offline mode GREEN1 stops."""
    wave = math.sin(i / 6.0)
    hour = when.hour
    base = {"serial": serial, "kit_serial": serial, "firmware_ver": "demo-1.0", "wifi_rssi": -58}
    if serial == "POND1":
        low_do = mode == "low-oxygen"
        pump_cycle = (int(when.timestamp()) // 3600) % 12 < 6
        pump_on = 1 if (pump_cycle or mode == "pump-failure") else 0
        flow = 0.0 if (mode == "pump-failure" or not pump_on) else round(12.0 + wave * 1.2, 1)
        return {
            **base,
            "temp1_c": round(27.5 + wave * 1.2 + math.sin(hour / 24 * math.tau) * 0.8, 1),
            "ph": round(6.7 + wave * 0.35, 2),
            "do_mg_l": round((2.4 + wave * 0.15) if low_do else (5.2 + wave * 1.1), 2),
            "pump_on": pump_on,
            "flow_lpm": flow,
            "recorded_at": when.isoformat(),
        }
    if serial == "GREEN1":
        return {
            **base,
            "temp2_c": round(30.5 + wave * 1.8 + math.sin(hour / 24 * math.tau) * 2.2, 1),
            "humidity_pct": round(63 + wave * 6, 0),
            "soil_moisture": round(36 + wave * 5, 0),
            "recorded_at": when.isoformat(),
        }
    if serial == "TANK1":
        return {
            **base,
            "tank_level_pct": round(70 + math.sin(i / 18.0) * 7, 0),
            "recorded_at": when.isoformat(),
        }
    if serial == "SOLAR1":
        solar = max(0.0, 280 + math.sin((hour - 6) / 12 * math.pi) * 180 + wave * 25)
        return {
            **base,
            "solar_battery_pct": round(78 + wave * 8, 0),
            "solar_watts": round(solar, 0),
            "recorded_at": when.isoformat(),
        }
    return None


SERIALS = ("POND1", "GREEN1", "TANK1", "SOLAR1")


def main() -> None:
    parser = argparse.ArgumentParser(description="Farmeez demo sensor kit (TEST Hub only)")
    parser.add_argument("--hub", default=os.environ.get("FARMEEZ_HUB", DEFAULT_HUB))
    parser.add_argument("--key", default=os.environ.get("FARMEEZ_INGEST_KEY", ""))
    parser.add_argument("--mode", choices=MODES, default="normal")
    parser.add_argument("--interval", type=float, default=5.0)
    parser.add_argument("--count", type=int, default=0, help="live cycles; 0 = run until stopped")
    parser.add_argument("--backfill-days", type=float, default=0.0, help="first backfill this many days of history")
    parser.add_argument("--backfill-step", type=int, default=3600, help="seconds between backfill readings (default 1 h)")
    parser.add_argument("--allow-live-hub", action="store_true", help="explicitly allow live Hub ports 8080/8081")
    args = parser.parse_args()
    hub = args.hub.rstrip("/")
    check_hub(hub, args.allow_live_hub)
    if not args.key:
        print("FARMEEZ_INGEST_KEY (or --key) is required", file=sys.stderr)
        raise SystemExit(2)

    def send(when: datetime, i: int, mode: str) -> int:
        total = 0
        for serial in SERIALS:
            if mode == "sensor-offline" and serial == "GREEN1":
                continue
            reading = readings_for(serial, when, i, mode)
            if reading is None:
                continue
            try:
                code = post(hub, args.key, reading)
                total += 1
                if code != 201:
                    print(f"post failed {serial}: HTTP {code}", file=sys.stderr)
            except Exception as exc:  # noqa: BLE001 - demo tool keeps running
                print(f"post failed {serial}: {exc}", file=sys.stderr)
        return total

    if args.backfill_days > 0:
        start = datetime.now(UTC) - timedelta(days=args.backfill_days)
        steps = int((args.backfill_days * 86400) // max(1, args.backfill_step))
        print(f"backfilling {args.backfill_days:g} days ({steps} steps x {len(SERIALS)} devices) ...")
        for i in range(steps):
            send(start + timedelta(seconds=i * args.backfill_step), i, "normal")
        print("backfill done")

    i = 0
    while args.count == 0 or i < args.count:
        when = datetime.now(UTC)
        sent = send(when, i, args.mode)
        print(f"{when.strftime('%H:%M:%S')} mode={args.mode} posted={sent}")
        i += 1
        if args.count == 0 or i < args.count:
            time.sleep(args.interval)


if __name__ == "__main__":
    main()
