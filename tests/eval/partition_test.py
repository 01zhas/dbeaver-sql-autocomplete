#!/usr/bin/env python3
"""python3 -I tests/eval/partition_test.py (no data needed)."""
import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("partition", Path(__file__).with_name("partition.py"))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)

assert list(p.split_sql("-- c\nSELECT ';' AS a; \\d t\nCOPY t FROM stdin;\n1\tselect\n\\.\nDROP TABLE t;")) == \
    ["SELECT ';' AS a", "DROP TABLE t"]
assert list(p.starrocks_results("-- name: x\nselect 1;\n-- result:\n1\n-- !result\nselect z;\n-- result:\nE: (1064, 'no')\n"
                                "-- !result\n")) == [("select 1", True), ("select z", False)]
assert list(p.postgres_results("-- c\nselect 1;\nselect z;\n", "-- c\nselect 1;\n 1\nselect z;\nERROR:  no\n")) == \
    [("select 1", True), ("select z", False)]
assert [v for _, v in p.fenced("```SQL\nSELECT 1;\nSELECT <col> FROM t;\n```\n")] == [True, False]
assert [v for _, v in p.python_literals("v('SELECT 1')\nwith self.assertRaises(E):\n    v('SELECT (')\n")] == \
    [True, False]

# Leakage rules: same structure under other names, used schemas, licence verdicts.
groups = [f"g{i}" for i in range(200)]
train, held = [g for g in groups if p.side(g) == "training"], [g for g in groups if p.side(g) == "evaluation"]
statements = {
    "a": ("permitted", [(train[0], "SELECT x FROM t", True), (held[0], "SELECT y FROM u", True),
                        (train[1], "SELECT x FROM t WHERE x = 1", True), (train[2], "SELECT max(x) FROM t", True),
                        ("db:used", "SELECT x, y FROM t", True), (train[3], "SELECT x FROM", False)]),
    "b": ("unclear", [(train[4], "SELECT x FROM t ORDER BY x", True)]),
}
out = p.partition(statements, {"db:used": "development"}, {p.shape("SELECT a FROM b WHERE c = 2")})
assert [r[0] for r in out["a"]["training"]] == [train[2]]
assert [r[0] for r in out["a"]["evaluation"]] == [held[0]]
assert [r[0] for r in out["a"]["development"]] == ["db:used"]
assert not out["b"]["training"]
print("ok")
