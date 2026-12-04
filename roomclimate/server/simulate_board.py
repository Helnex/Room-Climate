# -*- coding: utf-8 -*-
"""Имитация платы в локальной сети.

Слушает UDP 39001 и отвечает приложению, которое ищет плату по Wi‑Fi.
Пока скрипт не запущен, в «Новом помещении» список пуст.

    python simulate_board.py
    python simulate_board.py --id sim-1001

Датчики подключает simulate_sensor.py — плата сама сообщает их список.
"""
from __future__ import annotations

import json
import os
import random
import socket
import sys
import time
import urllib.request

PORT = 39001
HERE = os.path.dirname(os.path.abspath(__file__))
STATE = os.path.join(HERE, "sim_state")


def arg(name: str, default: str) -> str:
    if name in sys.argv:
        i = sys.argv.index(name)
        if i + 1 < len(sys.argv):
            return sys.argv[i + 1]
    return default


BOARD_ID = "sim-1001"
SERIAL = "1001"
PATH = os.path.join(STATE, BOARD_ID + ".json")


def load() -> dict:
    os.makedirs(STATE, exist_ok=True)
    if not os.path.exists(PATH):
        data = {"id": BOARD_ID, "serial": SERIAL, "title": f"Плата № {SERIAL}", "sensors": []}
        with open(PATH, "w", encoding="utf-8") as f:
            json.dump(data, f)
        return data
    with open(PATH, encoding="utf-8") as f:
        return json.load(f)


def packet() -> bytes:
    return json.dumps(load(), ensure_ascii=False).encode("utf-8")


_motion_until = 0.0


def _motion_now() -> int:
    """0 — рядом никого, 1 — кто-то проходит. Единица держится несколько опросов, не один тик."""
    global _motion_until
    now = time.time()
    if now < _motion_until:
        return 1
    if random.random() < 0.22:
        _motion_until = now + random.uniform(20, 40)
        return 1
    return 0


def telemetry(server: str, token: str) -> None:
    sensors = load().get("sensors") or []
    readings = []
    for sensor in sensors:
        kind = sensor.get("type")
        if kind == "climate":
            readings.append({"type": "temperature", "value": round(22 + random.uniform(-0.4, 0.4), 1), "unit": "C"})
            readings.append({"type": "humidity", "value": round(45 + random.uniform(-1, 1), 1), "unit": "%"})
        elif kind == "co2":
            readings.append({"type": "co2", "value": round(600 + random.uniform(-20, 20), 0), "unit": "ppm"})
        elif kind == "light":
            readings.append({"type": "light", "value": round(300 + random.uniform(-10, 10), 0), "unit": "lx"})
        elif kind == "motion":
            readings.append({"type": "motion", "value": _motion_now(), "unit": "bool"})
        elif kind == "noise":
            readings.append({"type": "noise", "value": round(42 + random.uniform(-8, 10), 1), "unit": "dB"})
    if not readings or not server:
        return
    body = json.dumps({"device_id": BOARD_ID, "readings": readings}).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if token:
        headers["X-Device-Token"] = token
    req = urllib.request.Request(server.rstrip("/") + "/telemetry", data=body, method="POST", headers=headers)
    try:
        urllib.request.urlopen(req, timeout=5).read()
    except Exception as exc:
        print("телеметрия не ушла:", exc, flush=True)


def main() -> None:
    global BOARD_ID, SERIAL, PATH, PORT
    BOARD_ID = arg("--id", "sim-1001")
    PORT = int(arg("--port", "39001"))
    SERIAL = BOARD_ID.replace("sim-", "")
    PATH = os.path.join(STATE, BOARD_ID + ".json")
    server = arg("--server", os.environ.get("SERVER_URL", "http://127.0.0.1:8000"))
    token = os.environ.get("INGEST_TOKEN", "")
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.bind(("", PORT))
    sock.settimeout(1.0)
    print(f"Плата {BOARD_ID} слушает UDP {PORT}. Датчики: python simulate_sensor.py --board {BOARD_ID} --type climate", flush=True)
    last_post = 0.0
    while True:
        try:
            data, addr = sock.recvfrom(1024)
        except socket.timeout:
            data = b""
        if data:
            sock.sendto(packet(), addr)
            print("ответ", addr, flush=True)
        now = time.time()
        if now - last_post > 10:
            last_post = now
            telemetry(server, token)


if __name__ == "__main__":
    main()
