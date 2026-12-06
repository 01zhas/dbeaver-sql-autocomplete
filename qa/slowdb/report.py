"""Summarizes qa/slowdb/bench.sh runs (#27, #85, #87) into one Markdown report and a JSON summary.

    python3 -I report.py <bench-dir> [<bench-dir> ...] > report.md     (writes summary.jsonl next to the first dir)

Per catalog, profile and arm:
  - useful: attempts whose list contained the expected candidate before the attempt timeout (every attempt counts;
    empty lists, irrelevant lists and timeouts are failures, never dropped from the denominator);
<<<<<<< HEAD
  - first useful paint (repetition 0, cold in-memory caches after a restart) and warm P50/P95/P99 over useful attempts;
    P99 only from 100 samples, otherwise "-";
=======
  - first useful paint (repetition 0, cold in-memory caches after a restart; pooled over repeated passes of a profile)
    and warm P50/P95/P99 over useful attempts, each with its sample count; P95 only from 20 samples and P99 only from
    100, otherwise "-" (small samples give no tail estimate);
>>>>>>> work
  - selection to insertion: Return on the expected row until the document changed (a saved name includes its live
    check), and whether the inserted text is the expected identifier;
  - metadata requests and response bytes per attempt from the arm's own proxy port, and the cache-hit share: warm
    attempts that needed no metadata request at all;
  - process RSS, used heap, CPU seconds and index size after the profile;
  - responsiveness under slow metadata: key-to-document latency while typing, right after the list request, and
    lists that appeared after Escape (late popups).
Paired differences (same case and repetition) are reported for prototype - candidate and candidate - native.
"""
import json
import math
import pathlib
import statistics
import sys
from collections import defaultdict

ARMS = ["native", "stable", "candidate", "prototype"]
PROFILES = ["local", "remote", "moderate", "slow", "heavy", "critical", "flaky", "unavailable"]


def pct(values, q):
    if not values:
        return None
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, max(0, math.ceil(q / 100 * len(ordered)) - 1))]


def fmt(value, digits=0):
    return "-" if value is None else f"{value:.{digits}f}"


def load(path):
    return [json.loads(line) for line in path.read_text().splitlines() if line.strip()] if path.exists() else []


def attempt_windows(rows):
    """Per arm, each attempt's wall-clock window: from the end of the previous attempt (so the typing of this case and
    its automatic lookups count) to the end of this one."""
    by_arm = defaultdict(list)
    for row in rows:
        if row.get("input_wall_ms"):
            by_arm[row["provider"]].append(row)
    for arm_rows in by_arm.values():
        arm_rows.sort(key=lambda r: r["input_wall_ms"])
        previous_end = None
        for row in arm_rows:
            ends = [v for v in (row["useful_paint_ns"], row.get("inserted_ns", 0), row["shown_ns"]) if v]
            duration = (max(ends) - row["input_ns"]) / 1e9 if ends else 8.0
            start = row["input_wall_ms"] / 1000
            row["_window"] = (previous_end if previous_end and previous_end < start else start - 6.0, start + duration + 0.3)
            previous_end = start + duration + 0.3


def attach_requests(rows, proxy):
    by_label = defaultdict(list)
    for request in proxy:
        by_label[request["label"]].append(request)
    for requests in by_label.values():
        requests.sort(key=lambda r: r["ts"])
    for row in rows:
        window = row.get("_window")
        if not window:
            continue
        hits = [r for r in by_label.get(row["provider"], []) if window[0] < r["ts"] <= window[1]]
        meta = [r for r in hits if r["metadata"]]
        row["meta_requests"] = len(meta)
        row["meta_bytes"] = sum(r["response_bytes"] for r in meta)
        row["all_requests"] = len(hits)


def main():
    dirs = [pathlib.Path(arg) for arg in sys.argv[1:]]
    rows, responsive, resources, proxy = [], [], [], []
    for d in dirs:
        rows += load(d / "latency.jsonl")
        responsive += load(d / "responsive.jsonl")
        resources += load(d / "resources.jsonl")
        proxy += load(d / "metaproxy.jsonl")
    attempt_windows(rows)
    attach_requests(rows, proxy)
    groups = defaultdict(list)
    for row in rows:
        groups[(row["catalog"], row.get("profile", "local"), row["provider"])].append(row)
    summary = []
<<<<<<< HEAD
    out = ["| Catalog | Profile | Arm | Useful | First useful ms | Warm P50 | Warm P95 | Warm P99 | Insert P50 | Insert P95 | "
           "Inserted right | Saved rows | Meta req/attempt | Meta KB/attempt | Warm hits |",
           "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
=======
    out = ["| Catalog | Profile | Arm | Useful | First n | First P50 ms | First P95 ms | Warm n | Warm P50 | Warm P95 | Warm P99 | "
           "Insert P50 | Inserted right | Saved rows | Meta req/attempt | Meta KB/attempt | Warm hits |",
           "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
>>>>>>> work
    for (catalog, profile, arm) in sorted(groups, key=lambda k: (k[0], PROFILES.index(k[1]) if k[1] in PROFILES else 99, ARMS.index(k[2]))):
        g = groups[(catalog, profile, arm)]
        useful = [r for r in g if r["outcome"] == "useful"]
        first = [(r["useful_paint_ns"] - r["input_ns"]) / 1e6 for r in useful if r["repeat"] == 0]
        warm = [(r["useful_paint_ns"] - r["input_ns"]) / 1e6 for r in useful if r["repeat"] > 0]
        inserts = [(r["inserted_ns"] - r["accept_ns"]) / 1e6 for r in g if r.get("inserted_ns")]
        accepted = [r for r in g if r.get("accept_ns")]
        right = sum(1 for r in accepted if r.get("inserted_correct"))
        warm_rows = [r for r in g if r["repeat"] > 0 and "meta_requests" in r]
        meta = [r["meta_requests"] for r in g if "meta_requests" in r]
        kb = [r["meta_bytes"] / 1024 for r in g if "meta_bytes" in r]
        hits = sum(1 for r in warm_rows if r["meta_requests"] == 0)
        item = {"catalog": catalog, "profile": profile, "arm": arm, "attempts": len(g), "useful": len(useful),
<<<<<<< HEAD
                "first_p50_ms": pct(first, 50), "warm_n": len(warm), "warm_p50_ms": pct(warm, 50), "warm_p95_ms": pct(warm, 95),
=======
                "first_n": len(first), "first_p50_ms": pct(first, 50), "first_p95_ms": pct(first, 95) if len(first) >= 20 else None,
                "warm_n": len(warm), "warm_p50_ms": pct(warm, 50), "warm_p95_ms": pct(warm, 95) if len(warm) >= 20 else None,
>>>>>>> work
                "warm_p99_ms": pct(warm, 99) if len(warm) >= 100 else None, "insert_p50_ms": pct(inserts, 50),
                "insert_p95_ms": pct(inserts, 95), "inserted_right": right, "accepted": len(accepted),
                "saved_rows": sum(1 for r in g if r.get("saved_row")),
                "meta_requests_per_attempt": statistics.mean(meta) if meta else None,
                "meta_kb_per_attempt": statistics.mean(kb) if kb else None,
                "warm_hit_share": hits / len(warm_rows) if warm_rows else None,
                "outcomes": {o: sum(1 for r in g if r["outcome"] == o) for o in sorted({r["outcome"] for r in g})}}
        summary.append(item)
<<<<<<< HEAD
        out.append(f"| {catalog} | {profile} | {arm} | {len(useful)}/{len(g)} | {fmt(item['first_p50_ms'])} | "
                   f"{fmt(item['warm_p50_ms'])} | {fmt(item['warm_p95_ms'])} | {fmt(item['warm_p99_ms'])} | "
                   f"{fmt(item['insert_p50_ms'])} | {fmt(item['insert_p95_ms'])} | {right}/{len(accepted)} | {item['saved_rows']} | "
=======
        out.append(f"| {catalog} | {profile} | {arm} | {len(useful)}/{len(g)} | {len(first)} | {fmt(item['first_p50_ms'])} | "
                   f"{fmt(item['first_p95_ms'])} | {len(warm)} | {fmt(item['warm_p50_ms'])} | {fmt(item['warm_p95_ms'])} | "
                   f"{fmt(item['warm_p99_ms'])} | {fmt(item['insert_p50_ms'])} | {right}/{len(accepted)} | {item['saved_rows']} | "
>>>>>>> work
                   f"{fmt(item['meta_requests_per_attempt'], 1)} | {fmt(item['meta_kb_per_attempt'], 1)} | "
                   f"{'-' if item['warm_hit_share'] is None else f'{hits}/{len(warm_rows)}'} |")
    out.append("")
    # Paired differences over the same case and repetition, useful in both arms.
    out.append("| Catalog | Profile | Pair | n | Δ P50 ms | Δ P95 ms |")
    out.append("|---|---|---|---|---|---|")
<<<<<<< HEAD
    keyed = {(r["catalog"], r.get("profile", "local"), r["provider"], r["case"], r["repeat"]): r for r in rows}
=======
    keyed = {(r["catalog"], r.get("profile", "local"), r["provider"], r["case"], (r.get("phase", "steady"), r["repeat"])): r for r in rows}
>>>>>>> work
    for catalog, profile in sorted({(r["catalog"], r.get("profile", "local")) for r in rows},
                                   key=lambda k: (k[0], PROFILES.index(k[1]) if k[1] in PROFILES else 99)):
        for a, b in (("prototype", "candidate"), ("candidate", "native"), ("candidate", "stable")):
            diffs = []
            for (c, p, arm, case, rep), r in keyed.items():
                if (c, p, arm) != (catalog, profile, a) or r["outcome"] != "useful":
                    continue
                other = keyed.get((c, p, b, case, rep))
                if other and other["outcome"] == "useful":
                    diffs.append((r["useful_paint_ns"] - r["input_ns"] - other["useful_paint_ns"] + other["input_ns"]) / 1e6)
            if diffs:
<<<<<<< HEAD
                out.append(f"| {catalog} | {profile} | {a} − {b} | {len(diffs)} | {fmt(pct(diffs, 50), 1)} | {fmt(pct(diffs, 95), 1)} |")
=======
                out.append(f"| {catalog} | {profile} | {a} − {b} | {len(diffs)} | {fmt(pct(diffs, 50), 1)} | "
                           f"{fmt(pct(diffs, 95) if len(diffs) >= 20 else None, 1)} |")
>>>>>>> work
                summary.append({"catalog": catalog, "profile": profile, "pair": f"{a}-{b}", "n": len(diffs),
                                "delta_p50_ms": pct(diffs, 50), "delta_p95_ms": pct(diffs, 95)})
    if responsive:
        out += ["", "| Profile | Arm | Statement | Keys lost | Key P50 ms | Key P95 ms | Key max ms | Key after request ms | Escape closed ms | Late popup |",
                "|---|---|---|---|---|---|---|---|---|---|"]
<<<<<<< HEAD
        for r in sorted(responsive, key=lambda r: (PROFILES.index(r["profile"]) if r["profile"] in PROFILES else 99, ARMS.index(r["provider"]))):
            out.append(f"| {r['profile']} | {r['provider']} | `{r['sql'][:28]}…` | {r['lost']}/{r['keys']} | {fmt(r['key_p50_ms'])} | "
                       f"{fmt(r['key_p95_ms'])} | {fmt(r['key_max_ms'])} | {fmt(r['key_after_request_ms'])} | "
=======
        # "list" in the key-after-request column: the explicit SQL Ghost list was already shown and took the key into its filter.
        for r in sorted(responsive, key=lambda r: (PROFILES.index(r["profile"]) if r["profile"] in PROFILES else 99, ARMS.index(r["provider"]))):
            out.append(f"| {r['profile']} | {r['provider']} | `{r['sql'][:28]}…` | {r['lost']}/{r['keys']} | {fmt(r['key_p50_ms'])} | "
                       f"{fmt(r['key_p95_ms'])} | {fmt(r['key_max_ms'])} | {'list' if r.get('key_after_request_target') == 'list_filter' else fmt(r['key_after_request_ms'])} | "
>>>>>>> work
                       f"{fmt(r['escape_closed_ms'])} | {'yes' if r['late_popup'] else 'no'} |")
            summary.append({"responsive": r})
    if resources:
        out += ["", "| Catalog | Profile | Arm | RSS MB | Heap used MB | CPU s (cumulative) | Index KB |", "|---|---|---|---|---|---|---|"]
        for r in resources:
            out.append(f"| {r['catalog']} | {r['profile']} | {r['arm']} | {r['rss_kb'] / 1024:.0f} | {r['heap_used_kb'] / 1024:.0f} | "
                       f"{r['cpu_s']} | {r['index_kb']} |")
            summary.append({"resources": r})
    print("\n".join(out))
    with open(dirs[0] / "summary.jsonl", "w") as handle:
        for item in summary:
            handle.write(json.dumps(item) + "\n")


if __name__ == "__main__":
    main()
