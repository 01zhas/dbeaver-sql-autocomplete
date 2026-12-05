"""Release assets and the P2 update site.

python3 packaging/release.py build 3.0.0-beta.1
    Packages build/sql-ghost-text-experimental.jar and writes
    build/release/3.0.0-beta.1/{sql-ghost-text-3.0.0-beta.1-p2.zip,sql-ghost-text-3.0.0-beta.1-portable.zip,SHA256SUMS.txt}.
    The portable ZIP (#91) is the same verified offline P2 repository under the name users look for offline: identical
    bytes, no repository references, no remote artifact mappings and no URLs in its metadata.

python3 packaging/release.py site SITE_DIR ZIP LABEL
    Adds a verified release ZIP to a gh-pages checkout as update/releases/LABEL/
    (immutable: refuses different bytes) and regenerates update/beta and update/stable.
"""

import hashlib
import pathlib
import re
import shutil
import subprocess
import sys
import time
import zipfile
from xml.etree import ElementTree

root = pathlib.Path(__file__).resolve().parent.parent
LABEL = re.compile(r"(\d+\.\d+\.\d+)(?:-(beta|rc)\.(\d+))?")
VERSION = re.compile(r"(\d+\.\d+\.\d+)\.v\d{12}(?:-(beta|rc)(\d+))?")


def fail(message):
    sys.exit("release: " + message)


def channel(label):
    return "beta" if "-" in label else "stable"


def check_label(label, version):
    expected = LABEL.fullmatch(label)
    actual = VERSION.fullmatch(version)
    if not expected:
        fail(f"label {label!r} must look like 3.0.0 or 3.0.0-beta.1")
    if not actual:
        fail(f"Bundle-Version {version!r} must look like 3.0.0.vYYYYMMDDHHMM or 3.0.0.vYYYYMMDDHHMM-beta1")
    if expected.groups() != actual.groups():
        fail(f"label {label} does not match Bundle-Version {version}")


def verify(path, label, *, offline=False):
    """Return the bundle version of a release ZIP after checking its contents against the label."""
    if path.name not in (f"sql-ghost-text-{label}-p2.zip", f"sql-ghost-text-{label}-portable.zip"):
        fail(f"{path.name} is not the asset name for {label}")
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        plugins = [n for n in names if re.fullmatch(r"plugins/dev\.sqlghost\.dbeaver_[^/]+\.jar", n)]
        if len(plugins) != 1:
            fail("expected exactly one plug-in JAR")
        version = plugins[0][len("plugins/dev.sqlghost.dbeaver_"):-len(".jar")]
        check_label(label, version)
        expected = {plugins[0], f"features/dev.sqlghost.dbeaver.feature_{version}.jar", "content.jar", "artifacts.jar"}
        if names != expected:
            fail(f"unexpected entries: {sorted(names ^ expected)}")
        with zipfile.ZipFile(archive.open(plugins[0])) as plugin:
            if f"Bundle-Version: {version}" not in plugin.read("META-INF/MANIFEST.MF").decode():
                fail("plug-in manifest version differs from its file name")
        with zipfile.ZipFile(archive.open("content.jar")) as metadata:
            content = metadata.read("content.xml").decode()
        if f"<unit id='dev.sqlghost.dbeaver.feature.feature.group' version='{version}'" not in content:
            fail("feature group version differs from the plug-in")
        if offline:
            for filename in ("content", "artifacts"):
                with zipfile.ZipFile(archive.open(filename + ".jar")) as metadata:
                    repository = ElementTree.fromstring(metadata.read(filename + ".xml"))
                if repository.find("references") is not None:
                    fail(f"{filename} contains repository references")
                if any(not rule.attrib["output"].startswith("${repoUrl}/") for rule in repository.findall("./mappings/rule")):
                    fail("artifact mappings must resolve inside the archive")
            feature = next(n for n in names if n.startswith("features/"))
            with zipfile.ZipFile(archive.open(feature)) as jar:
                texts = [jar.read("feature.xml").decode()]
            for filename in ("content", "artifacts"):
                with zipfile.ZipFile(archive.open(filename + ".jar")) as metadata:
                    texts.append(metadata.read(filename + ".xml").decode())
            if any(re.search(r"(?i)\b(?:https?|ftp)://", text) for text in texts):
                fail("P2 or feature metadata refers to a remote location")
    return version


def build(label):
    manifest = (root / "META-INF" / "MANIFEST.MF").read_text()
    version = re.search(r"^Bundle-Version: (\S+)$", manifest, re.M)[1]
    check_label(label, version)
    subprocess.run([sys.executable, str(root / "packaging" / "package.py")], check=True)
    out = root / "build" / "release" / label
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    asset = out / f"sql-ghost-text-{label}-p2.zip"
    shutil.copyfile(root / "build" / f"sql-ghost-text-{version}-p2.zip", asset)
    portable = out / f"sql-ghost-text-{label}-portable.zip"
    shutil.copyfile(asset, portable)
    lines = []
    for path in (asset, portable):
        verify(path, label, offline=True)
        lines.append(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n")
    (out / "SHA256SUMS.txt").write_text("".join(lines))
    print(f"{asset}\n{portable}\n" + "".join(lines), end="")


def composite(kind, name, children, stamp):
    factory = "Metadata" if kind == "Content" else "Artifact"
    internal = "metadata" if kind == "Content" else "artifact"
    rows = "".join(f"    <child location='../releases/{c}'/>\n" for c in children)
    return (f"<?xml version='1.0' encoding='UTF-8'?>\n<?composite{factory}Repository version='1.0.0'?>\n"
            f"<repository name='{name}' type='org.eclipse.equinox.internal.p2.{internal}.repository.Composite{factory}Repository' version='1.0.0'>\n"
            f"  <properties size='2'>\n    <property name='p2.timestamp' value='{stamp}'/>\n"
            f"    <property name='p2.atomic.composite.loading' value='true'/>\n  </properties>\n"
            f"  <children size='{len(children)}'>\n{rows}  </children>\n</repository>\n")


def site(site_dir, path, label):
    verify(path, label)
    releases = site_dir / "update" / "releases"
    dest = releases / label
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        if dest.exists():
            present = {p.relative_to(dest).as_posix() for p in dest.rglob("*") if p.is_file()}
            if present != names or any((dest / n).read_bytes() != archive.read(n) for n in names):
                fail(f"{dest} already exists with different content; published releases are immutable")
            print(f"{dest} already published with identical bytes")
        else:
            for name in names:
                (dest / name).parent.mkdir(parents=True, exist_ok=True)
                (dest / name).write_bytes(archive.read(name))
    labels = sorted(p.name for p in releases.iterdir() if p.is_dir())
    stamp = int(time.time() * 1000)
    for chan in ("beta", "stable"):
        children = [l for l in labels if chan == "beta" or channel(l) == "stable"]
        if not children:
            continue
        target = site_dir / "update" / chan
        target.mkdir(parents=True, exist_ok=True)
        name = f"SQL Ghost Text ({chan})"
        (target / "compositeContent.xml").write_text(composite("Content", name, children, stamp))
        (target / "compositeArtifacts.xml").write_text(composite("Artifacts", name, children, stamp))
        (target / "p2.index").write_text("version=1\nmetadata.repository.factory.order=compositeContent.xml,\\!\n"
                                         "artifact.repository.factory.order=compositeArtifacts.xml,\\!\n")
        print(f"update/{chan}: {', '.join(children)}")


if __name__ == "__main__":
    if sys.argv[1:2] == ["build"] and len(sys.argv) == 3:
        build(sys.argv[2])
    elif sys.argv[1:2] == ["site"] and len(sys.argv) == 5:
        site(pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3]), sys.argv[4])
    else:
        sys.exit(__doc__)
