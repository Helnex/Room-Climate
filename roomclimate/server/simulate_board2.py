# -*- coding: utf-8 -*-
"""Вторая имитация платы: «Плата № 1002», свой порт 39002.

Первую не останавливать. Датчики этой платы:

    python simulate_sensor.py --board sim-1002 --type climate
"""
from __future__ import annotations

import sys

import simulate_board


if __name__ == "__main__":
    if "--id" not in sys.argv:
        sys.argv += ["--id", "sim-1002"]
    if "--port" not in sys.argv:
        sys.argv += ["--port", "39002"]
    simulate_board.main()
