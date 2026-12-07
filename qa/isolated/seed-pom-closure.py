"""Seeds the isolated DBeaver Maven cache with the POM closure of a driver artifact (#104).

DBeaver resolves a driver's dependency tree from POMs (parents and dependencies, optional ones too) before it loads the
driver, and the isolated container has no network. Run once on a host with network access:
  python3 seed-pom-closure.py CACHE_DIR group:artifact:version [...]
POMs land in CACHE_DIR/maven-central/<group>/<artifact>-<version>.pom (DBeaver's flat layout). Only POMs are fetched.
"""
import pathlib, re, sys, urllib.request, xml.etree.ElementTree as ET

NS = {"m": "http://maven.apache.org/POM/4.0.0"}
def text(node, path):
    found = node.find(path, NS)
    return found.text.strip() if found is not None and found.text else None

def fetch(cache, group, artifact, version):
    target = cache / "maven-central" / group / f"{artifact}-{version}.pom"
    if not target.exists():
        url = f"https://repo.maven.apache.org/maven2/{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.pom"
        target.parent.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(url, timeout=60) as response: target.write_bytes(response.read())
        print("fetched", target)
    return ET.fromstring(target.read_bytes())

def main():
    cache, queue, seen = pathlib.Path(sys.argv[1]), [tuple(a.split(":")) for a in sys.argv[2:]], set()
    while queue:
        group, artifact, version = queue.pop()
        if (group, artifact, version) in seen: continue
        seen.add((group, artifact, version))
        try: pom = fetch(cache, group, artifact, version)
        except Exception as error: print("skip", group, artifact, version, error); continue
        props = {"project.version": version, "project.groupId": group}
        parent = pom.find("m:parent", NS)
        if parent is not None:
            p = (text(parent, "m:groupId"), text(parent, "m:artifactId"), text(parent, "m:version"))
            props["project.parent.version"] = p[2]; queue.append(p)
        for prop in pom.findall("m:properties/*", NS): props[prop.tag.split("}")[1]] = (prop.text or "").strip()
        def sub(value):
            return re.sub(r"\$\{([^}]+)\}", lambda m: props.get(m.group(1), m.group(0)), value) if value else value
        for dep in pom.findall("m:dependencyManagement/m:dependencies/m:dependency", NS):
            if text(dep, "m:scope") == "import":
                g, a, v = sub(text(dep, "m:groupId")), text(dep, "m:artifactId"), sub(text(dep, "m:version"))
                if v and "${" not in v: queue.append((g, a, v))
        for dep in pom.findall("m:dependencies/m:dependency", NS):
            g, a, v = sub(text(dep, "m:groupId")), text(dep, "m:artifactId"), sub(text(dep, "m:version"))
            if v and "${" not in v and (text(dep, "m:scope") != "test" or text(dep, "m:type") == "pom"): queue.append((g, a, v))

if __name__ == "__main__": main()
