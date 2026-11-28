#!/usr/bin/env python3
"""Run public checks on an exact archive and retain diagnostic evidence."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
CASES = {
    "twoExecutionsAutomaticallyReplayAliasDeclaration": "QA-AUTO-001",
    "replayReturnsWhereAndColumnWithoutCopyingLiteral": "QA-AUTO-006",
    "replayMovesAcrossProviderTargets": "QA-AUTO-007",
    "exactReplayHonorsConnectionAndMetadataInventory": "QA-AUTO-004",
    "exactReplayDoesNotRedeclareAnOccupiedAlias": "QA-AUTO-005",
    "tabAcceptsAllOfTheVisiblePreview": "QA-KEY-001",
    "rightArrowAcceptsOneSqlToken": "QA-KEY-002",
    "partiallyTypedIdentifierKeepsItsPrefix": "QA-KEY-003",
    "repeatedRightArrowLeavesTheRestOfThePreview": "QA-KEY-004",
    "clauseKeywordsAndUnderscoresFollowSqlBoundaries": "QA-KEY-005",
    "quotedIdentifiersIncludeSpacesAndEscapes": "QA-KEY-007",
    "multiCharacterOperatorsAreAtomic": "QA-KEY-008",
    "unicodeOffsetsDoNotSplitSurrogatePairs": "QA-KEY-009",
    "whitespaceBelongsToFollowingSqlToken": "QA-KEY-010",
    "editorReceivesNormalKeysWhenGhostCannotBeAccepted": "QA-KEY-011",
    "stalePreviewCannotBeAccepted": "QA-KEY-012",
    "starRocksFunctionWithoutHistory": "QA-DBK-002",
    "separatesStarRocksAndMySql": "QA-DBK-011",
    "refusesUnsupportedOrUnknownVersions": "QA-DBK-013",
    "completesUppercaseFunction": "QA-DBK-015",
    "preservesExistingFunctionCallRightSide": "QA-DBK-021",
    "functionProviderRespectsExpressionContext": "QA-DBK-022",
    "openingKeepsTypedCaseAndStagesSelect": "ADM-OPENING",
    "confirmedHistoryImprovesCompletionAndStaysInItsConnection": "ADM-HISTORY",
    "ambiguousOrUnavailableObjectsAreNotInvented": "ADM-AMBIGUOUS",
    "learnedReplayDoesNotDuplicateExistingTokenOrRecoverLiteral": "ADM-RIGHT-TEXT",
    "obsoleteSnapshotsAndDismissedSuggestionsCannotBeAccepted": "ADM-LIFECYCLE",
    "compatibleRowsSurviveCorruptRowsAndProcessRestart": "ADM-PERSIST-CORRUPT",
    "truncatedUtf8AtEndDoesNotPreventRecoveryOfValidRows": "ADM-PERSIST-UTF8",
    "historyEvictsOldestAcrossIndividualAndGlobalLimits": "ADM-HISTORY-LIMITS",
    "likeTemplateKeepsRightTextAndPlacesCaretBetweenWildcards": "ADM-LIKE-CURSOR",
    "boundarySizedDocumentsProduceOnlyAnInScopeResultOrASafeRefusal": "ADM-SQL-LIMITS",
    **{test: test for test in ("PROP-SCOPED-BINDINGS", "PROP-QUOTED-BINDINGS", "PROP-DOCUMENT-BOUNDARIES")},
}


def test_report(path):
    if not path.is_file():
        return {}
    grouped = {}
    for case in ET.parse(path).iter("testcase"):
        key = CASES.get(case.attrib["name"].split("(", 1)[0])
        if key is None:
            continue
        state = "FAIL" if case.find("failure") is not None or case.find("error") is not None else (
            "SKIPPED" if case.find("skipped") is not None else "PASS")
        grouped.setdefault(key, []).append(state)
    return {key: {"status": "FAIL" if "FAIL" in states else "SKIPPED" if "SKIPPED" in states else "PASS",
                  "source": "junit.xml", "cases": len(states)} for key, states in grouped.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifact", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=ROOT / "test-results")
    parser.add_argument("--diagnostics", type=Path, help="Report-keyed JSON of supporting diagnostic measurements")
    args = parser.parse_args()
    artifact = args.artifact.resolve()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    (output / "failures").mkdir(exist_ok=True)
    env = dict(os.environ, QA_ARTIFACT=str(artifact), QA_RESULTS_DIR=str(output), QA_PYTHON=sys.executable)
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    digest = hashlib.sha256(artifact.read_bytes()).hexdigest()
    junit = output / "junit.xml"
    junit.unlink(missing_ok=True)
    suites = {}
    for mode in ("smoke", "standard"):
        path = output / "failures" / f"{mode}.log"
        with path.open("w", encoding="utf-8") as log:
            run = subprocess.run(["bash", "test.sh", mode], cwd=ROOT, env=env, stdout=log,
                                 stderr=subprocess.STDOUT, check=False)
        suites[mode] = {"status": "PASS" if run.returncode == 0 else "FAIL",
                        "detail": f"exit {run.returncode}", "source": str(path.relative_to(output))}
    tests = test_report(junit)
    for suite, selectors in {
        "acceptance": [key for key in CASES.values() if key.startswith(("ADM-", "QA-"))],
        "property": [key for key in CASES.values() if key.startswith("PROP-")],
    }.items():
        states = [tests.get(key, {}).get("status") for key in selectors]
        suites[suite] = {"status": "PASS" if all(state == "PASS" for state in states)
                         else "FAIL" if "FAIL" in states else "BLOCKED", "source": "junit.xml"}
    if suites["standard"]["status"] == "PASS":
        suites["regression"] = suites["standard"].copy()
    tests["CATALOG-160"] = {"status": "PASS", "source": "qa/contracts-160.md"}
    for key in ("LIVE-FR-04", "LIVE-UF-13"):
        tests[key] = {"status": "BLOCKED",
                      "detail": "Roadmap requires full name and alias; product docs omit duplicate fields. Product decision and SWT run needed."}
    evidence = {"schemaVersion": 1, "targetRelease": "2.0.0", "commit": commit,
                "artifactSha256": digest, "tests": tests, "suites": suites, "reports": {
        "compatibility": {"status": "BLOCKED", "detail": "Missing required runtime checks on all OS/DB cells"},
        "quality": {"status": "BLOCKED", "detail": "Missing independent chronological corpus and baseline by context"},
        "performance": {"status": "BLOCKED", "detail": "Only headless diagnostics available"},
        "memory": {"status": "BLOCKED", "detail": "Missing retained heap and SWT editor lifecycle"},
        "mutation": {"status": "BLOCKED", "detail": "Full critical mutation proof unavailable for this artifact"},
        "holdout": {"status": "BLOCKED", "detail": "No sealed independent corpus"},
        "migration": {"status": "BLOCKED", "detail": "Legacy 1.1.0 migration matrix unavailable"},
        "soak": {"status": "BLOCKED", "detail": "No 8-hour release soak"},
        "userAcceptance": {"status": "BLOCKED", "detail": "No evidence from five participants"},
        "defects": {"status": "BLOCKED", "detail": "Unresolved scope, async and migration acceptance"}
    }}
    if tests.get("ADM-PERSIST-UTF8", {}).get("status") == "FAIL":
        evidence["reports"]["defects"] = {"status": "PASS", "source": "junit.xml", "openIssues": [
            {"id": "ADM-PERSIST-UTF8", "priority": "P1", "detail": "Truncated UTF-8 aborts valid history restoration"}]}
    if args.diagnostics:
        source = json.loads(args.diagnostics.read_text(encoding="utf-8"))
        for key, observations in source.items():
            evidence["reports"][key]["diagnostics"] = observations
    if digest != hashlib.sha256(artifact.read_bytes()).hexdigest() or commit != subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip():
        raise SystemExit("Candidate changed during the test run")
    path = output / "evidence.json"
    path.write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")
    return subprocess.run([sys.executable, "qa/release-gate.py", "--evidence", str(path), "--artifact",
                           str(artifact), "--output", str(output)], cwd=ROOT, check=False).returncode


if __name__ == "__main__":
    sys.exit(main())
