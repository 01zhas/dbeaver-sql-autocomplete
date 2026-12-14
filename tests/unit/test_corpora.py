import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("corpora", Path(__file__).parents[1] / "eval" / "corpora.py")
corpora = importlib.util.module_from_spec(spec)
spec.loader.exec_module(corpora)

SHAPES = ["SELECT c FROM t", "SELECT c, c FROM t", "SELECT c FROM t WHERE c = 1", "SELECT count(*) FROM t",
          "SELECT c FROM t ORDER BY c", "SELECT max(c) FROM t", "SELECT c FROM t LIMIT 1", "SELECT DISTINCT c FROM t"]


def schema(name, table):
    return {"db_id": name, "table_names_original": [table], "column_names_original": [[-1, "*"], [0, "a b"], [0, "c"]],
            "foreign_keys": [[[1, 2], [1, 2]]]}


class CorporaTest(unittest.TestCase):
    def test_structure_ignores_names_literals_and_qualification(self):
        self.assertEqual(corpora.structure("SELECT T1.x FROM a AS T1 WHERE T1.y = 'z';"),
                         corpora.structure('select q from b as u where r = 7'))
        self.assertNotEqual(corpora.structure("SELECT x FROM a"), corpora.structure("SELECT count(*) FROM a"))

    def test_split_is_disjoint_and_keeps_interaction_order(self):
        schemas = [schema(f"d{i}", f"t{i}") for i in range(40)] + [schema("copy", "t0")]
        rows = [{"database_id": s["db_id"], "interaction": [{"query": q} for q in SHAPES]} for s in schemas]
        out, _ = corpora.convert({"x": (schemas, rows)}, {"x": 100})
        databases, structures = {}, {}
        for split, texts in out.items():
            lines = texts["x"].splitlines()
            starts = [i for i, line in enumerate(lines) if line.startswith("== ")]
            databases[split] = {lines[i][3:] for i in starts}
            structures[split] = {corpora.structure(line) for line in lines if line.startswith("SELECT")}
            order = [SHAPES.index(line) for line in lines[starts[0]:starts[1]] if line in SHAPES]
            self.assertEqual(order, sorted(order))
        a, b = corpora.SPLITS
        self.assertTrue(databases[a] and databases[b] and structures[a] and structures[b])
        self.assertFalse(databases[a] & databases[b])
        self.assertFalse(structures[a] & structures[b])
        keys = corpora.database_keys(schemas)
        self.assertEqual(keys["copy"], keys["d0"])
        self.assertEqual(corpora.schema_lines(schemas[0]), ["table d0.t0\ta b\tc"])


if __name__ == "__main__":
    unittest.main()
