import datetime
import importlib.util
import pathlib
import unittest
import xml.dom.minidom

spec = importlib.util.spec_from_file_location("download_stats", pathlib.Path(__file__).parents[2] / "packaging" / "download_stats.py")
stats = importlib.util.module_from_spec(spec)
spec.loader.exec_module(stats)

NOW = datetime.datetime(2026, 12, 5, 6, 0, tzinfo=datetime.timezone.utc)


def release(tag, pre, assets, draft=False):
    return {"tag_name": tag, "prerelease": pre, "draft": draft, "published_at": "2026-12-05T00:00:00Z",
            "assets": [{"name": n, "download_count": c} for n, c in assets.items()]}


class DownloadStatsTest(unittest.TestCase):
    def test_checksums_and_docs_are_not_plugin_downloads(self):
        snap = stats.snapshot([release("v3.2.5", False, {"sql-ghost-text-3.2.5-p2.zip": 4, "sql-ghost-text-3.2.5-portable.zip": 2,
                                                         "SHA256SUMS.txt": 9, "INSTALL.md": 3})], NOW)
        self.assertEqual(snap["packages_total"], 6)
        self.assertEqual(snap["other_assets_total"], 12)

<<<<<<< HEAD
=======
    def test_standard_portable_and_discontinued_archives_are_split(self):
        snap = stats.snapshot([release("v3.3.0", False, {"sql-ghost-text-3.3.0.zip": 5, "sql-ghost-text-3.3.0-portable.zip": 2, "SHA256SUMS.txt": 4}),
                               release("v3.2.5", False, {"sql-ghost-text-3.2.5-p2.zip": 3, "sql-ghost-text-3.2.5-portable.zip": 1}),
                               release("v3.2.5-beta.2", True, {"sql-ghost-text-3.2.5-beta.2-portable-linux-x86_64.tar.gz": 7})], NOW)
        self.assertEqual((snap["packages_standard"], snap["packages_portable"], snap["packages_discontinued_archives"]), (8, 3, 7))
        self.assertEqual(snap["packages_total"], 18)

>>>>>>> work
    def test_stable_and_prerelease_are_separate_and_drafts_ignored(self):
        snap = stats.snapshot([release("v3.2.5", False, {"a.zip": 5}), release("v3.2.5-beta.2", True, {"b.zip": 3, "c.tar.gz": 1}),
                               release("v9", False, {"d.zip": 100}, draft=True)], NOW)
        self.assertEqual((snap["packages_stable"], snap["packages_prerelease"], snap["packages_total"]), (5, 4, 9))
        self.assertEqual([r["tag"] for r in snap["releases"]], ["v3.2.5", "v3.2.5-beta.2"])

    def test_charts_are_valid_svg_for_one_and_many_snapshots(self):
        first = stats.snapshot([release("v1", False, {"a.zip": 1})], NOW)
        later = stats.snapshot([release("v1", False, {"a.zip": 4})], NOW + datetime.timedelta(days=1))
        for colors in stats.THEMES.values():
            for svg in (stats.history_svg([first], colors), stats.history_svg([first, later], colors), stats.by_version_svg(later, colors)):
                xml.dom.minidom.parseString(svg)
        self.assertIn("first snapshot, no earlier history", stats.history_svg([first], stats.THEMES["light"]))


if __name__ == "__main__":
    unittest.main()
