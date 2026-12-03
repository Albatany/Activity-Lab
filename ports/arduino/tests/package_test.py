"""Check the standalone Arduino VSIX against its manifest and source."""
import json
from pathlib import Path
import subprocess
import sys
from xml.etree import ElementTree as ET
from zipfile import ZipFile

root = Path(__file__).resolve().parents[1]
manifest = json.loads((root / "package.json").read_text(encoding="utf-8"))
target = root / "release" / f"{manifest['name']}-{manifest['version']}.vsix"
before = target.read_bytes()
subprocess.run([sys.executable, str(root / "scripts/build.py")], check=True)
assert target.read_bytes() == before, "Build must be reproducible"
with ZipFile(target) as installer:
    assert installer.testzip() is None
    names = set(installer.namelist())
    assert {"extension/arduino.js", "extension/README.md", "extension/languages.json",
            "extension/" + manifest["main"].lstrip("./"), "extension/" + manifest["icon"]} <= names
    package = json.loads(installer.read("extension/package.json"))
    assert package["name"] == "activity-lab-arduino" and "*" in package["activationEvents"]
    assert "onCommand:activityLab.start" in package["activationEvents"]
    xml = ET.fromstring(installer.read("extension.vsixmanifest"))
    identity = xml.find(".//{*}Identity").attrib
    assert identity["Id"] == package["name"] and identity["Version"] == package["version"]
    for asset in xml.findall(".//{*}Asset"):
        assert asset.attrib["Path"] in names
    for name in names:
        if name.startswith("extension/"):
            assert installer.read(name) == (root / name[len("extension/"):]).read_bytes()
    assert b".arduinoIDE" in installer.read("extension/README.md")
print("PASS: reproducible Arduino VSIX, source tree and native installation instructions.")
