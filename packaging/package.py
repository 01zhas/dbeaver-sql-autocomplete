import hashlib
import io
import pathlib
import re
import zipfile

root = pathlib.Path(__file__).resolve().parent.parent
version = re.search(r"^Bundle-Version: (\S+)$", (root / "META-INF" / "MANIFEST.MF").read_text(), re.M)[1]
source = root / "build" / "sql-ghost-text-experimental.jar"
output = root / "build" / f"sql-ghost-text-{version}-p2.zip"

def jar(files):
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, contents in files.items():
            archive.writestr(name, contents)
    return data.getvalue()

with zipfile.ZipFile(source) as archive:
    files = {name: archive.read(name) for name in archive.namelist() if not name.endswith("/")}
if f"Bundle-Version: {version}".encode() not in files["META-INF/MANIFEST.MF"]:
    raise ValueError("Plugin manifest version does not match package version")
manifest = files["META-INF/MANIFEST.MF"].decode().replace("\r\n", "\n").replace("\n ", "")
classpath = re.search(r"^Bundle-ClassPath: (.+)$", manifest, re.M)[1].split(",")
libraries = dict((f"lib/{path.rsplit('/', 1)[-1]}", checksum)
                 for checksum, path in (row.split() for row in (root / "packaging/dependencies.lock").read_text().splitlines()))
if set(classpath) != {".", *libraries} or {name for name in files if name.startswith("lib/")} != libraries.keys():
    raise ValueError("Bundle-ClassPath, packaged libraries and dependencies.lock differ")
for name, checksum in libraries.items():
    if hashlib.sha256(files[name]).hexdigest() != checksum:
        raise ValueError(f"Packaged library checksum mismatch: {name}")
plugin = source.read_bytes()
feature = jar({"feature.xml": f'''<?xml version="1.0" encoding="UTF-8"?>
<feature id="dev.sqlghost.dbeaver.feature" label="SQL Ghost Text for DBeaver" version="{version}" provider-name="SQL Ghost Text">
<description>Adaptive SQL completions using local history and database metadata.</description>
<plugin id="dev.sqlghost.dbeaver" version="{version}" unpack="false"/>
</feature>'''.encode()})
content = (root / "packaging" / "content.xml").read_text().replace("0.5.1", version)
content = content.replace("1.0.0.0791cLZOnh", version)
# The template declares the Java execution environment, import and optional source.
# Keep its bundle dependencies in sync with the packaged manifest.
bundles = re.search(r"^Require-Bundle: (.+)$", manifest, re.M)[1].split(",")
if not all(re.fullmatch(r"[\w.]+", name.strip()) for name in bundles):
    raise ValueError("P2 generation expects unqualified Require-Bundle entries")
content = content.replace("<requires size='14'>", f"<requires size='{len(bundles) + 3}'>", 1)
content = re.sub(r"        <required namespace='osgi.bundle'[^\n]+\n(?:        <required namespace='osgi.bundle'[^\n]+\n)*",
    "".join(f"        <required namespace='osgi.bundle' name='{name.strip()}' range='0.0.0'/>\n"
            for name in bundles), content, count=1)
artifacts = (root / "packaging" / "artifacts.xml").read_text().replace("0.5.1", version)
for artifact_id, data in [("dev.sqlghost.dbeaver.feature", feature), ("dev.sqlghost.dbeaver", plugin)]:
    pattern = r"(<artifact classifier='[^']+' id='" + re.escape(artifact_id) + r"'.*?</artifact>)"
    def update(match):
        entry = match.group(1)
        entry = re.sub(r"(<property name='(?:artifact|download).size' value=')[^']+", lambda m: m.group(1) + str(len(data)), entry)
        for algorithm in ("sha-512", "sha-256"):
            digest = hashlib.new(algorithm.replace("-", ""), data).hexdigest()
            entry = re.sub(r"(<property name='download.checksum." + algorithm + r"' value=')[^']+", lambda m: m.group(1) + digest, entry)
        return entry
    artifacts = re.sub(pattern, update, artifacts, flags=re.S)
with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
    archive.writestr("plugins/dev.sqlghost.dbeaver_" + version + ".jar", plugin)
    archive.writestr("features/dev.sqlghost.dbeaver.feature_" + version + ".jar", feature)
    archive.writestr("content.jar", jar({"content.xml": content.encode()}))
    archive.writestr("artifacts.jar", jar({"artifacts.xml": artifacts.encode()}))
(root / "build" / "DIAGNOSTICS-WINDOWS.md").write_bytes((root / "DIAGNOSTICS-WINDOWS.md").read_bytes())
print(output)
