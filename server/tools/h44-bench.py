#!/usr/bin/env python3
"""H44: time Hub page-data requests and one alarm-to-TV round on a big farm.

Usage:  python3 tools/h44-bench.py http://127.0.0.1:8091 [runs]

Needs a Hub seeded with the demo farm and a signed-in demo owner
(demo / demo-farmeez-2026), plus httpx. This is a measuring tool, not a test:
it prints min / median / max seconds for each page-shaped request.
"""
import statistics
import sys
import time

import httpx

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8091"
RUNS = int(sys.argv[2]) if len(sys.argv) > 2 else 5
INGEST_KEY = "m1"

with httpx.Client(base_url=BASE, timeout=120) as c:
    r = c.post("/api/auth/login", json={"username": "demo", "password": "demo-farmeez-2026"})
    r.raise_for_status()
    h = {"Authorization": f"Bearer {r.json()['token']}"}
    one = c.get("/api/assets?limit=1", headers=h).json()[0]["id"]

    endpoints = {
        "Overview page data": "/api/overview/summary",
        "Items page, all 1000": "/api/assets?limit=1000",
        "Records page, first 500": "/api/logs?limit=500",
        "Item page + its records": f"/api/assets/{one}",
        "Item records list": f"/api/assets/{one}/logs",
        "Tasks page, first 100": "/api/tasks?limit=100",
        "Money page data": "/api/money/dashboard",
        "TV board payload": "/api/board",
        "Search, common word": "/api/search?q=Big%20sample&limit=6",
        "Search, item name": "/api/search?q=Demo%20Item&limit=6",
    }

    results = {}
    for label, path in endpoints.items():
        c.get(path, headers=h)  # warm
        times = []
        for _ in range(RUNS):
            t0 = time.perf_counter()
            rr = c.get(path, headers=h)
            times.append(time.perf_counter() - t0)
            rr.raise_for_status()
        results[label] = (min(times), statistics.median(times), max(times))

    # Alarm to TV: ingest one critical reading, then fetch the board once and
    # check that the alarm is in the payload.
    alarm_times = []
    seen = 0
    for _ in range(3):
        t0 = time.perf_counter()
        rr = c.post(
            "/api/sensors?serial=bench-sensor",
            headers={"X-Ingest-Key": INGEST_KEY},
            json={"do_mg_l": 1.0},
        )
        rr.raise_for_status()
        board = c.get("/api/board", headers=h)
        dt = time.perf_counter() - t0
        board.raise_for_status()
        if any("bench-sensor" in str(n) for n in board.json().get("needs", [])):
            seen += 1
        alarm_times.append(dt)
        time.sleep(0.2)

    print(f"Hub {BASE}, {RUNS} runs each, seconds (min / median / max)")
    for label, (lo, med, hi) in results.items():
        print(f"{label:28s} {lo:6.3f} / {med:6.3f} / {hi:6.3f}")
    print(
        f"{'Alarm to TV (ingest+board)':28s} {min(alarm_times):6.3f} / "
        f"{statistics.median(alarm_times):6.3f} / {max(alarm_times):6.3f}  alarm seen {seen}/3"
    )
