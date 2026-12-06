import json
import pathlib
import subprocess
import tempfile
import unittest

REPORT = pathlib.Path(__file__).parents[2] / "qa" / "slowdb" / "report.py"


def row(arm, run_ms, ns, repeat=0):
    return {"provider": arm, "catalog": "c", "case": "k", "repeat": repeat, "outcome": "useful", "profile": "slow",
            "phase": "p", "input_ns": ns, "shown_ns": ns + 10_000_000, "useful_paint_ns": ns + 10_000_000, "input_wall_ms": run_ms}


class ReportAggregationTest(unittest.TestCase):
    def test_shared_proxy_log_and_repeat_numbers_across_runs(self):
        with tempfile.TemporaryDirectory() as tmp:
            dirs = []
            for index in range(2):
                d = pathlib.Path(tmp) / f"run{index}"
                d.mkdir()
                (d / "latency.jsonl").write_text("\n".join(json.dumps(r) for r in (
                    row("candidate", 10_000 + index * 100_000, 0), row("native", 10_000 + index * 100_000 + 50, 0))) + "\n")
                # The same proxy log is copied into both run directories.
                (d / "metaproxy.jsonl").write_text(json.dumps({"label": "candidate", "ts": 10.1, "metadata": True, "response_bytes": 10}) + "\n")
                dirs.append(str(d))
            out = subprocess.run(["python3", "-I", str(REPORT), *dirs], capture_output=True, text=True, check=True).stdout
            summary = [json.loads(line) for line in (pathlib.Path(dirs[0]) / "summary.jsonl").read_text().splitlines()]
            pair = [s for s in summary if s.get("pair") == "candidate-native"]
            self.assertEqual(pair[0]["n"], 2, out)  # one pair per run, none lost to a duplicate key
            arm = [s for s in summary if s.get("arm") == "candidate"][0]
            self.assertLessEqual(arm["meta_requests_per_attempt"], 1.0)


if __name__ == "__main__":
    unittest.main()
