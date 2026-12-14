#!/usr/bin/env python3
"""Writes a synthetic SQL script of N one-line statements to stdout.

generate.py 30000            no string literal, comment or quoted identifier anywhere (slow typing at the end)
generate.py 30000 --literal  control: the same, but the last statement is SELECT 'x'; (typing at the end is fast)
generate.py 30000 --literal-top  control: the literal is on the first line only (typing at the end stays slow)
"""
import sys

lines = int(sys.argv[1]) if len(sys.argv) > 1 else 30000
for i in range(lines - 1):
    print("SELECT 'x';" if i == 0 and "--literal-top" in sys.argv else f"SELECT id FROM orders WHERE id = {i};")
print("SELECT 'x';" if "--literal" in sys.argv else f"SELECT id FROM orders WHERE id = {lines - 1};")
print()
