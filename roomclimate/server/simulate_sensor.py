# -*- coding: utf-8 -*-
"""Подключает датчик к уже запущенной имитации платы.

Плата читает этот список и отдаёт его приложению. Пока скрипт не запускали,
в «Добавить датчик» у платы пусто.

    python simulate_sensor.py --board sim-1001 --type climate
    python simulate_sensor.py --board sim-1001 --type co2
"""
from __future__ import annotations

import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
STATE = os.path.join(HERE, "sim_state")

KINDS = {
    "climate": ("Температура и влажность", "Климат"),
    "co2": ("Углекислый газ", "CO₂"),
    "light": ("Освещённость", "Свет"),
    "motion": ("Движение", "Движение"),
    "noise": ("Шум", "Шум"),
}


def arg(name: str) -> str:
    if name not in sys.argv:
        raise SystemExit(f"нужен {name}")
    i = sys.argv.index(name)
    return sys.argv[i + 1]


def main() -> None:
    board = arg("--board")
    kind = arg("--type")
    if kind not in KINDS:
        raise SystemExit("type: climate, co2, light, motion или noise")
    path = os.path.join(STATE, board + ".json")
    if not os.path.exists(path):
        raise SystemExit(f"сначала запустите плату: python simulate_board.py --id {board}")
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    # Номер включает плату: у sim-1001 и sim-1002 не может быть одного «3000».
    board_no = "".join(ch for ch in board if ch.isdigit()) or board
    serial = f"{board_no}-{len(data.get('sensors') or []) + 1}"
    title, default = KINDS[kind]
    data.setdefault("sensors", []).append({
        "serial": serial,
        "type": kind,
        "type_name": title,
        "default_name": default,
    })
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
    print(f"Датчик № {serial} ({kind}) подключён к {board}. Плата сообщит его приложению.", flush=True)


if __name__ == "__main__":
    main()
