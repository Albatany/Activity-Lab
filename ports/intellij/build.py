"""Compile against the pinned IntelliJ IDEA SDK and package its installable plugin ZIP."""
import argparse
from io import BytesIO
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from xml.etree import ElementTree
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
SDK_BUILD = "262.10968.63"
PACKAGE = Path("lab/activity")


def platform_home(installation):
    for home in (installation, installation / "Contents"):
        for metadata in (home / "product-info.json", home / "Resources/product-info.json"):
            if metadata.is_file():
                info = json.loads(metadata.read_text(encoding="utf-8"))
                if info.get("buildNumber", "").split("-")[-1] != SDK_BUILD or info.get("productCode") != "IU":
                    raise ValueError(f"Expected IntelliJ IDEA IU-{SDK_BUILD} in {installation}.")
                return home
    raise ValueError(f"Could not find the IDEA product-info.json in {installation}.")


def compile_classes(installation, classes):
    home = platform_home(installation)
    jars = sorted((home / "lib").rglob("*.jar"))
    if not jars:
        raise ValueError(f"IDE platform libraries are missing under {home / 'lib'}.")
    sources = sorted((ROOT / "src" / PACKAGE).glob("*.java"))
    if not sources:
        raise ValueError("No Java sources found.")
    javac = shutil.which("javac")
    if not javac:
        raise ValueError("Put JDK 25 javac on PATH to compile against this SDK.")
    args = ["--release", "17", "-proc:none", "-encoding", "UTF-8", "-classpath",
            os.pathsep.join(str(p) for p in jars), "-d", str(classes), *map(str, sources)]
    # An argument file supports long classpaths and installation paths containing spaces.
    arguments = classes.parent / "javac.args"
    def quote(arg):
        return '"' + arg.replace('\\', '\\\\').replace('"', '\\"') + '"'
    arguments.write_text("\n".join(map(quote, args)), encoding="utf-8")
    subprocess.run([javac, "@" + str(arguments)], check=True)


def write_entry(archive, name, data):
    entry = ZipInfo(name)
    entry.create_system = 3
    entry.external_attr = 0o100644 << 16
    archive.writestr(entry, data)


def package(classes, output, version):
    descriptor = ROOT / "resources/META-INF/plugin.xml"
    tree = ElementTree.parse(descriptor)
    resources = ROOT / "resources"
    source_types = {p.stem for p in (ROOT / "src" / PACKAGE).glob("*.java")}
    class_files = sorted(p for p in (classes / PACKAGE).glob("*.class")
                         if p.stem.split("$", 1)[0] in source_types)
    if not class_files:
        raise ValueError(f"No compiled plugin classes under {classes / PACKAGE}.")
    class_names = {p.relative_to(classes).as_posix() for p in class_files}
    for source in (ROOT / "src" / PACKAGE).glob("*.java"):
        name = (PACKAGE / (source.stem + ".class")).as_posix()
        if name not in class_names:
            raise ValueError(f"Missing plugin class {name}")
    actions = [node.get("class") for node in tree.findall(".//action")]
    for name in actions:
        if name and name.replace(".", "/") + ".class" not in class_names:
            raise ValueError(f"Cannot package missing action class {name}.")
    jar = BytesIO()
    with ZipFile(jar, "w") as archive:
        for p in class_files:
            data = p.read_bytes()
            if not data.startswith(b"\xca\xfe\xba\xbe"):
                raise ValueError(f"Invalid JVM class file {p}.")
            write_entry(archive, p.relative_to(classes).as_posix(), data)
        for p in sorted(resources.rglob("*")):
            if p.is_file():
                write_entry(archive, p.relative_to(resources).as_posix(), p.read_bytes())
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as staging:
        temp = Path(staging) / output.name
        with ZipFile(temp, "w") as archive:
            write_entry(archive, "activity-lab/lib/activity-lab.jar", jar.getvalue())
        temp.replace(output)
    print(f"Packaged Activity Lab {version}: {output}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    inputs = parser.add_mutually_exclusive_group(required=True)
    inputs.add_argument("--ide", type=Path, help=f"IDEA IU-{SDK_BUILD} installation or macOS app")
    inputs.add_argument("--classes", type=Path, help="compiled classes directory containing lab/activity")
    parser.add_argument("--output", type=Path, help="override the destination ZIP path")
    args = parser.parse_args()
    version = ElementTree.parse(ROOT / "resources/META-INF/plugin.xml").findtext("version", "")
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        parser.error("plugin.xml must contain a numeric release version")
    output = args.output or ROOT.parent / "dist" / f"activity-lab-intellij-{version}.zip"
    try:
        if args.classes:
            package(args.classes.resolve(), output, version)
        else:
            with tempfile.TemporaryDirectory() as work:
                classes = Path(work) / "classes"
                classes.mkdir()
                compile_classes(args.ide.resolve(), classes)
                package(classes, output, version)
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, str(error) + "\n")


if __name__ == "__main__":
    main()
