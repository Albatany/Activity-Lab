"""Build an offline Eclipse p2 installer against the supplied Eclipse IDE."""
import argparse
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent
CORE = ROOT.parent / "intellij"
PLUGIN = "org.albatany.activitylab.eclipse"
VERSION = ElementTree.parse(ROOT / "feature.xml").getroot().get("version")


def eclipse_java(ide):
    for pattern in ("org.eclipse.justj*/jre/bin/java", "org.eclipse.justj*/jre/bin/java.exe"):
        for path in sorted((ide / "plugins").glob(pattern)):
            return str(path)
    return shutil.which("java") or "java"


def equinox(ide, *args):
    launcher, = (ide / "plugins").glob("org.eclipse.equinox.launcher_*.jar")
    subprocess.run([eclipse_java(ide), "-jar", str(launcher), "-nosplash", "-consolelog", *map(str, args)], check=True)


def compile_java(ide, classes, sources, extras=()):
    jars = sorted((ide / "plugins").glob("*.jar")) + list(extras)
    cmd = [eclipse_java(ide), "-m", "jdk.compiler/com.sun.tools.javac.Main", "--release", "21",
           "-proc:none", "-encoding", "UTF-8", "-d", str(classes), "-cp", os.pathsep.join(map(str, jars)), *map(str, sources)]
    # javac argument files work around the command-line length cap on Windows.
    args = classes.parent / "javac.args"
    args.write_text("\n".join('"'+s.replace('\\','\\\\').replace('"','\\"')+'"' for s in cmd[3:]),encoding="utf-8")
    subprocess.run([*cmd[:3], "@"+str(args)],check=True)


def build(ide, output):
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="activity-lab-eclipse-") as temp:
        work = Path(temp)
        classes = work / "classes"
        classes.mkdir()
        core_java = CORE / "src/lab/activity"
        sources = [core_java / (name+".java") for name in ("Catalog","Engine","SessionFiles","SessionRun")]
        compile_java(ide, classes, sources + sorted((ROOT / "src").rglob("*.java")))
        source = work / "source"
        bundles, features = source / "plugins", source / "features"
        bundles.mkdir(parents=True); features.mkdir()
        with ZipFile(bundles / f"{PLUGIN}_{VERSION}.jar","w",ZIP_DEFLATED) as z:
            z.write(ROOT / "META-INF/MANIFEST.MF","META-INF/MANIFEST.MF")
            for p in sorted(classes.rglob("*.class")):
                z.write(p,p.relative_to(classes))
            z.write(ROOT / "plugin.xml","plugin.xml")
            z.write(CORE / "resources/lab/activity/catalog.xml","lab/activity/catalog.xml")
            z.write(CORE / "LICENSE","META-INF/LICENSE")
            z.write(ROOT.parent / "arduino/media/activity-lab.png","icons/activity-lab.png")
        with ZipFile(features / f"{PLUGIN}.feature_{VERSION}.jar","w",ZIP_DEFLATED) as z:
            z.write(ROOT / "feature.xml","feature.xml")
        site = work / "site"
        uri = site.as_uri()
        equinox(ide,"-data",work/"publisher","-application","org.eclipse.equinox.p2.publisher.FeaturesAndBundlesPublisher",
                "-metadataRepository",uri,"-artifactRepository",uri,"-source",source,"-compress","-publishArtifacts")
        equinox(ide,"-data",work/"publisher","-application","org.eclipse.equinox.p2.publisher.CategoryPublisher",
                "-metadataRepository",uri,"-categoryDefinition",(ROOT/"category.xml").as_uri(),"-compress")
        with ZipFile(work / "installer.zip","w",ZIP_DEFLATED) as z:
            for p in sorted(site.rglob("*")):
                if p.is_file(): z.write(p,p.relative_to(site))
        shutil.copyfile(work / "installer.zip", output)
        print(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ide", type=Path, required=True, help="Eclipse directory containing plugins/")
    parser.add_argument("--output", type=Path, default=ROOT.parent / "dist" / f"activity-lab-eclipse-{VERSION}.zip")
    args = parser.parse_args()
    build(args.ide.resolve(), args.output.resolve())
