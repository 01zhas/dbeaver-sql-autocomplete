#!/usr/bin/env python3
"""Assess evidence for one Git commit and one installed p2 artifact."""
import argparse
from collections import Counter
from hashlib import sha256 as sha256_digest
from io import BytesIO
import json
import math
from pathlib import Path
import re
import subprocess
import sys
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[1]
STATUSES = {"PASS", "FAIL", "BLOCKED", "SKIPPED", "NOT_APPLICABLE", "INFRASTRUCTURE_ERROR"}
REPORT_FILES = {
    "compatibility": "compatibility-matrix.json", "quality": "quality-report.json",
    "performance": "performance-report.json", "memory": "memory-report.json",
    "mutation": "mutation-report.json", "migration": "migration-report.json",
    "userAcceptance": "user-acceptance.json", "holdout": "holdout-report.json",
    "soak": "soak-report.json", "defects": "defects-report.json",
}
CONTRACT_CATALOGS = {
    "qa/contracts-160.md": {"CT": 160},
    "qa/contracts-automation-database-knowledge.md": {"AUTO": 20, "KEY": 15, "DBK": 25},
}


def load_json(path):
    def invalid_constant(value):
        raise ValueError(f"Invalid JSON constant: {value}")

    def unique(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError(f"Duplicate JSON key: {key}")
            result[key] = value
        return result

    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique, parse_constant=invalid_constant)


def mapping(value, name):
    if not isinstance(value, dict):
        raise ValueError(f"{name} must be an object")
    return value


def sha256(path):
    digest = sha256_digest()
    with path.open("rb") as data:
        for chunk in iter(lambda: data.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def bundle_version(path):
    with ZipFile(path) as site:
        matches = [name for name in site.namelist()
                   if re.fullmatch(r"plugins/dev\.sqlghost\.dbeaver_[^/]+\.jar", name)]
        if len(matches) != 1:
            raise ValueError("Artifact must contain one SQL Ghost Text bundle")
        with ZipFile(BytesIO(site.read(matches[0]))) as plugin:
            manifest = plugin.read("META-INF/MANIFEST.MF").decode("utf-8")
        headers = dict(line.split(": ", 1) for line in manifest.splitlines() if ": " in line)
        if headers.get("Bundle-SymbolicName", "").split(";")[0] != "dev.sqlghost.dbeaver":
            raise ValueError("Unexpected plugin bundle ID")
        version = headers.get("Bundle-Version")
        if not version:
            raise ValueError("Missing Bundle-Version")
        return version


def status(row, label):
    if row is None:
        return "BLOCKED"
    row = mapping(row, label)
    value = row.get("status")
    if value not in STATUSES:
        raise ValueError(f"{label}: invalid or missing status")
    if value == "PASS" and (not isinstance(row.get("source"), str) or not row["source"].strip()):
        raise ValueError(f"{label}: PASS requires a source reference")
    return value


def number(row, field):
    value = row.get(field)
    return (value if isinstance(value, (float, int)) and not isinstance(value, bool)
            and math.isfinite(value) and value >= 0 else None)


class Gate:
    def __init__(self, manifest, trace, evidence):
        self.manifest = manifest
        self.evidence = evidence
        self.trace = {row["requirementId"]: row for row in trace}
        if len(self.trace) != len(trace) or set(manifest["requiredRequirementIds"]) != {
            key for key, row in self.trace.items() if row["required"]
        }:
            raise ValueError("Traceability and required requirement list differ")
        self.tests = mapping(evidence.get("tests", {}), "tests")
        self.suites = mapping(evidence.get("suites", {}), "suites")
        self.reports = mapping(evidence.get("reports", {}), "reports")
        self.blockers = []
        self.coverage = []

    def check(self, condition, problem):
        if not condition:
            self.blockers.append(problem)
        return condition

    def passed(self, row, key):
        state = status(row, key)
        exclusion = self.manifest["allowedExclusions"].get(key)
        return state == "PASS" or (state == "NOT_APPLICABLE" and exclusion is not None
                                    and row.get("exclusion") == exclusion)

    def require(self, rows, key, group):
        row = rows.get(key)
        label = f"{group}.{key}"
        if not self.passed(row, label):
            state = status(row, label)
            self.blockers.append(f"{key}: {group} {state} — {(row or {}).get('detail', 'missing evidence')}")
            return False
        return True

    def report(self, key):
        row = self.reports.get(key)
        if self.require(self.reports, key, "report"):
            return row
        return None

    def limits(self, row, limits, mode, section):
        for field, bound in limits.items():
            value = number(row, field)
            actual = f"{value:g}" if value is not None else "missing"
            meets = value is not None and (value <= bound if mode == "max" else value >= bound)
            self.check(meets, f"{section}.{field}: {actual}, required {mode} {bound}")

    def requirements(self):
        for key in self.manifest["requiredRequirementIds"]:
            req = self.trace[key]
            ids = req["testIds"]
            if not ids or len(set(ids)) != len(ids):
                raise ValueError(f"{key}: invalid test mapping")
            states = {tid: status(self.tests.get(tid), tid) for tid in ids}
            passed = all(self.passed(self.tests.get(tid), f"test.{tid}") for tid in ids)
            unresolved = []
            for tid, state in states.items():
                row = self.tests.get(tid)
                if not self.passed(row, f"test.{tid}"):
                    detail = (row or {}).get("detail")
                    unresolved.append(f"{tid}={state}" + (f" ({detail})" if detail else ""))
            state = "PASS" if passed else "FAIL" if "FAIL" in states.values() else "BLOCKED"
            if not passed:
                self.blockers.append(f"{key}: {', '.join(unresolved)}")
            self.coverage.append({**req, "status": state, "tests": states})
        self.contracts()
        for key in self.manifest["requiredSuites"]:
            self.require(self.suites, key, "suite")
        for key in self.manifest["requiredManualScenarios"]:
            self.require(self.tests, key, "manual")
        invariants = mapping(self.evidence.get("invariants", {}), "invariants")
        for key in self.manifest["invariants"]:
            self.require(invariants, key, "invariant")

    def contracts(self):
        policy = mapping(self.manifest.get("contractCatalogs", {}), "contractCatalogs")
        original_valid = False
        for path, groups in CONTRACT_CATALOGS.items():
            expected = [f"{prefix}-{i:03}" for prefix, size in groups.items() for i in range(1, size + 1)]
            book = ROOT / path
            config = mapping(policy.get(path, {}), path)
            present = book.is_file()
            rows = re.findall(r"^\| ((?:CT|AUTO|KEY|DBK)-\d{3}) \| .*? \| (.*?) \|$", book.read_text(encoding="utf-8"), re.M) if present else []
            valid = self.check(present and config.get("requiredIds") == expected
                               and config.get("sha256") == sha256(book)
                               and [key for key, _ in rows] == expected
                               and all(self.trace.get(key, {}).get("required") is True
                                       and self.trace[key].get("testIds") == tests.split(", ") for key, tests in rows),
                               f"{path}: missing or mismatched authoritative contracts or test mappings")
            if "CT" in groups:
                original_valid = valid
        original = [row for row in self.coverage if row["requirementId"].startswith("CT-")]
        if not original_valid or len(original) != 160 or any(row["status"] != "PASS" for row in original):
            self.blockers.append("SOURCE-160: original contracts lack complete passing evidence")
            for row in self.coverage:
                if row["requirementId"] == "SOURCE-160" and row["status"] == "PASS":
                    row["status"] = "BLOCKED"

    def compatibility(self):
        row = self.report("compatibility")
        if row is None:
            return
        spec = self.manifest["compatibility"]
        cells = mapping(row.get("cells", {}), "compatibility.cells")
        for platform in spec["platforms"]:
            for database in spec["databases"]:
                key = f"{platform}/{database}"
                if not self.require(cells, key, "compatibility"):
                    continue
                cell = cells[key]
                self.check(cell.get("dbeaver") == spec["dbeaver"] and cell.get("java") == spec["java"]
                           and bool(cell.get("databaseVersion")) and bool(cell.get("driverVersion")),
                           f"{key}: incorrect or missing version details")
                checks = mapping(cell.get("checks", {}), f"{key}.checks")
                for check in spec["platformChecks"] + (spec["windowsExtra"] if platform == "windows-11" else []):
                    self.require(checks, check, f"compatibility.{key}")

    def performance(self):
        row = self.report("performance")
        if row is None:
            return
        spec = self.manifest["performance"]
        self.limits(row, {key: value for key, value in spec.items() if key.endswith("Ms")}, "max", "performance")
        self.limits(row, {key: value for key, value in spec.items() if key.endswith("Min")}, "min", "performance")
        for key in ("engineUsefulSuggestions", "ghostUsefulSuggestions", "readyPopups"):
            self.limits(row, {key: 1}, "min", "performance")
        self.check(row.get("swtMeasured") is True and row.get("responsiveWithJdbcDelay") is True,
                   "performance: missing real SWT measurements or slow JDBC responsiveness")

    def memory(self):
        row = self.report("memory")
        if row is None:
            return
        self.check(self.manifest["memory"]["baselineValidated"], "memory: baseline thresholds await review")
        profiles = mapping(row.get("profiles", {}), "memory.profiles")
        for key, spec in self.manifest["memory"]["profiles"].items():
            if not self.require(profiles, key, "memory"):
                continue
            profile = profiles[key]
            self.limits(profile, {k: spec[k] for k in ("observations", "objects", "editors")}, "min", f"memory.{key}")
            self.limits(profile, {"retainedMiB": spec["retainedMiBMax"]}, "max", f"memory.{key}")
            for field in ("allocationBytesPerPrediction", "activeThreads", "pendingTasks", "cacheSize",
                          "historyIndexSize", "gcPauseP95Ms", "schemaGraphSize", "capabilityRegistrySize"):
                self.check(number(profile, field) is not None, f"memory.{key}: missing {field}")
            for field in ("noOom", "noLeaks", "boundedQueue", "boundedCache", "closedEditorsReleased", "stableRetainedHeap"):
                self.check(profile.get(field) is True, f"memory.{key}: {field} not established")

    def quality(self):
        row = self.report("quality")
        if row is None:
            return
        spec = self.manifest["quality"]
        self.check(row.get("baselineJarSha256") == self.manifest["qualityBaseline"]["jarSha256"],
                   "quality: wrong baseline artifact")
        self.check(row.get("previewArtifactSha256") == self.manifest["previewBaseline"]["artifactSha256"],
                   "quality: wrong preview artifact")
        self.limits(row, {"typingCases": spec["minTypingCases"]}, "min", "quality")
        self.check(row.get("split") == spec["split"] and row.get("chronological") is True and
                   row.get("futureLeakage") is False and row.get("queryFamiliesGrouped") is True
                   and isinstance(row.get("corpusSha256"), str) and re.fullmatch(r"[a-f0-9]{64}", row["corpusSha256"]),
                   "quality: missing corpus checksum or chronological grouped 70/15/15 no-leak replay")
        self.check(row.get("matchedCoverage") is True, "quality: precision requires matched coverage")
        self.limits(row, {"invalidMandatory": spec["invalidMandatoryMax"]}, "max", "quality")
        self.limits(row, {"mandatoryPositivePassRate": spec["positivePassRateMin"]}, "min", "quality")
        baseline = mapping(row.get("baseline", {}), "quality.baseline")
        candidate = mapping(row.get("candidate", {}), "quality.candidate")
        metrics = {key: (number(baseline, key), number(candidate, key)) for key in spec["metricNames"]}
        for key, (before, after) in metrics.items():
            self.check(before is not None and after is not None and before <= 1 and after <= 1,
                       f"quality: missing or invalid {key}")
        for key in spec["nonRegression"]:
            before, after = metrics[key]
            self.check(before is not None and after is not None and after >= before, f"quality: {key} below baseline")
        for key in spec["coverageContexts"]:
            baseline_cov = number(mapping(baseline.get("coverageByContext", {}), "baseline.coverageByContext"), key)
            current_cov = number(mapping(candidate.get("coverageByContext", {}), "candidate.coverageByContext"), key)
            minimum = 1 if key in spec["mandatoryPositiveContexts"] else 0
            self.check(baseline_cov is not None and current_cov is not None and current_cov <= 1
                       and current_cov >= max(baseline_cov, minimum), f"quality: {key} coverage floor not met")
        replicated = row.get("reproducedImprovements", [])
        self.check(isinstance(replicated, list) and any(
            key in replicated and metrics[key][0] is not None and metrics[key][1] is not None
            and metrics[key][1] > metrics[key][0] for key in spec["improvementMetrics"]
        ), "quality: no reproducible improvement over baseline")
        preview = mapping(row.get("preview", {}), "quality.preview")
        confidence = mapping(row.get("improvementLowerBounds", {}), "quality.improvementLowerBounds")
        self.check(row.get("confidenceMethod") == spec["confidenceMethod"], "quality: significance protocol mismatch")
        for key in spec["candidateMetrics"]:
            value = number(candidate, key)
            self.check(value is not None and value <= 1, f"quality: missing or invalid {key}")
        for key in spec["previewImprovementMetrics"]:
            before, after = number(preview, key), number(candidate, key)
            lower = number(confidence, key)
            self.check(before is not None and after is not None and after > before and lower is not None
                       and 0 < lower <= after - before + 1e-9, f"quality: {key} improvement over preview unproven")
        curve = mapping(row.get("learningCurve", {}), "quality.learningCurve")
        for executions in spec["learningExecutions"]:
            entry = mapping(curve.get(str(executions), {}), "quality.learningCurve entry")
            for key in ("learnedAliasRecall", "historicalReplayCoverage"):
                value = number(entry, key)
                self.check(value is not None and value <= 1, f"quality: {key} missing for {executions} executions")
        self.check(number(candidate, "learningVisibilityLatencyMs") is not None,
                   "quality: missing learning visibility latency")

    def remaining(self):
        row = self.report("mutation")
        if row:
            results = mapping(row.get("mutations", {}), "mutation.mutations")
            for key in self.manifest["requiredMutationIds"]:
                self.require(results, key, "mutation")
        row = self.report("holdout")
        if row:
            self.check(row.get("independentReviewer") is True and row.get("sealedBeforeDevelopment") is True
                       and row.get("runAfterCandidateCommit") is True and row.get("usedInTraining") is False,
                       "holdout: isolation or chronology unverified")
        row = self.report("migration")
        if row:
            self.check(row.get("fromVersion") == "1.1.0" and (number(row, "migratedConnections") or 0) >= 2
                       and all(row.get(key) is True for key in ("preferencesRetained", "historyRetained",
                                                               "twoRestarts", "scopedClear")),
                       "migration: legacy upgrade, retention or scoped clear unverified")
        row = self.report("soak")
        if row:
            self.limits(row, self.manifest["requiredSoakMinutes"], "min", "soak minutes")
        row = self.report("userAcceptance")
        if row:
            spec = self.manifest["userAcceptance"]
            people = mapping(row.get("participants", {}), "userAcceptance.participants")
            self.check(len(people) == spec["participants"], "user acceptance: five participants required")
            for task in spec["tasks"]:
                success = sum(mapping(person, "participant").get(task) == "independent-success"
                              for person in people.values())
                self.check(success >= spec["independentSuccessMin"],
                           f"user acceptance: {task} — {success} independent successes")
            self.check(row.get("noUnnoticedSqlSubstitution") is True,
                       "user acceptance: SQL substitution safety unverified")
        row = self.report("defects")
        if row:
            issues = row.get("openIssues")
            if not isinstance(issues, list):
                raise ValueError("defects.openIssues must be an array")
            for issue in issues:
                if mapping(issue, "open issue").get("priority") in ("P0", "P1"):
                    self.blockers.append(f"Open {issue['priority']} defect: {issue.get('id', 'unidentified')}")


def write_json(path, obj):
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2, allow_nan=False) + "\n", encoding="utf-8")


def write_report(output, release, summary, coverage, reports):
    output.mkdir(parents=True, exist_ok=True)
    (output / "failures").mkdir(exist_ok=True)
    write_json(output / "release-status.json", summary)
    write_json(output / "requirements-coverage.json", coverage)
    for key, file in REPORT_FILES.items():
        write_json(output / file, reports.get(key, {"status": "BLOCKED", "detail": "Missing evidence"}))
    counts = Counter(row["status"] for row in coverage)
    parts = [f"# SQL Ghost Text {release}", "", f"STATUS: {summary['status']}", "",
             f"Required: {summary['requiredCount']} mapped requirements, including 220 behavioral contracts.",
             f"Evaluated: {len(coverage)}. PASS {counts['PASS']} · FAIL {counts['FAIL']} · BLOCKED {counts['BLOCKED']}."]
    for label, prefixes in (("Original contracts", ("CT-",)), ("Additional contracts", ("AUTO-", "KEY-", "DBK-"))):
        rows = [row for row in coverage if row["requirementId"].startswith(prefixes)]
        outcomes = Counter(row["status"] for row in rows)
        parts.append(f"{label}: {len(rows)} mapped · PASS {outcomes['PASS']} · FAIL {outcomes['FAIL']} · BLOCKED {outcomes['BLOCKED']}.")
    if summary.get("artifactVersion"):
        parts += [f"Artifact bundle version: `{summary['artifactVersion']}`."]
    if summary["blockers"]:
        parts += ["", "## Blockers", "", *(f"- {msg}" for msg in summary["blockers"])]
    for key, filename in REPORT_FILES.items():
        parts.append(f"- [{key}]({filename})")
    (output / "release-report.md").write_text("\n".join(parts) + "\n", encoding="utf-8")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, default=ROOT / "qa/release-manifest.json")
    parser.add_argument("--trace", type=Path, default=ROOT / "qa/requirements-traceability.json")
    parser.add_argument("--artifact", type=Path, default=ROOT / "build/sql-ghost-text-2.0.0-p2.zip")
    parser.add_argument("--evidence", type=Path, default=ROOT / "test-results/evidence.json")
    parser.add_argument("--output", type=Path, default=ROOT / "test-results")
    args = parser.parse_args(argv)
    release = "2.0.0"
    evidence = {}
    coverage = []
    digest = version = commit = None
    required = 0
    try:
        manifest = mapping(load_json(args.manifest), "manifest")
        trace = load_json(args.trace)
        release = manifest["targetRelease"]
        required = len(manifest["requiredRequirementIds"])
        evidence = mapping(load_json(args.evidence), "evidence")
        if manifest["schemaVersion"] != 1 or evidence.get("schemaVersion") != 1 or evidence.get("targetRelease") != release:
            raise ValueError("Evidence schema or target release mismatch")
        commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
        digest = sha256(args.artifact)
        if commit != evidence.get("commit"):
            raise ValueError("Evidence commit mismatch")
        if digest != evidence.get("artifactSha256"):
            raise ValueError("Artifact checksum mismatch")
        version = bundle_version(args.artifact)
        gate = Gate(manifest, trace, evidence)
        gate.check(version == release, f"Artifact bundle version {version}, expected {release}")
        dirty = subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True).strip()
        gate.check(not dirty, "Candidate working tree differs from committed snapshot")
        gate.requirements()
        coverage = gate.coverage
        gate.compatibility()
        gate.performance()
        gate.memory()
        gate.quality()
        gate.remaining()
        blockers = gate.blockers
        code = 1 if blockers else 0
    except (OSError, ValueError, TypeError, KeyError, AttributeError, BadZipFile, subprocess.SubprocessError) as error:
        blockers = [str(error)]
        code = 2
    summary = {"targetRelease": release, "status": "READY" if not code else "NOT READY",
               "exitCode": code, "commit": commit, "artifactSha256": digest,
               "artifactVersion": version, "requiredCount": required, "blockers": blockers}
    reports = evidence.get("reports", {}) if code != 2 else {}
    write_report(args.output, release, summary, coverage, reports)
    print(f"SQL Ghost Text {release}\n\nSTATUS: {summary['status']}")
    if blockers:
        print("\nBLOCKERS:\n" + "\n".join(f"- {msg}" for msg in blockers))
    return code


if __name__ == "__main__":
    sys.exit(main())
