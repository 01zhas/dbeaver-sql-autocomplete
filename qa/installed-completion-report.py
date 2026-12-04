#!/usr/bin/env python3
"""Summarize paired, sanitized installed-editor attempts from JSONL on stdin."""
import json
import math
import sys
from collections import defaultdict

KEY = ("trigger", "endpoint", "metadata", "catalog", "document", "case", "repeat")
OUTCOMES = {"useful", "irrelevant", "empty", "timeout", "cancelled", "stale"}


def summarize(rows):
    pairs = defaultdict(dict)
    groups = defaultdict(list)
    for row in rows:
        provider = row["provider"]
        if provider not in ("native", "ghost") or row["outcome"] not in OUTCOMES:
            raise ValueError("unknown provider or outcome")
        key = tuple(row[field] for field in KEY)
        if provider in pairs[key]:
            raise ValueError(f"duplicate attempt: {key}, {provider}")
        pairs[key][provider] = row
    if not pairs:
        raise ValueError("no attempts")
    for key, pair in pairs.items():
        if pair.keys() != {"native", "ghost"}:
            raise ValueError(f"missing paired attempt: {key}")
        groups[key[:-2]].append(pair)
    for key, attempts in sorted(groups.items()):
        paired = []
        results = {}
        for provider in ("native", "ghost"):
            rows = [attempt[provider] for attempt in attempts]
            useful = [row for row in rows if row["outcome"] == "useful"]
            timings = sorted(latency(row) for row in useful)
            results[provider] = {
                "attempts": len(rows),
                "shown": sum(r["outcome"] in ("useful", "irrelevant") for r in rows),
                "top1": sum(r["top1"] for r in useful),
                "keystrokes_saved": sum(r["keystrokes_saved"] for r in useful),
                "outcomes": {status: sum(r["outcome"] == status for r in rows) for status in sorted(OUTCOMES)},
                "useful_ms": percentiles(timings),
            }
        for attempt in attempts:
            if all(r["outcome"] == "useful" for r in attempt.values()):
                paired.append(latency(attempt["ghost"]) - latency(attempt["native"]))
        yield dict(zip(KEY, key)) | results | {
            "both_useful": len(paired), "paired_ghost_minus_native_ms": percentiles(sorted(paired))
        }


def latency(row):
    elapsed = row["useful_paint_ns"] - row["input_ns"]
    if elapsed < 0:
        raise ValueError("paint precedes input")
    return elapsed / 1_000_000


def percentiles(values):
    return {f"p{p}": values[math.ceil(len(values) * p / 100) - 1] if values else None
            for p in (50, 95, 99)}


if __name__ == "__main__":
    for result in summarize(json.loads(line) for line in sys.stdin if line.strip()):
        print(json.dumps(result))
