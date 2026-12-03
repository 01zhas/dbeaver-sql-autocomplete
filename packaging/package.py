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
plugin = jar(files)
feature = jar({"feature.xml": f'''<?xml version="1.0" encoding="UTF-8"?>
<feature id="dev.sqlghost.dbeaver.feature" label="SQL Ghost Text for DBeaver" version="{version}" provider-name="SQL Ghost Text">
<description>Adaptive SQL completions using local history and database metadata.</description>
<plugin id="dev.sqlghost.dbeaver" version="{version}" unpack="false"/>
</feature>'''.encode()})
# Prerelease qualifiers end in -betaN or -rcN and go to the beta channel only.
channel = "beta" if re.search(r"-(?:beta|rc)\d+$", version) else "stable"
site = f"https://01zhas.github.io/dbeaver-sql-autocomplete/update/{channel}/"
content = (root / "packaging" / "content.xml").read_text().replace("0.5.1", version)
content = content.replace("1.0.0.0791cLZOnh", version)
content = content.replace("  <units size='4'>", "  <references size='2'>\n"
    f"    <repository uri='{site}' url='{site}' type='0' options='1'/>\n"
    f"    <repository uri='{site}' url='{site}' type='1' options='1'/>\n"
    "  </references>\n  <units size='4'>", 1)
content = content.replace("<requires size='14'>", "<requires size='17'>", 1)
content = content.replace("<required namespace='java.package' name='org.osgi.framework'",
    "<required namespace='osgi.bundle' name='org.eclipse.core.commands' range='0.0.0'/>\n"
    "        <required namespace='osgi.bundle' name='org.eclipse.equinox.preferences' range='0.0.0'/>\n"
    "        <required namespace='java.package' name='org.osgi.framework'", 1)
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
