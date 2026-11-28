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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=Path)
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
    with tempfile.TemporaryDirectory(prefix="sqlghost-p2-") as workspace:
        def director(*flags):
            subprocess.run(["java", "-jar", str(launcher), "-application", "org.eclipse.equinox.p2.director",
                            "-repository", f"jar:{artifact.as_uri()}!/", "-destination", str(app),
                            "-profile", profile_id, "-data", workspace, *flags],
                           cwd=app, timeout=180, check=True)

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
            with (app / path).open("rb") as artifact_file:
                if hashlib.file_digest(artifact_file, "sha256").digest() != expected:
                    raise RuntimeError("Installed plugin bytes do not match the p2 ZIP")

        feature = "dev.sqlghost.dbeaver.feature.feature.group"
        director("-listInstalledRoots")
        director("-installIU", f"{feature}/{version}")
        verify_active()
        director("-uninstallIU", f"{feature}/{version}")
        if any(line.startswith("dev.sqlghost.dbeaver,") for line in configuration.read_text(encoding="utf-8").splitlines()):
            raise RuntimeError("Plugin bundle still present after uninstall")
        director("-installIU", f"{feature}/{version}")
        verify_active()

    with artifact.open("rb") as stream:
        print("P2 director install/uninstall/reinstall verified exact artifact", hashlib.file_digest(stream, "sha256").hexdigest())
    print("Diagnostic only. Use the release matrix for editor, Windows 11 and migration evidence.")


if __name__ == "__main__":
    main()
