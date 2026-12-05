"""#91: the portable ZIP is the verified offline P2 repository; remote references fail the offline check."""
from importlib.util import module_from_spec, spec_from_file_location
import io
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
spec = spec_from_file_location("release", ROOT / "packaging/release.py")
release = module_from_spec(spec)
spec.loader.exec_module(release)
VERSION = "3.2.5.v202612051200-rc1"
LABEL = "3.2.5-rc.1"


def jar(name, text):
    data = io.BytesIO()
    with ZipFile(data, "w") as archive:
        archive.writestr(name, text)
    return data.getvalue()


def repository(path, feature_extra="", content_extra=""):
    plugin = io.BytesIO()
    with ZipFile(plugin, "w") as archive:
        archive.writestr("META-INF/MANIFEST.MF", f"Bundle-Version: {VERSION}\n")
    with ZipFile(path, "w") as archive:
        archive.writestr(f"plugins/dev.sqlghost.dbeaver_{VERSION}.jar", plugin.getvalue())
        archive.writestr(f"features/dev.sqlghost.dbeaver.feature_{VERSION}.jar",
                         jar("feature.xml", f"<feature version='{VERSION}'>{feature_extra}</feature>"))
        archive.writestr("content.jar", jar("content.xml", "<repository><units>"
            f"<unit id='dev.sqlghost.dbeaver.feature.feature.group' version='{VERSION}'/>{content_extra}</units></repository>"))
        archive.writestr("artifacts.jar", jar("artifacts.xml",
            "<repository><mappings><rule filter='(x=y)' output='${repoUrl}/plugins/a.jar'/></mappings></repository>"))


class PortableZipTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)

    def test_portable_name_is_an_offline_release_asset(self):
        for suffix in ("p2", "portable"):
            path = self.dir / f"sql-ghost-text-{LABEL}-{suffix}.zip"
            repository(path)
            self.assertEqual(release.verify(path, LABEL, offline=True), VERSION)

    def test_other_names_are_refused(self):
        path = self.dir / f"sql-ghost-text-{LABEL}-portable-linux.zip"
        repository(path)
        with self.assertRaises(SystemExit):
            release.verify(path, LABEL, offline=True)

    def test_remote_locations_fail_offline(self):
        for extra in ({"feature_extra": "<url><update url='https://example.invalid/update'/></url>"},
                      {"content_extra": "<references><repository uri='http://example.invalid/'/></references>"}):
            path = self.dir / f"sql-ghost-text-{LABEL}-portable.zip"
            repository(path, **extra)
            with self.assertRaises(SystemExit):
                release.verify(path, LABEL, offline=True)


if __name__ == "__main__":
    unittest.main()
