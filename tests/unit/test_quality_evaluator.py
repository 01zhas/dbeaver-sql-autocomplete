import importlib.util
import json
from pathlib import Path
import tempfile
import unittest


SPEC = importlib.util.spec_from_file_location(
    "quality_evaluator", Path(__file__).resolve().parents[2] / "qa/quality-evaluator.py"
)
QUALITY = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(QUALITY)


def case(family, variant=0, **options):
    return dict(id=f"{family}:{variant}", family=f"family-{family}", time=family * 10 + variant,
                expected="ship", allowed=["ship", "supply"], context="history-replay", **options)


class QualityEvaluatorTest(unittest.TestCase):
    def test_families_and_order_stay_intact_in_chronological_split(self):
        cases = [case(family, variant) for family in reversed(range(20)) for variant in (1, 0)]
        parts = QUALITY.split_groups(cases)
        self.assertEqual([28, 6, 6], [len(rows) for rows in parts.values()])
        self.assertEqual("14:0", parts["validation"][0]["id"])
        self.assertEqual("17:0", parts["holdout"][0]["id"])

    def test_overlapping_timestamps_and_duplicates_are_rejected(self):
        cases = [case(family) for family in range(20)]
        cases.append(dict(case(0, 1), time=999))
        with self.assertRaisesRegex(ValueError, "Overlapping timestamps"):
            QUALITY.split_groups(cases)
        with self.assertRaisesRegex(ValueError, "Duplicate typing"):
            QUALITY.split_groups(cases + [case(3)])

    def test_trace_requires_every_case_and_observation_budget_and_matches_artifact(self):
        with tempfile.TemporaryDirectory() as directory:
            trace = Path(directory) / "candidate.jsonl"
            rows = [{"artifactSha256": "artifact"}] + [
                {"id": "1:0", "executions": executions, "suggestion": "ship"}
                for executions in QUALITY.LEARNING
            ]
            trace.write_text("\n".join(map(json.dumps, rows)), encoding="utf-8")
            self.assertEqual(len(QUALITY.LEARNING), len(
                QUALITY.read_trace(trace, {"artifactSha256": "artifact"}, {"1:0"})
            ))
            with self.assertRaisesRegex(ValueError, "mismatched artifactSha256"):
                QUALITY.read_trace(trace, {"artifactSha256": "wrong"}, {"1:0"})
            with self.assertRaisesRegex(ValueError, "missing 6 observations"):
                QUALITY.read_trace(trace, {"artifactSha256": "artifact"}, {"1:0", "2:0"})

    def test_relevance_and_validity_are_independent_and_missing_evidence_is_null(self):
        observed = {"suggestion": "supply", "executions": 2}
        scores = QUALITY.values(QUALITY.aggregate([QUALITY.terms(case(0), observed)]))
        self.assertEqual(0, scores["precision"])
        self.assertEqual(0, scores["invalidSuggestionRate"])
        self.assertIsNone(scores["mrr"])
        self.assertIsNone(scores["functionSignatureAccuracy"])

    def test_rank_signatures_flicker_and_keyboard_metrics_use_observed_values(self):
        scenario = case(0, nextToken="ship", signature=["f(TEXT)"])
        actual = {"suggestion": "ship", "executions": 0, "ranked": ["supply", "ship"], "nextToken": "ship",
                  "signature": ["f(TEXT)"], "acceptedNextToken": "supply", "frames": ["ship", "", ""]}
        scores = QUALITY.values(QUALITY.aggregate([QUALITY.terms(scenario, actual)]))
        self.assertEqual(.5, scores["mrr"])
        self.assertEqual(.75, scores["keystrokeSavings"])
        self.assertEqual(.5, scores["flickerRate"])
        self.assertEqual(1, scores["functionSignatureAccuracy"])
        self.assertEqual(1, scores["nextTokenAccuracy"])
        self.assertEqual(0, scores["nextTokenAcceptanceAccuracy"])

    def test_bootstrap_compares_whole_paired_families(self):
        first = {"top1Accuracy": (0, 10)}
        second = {"top1Accuracy": (1, 1)}
        better = {"top1Accuracy": (10, 10)}
        unchanged = QUALITY.intervals([(first, first), (second, second)], 30)
        self.assertEqual([0, 0], unchanged["top1Accuracy"])
        self.assertIsNone(unchanged["invalidSuggestionRate"])
        improvement = QUALITY.intervals([(first, better), (second, second)], 100)
        self.assertEqual([0, 1], improvement["top1Accuracy"])
