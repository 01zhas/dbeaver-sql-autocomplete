from importlib.util import module_from_spec, spec_from_file_location
import io
import json
from pathlib import Path
import tempfile
import unittest
from contextlib import redirect_stdout
from copy import deepcopy
from unittest.mock import patch
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
spec = spec_from_file_location("release_gate", ROOT / "qa/release-gate.py")
release_gate = module_from_spec(spec)
spec.loader.exec_module(release_gate)
COMMIT = "c" * 40
PASS = {"status": "PASS", "source": "fixture.xml"}


class ReleaseGateTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.output = self.root / "reports"
        self.artifact = self.root / "candidate.zip"
        self.evidence = self.root / "evidence.json"
        self.manifest = self.root / "manifest.json"
        self.policy = release_gate.load_json(ROOT / "qa/release-manifest.json")
        self.policy["memory"]["baselineValidated"] = True
        self.manifest.write_text(json.dumps(self.policy))
        self.write_artifact("2.0.0")
        self.data = self.passing_evidence()

    def write_artifact(self, version):
        plugin = io.BytesIO()
        with ZipFile(plugin, "w") as bundle:
            bundle.writestr("META-INF/MANIFEST.MF", "Bundle-SymbolicName: dev.sqlghost.dbeaver;singleton:=true\n"
                            f"Bundle-Version: {version}\n")
        with ZipFile(self.artifact, "w") as site:
            site.writestr(f"plugins/dev.sqlghost.dbeaver_{version}.jar", plugin.getvalue())

    def passing_evidence(self):
        m = self.policy
        trace = release_gate.load_json(ROOT / "qa/requirements-traceability.json")
        tests = {test: PASS.copy() for row in trace for test in row["testIds"]}
        spec = m["compatibility"]
        cells = {}
        for os in spec["platforms"]:
            for db in spec["databases"]:
                extra = spec["windowsExtra"] if os == "windows-11" else []
                cells[f"{os}/{db}"] = {**PASS, "dbeaver": spec["dbeaver"], "java": spec["java"],
                                      "databaseVersion": "1", "driverVersion": "2",
                                      "checks": dict.fromkeys(spec["platformChecks"] + extra, PASS)}
        scenarios = m["quality"]["coverageContexts"]
        before = dict.fromkeys(m["quality"]["metricNames"], .5)
        before.update(coverageByContext=dict.fromkeys(scenarios, .8))
        after = deepcopy(before)
        after.update(top1Accuracy=.6, coverageByContext=dict.fromkeys(scenarios, 1))
        preview = {key: .4 for key in m["quality"]["previewImprovementMetrics"]}
        after.update(dict.fromkeys(m["quality"]["candidateMetrics"], .6))
        after["learningVisibilityLatencyMs"] = 10
        profiles = {}
        for key, fields in m["memory"]["profiles"].items():
            profiles[key] = {**PASS, **fields, "retainedMiB": 12, "allocationBytesPerPrediction": 10,
                             "activeThreads": 3, "pendingTasks": 0, "cacheSize": 12, "historyIndexSize": 100,
                             "gcPauseP95Ms": 0, "capabilityRegistrySize": 30, "schemaGraphSize": 30,
                             "noOom": True, "noLeaks": True, "boundedQueue": True,
                             "boundedCache": True, "closedEditorsReleased": True, "stableRetainedHeap": True}
        return {"schemaVersion": 1, "targetRelease": "2.0.0", "commit": COMMIT,
                "artifactSha256": release_gate.sha256(self.artifact), "tests": tests,
                "suites": dict.fromkeys(m["requiredSuites"], PASS),
                "invariants": dict.fromkeys(m["invariants"], PASS),
                "reports": {
                    "compatibility": {**PASS, "cells": cells},
                    "performance": {**PASS, **m["performance"], "engineUsefulSuggestions": 200,
                                    "ghostUsefulSuggestions": 200, "readyPopups": 200,
                                    "swtMeasured": True, "responsiveWithJdbcDelay": True},
                    "memory": {**PASS, "profiles": profiles},
                    "quality": {**PASS, "baselineJarSha256": m["qualityBaseline"]["jarSha256"],
                                "previewArtifactSha256": m["previewBaseline"]["artifactSha256"],
                                "typingCases": 1000, "corpusSha256": "b" * 64,
                                "queryFamiliesGrouped": True, "matchedCoverage": True, "preview": preview,
                                "confidenceMethod": m["quality"]["confidenceMethod"],
                                "improvementLowerBounds": dict.fromkeys(preview, .08),
                                "learningCurve": {str(n): {"learnedAliasRecall": .5, "historicalReplayCoverage": .5}
                                                  for n in m["quality"]["learningExecutions"]},
                                "split": [70, 15, 15], "chronological": True, "futureLeakage": False,
                                "invalidMandatory": 0, "mandatoryPositivePassRate": 1, "baseline": before,
                                "candidate": after, "reproducedImprovements": ["top1Accuracy"]},
                    "mutation": {**PASS, "mutations": dict.fromkeys(m["requiredMutationIds"], PASS)},
                    "holdout": {**PASS, "independentReviewer": True, "sealedBeforeDevelopment": True,
                                "runAfterCandidateCommit": True, "usedInTraining": False},
                    "migration": {**PASS, "fromVersion": "1.1.0", "migratedConnections": 2,
                                  "preferencesRetained": True, "historyRetained": True, "twoRestarts": True,
                                  "scopedClear": True},
                    "soak": {**PASS, **m["requiredSoakMinutes"]},
                    "userAcceptance": {**PASS, "participants": {
                        str(i): dict.fromkeys(m["userAcceptance"]["tasks"], "independent-success") for i in range(5)
                    }, "noUnnoticedSqlSubstitution": True},
                    "defects": {**PASS, "openIssues": []}}}

    def verify(self, expected, reason=None, write=True, dirty=""):
        if write:
            self.evidence.write_text(json.dumps(self.data))
        with patch.object(release_gate.subprocess, "check_output", side_effect=[COMMIT, dirty]):
            with redirect_stdout(io.StringIO()):
                code = release_gate.main(["--manifest", str(self.manifest), "--artifact", str(self.artifact),
                                          "--evidence", str(self.evidence), "--output", str(self.output)])
        summary = release_gate.load_json(self.output / "release-status.json")
        self.assertEqual(expected, code, summary)
        self.assertEqual("READY" if expected == 0 else "NOT READY", summary["status"])
        if reason:
            self.assertIn(reason, "\n".join(summary["blockers"]))

    def test_complete_evidence(self):
        self.verify(0)

    def test_missing_report(self):
        self.verify(2, "evidence.json", write=False)

    def test_invalid_json(self):
        self.evidence.write_text('{"unclosed":')
        self.verify(2, "Expecting value", write=False)

    def test_duplicate_keys(self):
        self.evidence.write_text('{"commit": 1, "commit": 2}')
        self.verify(2, "Duplicate JSON key", write=False)

    def test_wrong_target(self):
        self.data["targetRelease"] = "2.1.0"
        self.verify(2, "target release mismatch")

    def test_preview_not_ready(self):
        self.write_artifact("2.0.0.preview")
        self.data["artifactSha256"] = release_gate.sha256(self.artifact)
        self.verify(1, "Artifact bundle version 2.0.0.preview")

    def test_old_commit(self):
        self.data["commit"] = "8" * 40
        self.verify(2, "Evidence commit mismatch")

    def test_wrong_artifact(self):
        self.data["artifactSha256"] = "a" * 64
        self.verify(2, "Artifact checksum mismatch")

    def test_dirty_tree(self):
        self.verify(1, "working tree differs", dirty=" M README.md")

    def test_missing_platform(self):
        del self.data["reports"]["compatibility"]["cells"]["macos/mysql"]
        self.verify(1, "macos/mysql: compatibility BLOCKED")

    def test_failed_test(self):
        self.data["tests"]["ADM-RIGHT-TEXT"] = {"status": "FAIL", "detail": "Duplicate suffix"}
        self.verify(1, "PE-13: ADM-RIGHT-TEXT=FAIL")

    def test_fail_closed_statuses(self):
        for status in ("BLOCKED", "SKIPPED", "NOT_APPLICABLE", "INFRASTRUCTURE_ERROR"):
            with self.subTest(status=status):
                self.data["suites"]["integration"] = {"status": status}
                self.verify(1, f"integration: suite {status}")

    def test_no_positive_measurements(self):
        self.data["reports"]["performance"]["ghostUsefulSuggestions"] = 0
        self.verify(1, "performance.ghostUsefulSuggestions: 0")

    def test_below_coverage_floor(self):
        self.data["reports"]["quality"]["candidate"]["coverageByContext"]["column"] = .7
        self.verify(1, "quality: column coverage floor")

    def test_unexecuted_catalog_contract(self):
        del self.data["tests"]["LIVE-CT-005"]
        self.verify(1, "CT-005: LIVE-CT-005=BLOCKED")

    def test_missing_authoritative_catalog(self):
        self.policy["contractCatalogs"]["qa/contracts-160.md"]["requiredIds"].pop()
        self.manifest.write_text(json.dumps(self.policy))
        self.verify(1, "missing or mismatched authoritative contracts")

    def test_new_behavior_requires_evidence(self):
        for test, contract in (("QA-AUTO-001", "AUTO-001"), ("QA-KEY-002", "KEY-002"),
                               ("QA-DBK-013", "DBK-013")):
            with self.subTest(test=test):
                self.data["tests"][test] = {"status": "FAIL"}
                self.verify(1, f"{contract}: {test}=FAIL")
                self.data["tests"][test] = PASS.copy()

    def test_new_preview_quality_regression(self):
        self.data["reports"]["quality"]["improvementLowerBounds"]["usefulCoverage"] = 0
        self.verify(1, "usefulCoverage improvement over preview unproven")

    def test_release_blockers_remain_mandatory(self):
        for report in ("holdout", "migration", "userAcceptance", "memory", "soak"):
            with self.subTest(report=report):
                original = self.data["reports"].pop(report)
                self.verify(1, f"{report}: report BLOCKED")
                self.data["reports"][report] = original

    def test_p1_defect(self):
        self.data["reports"]["defects"]["openIssues"] = [{"priority": "P1", "id": "CACHE"}]
        self.verify(1, "Open P1 defect: CACHE")
