"""Install the shipped ZIP in a disposable Eclipse copy and build four session projects with JDT."""
import argparse
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from build import PLUGIN, VERSION, compile_java, eclipse_java, equinox

TEST = PLUGIN + ".check"
APPLICATION = PLUGIN + ".workspaceCheck"


def install_and_run(ide, archive, work):
    copy = work / "ide"
    shutil.copytree(ide, copy)
    equinox(copy, "-application", "org.eclipse.equinox.p2.director", "-repository",
            "jar:" + archive.as_uri() + "!/", "-installIU", PLUGIN + ".feature.feature.group", "-data", work / "director")
    run_check(copy, work)


def run_check(ide, work):
    classes = work / "classes"
    classes.mkdir()
    compile_java(ide, classes, [ROOT / "tests/WorkspaceCheck.java"])
    assert (ide / "plugins" / f"{PLUGIN}_{VERSION}.jar").is_file()
    name = TEST + "_1.0.0.jar"
    with ZipFile(ide / "plugins" / name, "w", ZIP_DEFLATED) as fragment:
        fragment.writestr("META-INF/MANIFEST.MF", f"""Manifest-Version: 1.0
Bundle-ManifestVersion: 2
Bundle-Name: Activity Lab workspace check
Bundle-SymbolicName: {TEST};singleton:=true
Bundle-Version: 1.0.0
Fragment-Host: {PLUGIN}
Require-Bundle: org.eclipse.equinox.app

""")
        fragment.writestr("fragment.xml", f"""<?xml version="1.0"?>
<fragment><extension id="workspaceCheck" point="org.eclipse.core.runtime.applications">
<application><run class="lab.activity.eclipse.WorkspaceCheck"/></application></extension></fragment>""")
        for file in classes.rglob("*.class"):
            fragment.write(file, file.relative_to(classes))
    with (ide / "configuration/org.eclipse.equinox.simpleconfigurator/bundles.info").open("a",encoding="utf-8") as info:
        info.write(f"{TEST},1.0.0,plugins/{name},4,false\n")
    home = work / "home"
    home.mkdir()
    launcher, = (ide / "plugins").glob("org.eclipse.equinox.launcher_*.jar")
    subprocess.run([eclipse_java(ide), "-Dactivitylab.test.home=" + str(home), "-jar", str(launcher),
                    "-clean", "-nosplash", "-consoleLog", "-data", str(work / "workspace"),
                    "-application", APPLICATION], check=True, timeout=180)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ide", type=Path, required=True)
    parser.add_argument("--archive", type=Path, default=ROOT.parent / "dist" / f"activity-lab-eclipse-{VERSION}.zip")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="activity-lab-workspace-") as folder:
        install_and_run(args.ide.resolve(), args.archive.resolve(), Path(folder))
