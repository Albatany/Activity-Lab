"""Run the standalone editor-engine and session regression tests using a JDK."""
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def verify_reports(outputs):
    expected = {
        "automatic": (4, 2, 2), "typed-balanced": (2, 8, 4), "typed-steady": (2, 8, 1),
        "typed-fast": (2, 16, 1), "rotation": (6, 24, 3), "stop": (0, 0, 0),
        "manual": (0, 0, 0), "oversized": (0, 0, 0),
    }
    for case, counts in expected.items():
        [folder] = (outputs / case).glob("ActivityLab_*")
        [report_file] = folder.glob("activity-lab-*-report.json")
        report = json.loads(report_file.read_text(encoding="utf-8"))
        assert report["type"] == "LOCAL_SYNTHETIC_TEST_REPORT"
        assert report["simulated_mode"] == 'Test "mode"\\local\nrotation'
        assert report["interval_seconds"] == 15
        assert tuple(report["synthetic_" + field] for field in ("steps", "additions", "deletions")) == counts
        if case == "automatic":
            assert report["behavior"] == "automatic" and "pattern" not in report and "typing_style" not in report
        else:
            assert report["behavior"] == "typed" and report["typing_style"] in ("character", "instant")
            assert report["pattern"]
        for entry in report["files"]:
            file = folder / entry["name"]
            assert file.parent == folder and file.is_file(), file
            if entry["language"] == "JSON":
                contents = json.loads(file.read_text(encoding="utf-8"))
                size = {"automatic": 0, "typed-balanced": 4, "typed-steady": 7, "typed-fast": 15, "rotation": 7}[case]
                assert len(contents["entries"]) == size, case


def main():
    with tempfile.TemporaryDirectory(prefix="activity-lab-java-tests-") as temporary:
        staging = Path(temporary)
        classes = staging / "classes"
        outputs = staging / "outputs"
        classes.mkdir()
        outputs.mkdir()
        core = ROOT / "src" / "lab" / "activity"
        sources = [core / name for name in ("Catalog.java", "Engine.java", "SessionFiles.java", "SessionRun.java")]
        sources.extend(ROOT / "tests" / name for name in ("EngineTest.java", "SessionTest.java"))
        subprocess.run(["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-encoding", "UTF-8",
                        "-d", str(classes), *map(str, sources)], check=True)
        cp = os.pathsep.join(map(str, (classes, ROOT / "resources")))
        for test in ("EngineTest", "SessionTest"):
            args = [str(outputs)] if test == "SessionTest" else []
            subprocess.run(["java", "-ea", "-cp", cp, "lab.activity." + test, *args], check=True)
        verify_reports(outputs)
        javac = ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-source", "17", "-target", "17", "-Xlint:-options"]
        parent_classes = staging / "compiled-sessions"
        parent_classes.mkdir()
        for dest in ("workspace", ".vscode-activity-lab"):
            base = outputs / dest
            folders = sorted(base.glob("ActivityLab_*"))
            assert len(folders) == 2
            subprocess.run([*javac, "-d", str(parent_classes), *map(str, base.rglob("*.java"))], check=True)
            assert subprocess.check_output(["java", "-cp", str(parent_classes), "Main"], text=True).strip() == "42"
            counts = []
            for folder in folders:
                [report] = folder.glob("*-report.json")
                for entry in json.loads(report.read_text())["files"]:
                    assert (folder / entry["name"]).is_file()
                [main] = folder.rglob("Main.java")
                pkg = re.search(r"^package ([a-zA-Z0-9_.]+);", main.read_text()).group(1)
                output = subprocess.check_output(["java", "-cp", str(parent_classes), pkg + ".Main"], text=True).strip()
                counts.append(int(output.removeprefix("Generated Java samples: ")))
            assert 0 in counts and max(counts) > 0, counts
        print("4 isolated sessions across workspace/home; compiled all sessions alongside existing Main and ran all entry points.")
        print("All local JSON reports and saved JSON samples passed validation.")


if __name__ == "__main__":
    main()
