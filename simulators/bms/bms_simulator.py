#!/usr/bin/env python3
#
#  Copyright (c) 2026 Metaform Systems, Inc.
#
#  This program and the accompanying materials are made available under the
#  terms of the Apache License, Version 2.0 which is available at
#  https://www.apache.org/licenses/LICENSE-2.0
#
#  SPDX-License-Identifier: Apache-2.0
#
"""
BMS / telematics gateway simulator for the Battery Passport Network demo (UC3).

It plays the part of the battery management systems of every battery that has a state-of-health stream:
  * discovers the SOH_STREAM resources on the data plane's internal battery API,
  * simulates capacity fade per battery (cycle ageing + calendar ageing, faster when hot),
  * posts one reading per battery and tick to the ingestion endpoint, exactly as a real gateway would,
  * resumes from the last stored reading after a restart and buffers readings while the data plane is down.

One tick represents SIM_DAYS_PER_TICK days of use, so the state of health visibly moves during a demo.
Only the Python standard library is used, so it runs on a stock python:3.12-alpine image.
"""

import json
import logging
import os
import random
import signal
import sys
import time
import urllib.error
import urllib.request
from dataclasses import dataclass, field

BASE_URL = os.environ.get("INGEST_BASE_URL", "http://dataplane.edc-v.svc.cluster.local:8083/api/control/battery").rstrip("/")
API_KEY = os.environ.get("INGEST_API_KEY", "")
INTERVAL_SECONDS = float(os.environ.get("INTERVAL_SECONDS", "15"))
SIM_DAYS_PER_TICK = float(os.environ.get("SIM_DAYS_PER_TICK", "1"))
DISCOVERY_EVERY_TICKS = int(os.environ.get("DISCOVERY_EVERY_TICKS", "4"))
MAX_BUFFER = int(os.environ.get("MAX_BUFFER", "200"))
SEED = os.environ.get("RANDOM_SEED")

logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"), format="%(asctime)s %(levelname)s %(message)s", stream=sys.stdout)
log = logging.getLogger("bms-simulator")

# Capacity fade per full equivalent cycle (fraction of rated capacity) and per year of calendar ageing.
# Rough, chemistry-typical figures: NMC loses ~20 % in ~1500 cycles, LFP in ~4000 cycles.
CHEMISTRY_MODEL = {
    "NMC": {"per_cycle": 0.20 / 1500, "per_year": 0.020},
    "NCA": {"per_cycle": 0.20 / 1200, "per_year": 0.025},
    "LFP": {"per_cycle": 0.20 / 4000, "per_year": 0.012},
}
DEFAULT_MODEL = {"per_cycle": 0.20 / 2000, "per_year": 0.018}


@dataclass
class BatteryState:
    resource_id: str
    battery_id: str
    chemistry: str
    rated_capacity_ah: float
    usage: str
    soh: float
    cycles: float
    reported_soh: float
    pending: list = field(default_factory=list)

    @property
    def model(self):
        key = (self.chemistry or "").upper()
        for prefix, model in CHEMISTRY_MODEL.items():
            if key.startswith(prefix):
                return model
        return DEFAULT_MODEL


def http(method, path, body=None, timeout=10):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(BASE_URL + path, data=data, method=method)
    request.add_header("Accept", "application/json")
    if data is not None:
        request.add_header("Content-Type", "application/json")
    if API_KEY:
        request.add_header("X-Api-Key", API_KEY)
    with urllib.request.urlopen(request, timeout=timeout) as response:
        raw = response.read()
        return json.loads(raw) if raw else None


def daily_cycles(usage):
    # EVs: roughly one full equivalent cycle every 1-2 days; stationary storage: about one per day
    if usage == "stationary":
        return random.uniform(0.8, 1.2)
    return random.uniform(0.4, 0.9)


def temperature(usage):
    base = 24.0 if usage == "stationary" else 27.0
    temp = random.gauss(base, 4.0)
    if random.random() < 0.01:
        temp += random.uniform(15, 25)  # hot day / heavy fast charging
    return max(-20.0, min(70.0, temp))


def step(state):
    """Advances one tick and returns the reading to send."""
    days = SIM_DAYS_PER_TICK
    temp = temperature(state.usage)
    stress = 1.0 + max(0.0, temp - 30.0) * 0.06  # ageing roughly doubles at ~47 degrees
    cycles = daily_cycles(state.usage) * days
    fade = (cycles * state.model["per_cycle"] + days / 365.0 * state.model["per_year"]) * stress
    state.cycles += cycles
    state.soh = max(0.0, state.soh - fade * 100.0)

    # the BMS estimate is noisy, but a reported state of health never goes up
    measured = state.soh + random.gauss(0, 0.03)
    state.reported_soh = round(min(state.reported_soh, measured), 2)

    event = None
    if temp > 45:
        event = "OVER_TEMPERATURE"
    elif random.random() < 0.003:
        event = "DEEP_DISCHARGE"

    reading = {
        "timestamp": int(time.time() * 1000),
        "stateOfHealth": max(0.0, state.reported_soh),
        "capacityAh": round(state.rated_capacity_ah * state.reported_soh / 100.0, 2),
        "cycleCount": int(state.cycles),
        "temperatureC": round(temp, 1),
    }
    if event:
        reading["event"] = event
    return reading


def load_state(resource):
    content = resource.get("content") or {}
    resource_id = resource["id"]
    chemistry = content.get("chemistry") or ""
    rated = float(content.get("ratedCapacityAh") or 100.0)
    usage = content.get("usage") or ("stationary" if str(content.get("category", "")).upper() == "INDUSTRIAL" else "ev")
    soh = float(content.get("initialStateOfHealth") or 100.0)
    cycles = float(content.get("initialCycleCount") or 0)

    # resume from the last stored reading, so a restart does not reset the battery
    try:
        latest = http("GET", f"/resources/{resource_id}/readings?limit=1")
        if latest:
            soh = float(latest[-1]["stateOfHealth"])
            cycles = float(latest[-1]["cycleCount"])
    except (urllib.error.URLError, ValueError, KeyError) as e:
        log.warning("Could not read last reading of %s: %s", resource_id, e)

    return BatteryState(resource_id, content.get("batteryId") or resource_id, chemistry, rated, usage, soh, cycles, soh)


def discover(states):
    resources = http("GET", "/resources?kind=SOH_STREAM") or []
    for resource in resources:
        if resource["id"] not in states:
            state = load_state(resource)
            states[resource["id"]] = state
            log.info("Simulating BMS of %s (%s, %s, SoH %.2f %%, %d cycles)",
                     state.battery_id, state.chemistry or "unknown chemistry", state.usage, state.soh, state.cycles)
    known = {r["id"] for r in resources}
    for resource_id in list(states):
        if resource_id not in known:
            log.info("Stream %s was removed, stopping its simulation", resource_id)
            del states[resource_id]


def flush(state):
    if not state.pending:
        return
    try:
        http("POST", f"/resources/{state.resource_id}/readings", state.pending)
        log.debug("Sent %d reading(s) for %s", len(state.pending), state.battery_id)
        state.pending.clear()
    except urllib.error.HTTPError as e:
        if e.code == 400:
            log.error("Data plane rejected readings for %s: %s", state.battery_id, e.read().decode(errors="replace"))
            state.pending.clear()  # a bad batch would block all later ones
        else:
            log.warning("Ingestion for %s failed with HTTP %s, keeping %d reading(s)", state.battery_id, e.code, len(state.pending))
    except urllib.error.URLError as e:
        log.warning("Data plane unreachable (%s), keeping %d reading(s) for %s", e.reason, len(state.pending), state.battery_id)
    if len(state.pending) > MAX_BUFFER:
        del state.pending[: len(state.pending) - MAX_BUFFER]


def main():
    if SEED:
        random.seed(SEED)
    running = {"value": True}

    def stop(*_):
        running["value"] = False

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)

    if not API_KEY:
        log.warning("INGEST_API_KEY is empty; this only works if the data plane runs without an API key")
    log.info("BMS simulator started: %s, every %.1f s, %.1f simulated day(s) per tick", BASE_URL, INTERVAL_SECONDS, SIM_DAYS_PER_TICK)

    states = {}
    tick = 0
    while running["value"]:
        if tick % DISCOVERY_EVERY_TICKS == 0:
            try:
                discover(states)
            except (urllib.error.URLError, ValueError) as e:
                log.warning("Discovery failed: %s", e)
        for state in states.values():
            state.pending.append(step(state))
            flush(state)
        if states and tick % 20 == 0:
            log.info("Tick %d: %s", tick, ", ".join(f"{s.battery_id}={s.reported_soh:.2f}%" for s in states.values()))
        tick += 1
        slept = 0.0
        while running["value"] and slept < INTERVAL_SECONDS:
            time.sleep(0.5)
            slept += 0.5
    log.info("BMS simulator stopped")


if __name__ == "__main__":
    main()
