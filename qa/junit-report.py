"""Combine JUnit Platform's per-engine reports for the current invocation."""
import sys
from pathlib import Path
from xml.etree import ElementTree as ET

source = Path(sys.argv[1])
output = Path(sys.argv[2])
report = ET.Element("testsuites")
for file in sorted(source.glob("TEST-*.xml")):
    report.append(ET.parse(file).getroot())
if not len(report):
    raise SystemExit("JUnit Platform did not produce a test report")
output.mkdir(parents=True, exist_ok=True)
ET.ElementTree(report).write(output / "junit.xml", encoding="utf-8", xml_declaration=True)
