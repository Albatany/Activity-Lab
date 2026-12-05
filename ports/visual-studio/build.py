"""Build the x64 Visual Studio 2026 installer with the .NET SDK."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from xml.etree import ElementTree as ET
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
NAMESPACE = "http://schemas.openxmlformats.org/package/2006/content-types"


def build(output):
    project = ROOT / "ActivityLab.csproj"
    manifest = ROOT / "extension.vsixmanifest"
    version = ET.parse(manifest).find(".//{*}Identity").get("Version")
    if ET.parse(project).findtext(".//Version") != version:
        raise ValueError("The project version differs from the VSIX identity.")
    dotnet = os.environ.get("DOTNET", "dotnet")
    subprocess.run([dotnet, "build", str(project), "-c", "Release",
                    "-p:UseSharedCompilation=false", "--nologo"], check=True, cwd=ROOT)
    assembly = ROOT / "bin/Release/net472/ActivityLab.VisualStudio.dll"
    files = {assembly.name: assembly, "ActivityLab.pkgdef": ROOT / "ActivityLab.pkgdef",
             "extension.vsixmanifest": manifest, "activity-lab.png": ROOT.parent / "arduino/media/activity-lab.png",
             "LICENSE.txt": ROOT.parent / "intellij/LICENSE"}
    types = ET.Element("Types", xmlns=NAMESPACE)
    for ext,mime in {"dll":"application/octet-stream", "pkgdef":"text/plain", "vsixmanifest":"text/xml",
                     "png":"image/png", "txt":"text/plain"}.items():
        ET.SubElement(types, "Default", Extension=ext, ContentType=mime)
    package = {name:file.read_bytes() for name,file in files.items()}
    package["[Content_Types].xml"] = ET.tostring(types, encoding="utf-8", xml_declaration=True)
    if not all(value in package[assembly.name] for value in
               (b"TemporaryToolsMenu", b"ActivityLab.Core.catalog.xml", b"LabPackage")):
        raise ValueError("The compiled assembly lacks the menu, catalog or host class.")
    output = output or ROOT.parent / "dist" / f"activity-lab-visual-studio-{version}.vsix"
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        path = Path(tmp)/output.name
        with ZipFile(path, "w") as archive:
            for name,data in sorted(package.items()):
                entry=ZipInfo(name)
                entry.create_system=3
                entry.external_attr=0o100644<<16
                archive.writestr(entry,data,compress_type=ZIP_DEFLATED)
        with ZipFile(path) as result:
            if result.testzip(): raise ValueError("VSIX CRC verification failed.")
        shutil.move(str(path), str(output))
    print(output)


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, help="path for the VSIX installer")
    args=parser.parse_args()
    build(args.output)
