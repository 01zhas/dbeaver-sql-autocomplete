#!/usr/bin/env python3
"""Summarize matched, sanitized installed-editor attempts from JSONL on stdin."""
import json
import math
import sys
from collections import defaultdict

KEY = ("trigger", "endpoint", "metadata", "catalog", "document", "shape", "case", "repeat")
BASELINES = ("native", "stable", "candidate")
PROTOTYPE = (*BASELINES, "prototype")  # #87: the candidate with the persistent metadata index opted in
LEGACY = ("native", "ghost")
OUTCOMES = {"useful", "irrelevant", "empty", "timeout", "cancelled", "stale"}


def summarize(rows):
    pairs = defaultdict(dict)
    groups = defaultdict(list)
    for row in rows:
        provider = row["provider"]
        if provider not in (*PROTOTYPE, "ghost") or row["outcome"] not in OUTCOMES:
            raise ValueError("unknown provider or outcome")
        key = tuple(row.get(field, "") if field == "shape" else row[field] for field in KEY)
        if provider in pairs[key]:
            raise ValueError(f"duplicate attempt: {key}, {provider}")
        pairs[key][provider] = row
    if not pairs:
        raise ValueError("no attempts")
    providers = PROTOTYPE if any("prototype" in pair for pair in pairs.values()) \
        else BASELINES if any("stable" in pair or "candidate" in pair for pair in pairs.values()) else LEGACY
    for key, pair in pairs.items():
        if pair.keys() != set(providers):
            raise ValueError(f"missing paired attempt: {key}")
        groups[key[:-2]].append(pair)
    for key, attempts in sorted(groups.items()):
        results = {}
        for provider in providers:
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
            if providers != LEGACY:
                results[provider]["top5"] = optional_sum(rows, "top5")
                results[provider]["incorrect_suggestions"] = optional_sum(rows, "incorrect_suggestions")
                results[provider]["task_ms"] = optional_percentiles(rows, "task_ms")
                for field in ("complete_list_ms", "filter_ms", "metadata_init_ms", "cpu_ms", "peak_heap_bytes",
                              "allocated_bytes", "jdbc_requests", "jdbc_bytes", "cache_hit_ratio", "ui_blocked_ms"):
                    results[provider][field] = optional_percentiles(rows, field)
        group = {field: value for field, value in zip(KEY, key) if field != "shape" or value} | results
        if providers != LEGACY:
            comparisons = [("candidate", "native"), ("candidate", "stable")]
            if providers == PROTOTYPE:
                comparisons.append(("prototype", "candidate"))
            for target, baseline in comparisons:
                paired, relative = deltas(attempts, target, baseline)
                prefix = f"{target}_minus_{baseline}"
                group[prefix] = {
                    "both_useful": len(paired),
                    "paired_ms": percentiles(paired),
                    "paired_percent": percentiles(relative),
                    "useful_coverage_delta_pp": 100 * (
                        results[target]["outcomes"]["useful"] - results[baseline]["outcomes"]["useful"]
                    ) / len(attempts),
                    "keystrokes_saved_delta": results[target]["keystrokes_saved"] - results[baseline]["keystrokes_saved"],
                }
        else:
            paired, _ = deltas(attempts, "ghost", "native")
            group |= {"both_useful": len(paired), "paired_ghost_minus_native_ms": percentiles(paired)}
        yield group


def deltas(attempts, target, baseline):
    paired, relative = [], []
    for attempt in attempts:
        a, b = attempt[target], attempt[baseline]
        if a["outcome"] == b["outcome"] == "useful":
            current, base = latency(a), latency(b)
            paired.append(current - base)
            if base > 0:
                relative.append(100 * (current - base) / base)
    return sorted(paired), sorted(relative)


def optional_sum(rows, field):
    values = [row.get(field) for row in rows]
    return sum(values) if all(value is not None for value in values) else None


def optional_percentiles(rows, field):
    values = sorted(row[field] for row in rows if row.get(field) is not None)
    return {"samples": len(values), **percentiles(values)}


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
