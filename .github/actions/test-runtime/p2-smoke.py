"""Install the supplied p2 ZIP into the disposable test distribution."""

import argparse
import csv
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
from urllib.parse import unquote, urlsplit
import zipfile


def digest(path):
    content = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            content.update(block)
    return content.digest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=Path)
    parser.add_argument("--upgrade-from", type=Path, help="older plug-in ZIP installed first, then replaced in place by ARTIFACT")
    args = parser.parse_args()
    app = Path(os.environ["DBEAVER_DIR"]).resolve()
    artifact = args.artifact.resolve()
    (launcher,) = (app / "plugins").glob("org.eclipse.equinox.launcher_*.jar")
    (configuration,) = (app / "configuration").glob("org.eclipse.equinox.simpleconfigurator/bundles.info")
    profile = app / "configuration/config.ini"
    profile_id = next(line.partition("=")[2].strip() for line in profile.read_text(encoding="utf-8").splitlines()
                      if line.startswith("eclipse.p2.profile="))

    with zipfile.ZipFile(artifact) as repository:
        (plugin,) = [name for name in repository.namelist() if name.startswith("plugins/dev.sqlghost.dbeaver_")]
        version = Path(plugin).stem.split("_", 1)[1]
        expected = hashlib.sha256(repository.read(plugin)).digest()
    feature = "dev.sqlghost.dbeaver.feature.feature.group"
    with tempfile.TemporaryDirectory(prefix="sqlghost-p2-") as workspace:
        def director(*flags, source=None):
            subprocess.run(["java", "-jar", str(launcher), "-application", "org.eclipse.equinox.p2.director",
                            "-repository", f"jar:{(source or artifact).as_uri()}!/", "-destination", str(app),
                            "-profile", profile_id, "-data", workspace, *flags],
                           cwd=app, timeout=180, check=True)

        def remove_current():
            # An earlier step of the job may have left the candidate installed; start the upgrade from the previous stable alone.
            subprocess.run(["java", "-jar", str(launcher), "-application", "org.eclipse.equinox.p2.director",
                            "-repository", f"jar:{artifact.as_uri()}!/", "-destination", str(app), "-profile", profile_id,
                            "-data", workspace, "-uninstallIU", f"{feature}/{version}"], cwd=app, timeout=180, check=False)

        def verify_active():
            with configuration.open(encoding="utf-8") as rows:
                entry = [(active_version, location) for bundle, active_version, location, *_ in csv.reader(
                    row for row in rows if not row.startswith("#")) if bundle == "dev.sqlghost.dbeaver"]
            if len(entry) != 1 or entry[0][0] != version:
                raise RuntimeError(f"Installed configuration has wrong plugin bundle/version: {entry}")
            uri = urlsplit(entry[0][1].removeprefix("reference:"))
            relative_location = unquote(uri.path)
            path = Path(relative_location)
            if os.name == "nt" and uri.scheme == "file" and relative_location.startswith("/"):
                path = Path(relative_location[1:])
            if digest(app / path) != expected:
                raise RuntimeError("Installed plugin bytes do not match the p2 ZIP")

        director("-listInstalledRoots")
        if args.upgrade_from:
            old = args.upgrade_from.resolve()
            with zipfile.ZipFile(old) as repository:
                (old_plugin,) = [name for name in repository.namelist() if name.startswith("plugins/dev.sqlghost.dbeaver_")]
                old_version = Path(old_plugin).stem.split("_", 1)[1]
            remove_current()
            director("-installIU", f"{feature}/{old_version}", source=old)
            # In-place upgrade: one call replaces the old root by the new one; exactly one bundle must remain.
            director("-uninstallIU", f"{feature}/{old_version}", "-installIU", f"{feature}/{version}")
            verify_active()
            print("P2 director in-place upgrade", old_version, "->", version, "verified")
            director("-uninstallIU", f"{feature}/{version}")
        director("-installIU", f"{feature}/{version}")
        verify_active()
        director("-uninstallIU", f"{feature}/{version}")
        if any(line.startswith("dev.sqlghost.dbeaver,") for line in configuration.read_text(encoding="utf-8").splitlines()):
            raise RuntimeError("Plugin bundle still present after uninstall")
        director("-installIU", f"{feature}/{version}")
        verify_active()

    print("P2 director install/uninstall/reinstall verified exact artifact", digest(artifact).hex())
    print("Diagnostic only. Use the release matrix for editor, Windows 11 and migration evidence.")


if __name__ == "__main__":
    main()
