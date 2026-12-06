<<<<<<< HEAD
"""#91: the portable ZIP is the verified offline P2 repository; remote references fail the offline check."""
from importlib.util import module_from_spec, spec_from_file_location
=======
"""#91 #100: the Portable ZIP is the verified offline P2 repository; the Standard ZIP adds only its own channel reference;
the asset contract is exactly two ZIPs with identical binaries and one checksum manifest."""
from importlib.util import module_from_spec, spec_from_file_location
import hashlib
>>>>>>> work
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
<<<<<<< HEAD
        archive.writestr("content.jar", jar("content.xml", "<repository><units>"
=======
        archive.writestr("content.jar", jar("content.xml", "<repository>\n  <properties size='0'>\n  </properties>\n<units>"
>>>>>>> work
            f"<unit id='dev.sqlghost.dbeaver.feature.feature.group' version='{VERSION}'/>{content_extra}</units></repository>"))
        archive.writestr("artifacts.jar", jar("artifacts.xml",
            "<repository><mappings><rule filter='(x=y)' output='${repoUrl}/plugins/a.jar'/></mappings></repository>"))


class PortableZipTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)

<<<<<<< HEAD
    def test_portable_name_is_an_offline_release_asset(self):
        for suffix in ("p2", "portable"):
            path = self.dir / f"sql-ghost-text-{LABEL}-{suffix}.zip"
            repository(path)
            self.assertEqual(release.verify(path, LABEL, offline=True), VERSION)
=======
    def test_offline_names_verify(self):
        for suffix in ("-p2", "-portable"):
            path = self.dir / f"sql-ghost-text-{LABEL}{suffix}.zip"
            repository(path)
            self.assertEqual(release.verify(path, LABEL), VERSION)
>>>>>>> work

    def test_other_names_are_refused(self):
        path = self.dir / f"sql-ghost-text-{LABEL}-portable-linux.zip"
        repository(path)
        with self.assertRaises(SystemExit):
<<<<<<< HEAD
            release.verify(path, LABEL, offline=True)
=======
            release.verify(path, LABEL)
>>>>>>> work

    def test_remote_locations_fail_offline(self):
        for extra in ({"feature_extra": "<url><update url='https://example.invalid/update'/></url>"},
                      {"content_extra": "<references><repository uri='http://example.invalid/'/></references>"}):
            path = self.dir / f"sql-ghost-text-{LABEL}-portable.zip"
            repository(path, **extra)
            with self.assertRaises(SystemExit):
<<<<<<< HEAD
                release.verify(path, LABEL, offline=True)
=======
                release.verify(path, LABEL)

    def contract(self, label=LABEL):
        portable = self.dir / f"sql-ghost-text-{label}-portable.zip"
        repository(portable)
        standard = self.dir / f"sql-ghost-text-{label}.zip"
        release.standard_from(portable, standard, label)
        (self.dir / "SHA256SUMS.txt").write_text("".join(
            f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in (standard, portable)))
        return standard, portable

    def test_standard_references_exactly_its_channel(self):
        standard, _ = self.contract()
        self.assertEqual(release.verify(standard, LABEL), VERSION)
        with ZipFile(standard) as archive, ZipFile(archive.open("content.jar")) as metadata:
            content = metadata.read("content.xml").decode()
        self.assertIn(f"uri='{release.SITE}beta/'", content)  # an rc is a pre-release: beta channel
        self.assertNotIn("/stable/", content)

    def test_standard_without_reference_or_with_a_foreign_one_fails(self):
        path = self.dir / f"sql-ghost-text-{LABEL}.zip"
        for extra in ("", "<references><repository uri='https://example.invalid/' url='https://example.invalid/' type='0' options='1'/></references>"):
            repository(path, content_extra=extra)
            with self.assertRaises(SystemExit):
                release.verify(path, LABEL)

    def test_contract_passes_with_identical_binaries(self):
        self.contract()
        self.assertEqual(release.assets(self.dir, LABEL), VERSION)

    def test_contract_refuses_extra_assets_and_stale_sums(self):
        self.contract()
        (self.dir / "portable-SHA256SUMS.txt").write_text("x")
        with self.assertRaises(SystemExit):
            release.assets(self.dir, LABEL)
        (self.dir / "portable-SHA256SUMS.txt").unlink()
        (self.dir / "SHA256SUMS.txt").write_text("0" * 64 + f"  sql-ghost-text-{LABEL}.zip\n")
        with self.assertRaises(SystemExit):
            release.assets(self.dir, LABEL)

    def test_contract_refuses_different_plugin_binaries(self):
        standard, portable = self.contract()
        with ZipFile(standard) as source:
            entries = {n: source.read(n) for n in source.namelist()}
        plugin = io.BytesIO()
        with ZipFile(plugin, "w") as archive:  # still a valid plug-in, so only the identity check can refuse it
            archive.writestr("META-INF/MANIFEST.MF", f"Bundle-Version: {VERSION}\n")
            archive.writestr("extra.class", "changed")
        entries[f"plugins/dev.sqlghost.dbeaver_{VERSION}.jar"] = plugin.getvalue()
        with ZipFile(standard, "w") as target:
            for name, data in entries.items():
                target.writestr(name, data)
        self.assertEqual(release.verify(standard, LABEL), VERSION)
        (self.dir / "SHA256SUMS.txt").write_text("".join(
            f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in (standard, portable)))
        with self.assertRaises(SystemExit):
            release.assets(self.dir, LABEL)

    def test_site_refuses_the_standard_zip(self):
        standard, _ = self.contract()
        with self.assertRaises(SystemExit):
            release.site(self.dir / "site", standard, LABEL)
>>>>>>> work


if __name__ == "__main__":
    unittest.main()
