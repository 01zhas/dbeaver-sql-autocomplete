import importlib.util
from pathlib import Path
import unittest


spec = importlib.util.spec_from_file_location(
    "installed_completion_report",
    Path(__file__).resolve().parents[2] / "qa" / "installed-completion-report.py",
)
report = importlib.util.module_from_spec(spec)
spec.loader.exec_module(report)


def row(provider, latency_ms=None, repeat=1, **extra):
    fields = dict(trigger="auto", endpoint="list", metadata="warm", catalog=1000,
                  document=100000, case="qualified_column", repeat=repeat, provider=provider)
    if latency_ms is None:
        return fields | dict(outcome="timeout") | extra
    return fields | dict(outcome="useful", input_ns=100, useful_paint_ns=100 + latency_ms * 1_000_000,
                         top1=True, keystrokes_saved=3) | extra


class InstalledCompletionReportTest(unittest.TestCase):
    def test_three_way_keeps_timeouts_and_compares_only_useful_pairs(self):
        rows = [
            row("native", 100, top5=True), row("stable", 80, top5=True), row("candidate", 50, top5=True),
            row("native", repeat=2, top5=False), row("stable", 90, repeat=2), row("candidate", 60, repeat=2, top5=True),
        ]
        (result,) = report.summarize(rows)
        self.assertEqual(result["native"]["attempts"], 2)
        self.assertEqual(result["native"]["outcomes"]["timeout"], 1)
        self.assertEqual(result["candidate"]["top5"], 2)
        self.assertIsNone(result["stable"]["top5"])
        self.assertEqual(result["candidate_minus_native"]["both_useful"], 1)
        self.assertEqual(result["candidate_minus_native"]["paired_ms"]["p95"], -50)
        self.assertEqual(result["candidate_minus_stable"]["both_useful"], 2)
        self.assertEqual(result["candidate_minus_stable"]["paired_ms"]["p95"], -30)
        self.assertEqual(result["candidate_minus_stable"]["paired_percent"]["p95"], -100 / 3)

    def test_four_way_adds_the_prototype_arm_and_its_index_overhead(self):
        (result,) = report.summarize([
            row("native", 100), row("stable", 80), row("candidate", 50), row("prototype", 55),
            row("native", 90, repeat=2), row("stable", 70, repeat=2), row("candidate", 60, repeat=2), row("prototype", 58, repeat=2),
        ])
        self.assertEqual(result["prototype"]["attempts"], 2)
        self.assertEqual(result["prototype_minus_candidate"]["both_useful"], 2)
        self.assertEqual(result["prototype_minus_candidate"]["paired_ms"]["p95"], 5)
        self.assertEqual(result["candidate_minus_native"]["paired_ms"]["p95"], -30)
        with self.assertRaisesRegex(ValueError, "missing paired attempt"):
            tuple(report.summarize([row("native", 1), row("stable", 1), row("candidate", 1), row("prototype", 1),
                                    row("native", 1, repeat=2), row("stable", 1, repeat=2), row("candidate", 1, repeat=2)]))

    def test_rejects_incomplete_three_way_and_accepts_legacy_pairs(self):
        with self.assertRaisesRegex(ValueError, "missing paired attempt"):
            tuple(report.summarize([row("native", 80), row("candidate", 60)]))
        (legacy,) = report.summarize([row("native", 80), row("ghost", 60)])
        self.assertEqual(legacy["paired_ghost_minus_native_ms"]["p95"], -20)
