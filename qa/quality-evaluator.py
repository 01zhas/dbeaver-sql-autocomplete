#!/usr/bin/env python3
"""Score a paired SQL replay. The corpus and release artifacts stay with the reviewer."""

import argparse
import base64
from collections import Counter, defaultdict
import hashlib
import json
import math
from pathlib import Path
import random
import re


POLICY = json.loads(Path(__file__).with_name("release-manifest.json").read_text())
VERSIONS = ("1.6.3", "preview", "candidate")
SPLITS = ("training", "validation", "holdout")
METRICS = POLICY["quality"]["metricNames"] + POLICY["quality"]["candidateMetrics"]
LEARNING = POLICY["quality"]["learningExecutions"]
RECALL_CONTEXTS = {
    "learnedAliasRecall": "learned-alias",
    "historicalReplayCoverage": "history-replay",
    "templateRecall": "normalized-template",
    "coldStartFunctionRecall": "cold-start-function",
}


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read_rows(path):
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line]


def split_groups(cases):
    grouped = defaultdict(list)
    identifiers = set()
    for case in cases:
        key = case["id"]
        if not all(isinstance(case[field], str) and case[field] for field in ("id", "family", "context")) \
                or type(case["time"]) is not int or not isinstance(case["expected"], str) \
                or not isinstance(case["allowed"], list) or not all(isinstance(value, str) for value in case["allowed"]):
            raise ValueError(f"Malformed typing case {key}")
        if case["expected"] and case["expected"] not in case["allowed"]:
            raise ValueError(f"Expected continuation must be independently allowed for {key}")
        if key in identifiers:
            raise ValueError(f"Duplicate typing case {key}")
        identifiers.add(key)
        grouped[case["family"]].append(case)
    groups = sorted(grouped.values(), key=lambda rows: (min(case["time"] for case in rows), rows[0]["family"]))
    train, validation = (len(groups) * cut // 100 for cut in (70, 85))
    parts = [groups[:train], groups[train:validation], groups[validation:]]
    result = {
        name: sorted((case for rows in cluster for case in rows), key=lambda case: (case["time"], case["id"]))
        for name, cluster in zip(SPLITS, parts)
    }
    for original, later in zip(SPLITS, SPLITS[1:]):
        if not result[original] or not result[later]:
            raise ValueError("Every split needs independent SQL families")
        if result[original][-1]["time"] >= result[later][0]["time"]:
            raise ValueError(f"Overlapping timestamps across {original}/{later} would leak future data")
    return result


def read_trace(path, expected_header, case_ids):
    header, *rows = read_rows(path)
    for key, expected in expected_header.items():
        if header.get(key) != expected:
            raise ValueError(f"{path.name}: mismatched {key}")
    expected = {(case, count) for case in case_ids for count in LEARNING}
    observations = {}
    for row in rows:
        key = row["id"], row["executions"]
        if key in observations or key not in expected:
            raise ValueError(f"{path.name}: unexpected or duplicate replay observation {key}")
        if not isinstance(row["suggestion"], str):
            raise ValueError(f"{path.name}: suggestion must be a string for {key}")
        for field in ("ranked", "frames", "signature"):
            if field in row and (not isinstance(row[field], list) or not all(isinstance(value, str) for value in row[field])):
                raise ValueError(f"{path.name}: {field} must be a list of strings")
        if isinstance(case_ids, dict) and "observedThrough" in row and row["observedThrough"] >= case_ids[key[0]]:
            raise ValueError(f"{path.name}: training data reaches or follows case {key}")
        observations[key] = row
    if expected != observations.keys():
        raise ValueError(f"{path.name}: missing {len(expected - observations.keys())} observations")
    return observations


def terms(case, actual):
    expected = case["expected"]
    ghost = actual["suggestion"]
    eligible = bool(expected)
    offered = bool(ghost)
    correct = offered and eligible and expected.startswith(ghost)
    permitted = not offered or any(value.startswith(ghost) for value in case["allowed"])
    keys = len(expected)
    # Offline cost model. Wrong suggestions are ignored and correct suggestions cost one Tab.
    saved = max(len(ghost) - 1, 0) if correct else 0
    result = {
        "top1Accuracy": (correct, eligible),
        "coverage": (offered and eligible, eligible),
        "precision": (correct, offered),
        "usefulCoverage": (correct, eligible),
        "keystrokeSavings": (saved, keys),
        "invalidSuggestionRate": (offered and not permitted, offered),
    }
    for metric, context in RECALL_CONTEXTS.items():
        if context == case["context"] and (metric != "coldStartFunctionRecall" or actual["executions"] == 0):
            result[metric] = correct, eligible
    if eligible and "ranked" in actual:
        rank = next((index for index, value in enumerate(actual["ranked"], 1)
                     if value and expected.startswith(value)), None)
        result["mrr"] = (1 / rank if rank else 0), 1
    if "nextToken" in case and "nextToken" in actual:
        result["nextTokenAccuracy"] = actual["nextToken"] == case["nextToken"], 1
    if "nextToken" in case and "acceptedNextToken" in actual:
        result["nextTokenAcceptanceAccuracy"] = actual["acceptedNextToken"] == case["nextToken"], 1
    if "signature" in case and "signature" in actual:
        result["functionSignatureAccuracy"] = actual["signature"] == case["signature"], 1
    if "frames" in actual and len(actual["frames"]) > 1:
        frames = actual["frames"]
        # Same-revision renders. Text changes caused by a new keypress are separate cases.
        result["flickerRate"] = sum(a != b for a, b in zip(frames, frames[1:])), len(frames) - 1
    return result


def aggregate(rows):
    successes, totals = Counter(), Counter()
    for row in rows:
        for metric, (numerator, denominator) in row.items():
            successes[metric] += numerator
            totals[metric] += denominator
    return {metric: (successes[metric], totals[metric]) for metric in METRICS}


def values(totals):
    return {metric: numerator / denominator if denominator else None
            for metric, (numerator, denominator) in totals.items()}


def intervals(pairs, resamples=2000):
    rng = random.Random(2602)
    supported = {
        metric for metric in METRICS
        if all(sum(pair[version].get(metric, (0, 0))[1] > 0 for pair in pairs) >= 2 for version in (0, 1))
    }
    results = {metric: [] for metric in METRICS}
    for _ in range(resamples):
        chosen = rng.choices(pairs, k=len(pairs))
        before = values(aggregate(pair[0] for pair in chosen))
        after = values(aggregate(pair[1] for pair in chosen))
        for metric in supported:
            if before[metric] is not None and after[metric] is not None:
                results[metric].append(after[metric] - before[metric])
    result = {}
    for metric, deltas in results.items():
        if not deltas or len(pairs) < 2:
            result[metric] = None
            continue
        deltas.sort()
        total = len(deltas)
        result[metric] = [deltas[math.floor((total - 1) * .025)], deltas[math.ceil((total - 1) * .975)]]
    return result


def summarize(cases, traces, executions, resamples):
    grouped = {version: defaultdict(list) for version in VERSIONS}
    contexts = {version: defaultdict(list) for version in VERSIONS}
    for case in cases:
        for version in VERSIONS:
            pair = terms(case, traces[version][case["id"], executions])
            grouped[version][case["family"]].append(pair)
            contexts[version][case["context"]].append(pair)
    totals = {version: {family: aggregate(rows) for family, rows in families.items()}
              for version, families in grouped.items()}
    return {
        "cases": len(cases),
        "families": len(totals["candidate"]),
        "metrics": {version: values(aggregate(families.values())) for version, families in totals.items()},
        "byContext": {version: {context: values(aggregate(rows)) for context, rows in groups.items()}
                      for version, groups in contexts.items()},
        "pairedDifference95": {
            baseline: intervals([(totals[baseline][family], result)
                                 for family, result in totals["candidate"].items()], resamples)
            for baseline in VERSIONS[:-1]
        },
    }


def public_trace(log):
    cases = []
    traces = {version: {} for version in VERSIONS}
    context_names = {"opening": "statement-keyword", "learnedAlias": "learned-alias",
                     "historicalReplay": "history-replay", "coldFunction": "cold-start-function"}
    for line in log.read_text(encoding="utf-8").splitlines():
        tag, *fields = line.split("\t")
        if tag == "CASE":
            identifier, family, context, expected = fields
            expected = base64.b64decode(expected, validate=True).decode()
            cases.append({
                "id": identifier, "family": family, "time": int(family),
                "context": context_names.get(context, context), "expected": expected,
                "allowed": [expected] if expected else [],
            })
        elif tag == "TRACE":
            version, identifier, count, suggestion = fields
            key = identifier, int(count)
            if key in traces[version]:
                raise ValueError(f"Duplicate public replay observation {version}: {key}")
            traces[version][key] = {"suggestion": base64.b64decode(suggestion, validate=True).decode(),
                                   "executions": int(count)}
    return cases, traces


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--corpus", type=Path, help="Independent corpus JSONL")
    source.add_argument("--public-trace", type=Path, help="Log from SQL_GHOST_REPLAY_TRACE=1 ./test.sh public-quality")
    parser.add_argument("--traces", type=Path, help="Directory with baseline and candidate replay traces")
    parser.add_argument("--baseline-jar", type=Path)
    parser.add_argument("--preview-zip", type=Path)
    parser.add_argument("--candidate-zip", type=Path)
    parser.add_argument("--candidate-commit")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.public_trace:
            if args.traces:
                raise ValueError("Public replay already includes predictions")
            cases, traces = public_trace(args.public_trace)
            checksum = hashlib.sha256(json.dumps(cases, sort_keys=True, ensure_ascii=False).encode()).hexdigest()
        else:
            cases = read_rows(args.corpus)
            checksum = sha256(args.corpus)
        if len(cases) < POLICY["quality"]["minTypingCases"]:
            raise ValueError("Corpus has fewer than the mandatory minimum typing cases")
        parts = split_groups(cases)
        result = {
            "schemaVersion": 1,
            "status": "BLOCKED",
            "reason": "Independent reviewer must verify sealing, chronological history and artifact execution",
            "corpusSha256": checksum,
            "typingCases": len(cases),
            "split": POLICY["quality"]["split"],
            "confidenceMethod": POLICY["quality"]["confidenceMethod"],
            "notes": "Offline replay. A missing observable metric is null. This report does not attest holdout provenance.",
        }
        if args.traces is None and not args.public_trace:
            result["plan"] = {split: [case["id"] for case in rows] for split, rows in parts.items()}
        else:
            paths = args.baseline_jar, args.preview_zip, args.candidate_zip
            if None in paths or not re.fullmatch(r"[0-9a-f]{40}", args.candidate_commit or ""):
                raise ValueError("Scoring requires the actual three artifacts and full candidate commit")
            hashes = dict(zip(VERSIONS, map(sha256, paths)))
            if hashes["1.6.3"] != POLICY["qualityBaseline"]["jarSha256"]:
                raise ValueError("Baseline JAR is not the pinned 1.6.3 artifact")
            if hashes["preview"] != POLICY["previewBaseline"]["artifactSha256"]:
                raise ValueError("Preview ZIP is not the pinned artifact")
            case_ids = {case["id"]: case["time"] for name in SPLITS[1:] for case in parts[name]}
            if args.public_trace:
                expected = {(key, count) for key in case_ids for count in LEARNING}
                if any(rows.keys() != expected for rows in traces.values()):
                    raise ValueError("Public trace must contain every evaluation case and budget for each version")
            else:
                traces = {
                    version: read_trace(args.traces / f"{version}.jsonl", {
                        "corpusSha256": checksum, "artifactSha256": hashes[version], "version": version,
                        **({"commit": args.candidate_commit} if version == "candidate" else {}),
                    }, case_ids) for version in VERSIONS
                }
            result.update(commit=args.candidate_commit, artifactSha256=hashes["candidate"], artifacts=hashes)
            labels = ("validation", "open-test") if args.public_trace else SPLITS[1:]
            result["evaluation"] = {
                label: {str(count): summarize(parts[split], traces, count, 2000) for count in LEARNING}
                for label, split in zip(labels, SPLITS[1:])
            }
            if args.public_trace:
                result["reason"] = "Public synthetic corpus. Independent holdout is unavailable."
        args.output.write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    except (KeyError, TypeError, ValueError, OSError) as failure:
        parser.exit(2, f"Quality evidence invalid: {failure}\n")


if __name__ == "__main__":
    main()
