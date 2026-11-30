import hashlib
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
PACK = ROOT / "resources/dev/sqlghost/knowledge/starrocks-3.5.8.tsv"


class StarRocksKnowledgePackTest(unittest.TestCase):
    def test_pinned_registry_is_complete_for_declared_scope(self):
        lines = PACK.read_text(encoding="utf-8").splitlines()
        metadata = {line[2:].split("=", 1)[0]: line[2:].split("=", 1)[1]
                    for line in lines if line.startswith("#") and "=" in line}
        rows = [line.split("\t") for line in lines if line and not line.startswith("#")]
        self.assertEqual("complete for catalogScope", metadata["nameCoverage"])
        self.assertEqual("partial", metadata["catalogCompleteness"])
        self.assertIn("not a complete database signature catalog", metadata["signatureCoverage"])
        self.assertEqual(887, len(rows))
        self.assertEqual(351, len({row[0] for row in rows}))
        self.assertEqual(4, min(map(len, rows)))
        self.assertNotIn("SELECTED", (ROOT / "packaging/update-starrocks-knowledge.py").read_text())

    def test_pack_license_matches_pinned_upstream_license(self):
        license_path = ROOT / "packaging/licenses/StarRocks-Apache-2.0.txt"
        license_bytes = license_path.read_bytes()
        self.assertEqual("a05aa674d40f85a48cdc01b0e2fbf08cbeec7f4e7e8164df68fb1959567394ad",
                         hashlib.sha256(license_bytes).hexdigest())
        self.assertIn(b"Apache License", license_bytes)
